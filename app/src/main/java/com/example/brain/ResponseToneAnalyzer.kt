package com.example.brain

import com.example.data.AssistantMode
import com.example.data.CharacterEmotion
import java.util.Locale

/**
 * State-driven tone analyzer that inspects Meo's response text, intent, confidence,
 * and assistant mode to determine her live 3D emotional expression and animation state.
 */
object ResponseToneAnalyzer {

    data class ToneDecision(
        val emotion: CharacterEmotion,
        val toneLabel: String
    )

    private val happyKeywords = listOf(
        "hello", "great", "ready", "opened", "opening", "sent", "verified", "started",
        "cute", "thank", "welcome", "awesome", "love", "happy", "doing great", "unlocked",
        "কেমন আছেন", "ভালো আছি", "রেডি", "খুলে", "পাঠানো", "সম্পন্ন", "ধন্যবাদ", "স্বাগতম", "খুশি", "চালু"
    )

    private val thinkingKeywords = listOf(
        "didn't quite catch", "not sure", "let me check", "see on your screen", "you can say",
        "couldn't find", "empty", "first", "unavailable", "think", "analyze", "summary",
        "বুঝতে পারিনি", "পাওয়া যায়নি", "স্ক্রিনে লেখা", "খালি", "বলতে পারেন", "দেখছি", "ভাবছি", "সম্ভবত"
    )

    private val shyAlertKeywords = listOf(
        "fingerprint", "password", "mismatch", "locked", "blocked", "only the owner",
        "not in your controlled", "accessibility", "denied", "cannot", "safety",
        "ফিংগারপ্রিন্ট", "পাসওয়ার্ড", "অনুমোদিত", "মেলেনি", "তালিকায় নেই", "নিরাপত্তা", "অ্যাক্সেসিবিলিটি"
    )

    private val listeningKeywords = listOf(
        "say 'send'", "speak your message", "listening", "draft:", "go ahead",
        "মেসেজ বলুন", "খসড়া:", "বলুন", "শুনছি"
    )

    fun analyze(
        intent: String,
        responseText: String,
        confidence: Float,
        resultingMode: AssistantMode
    ): ToneDecision {
        if (resultingMode == AssistantMode.SLEEP || intent == "SLEEP" || intent == "ENGINE_SLEEP_LISTEN") {
            return ToneDecision(CharacterEmotion.SLEEPING, "Sleepy • Resting")
        }

        val lower = responseText.lowercase(Locale.ROOT)

        // 1. Intent-priority tonal mapping combined with linguistic cues
        when (intent) {
            "WAKE_GREETING",
            "MANUAL_WAKE",
            "GREETING_CHAT",
            "IDENTITY",
            "OPEN_APP",
            "PROTECTED_APK_UNLOCKED",
            "SEND_MESSAGE",
            "FINISH_DRAFT",
            "START_MESSAGE",
            "TYPE_MESSAGE",
            "CALL_PLACED",
            "SEARCH_IN_APP",
            "CLICK_SCREEN_ITEM",
            "SCREEN_NAVIGATION",
            "QUERY_BATTERY" -> return ToneDecision(CharacterEmotion.HAPPY, "Cheerful • Happy")

            "UNDERSTAND_SCREEN_TEXT",
            "UNDERSTAND_SCREEN_EMPTY",
            "APP_CONTEXT_INFO",
            "SEARCH_NOT_FOUND",
            "HELP",
            "UNKNOWN",
            "CONTACT_NOT_FOUND",
            "DRAFT_EMPTY",
            "NEED_DONE_FIRST",
            "READ_DRAFT",
            "CALL_DISAMBIGUATE" -> return ToneDecision(CharacterEmotion.THINKING, "Thoughtful • Thinking")

            "APPEND_DRAFT",
            "AWAIT_SEND_CONFIRM",
            "CALL_CONFIRM" -> return ToneDecision(CharacterEmotion.LISTENING, "Attentive • Listening")

            "VOICEPRINT_DENIED",
            "OWNER_GATE_BLOCKED",
            "OPEN_APP_NEEDS_PASSWORD",
            "OPEN_APP_DENIED",
            "OPEN_APP_NONE_ALLOWED",
            "UNLOCK_POLICY_INFO",
            "MESSAGE_BLOCKED" -> return ToneDecision(CharacterEmotion.SHY_ALERT, "Bashful • Security Alert")

            "ASK_IS_TYPING",
            "CLEAR_DRAFT",
            "CALL_CANCELLED" -> {
                val isYes = responseText.equals("Yes", ignoreCase = true) || responseText.startsWith("Yes", ignoreCase = true)
                return if (isYes) {
                    ToneDecision(CharacterEmotion.HAPPY, "Cheerful • Confirmed")
                } else {
                    ToneDecision(CharacterEmotion.IDLE_AWAKE, "Calm • Ready")
                }
            }
        }

        // 2. Fallback linguistic tone inspection on response text & confidence
        return when {
            shyAlertKeywords.any { lower.contains(it) } ->
                ToneDecision(CharacterEmotion.SHY_ALERT, "Bashful • Careful")

            confidence < 0.65f || thinkingKeywords.any { lower.contains(it) } || lower.endsWith("?") ->
                ToneDecision(CharacterEmotion.THINKING, "Curious • Thinking")

            listeningKeywords.any { lower.contains(it) } || resultingMode == AssistantMode.COMPOSING ->
                ToneDecision(CharacterEmotion.LISTENING, "Focused • Listening")

            happyKeywords.any { lower.contains(it) } || responseText.contains("!") ->
                ToneDecision(CharacterEmotion.HAPPY, "Bright • Happy")

            else ->
                ToneDecision(CharacterEmotion.IDLE_AWAKE, "Calm • Ready")
        }
    }
}
