package com.example.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.apps.AppControlManager
import com.example.brain.BrainActionBridge
import com.example.brain.LocalAiBrain
import com.example.data.AssistantMode
import com.example.data.AuraPreferencesRepository
import com.example.data.CharacterEmotion
import com.example.data.ControlledAppInfo
import com.example.data.ScreenContext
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
    val mouthOpenLevel: Float = 0f,
    val micLevel: Float = 0f,
    val activeLocaleTag: String = "en-US",
    val partialTranscript: String = "",
    val lastVoiceMatchScore: Float? = null,
    val recognizerAvailable: Boolean = true,
    val accessibilityConnected: Boolean = false,
    val banglaVoiceAvailable: Boolean = true,
    val femaleVoiceSummary: String = "Female Voice Active",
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
            val currentSnap = brain.snapshot.value
            updateServiceStatus {
                it.copy(
                    isSpeaking = speaking,
                    banglaVoiceAvailable = speakerEngine.banglaVoiceAvailable.value,
                    femaleVoiceSummary = speakerEngine.activeFemaleVoiceSummary.value
                )
            }
            AutomationService.instance?.updateMouthLipSync(
                mouthLevel = if (speaking) speakerEngine.mouthOpenLevel.value else 0f,
                isSpeaking = speaking,
                baseEmotion = currentSnap.emotion
            )
            onTtsSpeechStateChanged?.invoke(speaking)
        }

        speakerEngine.onMouthLevelChanged = { level ->
            val speaking = speakerEngine.isSpeaking.value
            updateServiceStatus { it.copy(mouthOpenLevel = level) }
            AutomationService.instance?.updateMouthLipSync(
                mouthLevel = level,
                isSpeaking = speaking,
                baseEmotion = brain.snapshot.value.emotion
            )
        }

        brain.actionBridge = object : BrainActionBridge {
            override fun showOverlay(message: String, mode: AssistantMode, emotion: CharacterEmotion) {
                val config = repository.configFlow.value
                AutomationService.instance?.updateOverlay(
                    character = config.selectedCharacter,
                    wakeName = config.wakeName,
                    message = message,
                    mode = mode,
                    emotion = emotion,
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
                        emotion = CharacterEmotion.SLEEPING,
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

            override fun readFocusedInputText(): String {
                return AutomationService.instance?.readFocusedInputText().orEmpty()
            }

            override fun clickSend(): Boolean {
                return AutomationService.instance?.clickSend() ?: false
            }

            override fun placePhoneCall(phoneNumber: String): Boolean {
                val automation = AutomationService.instance
                if (automation != null) {
                    return automation.placePhoneCall(phoneNumber)
                }
                val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
                if (cleaned.isEmpty()) return false
                val hasCallPerm = appContext.checkSelfPermission(android.Manifest.permission.CALL_PHONE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
                val intent = Intent(action, android.net.Uri.parse("tel:$cleaned")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                return runCatching {
                    appContext.startActivity(intent)
                    true
                }.getOrDefault(false)
            }

            override fun extractVisibleScreenText(): String {
                return AutomationService.instance?.extractScreenSummary().orEmpty()
            }

            override fun extractScreenContext(): ScreenContext {
                return AutomationService.instance?.extractScreenUnderstanding() ?: ScreenContext()
            }

            override suspend fun searchInAppOrScreen(query: String, targetPackage: String?): Boolean {
                return AutomationService.instance?.searchInAppOrScreen(query, targetPackage) ?: false
            }

            override suspend fun clickScreenItem(query: String): Boolean {
                return AutomationService.instance?.clickMatchingScreenItem(query) ?: false
            }

            override fun scrollScreen(forward: Boolean): Boolean {
                return AutomationService.instance?.scrollActiveScreen(forward) ?: false
            }

            override fun goBack(): Boolean {
                return AutomationService.instance?.performGlobalNavigation(
                    AccessibilityService.GLOBAL_ACTION_BACK
                ) ?: false
            }

            override fun goHome(): Boolean {
                return AutomationService.instance?.performGlobalNavigation(
                    AccessibilityService.GLOBAL_ACTION_HOME
                ) ?: false
            }

            override fun requestPhonePasswordForApp(app: ControlledAppInfo) {
                _pendingPasswordUnlockEvent.value = app
            }
        }
    }

    fun testVoiceProfile(profile: VoiceProfile, bangla: Boolean = true) {
        val wakePretty = repository.configFlow.value.wakeName.replaceFirstChar { it.uppercase() }
        val sampleText = if (bangla) {
            "কেমন আছেন মাস্টার? আমি মিও, আমি রেডি আপনার কমান্ড মানার জন্য।"
        } else {
            "Hello Master! I'm $wakePretty, and I'm ready for your command."
        }
        speakerEngine.speak(sampleText, profile)
    }

    fun clearPendingPasswordPrompt() {
        _pendingPasswordUnlockEvent.value = null
    }

    fun updateServiceStatus(transform: (VoiceServiceStatus) -> VoiceServiceStatus) {
        val updated = transform(_serviceStatus.value)
        _serviceStatus.value = updated
        val snap = brain.snapshot.value
        val overlayEmotion = if (updated.isListening && snap.mode != AssistantMode.SLEEP && !updated.isSpeaking) {
            CharacterEmotion.LISTENING
        } else {
            snap.emotion
        }
        AutomationService.instance?.updateLiveMicAndEmotion(
            micLevel = updated.micLevel,
            emotion = overlayEmotion,
            isSpeaking = updated.isSpeaking
        )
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
        updateServiceStatus {
            it.copy(isRunning = false, isListening = false, isSpeaking = false, mouthOpenLevel = 0f, micLevel = 0f)
        }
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
                emotion = snap.emotion,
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
