package com.scattermaster.app

import com.scattermaster.app.capture.AudioWavRecorder
import com.scattermaster.app.capture.WakePhraseMatcher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WakePhraseMatcherTest {

    @Test
    fun `matches hey notepad with trailing thought`() {
        val result = WakePhraseMatcher.match(
            transcript = "Hey, Notepad: walk outside for ten minutes every afternoon",
            configuredWakePhrase = "hey notepad",
        )
        assertTrue(result.matched)
        assertEquals("walk outside for ten minutes every afternoon", result.trailingThought)
    }

    @Test
    fun `matches standalone wake phrase and noisy music variants`() {
        val exact = WakePhraseMatcher.match("hey notepad", "hey notepad")
        val noisyVariant = WakePhraseMatcher.match("a note pad drink water before coffee", "hey notepad")

        assertTrue(exact.matched)
        assertEquals("", exact.trailingThought)
        assertTrue(noisyVariant.matched)
        assertEquals("drink water before coffee", noisyVariant.trailingThought)
    }

    @Test
    fun `ignores unrelated speech`() {
        val result = WakePhraseMatcher.match(
            transcript = "remember to send the calendar invite",
            configuredWakePhrase = "hey notepad",
        )
        assertFalse(result.matched)
    }

    @Test
    fun `detects and strips hardcoded stop notepad command`() {
        val raw = "Finish outlining chapter three tomorrow morning stop notepad"
        assertTrue(WakePhraseMatcher.containsStopPhrase(raw))
        assertEquals(
            "Finish outlining chapter three tomorrow morning",
            WakePhraseMatcher.stripTrailingStopPhrase(raw),
        )
    }

    @Test
    fun `generates valid 44-byte RIFF WAVE header for 16kHz mono PCM16`() {
        val header = AudioWavRecorder.wavHeader(pcmDataBytes = 32_000L)
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header.copyOfRange(0, 4)))
        assertEquals("WAVE", String(header.copyOfRange(8, 12)))
        assertEquals("fmt ", String(header.copyOfRange(12, 16)))
        assertEquals("data", String(header.copyOfRange(36, 40)))
    }
}
