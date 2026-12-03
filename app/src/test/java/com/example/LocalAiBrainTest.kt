package com.example

import com.example.brain.ResponseToneAnalyzer
import com.example.brain.TextMatcher
import com.example.data.AssistantMode
import com.example.data.AuraCharacter
import com.example.data.AuraConfig
import com.example.data.BrainLanguage
import com.example.data.CharacterEmotion
import com.example.data.VoiceProfile
import com.example.security.AudioVoiceprintEngine
import com.example.ui.character.CharacterAnimState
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
    fun `default config uses meo wake word hinata live character and one-time fingerprint flag`() {
        val defaults = AuraConfig()
        assertEquals("meo", defaults.wakeName)
        assertEquals(AuraCharacter.SKY, defaults.selectedCharacter)
        assertEquals(VoiceProfile.HINATA, defaults.voiceProfile)
        assertTrue(defaults.voiceReplyEnabled)
        assertTrue(defaults.showOverlayWhileSleeping)
        assertFalse(defaults.isOwnerIdentityVerified)
        assertEquals(3, AuraCharacter.entries.size)
        assertEquals(7, CharacterEmotion.entries.size)
        assertEquals(BrainLanguage.BILINGUAL, BrainLanguage.fromCode(null))
    }

    @Test
    fun `state-driven tone analyzer maps response tone to happy thinking listening shy and sleep emotions`() {
        val happy = ResponseToneAnalyzer.analyze(
            intent = "WAKE_GREETING",
            responseText = "কেমন আছেন মাস্টার? আমি মিও, আমি রেডি আপনার কমান্ড মানার জন্য।",
            confidence = 0.99f,
            resultingMode = AssistantMode.AWAKE
        )
        assertEquals(CharacterEmotion.HAPPY, happy.emotion)

        val thinking = ResponseToneAnalyzer.analyze(
            intent = "UNDERSTAND_SCREEN_TEXT",
            responseText = "Here is what I see on your screen: Welcome",
            confidence = 0.96f,
            resultingMode = AssistantMode.AWAKE
        )
        assertEquals(CharacterEmotion.THINKING, thinking.emotion)

        val listening = ResponseToneAnalyzer.analyze(
            intent = "APPEND_DRAFT",
            responseText = "খসড়া: \"হ্যালো\"",
            confidence = 0.93f,
            resultingMode = AssistantMode.COMPOSING
        )
        assertEquals(CharacterEmotion.LISTENING, listening.emotion)

        val shy = ResponseToneAnalyzer.analyze(
            intent = "OPEN_APP_NEEDS_PASSWORD",
            responseText = "Please verify your fingerprint once.",
            confidence = 0.95f,
            resultingMode = AssistantMode.AWAKE
        )
        assertEquals(CharacterEmotion.SHY_ALERT, shy.emotion)

        val sleeping = ResponseToneAnalyzer.analyze(
            intent = "SLEEP",
            responseText = "Sleeping",
            confidence = 1f,
            resultingMode = AssistantMode.SLEEP
        )
        assertEquals(CharacterEmotion.SLEEPING, sleeping.emotion)

        val callConfirm = ResponseToneAnalyzer.analyze(
            intent = "CALL_CONFIRM",
            responseText = "Call Ali, yes or no?",
            confidence = 0.98f,
            resultingMode = AssistantMode.CONFIRMING_CALL
        )
        assertEquals(CharacterEmotion.LISTENING, callConfirm.emotion)

        val isTypingYes = ResponseToneAnalyzer.analyze(
            intent = "ASK_IS_TYPING",
            responseText = "Yes",
            confidence = 0.99f,
            resultingMode = AssistantMode.READY_TO_SEND
        )
        assertEquals(CharacterEmotion.HAPPY, isTypingYes.emotion)

        val isTypingNo = ResponseToneAnalyzer.analyze(
            intent = "ASK_IS_TYPING",
            responseText = "No",
            confidence = 0.99f,
            resultingMode = AssistantMode.AWAKE
        )
        assertEquals(CharacterEmotion.IDLE_AWAKE, isTypingNo.emotion)
    }

    @Test
    fun `character animation state smoothly interpolates toward target emotion`() {
        val anim = CharacterAnimState().apply { snapTo(CharacterEmotion.SLEEPING) }
        assertEquals(1f, anim.sleepW, 0.001f)
        assertEquals(0f, anim.happyW, 0.001f)

        repeat(20) {
            anim.step(
                dtSec = 0.016f,
                emotion = CharacterEmotion.HAPPY,
                isSpeaking = true,
                mouthOpen = 0.8f,
                micLevel = 0.1f
            )
        }
        assertTrue(anim.happyW > 0.8f)
        assertTrue(anim.sleepW < 0.2f)
        assertTrue(anim.smoothMouth > 0.6f)
    }
}
