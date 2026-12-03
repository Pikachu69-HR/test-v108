package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.MainActivity
import com.example.R
import com.example.data.BrainLanguage
import com.example.security.AudioVoiceprintEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Always-on Foreground Voice Service for Meo (Aura).
 * - Starts in SLEEP mode and listens continuously for the owner's wake word ("Meo" / "মিও").
 * - Automatically yields the microphone cleanly during calls, WhatsApp/Telegram voice notes,
 *   or searchbar voice input so there are zero mic conflicts, then resumes automatically.
 */
class VoiceService : Service() {

    companion object {
        private const val CHANNEL_ID = "meo_aura_voice"
        private const val NOTIF_ID = 1042
        const val ACTION_TOGGLE_LOCALE = "com.example.action.TOGGLE_LOCALE"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var coordinator: AuraRuntimeCoordinator
    private lateinit var audioManager: AudioManager
    private var speechRecognizer: SpeechRecognizer? = null
    private var tickerJob: Job? = null
    private var restartJob: Job? = null
    private var activeLocaleTag: String = "en-US"
    private var bilingualAlternator: Boolean = false
    private var fallbackDisableOffline: Boolean = false
    private var isPausedForTts: Boolean = false
    private var isYieldedToExternalMic: Boolean = false
    private var isRecognizerBusyListening: Boolean = false
    private var audioErrorStreak: Int = 0

    private val recordingCallback: AudioManager.AudioRecordingCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                    serviceScope.launch {
                        val activeCount = configs?.size ?: 0
                        if (isYieldedToExternalMic && activeCount == 0 && !isInPhoneOrVoipCall()) {
                            isYieldedToExternalMic = false
                            audioErrorStreak = 0
                            coordinator.updateServiceStatus { it.copy(lastError = null) }
                            if (!isPausedForTts) {
                                scheduleRecognizerRebuildAndRestart(delayMs = 450L)
                            }
                        }
                    }
                }
            }
        } else null

    override fun onCreate() {
        super.onCreate()
        coordinator = AuraRuntimeCoordinator.getInstance(applicationContext)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            recordingCallback?.let { cb ->
                runCatching {
                    audioManager.registerAudioRecordingCallback(
                        cb,
                        Handler(Looper.getMainLooper())
                    )
                }
            }
        }

        coordinator.onTtsSpeechStateChanged = { speaking ->
            serviceScope.launch {
                if (speaking) {
                    isPausedForTts = true
                    isRecognizerBusyListening = false
                    restartJob?.cancel()
                    runCatching { speechRecognizer?.cancel() }
                    coordinator.updateServiceStatus { it.copy(isListening = false, micLevel = 0f) }
                } else if (isPausedForTts) {
                    isPausedForTts = false
                    if (!isYieldedToExternalMic) {
                        scheduleListeningRestart(delayMs = 380L)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TOGGLE_LOCALE) {
            activeLocaleTag = if (activeLocaleTag == "bn-BD") "en-US" else "bn-BD"
            coordinator.updateServiceStatus { it.copy(activeLocaleTag = activeLocaleTag) }
            updateNotification()
            scheduleListeningRestart(delayMs = 200L)
            return START_STICKY
        }

        startForegroundSafely()

        val config = coordinator.repository.configFlow.value
        fallbackDisableOffline = !config.preferOfflineSpeechPack
        activeLocaleTag = resolveLocaleForConfig(config.brainLanguage)
        isYieldedToExternalMic = false
        audioErrorStreak = 0

        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val recognizerAvailable = SpeechRecognizer.isRecognitionAvailable(this)

        coordinator.updateServiceStatus {
            it.copy(
                isRunning = true,
                activeLocaleTag = activeLocaleTag,
                recognizerAvailable = recognizerAvailable,
                banglaVoiceAvailable = coordinator.speakerEngine.banglaVoiceAvailable.value,
                femaleVoiceSummary = coordinator.speakerEngine.activeFemaleVoiceSummary.value,
                lastError = if (!hasMic) "Microphone permission required" else null
            )
        }

        serviceScope.launch {
            coordinator.brain.enterSleepListeningMode()
        }

        if (tickerJob == null) {
            tickerJob = serviceScope.launch(Dispatchers.Default) {
                while (isActive) {
                    delay(1000L)
                    coordinator.brain.tickInactivity()
                    checkExternalAudioRecovery()
                }
            }
        }

        if (hasMic && recognizerAvailable) {
            if (speechRecognizer == null) {
                initSpeechRecognizer()
            }
            if (!isPausedForTts) {
                scheduleListeningRestart(delayMs = 150L)
            }
        } else if (hasMic && !recognizerAvailable) {
            coordinator.updateServiceStatus {
                it.copy(
                    isListening = false,
                    lastError = "Android Speech Recognition service missing; use Voiceprint & In-App Console."
                )
            }
        }

        return START_STICKY
    }

    private fun checkExternalAudioRecovery() {
        val inCall = isInPhoneOrVoipCall()
        if (inCall && !isYieldedToExternalMic) {
            serviceScope.launch { yieldMicToExternalApp("Mic paused during active call") }
            return
        }
        if (isYieldedToExternalMic && !inCall && !isExternalRecordingActive()) {
            serviceScope.launch {
                isYieldedToExternalMic = false
                audioErrorStreak = 0
                coordinator.updateServiceStatus { it.copy(lastError = null) }
                if (!isPausedForTts) {
                    scheduleRecognizerRebuildAndRestart(delayMs = 450L)
                }
            }
        }
    }

    private fun yieldMicToExternalApp(reason: String) {
        isYieldedToExternalMic = true
        isRecognizerBusyListening = false
        restartJob?.cancel()
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        coordinator.updateServiceStatus {
            it.copy(isListening = false, micLevel = 0f, lastError = reason)
        }
    }

    private fun isInPhoneOrVoipCall(): Boolean {
        val mode = runCatching { audioManager.mode }.getOrDefault(AudioManager.MODE_NORMAL)
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    private fun isExternalRecordingActive(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        if (isRecognizerBusyListening) return false
        return runCatching { audioManager.activeRecordingConfigurations.isNotEmpty() }.getOrDefault(false)
    }

    private fun resolveLocaleForConfig(lang: BrainLanguage): String {
        return when (lang) {
            BrainLanguage.BANGLA -> "bn-BD"
            BrainLanguage.ENGLISH -> "en-US"
            BrainLanguage.BILINGUAL -> if (bilingualAlternator) "bn-BD" else "en-US"
        }
    }

    private fun startForegroundSafely() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.voice_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val config = coordinator.repository.configFlow.value
        val wakePretty = config.wakeName.replaceFirstChar { it.uppercase() }
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleLangIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VoiceService::class.java).setAction(ACTION_TOGGLE_LOCALE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val langTagLabel = if (activeLocaleTag == "bn-BD") "বাংলা (bn-BD)" else "English (en-US)"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("$wakePretty listening • $langTagLabel")
                .setContentText("Female Voice Active • Say '${config.wakeName}' to wake")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(openAppIntent)
                .addAction(
                    Notification.Action.Builder(
                        null,
                        "Switch EN / বাংলা",
                        toggleLangIntent
                    ).build()
                )
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("$wakePretty is listening")
                .setContentText("Call '${config.wakeName}' to wake")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(openAppIntent)
                .build()
        }
    }

    private fun initSpeechRecognizer() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isRecognizerBusyListening = true
                    isYieldedToExternalMic = false
                    audioErrorStreak = 0
                    coordinator.updateServiceStatus {
                        it.copy(isListening = true, lastError = null)
                    }
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    coordinator.updateServiceStatus { it.copy(micLevel = normalized) }
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    isRecognizerBusyListening = false
                    coordinator.updateServiceStatus { it.copy(isListening = false, micLevel = 0f) }
                }

                override fun onError(error: Int) {
                    isRecognizerBusyListening = false
                    coordinator.updateServiceStatus { it.copy(isListening = false, micLevel = 0f) }
                    if (isPausedForTts) return

                    val config = coordinator.repository.configFlow.value
                    when (error) {
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER,
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                            fallbackDisableOffline = true
                            scheduleListeningRestart(delayMs = 450L)
                        }

                        SpeechRecognizer.ERROR_AUDIO,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_CLIENT -> {
                            audioErrorStreak++
                            if (isInPhoneOrVoipCall() || isExternalRecordingActive()) {
                                yieldMicToExternalApp("Mic yielded to active app/call")
                                return
                            }
                            if (audioErrorStreak >= 3) {
                                // Yield mic cleanly so WhatsApp/Telegram/Keyboard mic can operate smoothly
                                yieldMicToExternalApp("Mic paused briefly (another app may hold mic)")
                            } else {
                                val backoffMs = 1300L * audioErrorStreak
                                scheduleRecognizerRebuildAndRestart(delayMs = backoffMs)
                            }
                        }

                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            audioErrorStreak = 0
                            if (config.brainLanguage == BrainLanguage.BILINGUAL) {
                                bilingualAlternator = !bilingualAlternator
                                activeLocaleTag = if (bilingualAlternator) "bn-BD" else "en-US"
                                coordinator.updateServiceStatus { it.copy(activeLocaleTag = activeLocaleTag) }
                            }
                            scheduleListeningRestart(delayMs = 260L)
                        }

                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            coordinator.updateServiceStatus {
                                it.copy(lastError = "Microphone permission denied")
                            }
                        }

                        else -> scheduleListeningRestart(delayMs = 600L)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isRecognizerBusyListening = false
                    audioErrorStreak = 0
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val best = matches.firstOrNull()?.trim().orEmpty()
                    if (best.isNotEmpty()) {
                        coordinator.updateServiceStatus { it.copy(partialTranscript = best) }
                        handleRecognizedHypotheses(matches)
                    }
                    if (!isPausedForTts && !isYieldedToExternalMic) {
                        scheduleListeningRestart(delayMs = 240L)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partials = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
                    val first = partials.firstOrNull().orEmpty()
                    if (first.isNotEmpty()) {
                        coordinator.updateServiceStatus { it.copy(partialTranscript = first) }
                        coordinator.brain.tryQuickPartialWakeAsync(partials, isOwnerVerified = isOwnerCurrentlyVerified())
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun isOwnerCurrentlyVerified(): Boolean {
        val config = coordinator.repository.configFlow.value
        if (!config.requireOwnerVoice || config.voiceprint == null) return true
        return AudioVoiceprintEngine.matchesOwner(
            sample = config.voiceprint,
            reference = config.voiceprint,
            threshold = config.voiceprintThreshold
        )
    }

    private fun handleRecognizedHypotheses(hypotheses: List<String>) {
        coordinator.brain.processHypothesesAsync(hypotheses, isOwnerVerified = isOwnerCurrentlyVerified())
    }

    private fun startListeningCycle() {
        if (isPausedForTts || isYieldedToExternalMic) return
        if (isInPhoneOrVoipCall() || isExternalRecordingActive()) {
            yieldMicToExternalApp("Mic yielded to active app/call")
            return
        }

        val recognizer = speechRecognizer ?: run {
            initSpeechRecognizer()
            speechRecognizer
        } ?: return

        val config = coordinator.repository.configFlow.value
        activeLocaleTag = resolveLocaleForConfig(config.brainLanguage)
        if (!config.preferOfflineSpeechPack) fallbackDisableOffline = true

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLocaleTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLocaleTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            if (config.preferOfflineSpeechPack && !fallbackDisableOffline) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
        runCatching {
            recognizer.startListening(intent)
        }.onFailure { err ->
            isRecognizerBusyListening = false
            coordinator.updateServiceStatus {
                it.copy(isListening = false, lastError = err.message)
            }
            scheduleRecognizerRebuildAndRestart(delayMs = 1200L)
        }
    }

    private fun scheduleListeningRestart(delayMs: Long) {
        restartJob?.cancel()
        restartJob = serviceScope.launch {
            delay(delayMs)
            if (isActive && !isPausedForTts && !isYieldedToExternalMic &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            ) {
                startListeningCycle()
            }
        }
    }

    private fun scheduleRecognizerRebuildAndRestart(delayMs: Long) {
        restartJob?.cancel()
        restartJob = serviceScope.launch {
            delay(delayMs)
            if (isActive && !isPausedForTts && !isYieldedToExternalMic &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            ) {
                initSpeechRecognizer()
                startListeningCycle()
            }
        }
    }

    override fun onDestroy() {
        coordinator.onTtsSpeechStateChanged = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            recordingCallback?.let { cb ->
                runCatching { audioManager.unregisterAudioRecordingCallback(cb) }
            }
        }
        restartJob?.cancel()
        tickerJob?.cancel()
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        coordinator.updateServiceStatus {
            it.copy(isRunning = false, isListening = false, isSpeaking = false, mouthOpenLevel = 0f, micLevel = 0f)
        }
        AutomationService.instance?.hideOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
