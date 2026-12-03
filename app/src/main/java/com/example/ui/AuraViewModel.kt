package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.apps.InstalledApkItem
import com.example.brain.BrainSnapshot
import com.example.data.AssistantMode
import com.example.data.AuraCharacter
import com.example.data.AuraConfig
import com.example.data.BrainLanguage
import com.example.data.CharacterEmotion
import com.example.data.ContactCandidate
import com.example.data.ControlledAppInfo
import com.example.data.VoiceProfile
import com.example.security.AudioVoiceprintEngine
import com.example.security.BiometricAvailability
import com.example.service.AuraRuntimeCoordinator
import com.example.service.AutomationService
import com.example.service.VoiceServiceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class EnrollmentUiState(
    val isRecording: Boolean = false,
    val isVerifying: Boolean = false,
    val samplesCollected: Int = 0,
    val totalSamplesRequired: Int = 5,
    val liveMicLevel: Float = 0f,
    val lastSimilarityScore: Float? = null,
    val statusMessage: String = "Record 5 short sentences to create your offline voiceprint."
)

data class PermissionsSnapshot(
    val hasMic: Boolean = false,
    val hasContacts: Boolean = false,
    val hasCallPhone: Boolean = false,
    val hasNotifications: Boolean = true,
    val isAccessibilityEnabled: Boolean = false,
    val isDeviceSecure: Boolean = false,
    val isBiometricReady: Boolean = false,
    val biometricStatusMessage: String = "Checking biometric support..."
)

class AuraViewModel(application: Application) : AndroidViewModel(application) {

    private val coordinator = AuraRuntimeCoordinator.getInstance(application)
    private val repository = coordinator.repository
    private val appControlManager = coordinator.appControlManager
    private val voiceprintEngine = coordinator.voiceprintEngine
    val securityManager = coordinator.securityManager

    val config: StateFlow<AuraConfig> = repository.configFlow
    val brainSnapshot: StateFlow<BrainSnapshot> = coordinator.brain.snapshot
    val serviceStatus: StateFlow<VoiceServiceStatus> = coordinator.serviceStatus
    val pendingPasswordUnlockApp: StateFlow<ControlledAppInfo?> = coordinator.pendingPasswordUnlockEvent

    private val _installedApks = MutableStateFlow<List<InstalledApkItem>>(emptyList())
    val installedApks: StateFlow<List<InstalledApkItem>> = _installedApks.asStateFlow()

    private val _isLoadingApks = MutableStateFlow(false)
    val isLoadingApks: StateFlow<Boolean> = _isLoadingApks.asStateFlow()

    private val _enrollmentState = MutableStateFlow(EnrollmentUiState())
    val enrollmentState: StateFlow<EnrollmentUiState> = _enrollmentState.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionsSnapshot())
    val permissions: StateFlow<PermissionsSnapshot> = _permissions.asStateFlow()

    private val _previewEmotion = MutableStateFlow<CharacterEmotion?>(null)
    val previewEmotion: StateFlow<CharacterEmotion?> = _previewEmotion.asStateFlow()

    private val _uiToastMessage = MutableStateFlow<String?>(null)
    val uiToastMessage: StateFlow<String?> = _uiToastMessage.asStateFlow()

    private val enrolledSamplesBuffer = mutableListOf<FloatArray>()

    init {
        refreshPermissions()
        loadInstalledApks()
    }

    fun refreshPermissions() {
        val ctx = getApplication<Application>()
        val hasMic = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasContacts = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val hasCallPhone = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val hasNotifs = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val accEnabled = isAccessibilityServiceEnabled(ctx)
        val bioCheck = securityManager.checkBiometricSupport()
        val bioReady = bioCheck is BiometricAvailability.Available
        val bioMsg = when (bioCheck) {
            BiometricAvailability.Available -> "Biometric sensor & permission ready"
            is BiometricAvailability.Unavailable -> bioCheck.reason
        }
        _permissions.value = PermissionsSnapshot(
            hasMic = hasMic,
            hasContacts = hasContacts,
            hasCallPhone = hasCallPhone,
            hasNotifications = hasNotifs,
            isAccessibilityEnabled = accEnabled || AutomationService.instance != null,
            isDeviceSecure = securityManager.isPhonePasswordConfigured(),
            isBiometricReady = bioReady,
            biometricStatusMessage = bioMsg
        )
    }

    private fun isAccessibilityServiceEnabled(ctx: android.content.Context): Boolean {
        val enabledServices = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.contains(ctx.packageName, ignoreCase = true)
    }

    fun loadInstalledApks() {
        viewModelScope.launch {
            _isLoadingApks.value = true
            _installedApks.value = appControlManager.loadLaunchableApks()
            _isLoadingApks.value = false
        }
    }

    fun selectCharacter(character: AuraCharacter) {
        viewModelScope.launch {
            repository.setCharacter(character)
            coordinator.refreshOverlayAppearance()
        }
    }

    fun setPreviewEmotion(emotion: CharacterEmotion?) {
        _previewEmotion.value = emotion
    }

    fun selectVoiceProfile(profile: VoiceProfile) {
        viewModelScope.launch {
            repository.setVoiceProfile(profile)
        }
    }

    fun setVoiceReplyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setVoiceReplyEnabled(enabled)
            if (!enabled) coordinator.speakerEngine.stop()
        }
    }

    fun testVoiceProfile(profile: VoiceProfile, bangla: Boolean = true) {
        coordinator.testVoiceProfile(profile, bangla = bangla)
    }

    fun updateWakeName(name: String) {
        viewModelScope.launch {
            repository.setWakeName(name)
            coordinator.refreshOverlayAppearance()
            _uiToastMessage.value = "Wake name saved as '${name.trim().lowercase().ifEmpty { "meo" }}'"
        }
    }

    fun setBrainLanguage(language: BrainLanguage) {
        viewModelScope.launch {
            repository.setBrainLanguage(language)
            if (serviceStatus.value.isRunning) {
                coordinator.startVoiceService()
            }
        }
    }

    fun setOverlayWhileSleeping(enabled: Boolean) {
        viewModelScope.launch {
            repository.setOverlayWhileSleeping(enabled)
            coordinator.refreshOverlayAppearance()
        }
    }

    fun setOverlayOpacity(opacity: Float) {
        viewModelScope.launch {
            repository.setOverlayOpacity(opacity)
            coordinator.refreshOverlayAppearance()
        }
    }

    fun setOverlayClickThrough(enabled: Boolean) {
        viewModelScope.launch {
            repository.setOverlayClickThrough(enabled)
            coordinator.refreshOverlayAppearance()
        }
    }

    fun toggleVoiceService() {
        if (serviceStatus.value.isRunning) {
            coordinator.stopVoiceService()
        } else {
            if (!permissions.value.hasMic) {
                _uiToastMessage.value = "Please grant Microphone permission first."
                return
            }
            coordinator.startVoiceService()
            _uiToastMessage.value = "Engine started in Sleep mode. Say '${config.value.wakeName}' to wake!"
        }
    }

    fun triggerManualWakeOrSleep() {
        viewModelScope.launch {
            if (brainSnapshot.value.mode == AssistantMode.SLEEP) {
                coordinator.brain.wakeManually()
            } else {
                coordinator.brain.sleepManually()
            }
        }
    }

    fun reactToCharacterTap() {
        viewModelScope.launch {
            coordinator.brain.reactToCharacterTap()
        }
    }

    fun submitTextCommand(commandText: String) {
        if (commandText.isBlank()) return
        coordinator.brain.processSpeechAsync(commandText, isOwnerVerified = true, fromConsole = true)
    }

    fun selectCallCandidate(candidate: ContactCandidate) {
        viewModelScope.launch {
            coordinator.brain.selectCallCandidate(candidate)
        }
    }

    fun confirmPendingCall(confirm: Boolean) {
        viewModelScope.launch {
            coordinator.brain.confirmPendingCall(confirm)
        }
    }

    fun clearDraftAndPending() {
        viewModelScope.launch {
            coordinator.brain.clearDraftAndPending()
        }
    }

    fun readCurrentDraftAloud() {
        viewModelScope.launch {
            coordinator.brain.readCurrentDraftAloud()
        }
    }

    fun sendCurrentDraftNow() {
        viewModelScope.launch {
            coordinator.brain.sendCurrentDraftNow()
        }
    }

    fun toggleControlledApk(apk: InstalledApkItem) {
        viewModelScope.launch {
            val current = config.value.controlledApps
            val exists = current.any { it.packageName == apk.packageName }
            if (exists) {
                repository.removeControlledApp(apk.packageName)
            } else {
                repository.upsertControlledApp(
                    ControlledAppInfo(
                        packageName = apk.packageName,
                        displayName = apk.displayName,
                        voiceAlias = apk.displayName.lowercase(),
                        isImportedApk = false,
                        requirePhonePassword = false,
                        isInstalledOnDevice = true
                    )
                )
            }
        }
    }

    fun updateAppVoiceAlias(app: ControlledAppInfo, newAlias: String) {
        viewModelScope.launch {
            repository.upsertControlledApp(app.copy(voiceAlias = newAlias.trim().lowercase()))
        }
    }

    fun toggleAppPhonePasswordLock(app: ControlledAppInfo) {
        viewModelScope.launch {
            repository.upsertControlledApp(app.copy(requirePhonePassword = !app.requirePhonePassword))
        }
    }

    fun removeControlledApp(packageName: String) {
        viewModelScope.launch {
            repository.removeControlledApp(packageName)
        }
    }

    fun importApkFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = appControlManager.inspectApkFromUri(uri)
            result.onSuccess { imported ->
                repository.upsertControlledApp(imported)
                _uiToastMessage.value = "Imported ${imported.displayName} (${imported.packageName}) for Meo control."
            }.onFailure { err ->
                _uiToastMessage.value = "APK import failed: ${err.message}"
            }
        }
    }

    fun addManualPackage(packageName: String, displayName: String) {
        if (packageName.isBlank()) return
        viewModelScope.launch {
            val entry = appControlManager.buildManualAppEntry(packageName, displayName)
            repository.upsertControlledApp(entry)
            _uiToastMessage.value = "Added ${entry.displayName} to Meo voice control."
        }
    }

    fun startApkDirectly(packageName: String, displayName: String) {
        val started = appControlManager.startApk(packageName)
        _uiToastMessage.value = if (started) {
            "Started $displayName"
        } else {
            "$displayName is not installed on this device"
        }
    }

    fun onPendingAppPasswordVerified(app: ControlledAppInfo) {
        coordinator.clearPendingPasswordPrompt()
        viewModelScope.launch {
            repository.setOwnerIdentityVerified(true)
            coordinator.brain.authorizePendingProtectedApp(app)
        }
    }

    fun onPendingAppPasswordDismissed() {
        coordinator.clearPendingPasswordPrompt()
        viewModelScope.launch {
            coordinator.brain.dismissPendingProtectedApp()
        }
    }

    fun markOwnerIdentityVerified() {
        viewModelScope.launch {
            repository.setOwnerIdentityVerified(true)
            _uiToastMessage.value = "Fingerprint / Phone Password verified & saved! You won't need to verify again."
        }
    }

    fun lockSecurityGate() {
        viewModelScope.launch {
            repository.setOwnerIdentityVerified(false)
            _uiToastMessage.value = "Security re-locked manually."
        }
    }

    fun saveAppPin(pin: String) {
        if (pin.length < 4) return
        viewModelScope.launch(Dispatchers.Default) {
            val hash = securityManager.hashPin(pin)
            repository.setAppPinHash(hash)
            repository.setOwnerIdentityVerified(true)
            _uiToastMessage.value = "App Security PIN saved & verified!"
        }
    }

    fun verifyAppPin(pin: String): Boolean {
        val ok = securityManager.verifyPin(pin, config.value.appPinHash)
        if (ok) {
            viewModelScope.launch {
                repository.setOwnerIdentityVerified(true)
            }
        }
        return ok
    }

    fun setRequireOwnerVoice(enabled: Boolean) {
        viewModelScope.launch {
            repository.setRequireOwnerVoice(enabled)
        }
    }

    fun setRequirePhonePasswordForSecurity(enabled: Boolean) {
        viewModelScope.launch {
            repository.setRequirePhonePasswordForSecurity(enabled)
        }
    }

    fun setVoiceprintThreshold(threshold: Float) {
        viewModelScope.launch {
            repository.setVoiceprintThreshold(threshold)
        }
    }

    fun clearVoiceprint() {
        viewModelScope.launch {
            enrolledSamplesBuffer.clear()
            repository.clearVoiceprint()
            _enrollmentState.value = EnrollmentUiState(
                statusMessage = "Voiceprint cleared. Record 5 samples to re-enroll."
            )
        }
    }

    fun recordNextVoiceSample() {
        if (_enrollmentState.value.isRecording || _enrollmentState.value.isVerifying) return
        if (!permissions.value.hasMic) {
            _uiToastMessage.value = "Grant Microphone permission before recording voice samples."
            return
        }

        val wasRunning = serviceStatus.value.isRunning
        if (wasRunning) coordinator.stopVoiceService()

        viewModelScope.launch {
            _enrollmentState.value = _enrollmentState.value.copy(
                isRecording = true,
                statusMessage = "Listening... Speak clearly in English or Bangla for 2.5s"
            )
            val result = voiceprintEngine.recordSample(durationMs = 2400L) { level ->
                _enrollmentState.value = _enrollmentState.value.copy(liveMicLevel = level)
            }
            result.onSuccess { vec ->
                enrolledSamplesBuffer.add(vec)
                val count = enrolledSamplesBuffer.size
                if (count >= 5) {
                    val averaged = AudioVoiceprintEngine.averageVectors(enrolledSamplesBuffer)
                    repository.saveVoiceprint(averaged)
                    enrolledSamplesBuffer.clear()
                    _enrollmentState.value = EnrollmentUiState(
                        isRecording = false,
                        samplesCollected = 5,
                        statusMessage = "Owner voiceprint enrolled and locked!"
                    )
                } else {
                    _enrollmentState.value = _enrollmentState.value.copy(
                        isRecording = false,
                        samplesCollected = count,
                        liveMicLevel = 0f,
                        statusMessage = "Sample $count/5 saved. Tap again to record next sample."
                    )
                }
            }.onFailure { err ->
                _enrollmentState.value = _enrollmentState.value.copy(
                    isRecording = false,
                    liveMicLevel = 0f,
                    statusMessage = "Capture failed: ${err.message}"
                )
            }
            if (wasRunning) coordinator.startVoiceService()
        }
    }

    fun verifyVoiceSampleNow() {
        val ref = config.value.voiceprint
        if (ref == null) {
            _uiToastMessage.value = "Enroll your 5-sample voiceprint first."
            return
        }
        if (_enrollmentState.value.isRecording || _enrollmentState.value.isVerifying) return

        val wasRunning = serviceStatus.value.isRunning
        if (wasRunning) coordinator.stopVoiceService()

        viewModelScope.launch {
            _enrollmentState.value = _enrollmentState.value.copy(
                isVerifying = true,
                statusMessage = "Say 'Hey ${config.value.wakeName}' to verify owner voice..."
            )
            val result = voiceprintEngine.recordSample(durationMs = 2200L) { level ->
                _enrollmentState.value = _enrollmentState.value.copy(liveMicLevel = level)
            }
            result.onSuccess { sample ->
                val score = AudioVoiceprintEngine.cosineSimilarity(sample, ref)
                val matched = score >= config.value.voiceprintThreshold
                val pct = (score * 100).toInt().coerceIn(0, 100)
                _enrollmentState.value = _enrollmentState.value.copy(
                    isVerifying = false,
                    liveMicLevel = 0f,
                    lastSimilarityScore = score,
                    statusMessage = if (matched) {
                        "Owner Verified ($pct% match)"
                    } else {
                        "Voice Rejected ($pct% match < ${(config.value.voiceprintThreshold * 100).toInt()}%)"
                    }
                )
            }.onFailure { err ->
                _enrollmentState.value = _enrollmentState.value.copy(
                    isVerifying = false,
                    liveMicLevel = 0f,
                    statusMessage = "Verification error: ${err.message}"
                )
            }
            if (wasRunning) coordinator.startVoiceService()
        }
    }

    fun showToast(msg: String) {
        _uiToastMessage.value = msg
    }

    fun consumeToast() {
        _uiToastMessage.value = null
    }
}
