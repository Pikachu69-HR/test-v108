package com.example.service

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.brain.TextMatcher
import com.example.data.VoiceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sin

/**
 * Natural Cute Anime-Girl Voice Engine (TextToSpeech) with:
 * - Pure Bangla (bn-BD / bn-IN) vs Pure English (en-US / en-GB) strict voice separation
 * - Realistic cute Hinata vocal tuning (never robotic English accent on Bangla text)
 * - Live syllable lip-sync mouthOpenLevel flow (0f..1f) driving the 3D character's mouth!
 */
class VoiceSpeakerEngine(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var lipSyncJob: Job? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _mouthOpenLevel = MutableStateFlow(0f)
    val mouthOpenLevel: StateFlow<Float> = _mouthOpenLevel.asStateFlow()

    private val _banglaVoiceAvailable = MutableStateFlow(true)
    val banglaVoiceAvailable: StateFlow<Boolean> = _banglaVoiceAvailable.asStateFlow()

    var onSpeechLifecycleChanged: ((speaking: Boolean) -> Unit)? = null
    var onMouthLevelChanged: ((level: Float) -> Unit)? = null

    private var pendingUtterance: Pair<String, VoiceProfile>? = null

    init {
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            val engine = tts
            if (engine != null) {
                val bnBd = isLocaleSupported(engine, Locale("bn", "BD"))
                val bnIn = isLocaleSupported(engine, Locale("bn", "IN"))
                _banglaVoiceAvailable.value = bnBd || bnIn
            }

            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    startLipSyncLoop()
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    // Boost mouth opening on each new spoken word/syllable!
                    engineScope.launch {
                        val boost = (0.55f + ((end - start).coerceIn(1, 6) * 0.08f)).coerceIn(0.55f, 1.0f)
                        _mouthOpenLevel.value = boost
                        onMouthLevelChanged?.invoke(boost)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    stopLipSyncLoop()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    stopLipSyncLoop()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    stopLipSyncLoop()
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

        val targetLocale = if (hasBanglaScript) {
            when {
                isLocaleSupported(engine, Locale("bn", "BD")) -> Locale("bn", "BD")
                isLocaleSupported(engine, Locale("bn", "IN")) -> Locale("bn", "IN")
                else -> Locale("bn", "BD")
            }
        } else {
            when {
                isLocaleSupported(engine, Locale.US) -> Locale.US
                isLocaleSupported(engine, Locale.UK) -> Locale.UK
                else -> Locale.getDefault()
            }
        }

        engine.language = targetLocale
        pickBestNaturalFemaleVoice(engine, targetLocale)?.let { selectedVoice ->
            runCatching { engine.voice = selectedVoice }
        }

        // Apply natural cute pitch & cadence (slightly gentler on Bangla so Bengali intonation stays crystal clear)
        val effectivePitch = if (hasBanglaScript) (profile.pitch - 0.03f).coerceIn(1.04f, 1.18f) else profile.pitch
        val effectiveRate = if (hasBanglaScript) (profile.speechRate * 0.98f).coerceIn(0.88f, 1.04f) else profile.speechRate

        engine.setPitch(effectivePitch)
        engine.setSpeechRate(effectiveRate)

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val utteranceId = "meo_${UUID.randomUUID()}"
        startLipSyncLoop()

        val result = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            stopLipSyncLoop()
        }
    }

    private fun startLipSyncLoop() {
        engineScope.launch {
            _isSpeaking.value = true
            onSpeechLifecycleChanged?.invoke(true)
            lipSyncJob?.cancel()
            lipSyncJob = engineScope.launch {
                var phase = 0.0
                while (isActive && _isSpeaking.value) {
                    // Organic syllable-like wave combining two frequencies
                    val wave = 0.45 + 0.35 * abs(sin(phase)) + 0.20 * sin(phase * 2.3)
                    val level = wave.toFloat().coerceIn(0.15f, 1.0f)
                    _mouthOpenLevel.value = level
                    onMouthLevelChanged?.invoke(level)
                    phase += 0.55
                    delay(55L)
                }
            }
        }
    }

    private fun stopLipSyncLoop() {
        engineScope.launch {
            lipSyncJob?.cancel()
            lipSyncJob = null
            _isSpeaking.value = false
            _mouthOpenLevel.value = 0f
            onMouthLevelChanged?.invoke(0f)
            onSpeechLifecycleChanged?.invoke(false)
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
        stopLipSyncLoop()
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

    private fun pickBestNaturalFemaleVoice(engine: TextToSpeech, locale: Locale): Voice? {
        val voices = runCatching { engine.voices }.getOrNull() ?: return null
        val matchingLang = voices.filter {
            it.locale.language.equals(locale.language, ignoreCase = true)
        }
        if (matchingLang.isEmpty()) return null

        return matchingLang.maxByOrNull { v ->
            var score = 0
            if (v.locale.country.equals(locale.country, ignoreCase = true)) score += 12
            if (!v.isNetworkConnectionRequired) score += 8
            val name = v.name.lowercase(Locale.ROOT)
            if (name.contains("female") || name.contains("sfg") || name.contains("sfb") ||
                name.contains("iol") || name.contains("iom") || name.contains("x-sfg") ||
                name.contains("tpf") || name.contains("in-x-ene") || name.contains("bd-x") ||
                name.contains("f00") || name.contains("f01")
            ) {
                score += 18
            }
            if (v.quality >= Voice.QUALITY_HIGH) score += 6
            score
        }
    }
}
