package com.example

import com.example.brain.TextMatcher
import com.example.data.AuraCharacter
import com.example.data.AuraConfig
import com.example.data.BrainLanguage
import com.example.data.VoiceProfile
import com.example.security.AudioVoiceprintEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAiBrainTest {

    @Test
    fun `bangla and banglish fuzzy matching works`() {
        assertEquals("whatsapp", TextMatcher.expandBanglaAppAlias("হোয়াটসঅ্যাপ"))
        assertEquals("youtube", TextMatcher.expandBanglaAppAlias("ইউটিউব"))
        assertTrue(TextMatcher.containsBanglaScript("হোয়াটসঅ্যাপ খোলো"))
        assertFalse(TextMatcher.containsBanglaScript("open whatsapp"))
        assertTrue(TextMatcher.fuzzyMatchesKeyword("হোয়াটসঅ্যাপ খোলো", listOf("খোলো", "open")))
        assertTrue(TextMatcher.fuzzyMatchesKeyword("ফোন লক করো", listOf("লক করো", "lock")))
        assertTrue(TextMatcher.fuzzyMatchesKeyword("read screen", listOf("read screen", "understand text")))
    }

    @Test
    fun `voiceprint cosine similarity differentiates matching and distinct vectors`() {
        val sampleA = FloatArray(24) { if (it < 12) 0.8f else 0.1f }
        val sampleB = FloatArray(24) { if (it < 12) 0.78f else 0.12f }
        val stranger = FloatArray(24) { if (it >= 12) 0.8f else 0.05f }

        val ref = AudioVoiceprintEngine.averageVectors(listOf(sampleA, sampleB))
        assertTrue(AudioVoiceprintEngine.matchesOwner(sampleA, ref, 0.72f))
        assertFalse(AudioVoiceprintEngine.matchesOwner(stranger, ref, 0.72f))
    }

    @Test
    fun `default config uses meo wake word hinata voice and transparent overlay`() {
        val defaults = AuraConfig()
        assertEquals("meo", defaults.wakeName)
        assertEquals(VoiceProfile.HINATA, defaults.voiceProfile)
        assertTrue(defaults.voiceReplyEnabled)
        assertTrue(defaults.showOverlayWhileSleeping)
        assertTrue(defaults.overlayOpacity in 0.3f..0.96f)
        assertEquals(3, AuraCharacter.entries.size)
        assertEquals(BrainLanguage.BILINGUAL, BrainLanguage.fromCode(null))
    }
}
