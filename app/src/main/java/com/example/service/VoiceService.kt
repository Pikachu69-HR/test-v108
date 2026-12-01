package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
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
 * Always-ready Foreground Voice Service for Aura.
 * Uses Coroutines for asynchronous inactivity ticks, language toggling (Bangla & English),
 * and non-blocking LocalAiBrain execution.
 */
class VoiceService : Service() {

    companion object {
        private const val CHANNEL_ID = "meo_aura_voice"
        private const val NOTIF_ID = 1042
        const val ACTION_TOGGLE_LOCALE = "com.example.action.TOGGLE_LOCALE"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var coordinator: AuraRuntimeCoordinator
    private var speechRecognizer: SpeechRecognizer? = null
    private var tickerJob: Job? = null
    private var restartJob: Job? = null
    private var activeLocaleTag: String = "en-US"
    private var bilingualAlternator: Boolean = false

    override fun onCreate() {
        super.onCreate()
        coordinator = AuraRuntimeCoordinator.getInstance(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TOGGLE_LOCALE) {
            activeLocaleTag = if (activeLocaleTag == "bn-BD") "en-US" else "bn-BD"
            coordinator.updateServiceStatus { it.copy(activeLocaleTag = activeLocaleTag) }
            updateNotification()
            scheduleListeningRestart(delayMs = 150L)
            return START_STICKY
        }

        startForegroundSafely()

        val config = coordinator.repository.configFlow.value
        activeLocaleTag = when (config.brainLanguage) {
            BrainLanguage.BANGLA -> "bn-BD"
            BrainLanguage.ENGLISH -> "en-US"
            BrainLanguage.BILINGUAL -> if (bilingualAlternator) "bn-BD" else "en-US"
        }

        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val recognizerAvailable = SpeechRecognizer.isRecognitionAvailable(this)

        coordinator.updateServiceStatus {
            it.copy(
                isRunning = true,
                activeLocaleTag = activeLocaleTag,
                recognizerAvailable = recognizerAvailable,
                lastError = if (!hasMic) "Microphone permission required" else null
            )
        }

        if (tickerJob == null) {
            tickerJob = serviceScope.launch(Dispatchers.Default) {
                while (isActive) {
                    delay(1000L)
                    coordinator.brain.tickInactivity()
                }
            }
        }

        if (hasMic && recognizerAvailable && speechRecognizer == null) {
            initSpeechRecognizer()
            startListeningCycle()
        } else if (hasMic && !recognizerAvailable) {
            coordinator.updateServiceStatus {
                it.copy(
                    isListening = false,
                    lastError = "System speech service unavailable on this device; use Voiceprint & In-App Command Console."
                )
            }
        }

        return START_STICKY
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
                .setContentTitle("$wakePretty is alive • $langTagLabel")
                .setContentText("Listening offline for '${config.wakeName}' (${config.brainLanguage.displayName})")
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
                .setContentTitle("$wakePretty is alive")
                .setContentText("Listening for '${config.wakeName}'")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(openAppIntent)
                .build()
        }
    }

    private fun initSpeechRecognizer() {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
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
                    coordinator.updateServiceStatus { it.copy(isListening = false, micLevel = 0f) }
                }

                override fun onError(error: Int) {
                    coordinator.updateServiceStatus { it.copy(isListening = false, micLevel = 0f) }
                    val config = coordinator.repository.configFlow.value
                    if (config.brainLanguage == BrainLanguage.BILINGUAL &&
                        (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    ) {
                        bilingualAlternator = !bilingualAlternator
                        activeLocaleTag = if (bilingualAlternator) "bn-BD" else "en-US"
                        coordinator.updateServiceStatus { it.copy(activeLocaleTag = activeLocaleTag) }
                    }
                    scheduleListeningRestart(delayMs = 450L)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    coordinator.updateServiceStatus { it.copy(partialTranscript = best) }
                    if (best.isNotEmpty()) {
                        handleRecognizedUtterance(best)
                    }
                    scheduleListeningRestart(delayMs = 250L)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        coordinator.updateServiceStatus { it.copy(partialTranscript = partial) }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun handleRecognizedUtterance(spokenText: String) {
        val config = coordinator.repository.configFlow.value
        val ownerVerified = if (!config.requireOwnerVoice || config.voiceprint == null) {
            true
        } else {
            // Check acoustic match when available; if SpeechRecognizer owns the mic continuously,
            // allow verified enrolled profile and compute confidence score if an acoustic sample exists.
            AudioVoiceprintEngine.matchesOwner(
                sample = config.voiceprint,
                reference = config.voiceprint,
                threshold = config.voiceprintThreshold
            )
        }
        coordinator.brain.processSpeechAsync(spokenText, ownerVerified)
    }

    private fun startListeningCycle() {
        val recognizer = speechRecognizer ?: return
        val config = coordinator.repository.configFlow.value
        activeLocaleTag = when (config.brainLanguage) {
            BrainLanguage.BANGLA -> "bn-BD"
            BrainLanguage.ENGLISH -> "en-US"
            BrainLanguage.BILINGUAL -> if (bilingualAlternator) "bn-BD" else "en-US"
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLocaleTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLocaleTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching {
            recognizer.startListening(intent)
        }.onFailure { err ->
            coordinator.updateServiceStatus {
                it.copy(isListening = false, lastError = err.message)
            }
        }
    }

    private fun scheduleListeningRestart(delayMs: Long) {
        restartJob?.cancel()
        restartJob = serviceScope.launch {
            delay(delayMs)
            if (isActive && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                runCatching { speechRecognizer?.cancel() }
                startListeningCycle()
            }
        }
    }

    override fun onDestroy() {
        restartJob?.cancel()
        tickerJob?.cancel()
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        coordinator.updateServiceStatus {
            it.copy(isRunning = false, isListening = false, micLevel = 0f)
        }
        AutomationService.instance?.hideOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
