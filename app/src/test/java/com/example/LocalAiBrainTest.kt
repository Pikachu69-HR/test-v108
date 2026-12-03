package com.example

import com.example.brain.ResponseToneAnalyzer
import com.example.brain.ScreenUnderstandingFormatter
import com.example.brain.TextMatcher
import com.example.data.AssistantMode
import com.example.data.AuraCharacter
import com.example.data.AuraConfig
import com.example.data.BrainLanguage
import com.example.data.CharacterEmotion
import com.example.data.ScreenContext
import com.example.data.VoiceProfile
import com.example.security.AudioVoiceprintEngine
import com.example.service.FemaleVoiceSelector
import com.example.ui.character.CharacterAnimState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAiBrainTest {

    @Test
    fun `bangla and banglish fuzzy matching works without false send collisions`() {
        assertEquals("whatsapp", TextMatcher.expandBanglaAppAlias("হোয়াটসঅ্যাপ"))
        assertEquals("telegram", TextMatcher.expandBanglaAppAlias("টেলিগ্রামে"))
        assertEquals("youtube", TextMatcher.expandBanglaAppAlias("ইউটিউব"))
        assertTrue(TextMatcher.containsBanglaScript("হোয়াটসঅ্যাপ খোলো"))
        assertFalse(TextMatcher.containsBanglaScript("open whatsapp"))
        assertTrue(TextMatcher.fuzzyMatchesKeyword("হোয়াটসঅ্যাপ খোলো", listOf("খোলো", "open")))
        assertTrue(TextMatcher.fuzzyMatchesKeyword("ফোন লক করো", listOf("লক করো", "lock")))
        assertTrue(TextMatcher.fuzzyMatchesKeyword("রিড স্ক্রিন", listOf("read screen", "রিড স্ক্রিন", "স্ক্রিন পড়ো")))

        // Word-boundary protection: substring matches inside unrelated words do not falsely collide
        assertFalse(TextMatcher.fuzzyMatchesKeyword("unlocked phone", listOf("lock")))
        assertFalse(TextMatcher.fuzzyMatchesKeyword("sending file", listOf("send", "sent")))
        assertTrue(TextMatcher.fuzzyMatchesKeyword("sent", listOf("send", "sent", "send it")))
    }

    @Test
    fun `female voice selector rejects male TTS voices and splits mixed language segments`() {
        assertEquals(
            FemaleVoiceSelector.GenderTag.MALE,
            FemaleVoiceSelector.classifyGender("en-us-x-iol-local")
        )
        assertEquals(
            FemaleVoiceSelector.GenderTag.MALE,
            FemaleVoiceSelector.classifyGender("en-us-x-iom-network")
        )
        assertEquals(
            FemaleVoiceSelector.GenderTag.MALE,
            FemaleVoiceSelector.classifyGender("en-in-x-ene-local")
        )
        assertEquals(
            FemaleVoiceSelector.GenderTag.FEMALE,
            FemaleVoiceSelector.classifyGender("en-us-x-sfg-local")
        )
        assertEquals(
            FemaleVoiceSelector.GenderTag.FEMALE,
            FemaleVoiceSelector.classifyGender("bn-bd-x-ban-local")
        )
        assertEquals(
            FemaleVoiceSelector.GenderTag.MALE,
            FemaleVoiceSelector.classifyGender("bn-in-x-bnm-local")
        )

        val femaleScore = FemaleVoiceSelector.scoreVoice(
            name = "en-us-x-sfg-local",
            features = setOf("female"),
            countryMatches = true,
            isLocalOffline = true,
            isHighQuality = true
        )
        val maleScore = FemaleVoiceSelector.scoreVoice(
            name = "en-us-x-iol-local",
            features = setOf("male"),
            countryMatches = true,
            isLocalOffline = true,
            isHighQuality = true
        )
        assertTrue(femaleScore > maleScore)

        val segments = FemaleVoiceSelector.splitBilingualSegments("স্ক্রিনে লেখা আছে: WhatsApp Ali Online")
        assertEquals(2, segments.size)
        assertTrue(segments[0].isBangla)
        assertFalse(segments[1].isBangla)
    }

    @Test
    fun `search parser handles WhatsApp and Telegram name or phone number in English and Bangla`() {
        val waName = TextMatcher.parseSearchCommand("search ali in whatsapp", "Search Ali in WhatsApp")
        assertNotNull(waName)
        assertEquals("Ali", waName?.query)
        assertEquals("com.whatsapp", waName?.targetPackage)

        val tgNumber = TextMatcher.parseSearchCommand("telegram search 01712345678", "telegram search 01712345678")
        assertNotNull(tgNumber)
        assertEquals("01712345678", tgNumber?.query)
        assertEquals("org.telegram.messenger", tgNumber?.targetPackage)

        val bnWa = TextMatcher.parseSearchCommand("হোয়াটসঅ্যাপে আলি খুঁজো", "হোয়াটসঅ্যাপে আলি খুঁজো")
        assertNotNull(bnWa)
        assertEquals("আলি", bnWa?.query)
        assertEquals("com.whatsapp", bnWa?.targetPackage)

        val genericSearch = TextMatcher.parseSearchCommand("search rahim in searchbar", "Search Rahim in searchbar")
        assertNotNull(genericSearch)
        assertEquals("Rahim", genericSearch?.query)
        assertEquals(null, genericSearch?.targetPackage)
    }

    @Test
    fun `screen understanding formatter summarizes app context in English and Bangla`() {
        val ctx = ScreenContext(
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            isSearchBarOpen = true,
            visibleItems = listOf("Ali", "01712345678", "Online")
        )
        val enReply = ScreenUnderstandingFormatter.formatReply(ctx, "", replyInBangla = false)
        assertTrue(enReply.contains("WhatsApp"))
        assertTrue(enReply.contains("search bar open"))
        assertTrue(enReply.contains("Ali"))

        val bnReply = ScreenUnderstandingFormatter.formatReply(ctx, "", replyInBangla = true)
        assertTrue(bnReply.contains("WhatsApp"))
        assertTrue(bnReply.contains("সার্চ বার খোলা আছে"))
        assertTrue(bnReply.contains("Ali"))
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

        val searchHappy = ResponseToneAnalyzer.analyze(
            intent = "SEARCH_IN_APP",
            responseText = "Searching for Ali in WhatsApp",
            confidence = 0.97f,
            resultingMode = AssistantMode.AWAKE
        )
        assertEquals(CharacterEmotion.HAPPY, searchHappy.emotion)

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
