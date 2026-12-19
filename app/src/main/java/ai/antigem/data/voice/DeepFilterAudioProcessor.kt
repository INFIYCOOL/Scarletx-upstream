package ai.antigem.data.voice

import android.content.Context
import android.os.Environment
import android.util.Log
import com.rikorose.deepfilternet.NativeDeepFilterNet
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Optional on-device DeepFilterNet processor for [AgyVoiceCall]'s 16 kHz mono mic stream.
 *
 * - Upsamples 16 kHz -> 48 kHz (3x linear interpolation), runs DeepFilterNet per frame, and
 *   downsamples 48 kHz -> 16 kHz (3-tap box average) before returning PCM bytes.
 * - Falls back silently to the untouched raw audio whenever disabled, still loading, or failing.
 * - Logs raw vs filtered RMS (dB) every ~2 seconds and optionally writes side-by-side
 *   `raw_<ts>.wav` and `filtered_<ts>.wav` files for direct A/B listening.
 */
internal class DeepFilterAudioProcessor(
    private val context: Context,
    private val sampleRateHz: Int = 16_000,
    private val onLog: (String) -> Unit = {}
) {
    companion object {
        private const val TAG = "DeepFilterAudio"
        private const val STATS_INTERVAL_CHUNKS = 50 // ~2 s at 40 ms chunks
        private const val DFN_RATE_HZ = 48_000
        private const val DEFAULT_ATTEN_LIMIT_DB = 30f
    }

    @Volatile private var dfn: NativeDeepFilterNet? = null
    @Volatile private var ready = false
    @Volatile private var frameBytes = 0
    @Volatile private var released = false
    private var directBuf: ByteBuffer? = null
    private var scratchFrameBytes: ByteArray? = null
    private var lastInSample = 0

    // Telemetry accumulators (reset every STATS_INTERVAL_CHUNKS)
    private var statsChunks = 0
    private var sumSqRaw = 0.0
    private var sumSqOut = 0.0
    private var sampleCount = 0L
    private var lsnrSum = 0.0
    private var lsnrCount = 0

    // Optional A/B WAV recording
    private var wavPair: WavPair? = null

    init {
        initModel()
        if (AgyVoicePreferences.recordComparisonWav.value) {
            startWavRecording()
        }
    }

    private fun initModel() {
        runCatching {
            val instance = NativeDeepFilterNet(context.applicationContext, DEFAULT_ATTEN_LIMIT_DB)
            dfn = instance
            instance.onModelLoaded { loaded ->
                if (released) {
                    runCatching { loaded.release() }
                    return@onModelLoaded
                }
                val reported = loaded.frameLength.toInt()
                // DeepFilterNet native frame is 480 samples at 48 kHz (= 960 bytes of 16-bit mono PCM).
                // Guard against wrappers returning either samples (480) or bytes (960).
                val bytesPerFrame = when {
                    reported <= 0 -> 960
                    reported == 480 -> 960
                    else -> reported
                }
                frameBytes = bytesPerFrame
                ready = true
                onLog("DFN ready (reported frameLength=$reported, using $bytesPerFrame B/frame)")
            }
        }.onFailure { e ->
            Log.w(TAG, "DeepFilterNet init failed: ${e.message}", e)
            onLog("DFN init failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun startWavRecording() {
        runCatching {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
            val dir = File(baseDir, "antigem-voice-test").apply { mkdirs() }
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val rawFile = File(dir, "raw_$ts.wav")
            val outFile = File(dir, "filtered_$ts.wav")
            wavPair = WavPair(rawFile, outFile, sampleRateHz)
            onLog("Recording A/B WAVs: ${rawFile.name} & ${outFile.name}")
        }.onFailure { e ->
            Log.w(TAG, "Failed to start A/B WAV recording: ${e.message}", e)
            onLog("A/B WAV record failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Processes one 16 kHz mono 16-bit LE PCM chunk in [rawBytes] and returns the bytes to send.
     * When [muted] is true, zeros are sent and nothing is accumulated for stats.
     */
    fun processChunk(rawSamples: ShortArray, rawBytes: ByteArray, sampleCountChunk: Int, muted: Boolean): ByteArray {
        val wantWav = AgyVoicePreferences.recordComparisonWav.value

        if (wantWav && wavPair == null && !released) startWavRecording()
        if (!wantWav && wavPair != null) closeWavRecording()

        if (muted || !ready || dfn == null) {
            if (!muted && wantWav) {
                wavPair?.append(rawBytes, rawBytes)
            }
            return rawBytes
        }

        val outBytes = runCatching {
            filter16kVia48k(rawSamples, sampleCountChunk)
        }.getOrElse { e ->
            Log.w(TAG, "DeepFilterNet processFrame failed: ${e.message}")
            rawBytes
        }

        if (wantWav) {
            wavPair?.append(rawBytes, outBytes)
        }
        recordStats(rawSamples, outBytes, sampleCountChunk)
        return outBytes
    }

    private fun filter16kVia48k(inSamples: ShortArray, count16k: Int): ByteArray {
        val model = dfn ?: return shortsToBytes(inSamples, count16k)
        val fBytes = frameBytes
        if (fBytes <= 0 || sampleRateHz != 16_000 || DFN_RATE_HZ != 48_000) {
            return shortsToBytes(inSamples, count16k)
        }

        // Upsample 16 kHz -> 48 kHz (3x linear interpolation)
        val count48k = count16k * 3
        val pcm48k = ByteArray(count48k * 2)
        var prev = lastInSample
        for (i in 0 until count16k) {
            val cur = inSamples[i].toInt()
            val s0 = prev + (cur - prev) / 3
            val s1 = prev + ((cur - prev) * 2) / 3
            val s2 = cur
            writeShortLe(pcm48k, i * 6, s0)
            writeShortLe(pcm48k, i * 6 + 2, s1)
            writeShortLe(pcm48k, i * 6 + 4, s2)
            prev = cur
        }
        lastInSample = prev

        // Prepare reusable direct ByteBuffer
        var buf = directBuf
        if (buf == null || buf.capacity() != fBytes) {
            buf = ByteBuffer.allocateDirect(fBytes).order(ByteOrder.LITTLE_ENDIAN)
            directBuf = buf
            scratchFrameBytes = ByteArray(fBytes)
        }
        val scratch = scratchFrameBytes ?: ByteArray(fBytes)

        // Process each full frame in place
        var off = 0
        while (off + fBytes <= pcm48k.size) {
            buf.clear()
            buf.put(pcm48k, off, fBytes)
            buf.rewind()
            val lsnr = model.processFrame(buf)
            if (lsnr.isFinite()) {
                lsnrSum += lsnr.toDouble()
                lsnrCount++
            }
            buf.rewind()
            buf.get(scratch, 0, fBytes)
            System.arraycopy(scratch, 0, pcm48k, off, fBytes)
            off += fBytes
        }

        // Downsample 48 kHz -> 16 kHz (3-tap box average)
        val outBytes = ByteArray(count16k * 2)
        for (i in 0 until count16k) {
            val s0 = readShortLe(pcm48k, i * 6)
            val s1 = readShortLe(pcm48k, i * 6 + 2)
            val s2 = readShortLe(pcm48k, i * 6 + 4)
            val avg = max(-32768, min(32767, (s0 + s1 + s2) / 3))
            writeShortLe(outBytes, i * 2, avg)
        }
        return outBytes
    }

    private fun recordStats(rawSamples: ShortArray, outBytes: ByteArray, count: Int) {
        for (i in 0 until count) {
            val r = rawSamples[i].toDouble()
            val o = readShortLe(outBytes, i * 2).toDouble()
            sumSqRaw += r * r
            sumSqOut += o * o
        }
        sampleCount += count
        statsChunks++
        if (statsChunks >= STATS_INTERVAL_CHUNKS && sampleCount > 0) {
            val rawDb = rmsDb(sumSqRaw, sampleCount)
            val outDb = rmsDb(sumSqOut, sampleCount)
            val dropDb = rawDb - outDb
            val lsnrPart = if (lsnrCount > 0) ", lsnr %.1f".format(Locale.US, lsnrSum / lsnrCount) else ""
            onLog("DFN: raw %.1f dB -> out %.1f dB (drop %.1f dB%s)".format(Locale.US, rawDb, outDb, dropDb, lsnrPart))
            statsChunks = 0
            sumSqRaw = 0.0
            sumSqOut = 0.0
            sampleCount = 0L
            lsnrSum = 0.0
            lsnrCount = 0
        }
    }

    private fun rmsDb(sumSq: Double, count: Long): Double {
        val rms = sqrt(sumSq / count.coerceAtLeast(1L)) / 32768.0
        return if (rms <= 1e-6) -100.0 else 20.0 * log10(rms)
    }

    private fun closeWavRecording() {
        val pair = wavPair ?: return
        wavPair = null
        val path = pair.close()
        if (path != null) onLog("Saved A/B WAVs in $path")
    }

    fun release() {
        if (released) return
        released = true
        ready = false
        closeWavRecording()
        val instance = dfn
        dfn = null
        if (instance != null) {
            runCatching { instance.release() }
        }
        directBuf = null
        scratchFrameBytes = null
    }

    private fun shortsToBytes(samples: ShortArray, count: Int): ByteArray {
        val out = ByteArray(count * 2)
        for (i in 0 until count) writeShortLe(out, i * 2, samples[i].toInt())
        return out
    }

    private fun writeShortLe(arr: ByteArray, off: Int, value: Int) {
        arr[off] = (value and 0xff).toByte()
        arr[off + 1] = ((value shr 8) and 0xff).toByte()
    }

    private fun readShortLe(arr: ByteArray, off: Int): Int =
        ((arr[off + 1].toInt() shl 8) or (arr[off].toInt() and 0xff)).toShort().toInt()

    private class WavPair(
        private val rawFile: File,
        private val outFile: File,
        private val sampleRate: Int
    ) {
        private val rawRaf = RandomAccessFile(rawFile, "rw").apply { write(ByteArray(44)) }
        private val outRaf = RandomAccessFile(outFile, "rw").apply { write(ByteArray(44)) }
        private var dataBytes = 0L

        fun append(raw: ByteArray, filtered: ByteArray) {
            runCatching {
                rawRaf.write(raw)
                outRaf.write(filtered)
                dataBytes += raw.size.toLong()
            }
        }

        fun close(): String? = runCatching {
            writeWavHeader(rawRaf, sampleRate, dataBytes)
            writeWavHeader(outRaf, sampleRate, dataBytes)
            rawRaf.close()
            outRaf.close()
            rawFile.parent
        }.getOrElse {
            runCatching { rawRaf.close() }
            runCatching { outRaf.close() }
            null
        }

        private fun writeWavHeader(raf: RandomAccessFile, sampleRate: Int, dataLen: Long) {
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            val byteRate = sampleRate * 2
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt((36L + dataLen).toInt())
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16) // PCM chunk size
            header.putShort(1) // AudioFormat PCM
            header.putShort(1) // NumChannels mono
            header.putInt(sampleRate)
            header.putInt(byteRate)
            header.putShort(2) // BlockAlign
            header.putShort(16) // BitsPerSample
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataLen.toInt())
            raf.seek(0)
            raf.write(header.array())
        }
    }
}
