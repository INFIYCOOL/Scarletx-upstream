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
}
