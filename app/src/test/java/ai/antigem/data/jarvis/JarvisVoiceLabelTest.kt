package ai.antigem.data.jarvis

import org.junit.Assert.assertEquals
import org.junit.Test

class JarvisVoiceLabelTest {

    @Test
    fun gluedIdBecomesReadableWords() {
        assertEquals("Fish Pro 1 (free)", JarvisVoice.voiceModelLabel("fishttsfreepro1"))
    }

    @Test
    fun separatorsAndProviderPrefixAreCleaned() {
        assertEquals("GPT 4o Mini", JarvisVoice.voiceModelLabel("openai/gpt-4o-mini-tts"))
        assertEquals("Fish Pro 1 (free)", JarvisVoice.voiceModelLabel("fish-tts-free-pro-1"))
    }

    @Test
    fun plainNameIsJustCapitalized() {
        assertEquals("Shimmer", JarvisVoice.voiceModelLabel("shimmer"))
        assertEquals("Nova", JarvisVoice.voiceModelLabel("nova"))
    }

    @Test
    fun freeFlagFromPricingAppendsFree() {
        assertEquals("Some Model (free)", JarvisVoice.voiceModelLabel("some-model", free = true))
        assertEquals("Some Model", JarvisVoice.voiceModelLabel("some-model", free = false))
    }

    @Test
    fun speechFormatIsReadFromTheBytesHeader() {
        fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
        assertEquals("wav", JarvisVoice.SpeechAudio(bytes('R'.code, 'I'.code, 'F'.code, 'F'.code, 0, 0)).format)
        assertEquals("ogg", JarvisVoice.SpeechAudio(bytes('O'.code, 'g'.code, 'g'.code, 'S'.code)).format)
        assertEquals("flac", JarvisVoice.SpeechAudio(bytes('f'.code, 'L'.code, 'a'.code, 'C'.code)).format)
        assertEquals("mp3", JarvisVoice.SpeechAudio(bytes('I'.code, 'D'.code, '3'.code, 4)).format)
        assertEquals("mp3", JarvisVoice.SpeechAudio(bytes(0xff, 0xfb, 0x90, 0)).format)
    }

    @Test
    fun speechFormatFallsBackToTheContentType() {
        assertEquals("pcm", JarvisVoice.SpeechAudio(ByteArray(4), "audio/pcm;rate=16000").format)
        assertEquals("mp3", JarvisVoice.SpeechAudio(ByteArray(4), "audio/mpeg").format)
        assertEquals("mp3", JarvisVoice.SpeechAudio(ByteArray(4)).format)
    }

    @Test
    fun pcmRateComesFromTheContentType() {
        assertEquals(16000, JarvisVoice.SpeechAudio(ByteArray(0), "audio/pcm;rate=16000").pcmRate)
        assertEquals(24000, JarvisVoice.SpeechAudio(ByteArray(0), "audio/pcm").pcmRate)
    }
}
