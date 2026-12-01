package com.example.service

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.apps.AppControlManager
import com.example.brain.BrainActionBridge
import com.example.brain.LocalAiBrain
import com.example.data.AssistantMode
import com.example.data.AuraPreferencesRepository
import com.example.data.ControlledAppInfo
import com.example.data.VoiceProfile
import com.example.security.AudioVoiceprintEngine
import com.example.security.DeviceSecurityManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VoiceServiceStatus(
    val isRunning: Boolean = false,
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val micLevel: Float = 0f,
    val activeLocaleTag: String = "en-IN",
    val partialTranscript: String = "",
    val lastVoiceMatchScore: Float? = null,
    val recognizerAvailable: Boolean = true,
    val accessibilityConnected: Boolean = false,
    val lastError: String? = null
)

class AuraRuntimeCoordinator private constructor(private val appContext: Context) {

    val repository: AuraPreferencesRepository = AuraPreferencesRepository.getInstance(appContext)
    val appControlManager: AppControlManager = AppControlManager(appContext)
    val voiceprintEngine: AudioVoiceprintEngine = AudioVoiceprintEngine(appContext)
    val securityManager: DeviceSecurityManager = DeviceSecurityManager(appContext)
    val speakerEngine: VoiceSpeakerEngine = VoiceSpeakerEngine(appContext)

    val brain: LocalAiBrain = LocalAiBrain(
        appContext = appContext,
        configProvider = { repository.configFlow.value }
    )

    private val _serviceStatus = MutableStateFlow(VoiceServiceStatus())
    val serviceStatus: StateFlow<VoiceServiceStatus> = _serviceStatus.asStateFlow()

    private val _pendingPasswordUnlockEvent = MutableStateFlow<ControlledAppInfo?>(null)
    val pendingPasswordUnlockEvent: StateFlow<ControlledAppInfo?> = _pendingPasswordUnlockEvent.asStateFlow()

    var onTtsSpeechStateChanged: ((speaking: Boolean) -> Unit)? = null

    init {
        speakerEngine.onSpeechLifecycleChanged = { speaking ->
            updateServiceStatus { it.copy(isSpeaking = speaking) }
            onTtsSpeechStateChanged?.invoke(speaking)
        }

        brain.actionBridge = object : BrainActionBridge {
            override fun showOverlay(message: String, mode: AssistantMode) {
                val config = repository.configFlow.value
                AutomationService.instance?.updateOverlay(
                    character = config.selectedCharacter,
                    wakeName = config.wakeName,
                    message = message,
                    mode = mode,
                    keepVisibleWhenSleeping = config.showOverlayWhileSleeping,
                    opacity = config.overlayOpacity,
                    clickThrough = config.overlayClickThrough
                )
            }

            override fun hideOverlay() {
                val config = repository.configFlow.value
                if (config.showOverlayWhileSleeping) {
                    AutomationService.instance?.updateOverlay(
                        character = config.selectedCharacter,
                        wakeName = config.wakeName,
                        message = "Sleeping • Call '${config.wakeName}'",
                        mode = AssistantMode.SLEEP,
                        keepVisibleWhenSleeping = true,
                        opacity = config.overlayOpacity,
                        clickThrough = config.overlayClickThrough
                    )
                } else {
                    AutomationService.instance?.hideOverlay()
                }
            }

            override fun speak(message: String) {
                val config = repository.configFlow.value
                if (config.voiceReplyEnabled) {
                    speakerEngine.speak(message, config.voiceProfile)
                }
            }

            override fun lockScreen(): Boolean {
                return AutomationService.instance?.lockScreen() ?: false
            }

            override fun openPackage(packageName: String, displayName: String): Boolean {
                val automation = AutomationService.instance
                return if (automation != null) {
                    automation.openPackage(packageName, displayName)
                } else {
                    appControlManager.startApk(packageName)
                }
            }

            override fun openWhatsAppChat(digitsOnlyNumber: String): Boolean {
                return AutomationService.instance?.openWhatsAppChat(digitsOnlyNumber) ?: false
            }

            override fun typeMessage(text: String) {
                AutomationService.instance?.typeTextSmoothly(text)
            }

            override fun clickSend(): Boolean {
                return AutomationService.instance?.clickSend() ?: false
            }

            override fun extractVisibleScreenText(): String {
                return AutomationService.instance?.extractScreenSummary().orEmpty()
            }

            override fun requestPhonePasswordForApp(app: ControlledAppInfo) {
                _pendingPasswordUnlockEvent.value = app
            }
        }
    }

    fun testVoiceProfile(profile: VoiceProfile) {
        val wakePretty = repository.configFlow.value.wakeName.replaceFirstChar { it.uppercase() }
        val sampleText = "Kemon achen Master? Ami $wakePretty, ami ready apnar command manar jonno."
        speakerEngine.speak(sampleText, profile)
    }

    fun clearPendingPasswordPrompt() {
        _pendingPasswordUnlockEvent.value = null
    }

    fun updateServiceStatus(transform: (VoiceServiceStatus) -> VoiceServiceStatus) {
        _serviceStatus.value = transform(_serviceStatus.value)
    }

    fun startVoiceService() {
        val intent = Intent(appContext, VoiceService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.startForegroundService(intent)
        } else {
            appContext.startService(intent)
        }
    }

    fun stopVoiceService() {
        speakerEngine.stop()
        appContext.stopService(Intent(appContext, VoiceService::class.java))
        updateServiceStatus { it.copy(isRunning = false, isListening = false, isSpeaking = false, micLevel = 0f) }
    }

    fun refreshOverlayAppearance() {
        val config = repository.configFlow.value
        val snap = brain.snapshot.value
        if (snap.mode != AssistantMode.SLEEP || config.showOverlayWhileSleeping) {
            AutomationService.instance?.updateOverlay(
                character = config.selectedCharacter,
                wakeName = config.wakeName,
                message = snap.statusBanner,
                mode = snap.mode,
                keepVisibleWhenSleeping = config.showOverlayWhileSleeping,
                opacity = config.overlayOpacity,
                clickThrough = config.overlayClickThrough
            )
        } else {
            AutomationService.instance?.hideOverlay()
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: AuraRuntimeCoordinator? = null

        fun getInstance(context: Context): AuraRuntimeCoordinator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AuraRuntimeCoordinator(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
