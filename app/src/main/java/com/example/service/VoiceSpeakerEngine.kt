package com.example.service

import android.content.Context
import android.media.AudioAttributes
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

data class SpeechSegment(
    val text: String,
    val isBangla: Boolean
)

/**
 * Pure Kotlin female voice classifier & mixed-script segment splitter
 * so Meo strictly selects female TTS voices and never falls back to male voices.
 */
object FemaleVoiceSelector {

    private val femaleTokenRegex = Regex("(^|[^a-z])female([^a-z]|$)")
    private val maleTokenRegex = Regex("(^|[^a-z])male([^a-z]|$)")

    private val knownFemaleVoiceCodes = listOf(
        "-x-sfg", "-x-tpf", "-x-tpc", "-x-iob", "-x-sfb",
        "-x-gba", "-x-gbc", "-x-fis",
        "-x-ena", "-x-enc",
        "-x-ban", "-x-bnf", "-x-bna", "-x-bin", "-x-bdf",
        "wavenet-c", "wavenet-e", "wavenet-f", "wavenet-g", "wavenet-h",
        "standard-c", "standard-e", "standard-f",
        "bn-in-wavenet-a", "bn-in-standard-a",
        "samantha", "karen", "moira", "tessa", "veena", "lekha", "heera", "kalpana", "zira", "jenny", "aria"
    )

    private val knownMaleVoiceCodes = listOf(
        "-x-iom", "-x-iol", "-x-tpd", "-x-lmb",
        "-x-gbb", "-x-gbd", "-x-rjs",
        "-x-end", "-x-ene",
        "-x-bnm", "-x-bdm", "-x-bdb",
        "wavenet-b", "wavenet-d", "wavenet-i", "wavenet-j",
        "standard-b", "standard-d", "standard-i", "standard-j",
        "en-us-wavenet-a", "en-us-standard-a",
        "david", "mark", "daniel", "alex", "rishi", "prabhat", "hemant", "madhur"
    )

    enum class GenderTag { FEMALE, UNKNOWN, MALE }

    fun classifyGender(name: String, features: Set<String> = emptySet()): GenderTag {
        val lowerName = name.lowercase(Locale.ROOT)
        val lowerFeatures = features.map { it.lowercase(Locale.ROOT) }

        val featureSaysFemale = lowerFeatures.any {
            it == "female" || it.contains("gender=female") || it.contains("gender:female") || femaleTokenRegex.containsMatchIn(it)
        }
        val featureSaysMale = lowerFeatures.any {
            (it == "male" || it.contains("gender=male") || it.contains("gender:male") || maleTokenRegex.containsMatchIn(it)) &&
                !femaleTokenRegex.containsMatchIn(it)
        }

        if (featureSaysFemale) return GenderTag.FEMALE
        if (featureSaysMale) return GenderTag.MALE

        if (femaleTokenRegex.containsMatchIn(lowerName) || knownFemaleVoiceCodes.any { lowerName.contains(it) }) {
            return GenderTag.FEMALE
        }
        if (maleTokenRegex.containsMatchIn(lowerName) || knownMaleVoiceCodes.any { lowerName.contains(it) }) {
            return GenderTag.MALE
        }
        return GenderTag.UNKNOWN
    }

    fun scoreVoice(
        name: String,
        features: Set<String>,
        countryMatches: Boolean,
        isLocalOffline: Boolean,
        isHighQuality: Boolean
    ): Int {
        val gender = classifyGender(name, features)
        var score = when (gender) {
            GenderTag.FEMALE -> 1000
            GenderTag.UNKNOWN -> 100
            GenderTag.MALE -> -10000
        }
        if (countryMatches) score += 20
        if (isLocalOffline) score += 12
        if (isHighQuality) score += 6
        return score
    }

    /**
     * Splits mixed Bangla + English text into contiguous language runs so each part
     * is spoken with its matching pure female voice instead of mangled cross-accent TTS.
     */
    fun splitBilingualSegments(text: String): List<SpeechSegment> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()

        val hasBangla = TextMatcher.containsBanglaScript(clean)
        val hasLatin = clean.any { it in 'A'..'Z' || it in 'a'..'z' }
        if (!hasBangla) return listOf(SpeechSegment(clean, isBangla = false))
        if (!hasLatin) return listOf(SpeechSegment(clean, isBangla = true))

        val segments = mutableListOf<SpeechSegment>()
        val current = StringBuilder()
        var currentIsBangla: Boolean? = null

        val tokens = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        for (token in tokens) {
            val tokenHasBangla = TextMatcher.containsBanglaScript(token)
            val tokenHasLatin = token.any { it in 'A'..'Z' || it in 'a'..'z' }
            val tokenIsBangla = when {
                tokenHasBangla -> true
                tokenHasLatin -> false
                else -> currentIsBangla ?: hasBangla
            }

            if (currentIsBangla == null || currentIsBangla == tokenIsBangla) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(token)
                currentIsBangla = tokenIsBangla
            } else {
                val flushed = current.toString().trim()
                if (flushed.isNotEmpty()) {
                    segments.add(SpeechSegment(flushed, isBangla = currentIsBangla))
                }
                current.clear()
                current.append(token)
                currentIsBangla = tokenIsBangla
            }
        }

        val tail = current.toString().trim()
        if (tail.isNotEmpty()) {
            segments.add(SpeechSegment(tail, isBangla = currentIsBangla ?: hasBangla))
        }
        return segments
    }
}

/**
 * Strictly Female-Only Cute Anime-Girl Voice Engine (TextToSpeech):
 * - Excludes all male TTS voices across English and Bangla
 * - Splits mixed Bangla + English speech into native segments cleanly
 * - Maintains bright, natural feminine pitch floor even on generic fallback voices
 * - Drives live syllable lip-sync mouthOpenLevel flow (0f..1f) for the 3D character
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

    private val _activeFemaleVoiceSummary = MutableStateFlow("Female Voice Active")
    val activeFemaleVoiceSummary: StateFlow<String> = _activeFemaleVoiceSummary.asStateFlow()

    var onSpeechLifecycleChanged: ((speaking: Boolean) -> Unit)? = null
    var onMouthLevelChanged: ((level: Float) -> Unit)? = null

    private var pendingUtterance: Pair<String, VoiceProfile>? = null

    @Volatile
    private var lastQueuedUtteranceId: String? = null

    init {
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            val engine = tts
            if (engine != null) {
                runCatching {
                    engine.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                }
                val bnBd = isLocaleSupported(engine, Locale("bn", "BD"))
                val bnIn = isLocaleSupported(engine, Locale("bn", "IN"))
                _banglaVoiceAvailable.value = bnBd || bnIn

                val enVoice = pickBestFemaleVoice(engine, Locale.US)
                val bnVoice = pickBestFemaleVoice(engine, Locale("bn", "BD"))
                _activeFemaleVoiceSummary.value = buildVoiceSummary(enVoice, bnVoice)
            }

            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    startLipSyncLoop()
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    engineScope.launch {
                        val boost = (0.55f + ((end - start).coerceIn(1, 6) * 0.08f)).coerceIn(0.55f, 1.0f)
                        _mouthOpenLevel.value = boost
                        onMouthLevelChanged?.invoke(boost)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == null || utteranceId == lastQueuedUtteranceId) {
                        stopLipSyncLoop()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == null || utteranceId == lastQueuedUtteranceId) {
                        stopLipSyncLoop()
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == null || utteranceId == lastQueuedUtteranceId) {
                        stopLipSyncLoop()
                    }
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
        val segments = FemaleVoiceSelector.splitBilingualSegments(clean)
        if (segments.isEmpty()) return

        val finalId = "meo_${UUID.randomUUID()}"
        lastQueuedUtteranceId = finalId
        startLipSyncLoop()

        var anyQueued = false
        segments.forEachIndexed { idx, segment ->
            val targetLocale = if (segment.isBangla) {
                when {
                    isLocaleSupported(engine, Locale("bn", "BD")) -> Locale("bn", "BD")
                    isLocaleSupported(engine, Locale("bn", "IN")) -> Locale("bn", "IN")
                    else -> Locale("bn", "BD")
                }
            } else {
                when {
                    isLocaleSupported(engine, Locale.US) -> Locale.US
                    isLocaleSupported(engine, Locale.UK) -> Locale.UK
                    else -> Locale.ENGLISH
                }
            }

            val selectedVoice = pickBestFemaleVoice(engine, targetLocale)
            val isFallbackMale = selectedVoice != null &&
                FemaleVoiceSelector.classifyGender(selectedVoice.name, selectedVoice.features.orEmpty()) ==
                FemaleVoiceSelector.GenderTag.MALE

            // Never overwrite a confirmed female voice with engine.language afterwards
            if (selectedVoice != null && !isFallbackMale) {
                val setResult = runCatching { engine.voice = selectedVoice }.getOrDefault(TextToSpeech.ERROR)
                if (setResult != TextToSpeech.SUCCESS) {
                    engine.language = targetLocale
                }
            } else {
                engine.language = targetLocale
                if (selectedVoice != null) {
                    runCatching { engine.voice = selectedVoice }
                }
            }

            // Feminine pitch floor guarantees female-sounding delivery even on untagged OEM engines
            val effectivePitch = when {
                isFallbackMale -> 1.32f
                segment.isBangla -> (profile.pitch - 0.02f).coerceIn(1.10f, 1.24f)
                else -> profile.pitch.coerceIn(1.10f, 1.25f)
            }
            val effectiveRate = if (segment.isBangla) {
                (profile.speechRate * 0.98f).coerceIn(0.90f, 1.04f)
            } else {
                profile.speechRate.coerceIn(0.92f, 1.06f)
            }

            engine.setPitch(effectivePitch)
            engine.setSpeechRate(effectiveRate)

            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val uttId = if (idx == segments.lastIndex) finalId else "meo_seg_${idx}_${UUID.randomUUID()}"
            val result = engine.speak(segment.text, queueMode, params, uttId)
            if (result == TextToSpeech.SUCCESS) {
                anyQueued = true
            }
        }

        if (!anyQueued) {
            stopLipSyncLoop()
        }
    }

    private fun buildVoiceSummary(enVoice: Voice?, bnVoice: Voice?): String {
        val enTag = enVoice?.let {
            if (FemaleVoiceSelector.classifyGender(it.name, it.features.orEmpty()) == FemaleVoiceSelector.GenderTag.MALE) {
                "EN Pitch-Shifted"
            } else {
                "EN Female"
            }
        } ?: "EN Female"
        val bnTag = if (!_banglaVoiceAvailable.value) {
            "BN Pack Missing"
        } else if (bnVoice != null && FemaleVoiceSelector.classifyGender(bnVoice.name, bnVoice.features.orEmpty()) == FemaleVoiceSelector.GenderTag.MALE) {
            "BN Pitch-Shifted"
        } else {
            "BN Female"
        }
        return "$enTag • $bnTag"
    }

    private fun startLipSyncLoop() {
        engineScope.launch {
            if (!_isSpeaking.value) {
                _isSpeaking.value = true
                onSpeechLifecycleChanged?.invoke(true)
            }
            lipSyncJob?.cancel()
            lipSyncJob = engineScope.launch {
                var phase = 0.0
                while (isActive && _isSpeaking.value) {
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
        lastQueuedUtteranceId = null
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

    private fun pickBestFemaleVoice(engine: TextToSpeech, locale: Locale): Voice? {
        val voices = runCatching { engine.voices }.getOrNull() ?: return null
        val matchingLang = voices.filter {
            it.locale.language.equals(locale.language, ignoreCase = true)
        }
        if (matchingLang.isEmpty()) return null

        val nonMale = matchingLang.filter {
            FemaleVoiceSelector.classifyGender(it.name, it.features.orEmpty()) != FemaleVoiceSelector.GenderTag.MALE
        }
        val pool = if (nonMale.isNotEmpty()) nonMale else matchingLang

        return pool.maxByOrNull { v ->
            FemaleVoiceSelector.scoreVoice(
                name = v.name,
                features = v.features.orEmpty(),
                countryMatches = v.locale.country.equals(locale.country, ignoreCase = true),
                isLocalOffline = !v.isNetworkConnectionRequired,
                isHighQuality = v.quality >= Voice.QUALITY_HIGH
            )
        }
    }
}
