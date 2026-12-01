package com.example.service

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.brain.TextMatcher
import com.example.data.VoiceProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Offline-capable Anime Girl Voice Engine (TextToSpeech).
 * Features the Naruto-inspired "Hinata" gentle anime-girl voice profile,
 * automatic Bangla/English voice routing, and speaking-state coordination
 * so VoiceService pauses mic recognition while Meo is speaking.
 */
class VoiceSpeakerEngine(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var isReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    var onSpeechLifecycleChanged: ((speaking: Boolean) -> Unit)? = null

    private var pendingUtterance: Pair<String, VoiceProfile>? = null

    init {
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                    onSpeechLifecycleChanged?.invoke(true)
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                    onSpeechLifecycleChanged?.invoke(false)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                    onSpeechLifecycleChanged?.invoke(false)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                    onSpeechLifecycleChanged?.invoke(false)
                }
            })
            pendingUtterance?.let { (text, profile) ->
                pendingUtterance = null
                speak(text, profile)
            }
        }
    }

    fun speak(text: String, profile: VoiceProfile) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        if (!isReady || tts == null) {
            pendingUtterance = clean to profile
            return
        }

        val engine = tts ?: return
        val hasBanglaScript = TextMatcher.containsBanglaScript(clean)

        // Pick best matching voice (prefer female anime-friendly voice for Hinata)
        val targetLocale = when {
            hasBanglaScript && isLocaleSupported(engine, Locale("bn", "BD")) -> Locale("bn", "BD")
            isLocaleSupported(engine, Locale("en", "IN")) && isBanglishPhrase(clean) -> Locale("en", "IN")
            else -> Locale.US
        }

        engine.language = targetLocale
        pickBestFemaleVoice(engine, targetLocale)?.let { selectedVoice ->
            runCatching { engine.voice = selectedVoice }
        }

        engine.setPitch(profile.pitch)
        engine.setSpeechRate(profile.speechRate)

        val spokenText = optimizeForPronunciation(clean, targetLocale)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val utteranceId = "meo_${UUID.randomUUID()}"
        _isSpeaking.value = true
        onSpeechLifecycleChanged?.invoke(true)
        val result = engine.speak(spokenText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            _isSpeaking.value = false
            onSpeechLifecycleChanged?.invoke(false)
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
        onSpeechLifecycleChanged?.invoke(false)
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
    }

    private fun isLocaleSupported(engine: TextToSpeech, locale: Locale): Boolean {
        val code = runCatching { engine.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return code >= TextToSpeech.LANG_AVAILABLE
    }

    private fun pickBestFemaleVoice(engine: TextToSpeech, locale: Locale): Voice? {
        val voices = runCatching { engine.voices }.getOrNull() ?: return null
        val matchingLang = voices.filter {
            it.locale.language.equals(locale.language, ignoreCase = true)
        }
        if (matchingLang.isEmpty()) return null

        // Prefer offline local voices with female markers (common Google TTS female voice names)
        return matchingLang.maxByOrNull { v ->
            var score = 0
            if (v.locale.country.equals(locale.country, ignoreCase = true)) score += 10
            if (!v.isNetworkConnectionRequired) score += 8
            val name = v.name.lowercase(Locale.ROOT)
            if (name.contains("female") || name.contains("sfg") || name.contains("sfb") ||
                name.contains("iol") || name.contains("iom") || name.contains("x-sfg") ||
                name.contains("tpf") || name.contains("in-x-ene")
            ) {
                score += 15
            }
            if (v.quality >= Voice.QUALITY_HIGH) score += 4
            score
        }
    }

    private fun isBanglishPhrase(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return lower.contains("kemon") || lower.contains("achen") ||
            lower.contains("ami meo") || lower.contains("apnar") || lower.contains("jonno")
    }

    private fun optimizeForPronunciation(text: String, locale: Locale): String {
        if (locale.language == "bn") return text
        // Smooth Banglish phonetics so English/Indian-English TTS voices sound natural and sweet
        return text
            .replace("Kemon achen", "Kaymon ah-chen", ignoreCase = true)
            .replace("kemon acen", "Kaymon ah-chen", ignoreCase = true)
            .replace("Ami Meo", "Ah-mee Meo", ignoreCase = true)
            .replace("apnar command manar jonno", "ahp-nar command mah-nar jon-no", ignoreCase = true)
    }
}
