package com.example.brain

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.example.data.AssistantMode
import com.example.data.AuraConfig
import com.example.data.BrainLogEntry
import com.example.data.BrainLanguage
import com.example.data.ControlledAppInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BrainSnapshot(
    val mode: AssistantMode = AssistantMode.SLEEP,
    val statusBanner: String = "Engine asleep • Call 'Meo' to wake",
    val draftMessage: String = "",
    val activeChatContact: String = "",
    val pendingProtectedApp: ControlledAppInfo? = null,
    val lastIntent: String = "Idle",
    val lastConfidence: Float = 1f,
    val lastUnderstoodScreenText: String = "",
    val history: List<BrainLogEntry> = emptyList()
)

interface BrainActionBridge {
    fun showOverlay(message: String, mode: AssistantMode)
    fun hideOverlay()
    fun speak(message: String)
    fun lockScreen(): Boolean
    fun openPackage(packageName: String, displayName: String): Boolean
    fun openWhatsAppChat(digitsOnlyNumber: String): Boolean
    fun typeMessage(text: String)
    fun clickSend(): Boolean
    fun extractVisibleScreenText(): String
    fun requestPhonePasswordForApp(app: ControlledAppInfo)
}

/**
 * High-performance asynchronous Local AI Brain.
 * Starts in SLEEP mode, listens continuously for owner's wake name ("Meo" / "Aura"),
 * wakes with Hinata-style greeting, understands English/Bangla/Banglish commands
 * as well as visible screen text.
 */
class LocalAiBrain(
    private val appContext: Context,
    private val configProvider: () -> AuraConfig
) {
    private val brainScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    private val _snapshot = MutableStateFlow(BrainSnapshot())
    val snapshot: StateFlow<BrainSnapshot> = _snapshot.asStateFlow()

    @Volatile
    var actionBridge: BrainActionBridge? = null

    private var lastActivityMs: Long = 0L
    private var lastWakeTimestampMs: Long = 0L
    private val draftBuilder = StringBuilder()
    private var targetChatName: String = ""

    private val wakePrefixes = listOf("hey ", "hi ", "hello ", "ok ", "এই ", "হেই ", "ওহে ", "হ্যালো ", "sun ", "shuno ")

    private val sleepKeywords = listOf(
        "sleep", "go to sleep", "bye meo", "bye aura", "goodnight", "rest",
        "ঘুমাও", "বন্ধ হও", "যাও", "বিদায়", "ghumao", "ghuma", "bondho koro"
    )

    private val lockKeywords = listOf(
        "lock", "lock phone", "lock screen", "lock my phone",
        "ফোন লক করো", "লক করো", "স্ক্রিন লক", "লক", "lock koro", "phone lock koro", "tala dao"
    )

    private val unlockKeywords = listOf(
        "unlock", "unlock phone", "open lock",
        "আনলক", "ফোন আনলক করো", "খোলো ফোন", "unlock koro"
    )

    private val readScreenKeywords = listOf(
        "read screen", "understand screen", "understand text", "read text",
        "what is on screen", "whats on screen", "summarize screen",
        "স্ক্রিন পড়ো", "স্ক্রিন পড়ো", "লেখা পড়ো", "লেখা পড়ো", "লেখা বোঝো",
        "ekhane ki lekha", "screen poro", "lekha poro"
    )

    private val openPrefixes = listOf(
        "open ", "start ", "launch ", "run ", "apk start ",
        "খোলো ", "চালু করো ", "ওপেন ", "স্টার্ট "
    )

    private val openSuffixes = listOf(
        " খোলো", " চালু করো", " ওপেন করো", " kholo", " chalu koro", " open koro", " open"
    )

    private val messagePrefixes = listOf(
        "send message to ", "message to ", "message ", "text ",
        "মেসেজ পাঠাও ", "মেসেজ ", "বার্তা পাঠাও "
    )

    private val doneKeywords = listOf(
        "done", "finish", "finished", "complete", "ready",
        "শেষ", "হয়েছে", "সম্পন্ন", "shesh", "hoyeche"
    )

    private val sendKeywords = listOf(
        "send", "send it", "sent", "go ahead",
        "পাঠাও", "সেন্ড", "পাঠিয়ে দাও", "pathao"
    )

    private val cancelKeywords = listOf(
        "cancel", "stop", "clear", "discard",
        "বাতিল", "বাতিল করো", "থামো", "batil"
    )

    private val batteryKeywords = listOf("battery", "charge", "power", "ব্যাটারি", "চার্জ", "battery koto")
    private val timeKeywords = listOf("time", "clock", "what time", "সময়", "কয়টা বাজে", "সময়", "koyta baje")
    private val helpKeywords = listOf("help", "commands", "what can you do", "সাহায্য", "তুমি কি করতে পারো", "ki korte paro")
    private val greetingKeywords = listOf("how are you", "kemon acho", "kemon achen", "কেমন আছো", "কেমন আছেন")
    private val identityKeywords = listOf("who are you", "your name", "tomar nam ki", "তোমার নাম কি", "তুমি কে")

    /**
     * Called when the engine starts: enters SLEEP mode while listening continuously.
     */
    suspend fun enterSleepListeningMode() = mutex.withLock {
        val config = configProvider()
        val niceName = capitalizeWake(config.wakeName)
        draftBuilder.clear()
        targetChatName = ""
        val sleepBanner = "Sleeping • Call '$niceName' to wake me"
        _snapshot.value = _snapshot.value.copy(
            mode = AssistantMode.SLEEP,
            statusBanner = sleepBanner,
            lastIntent = "ENGINE_SLEEP_LISTEN"
        )
        if (config.showOverlayWhileSleeping) {
            actionBridge?.showOverlay(sleepBanner, AssistantMode.SLEEP)
        } else {
            actionBridge?.hideOverlay()
        }
    }

    /**
     * Fast wake check for partial speech results so calling "Meo" wakes instantly.
     */
    fun tryQuickPartialWakeAsync(hypotheses: List<String>, isOwnerVerified: Boolean) {
        if (_snapshot.value.mode != AssistantMode.SLEEP) return
        val now = System.currentTimeMillis()
        if (now - lastWakeTimestampMs < 1800L) return
        val config = configProvider()
        val matched = hypotheses.firstOrNull { hearsWakeWord(it.lowercase(Locale.ROOT), config.wakeName) }
        if (matched != null) {
            // Only quick-wake on short pure wake call so multi-word commands wait for final utterance
            val stripped = stripWakePhrase(matched.lowercase(Locale.ROOT), config.wakeName)
            if (stripped.isBlank()) {
                processSpeechAsync(matched, isOwnerVerified)
            }
        }
    }

    fun processSpeechAsync(rawInput: String, isOwnerVerified: Boolean) {
        brainScope.launch {
            processSpeech(rawInput, isOwnerVerified)
        }
    }

    fun processHypothesesAsync(hypotheses: List<String>, isOwnerVerified: Boolean) {
        brainScope.launch {
            if (hypotheses.isEmpty()) return@launch
            val config = configProvider()
            val bestWakeMatch = hypotheses.firstOrNull {
                hearsWakeWord(it.lowercase(Locale.ROOT), config.wakeName)
            }
            processSpeech(bestWakeMatch ?: hypotheses.first(), isOwnerVerified)
        }
    }

    suspend fun processSpeech(rawInput: String, isOwnerVerified: Boolean) = mutex.withLock {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return@withLock

        val config = configProvider()
        val normalized = raw.lowercase(Locale.ROOT)
        val useBanglaScript = TextMatcher.containsBanglaScript(raw) || config.brainLanguage == BrainLanguage.BANGLA
        val detectedLang = if (TextMatcher.containsBanglaScript(raw)) "bn-BD" else "en-US"
        val currentMode = _snapshot.value.mode

        // 1. SLEEP mode: listen continuously until owner calls wake name ("Meo" / "Aura" / custom)
        if (currentMode == AssistantMode.SLEEP) {
            if (!hearsWakeWord(normalized, config.wakeName)) return@withLock

            // Prevent duplicate wake trigger within 1.8 seconds (e.g. partial + final result)
            val now = System.currentTimeMillis()
            if (now - lastWakeTimestampMs < 1800L) return@withLock

            if (config.requireOwnerVoice && !isOwnerVerified) {
                val deniedMsg = "Owner voiceprint mismatch. Access locked."
                recordAndEmit(
                    raw = raw,
                    lang = detectedLang,
                    intent = "VOICEPRINT_DENIED",
                    response = deniedMsg,
                    confidence = 0.88f,
                    ownerVerified = false,
                    newMode = AssistantMode.SLEEP
                )
                actionBridge?.showOverlay(deniedMsg, AssistantMode.SLEEP)
                if (config.voiceReplyEnabled) actionBridge?.speak(deniedMsg)
                return@withLock
            }

            lastWakeTimestampMs = now
            lastActivityMs = now
            val trailingCommand = stripWakePhrase(normalized, config.wakeName)
            if (trailingCommand.isNotBlank()) {
                _snapshot.value = _snapshot.value.copy(mode = AssistantMode.AWAKE)
                handleAwakeCommand(trailingCommand, raw, detectedLang, useBanglaScript, config, isOwnerVerified)
            } else {
                val niceName = capitalizeWake(config.wakeName)
                val greet = if (config.brainLanguage == BrainLanguage.BANGLA && TextMatcher.containsBanglaScript(raw)) {
                    "কেমন আছেন মাস্টার? আমি $niceName, আমি রেডি আপনার কমান্ড মানার জন্য।"
                } else {
                    "Kemon achen Master? Ami $niceName, ami ready apnar command manar jonno."
                }
                recordAndEmit(
                    raw = raw,
                    lang = detectedLang,
                    intent = "WAKE_GREETING",
                    response = greet,
                    confidence = 0.99f,
                    ownerVerified = isOwnerVerified,
                    newMode = AssistantMode.AWAKE
                )
                actionBridge?.showOverlay(greet, AssistantMode.AWAKE)
                if (config.voiceReplyEnabled) actionBridge?.speak(greet)
            }
            return@withLock
        }

        // 2. Active modes: enforce owner voiceprint if enabled
        if (config.requireOwnerVoice && !isOwnerVerified) {
            val deniedMsg = "Only the owner's voice is allowed."
            recordAndEmit(raw, detectedLang, "OWNER_GATE_BLOCKED", deniedMsg, 0.84f, false, currentMode)
            actionBridge?.showOverlay(deniedMsg, currentMode)
            if (config.voiceReplyEnabled) actionBridge?.speak(deniedMsg)
            return@withLock
        }

        lastActivityMs = System.currentTimeMillis()

        when (currentMode) {
            AssistantMode.AWAKE -> handleAwakeCommand(normalized, raw, detectedLang, useBanglaScript, config, isOwnerVerified)
            AssistantMode.COMPOSING -> handleComposing(raw, normalized, detectedLang, useBanglaScript, config, isOwnerVerified)
            AssistantMode.READY_TO_SEND -> handleReadyToSend(raw, normalized, detectedLang, useBanglaScript, config, isOwnerVerified)
            AssistantMode.SLEEP -> Unit
        }
    }

    suspend fun tickInactivity() = mutex.withLock {
        val mode = _snapshot.value.mode
        if (mode == AssistantMode.SLEEP) return@withLock
        val limitMs = if (mode == AssistantMode.AWAKE) 28_000L else 120_000L
        if (System.currentTimeMillis() - lastActivityMs > limitMs) {
            goToSleep("Sleeping • Call '${capitalizeWake(configProvider().wakeName)}' anytime", speakGoodbye = false)
        }
    }

    suspend fun wakeManually() = mutex.withLock {
        val config = configProvider()
        val niceName = capitalizeWake(config.wakeName)
        lastActivityMs = System.currentTimeMillis()
        lastWakeTimestampMs = lastActivityMs
        val greet = "Kemon achen Master? Ami $niceName, ami ready apnar command manar jonno."
        recordAndEmit(
            raw = "(Manual Wake)",
            lang = config.brainLanguage.code,
            intent = "MANUAL_WAKE",
            response = greet,
            confidence = 1f,
            ownerVerified = true,
            newMode = AssistantMode.AWAKE
        )
        actionBridge?.showOverlay(greet, AssistantMode.AWAKE)
        if (config.voiceReplyEnabled) actionBridge?.speak(greet)
    }

    suspend fun sleepManually() = mutex.withLock {
        goToSleep("Sleeping • Call '${capitalizeWake(configProvider().wakeName)}' anytime", speakGoodbye = false)
    }

    suspend fun authorizePendingProtectedApp(app: ControlledAppInfo) = mutex.withLock {
        val config = configProvider()
        _snapshot.value = _snapshot.value.copy(pendingProtectedApp = null)
        val launched = actionBridge?.openPackage(app.packageName, app.displayName) ?: false
        val msg = if (launched) "Verified Master. Starting ${app.displayName}." else "Could not launch ${app.displayName}."
        recordAndEmit("(Phone Password Verified)", "en-US", "PROTECTED_APK_UNLOCKED", msg, 1f, true, AssistantMode.AWAKE)
        actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
        if (config.voiceReplyEnabled) actionBridge?.speak(msg)
    }

    suspend fun dismissPendingProtectedApp() = mutex.withLock {
        _snapshot.value = _snapshot.value.copy(pendingProtectedApp = null)
    }

    private suspend fun handleAwakeCommand(
        normalized: String,
        raw: String,
        detectedLang: String,
        useBanglaScript: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val cleaned = stripWakePhrase(normalized, config.wakeName).ifBlank { normalized }

        when {
            TextMatcher.fuzzyMatchesKeyword(cleaned, sleepKeywords) -> {
                val msg = if (useBanglaScript) "আচ্ছা মাস্টার, আমি ঘুমাচ্ছি। ডাকলেই চলে আসবো।" else "Ji Master, ami ghumacchi. Daklei abar uthe jabo."
                goToSleep(msg, speakGoodbye = config.voiceReplyEnabled)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, greetingKeywords) -> {
                val msg = "Ami bhalo achi Master! Apnar ki kono sahajjo lagbe?"
                respond(raw, detectedLang, "GREETING_CHAT", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, identityKeywords) -> {
                val niceName = capitalizeWake(config.wakeName)
                val msg = "Amar nam $niceName, Master. Ami apnar personal offline voice companion."
                respond(raw, detectedLang, "IDENTITY", msg, 0.98f, isOwnerVerified, AssistantMode.AWAKE, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, readScreenKeywords) -> {
                handleUnderstandScreenText(raw, detectedLang, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, unlockKeywords) -> {
                val msg = "Master, Android security-r jonno voice diye phone unlock kora jay na. Fingerprint ba password din."
                respond(raw, detectedLang, "UNLOCK_POLICY_INFO", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, lockKeywords) -> {
                val locked = actionBridge?.lockScreen() == true
                val msg = if (locked) {
                    "Phone lock kore diyechi Master."
                } else {
                    "Lock korte Accessibility service on korun Master."
                }
                respond(raw, detectedLang, "LOCK_SCREEN", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, config)
            }

            extractAppTarget(cleaned) != null -> {
                val appQuery = extractAppTarget(cleaned)!!
                handleOpenApp(appQuery, raw, detectedLang, config, isOwnerVerified)
            }

            extractMessageTarget(cleaned) != null -> {
                val contactQuery = extractMessageTarget(cleaned)!!
                handleStartMessage(contactQuery, raw, detectedLang, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, batteryKeywords) -> {
                val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                val msg = if (pct >= 0) {
                    "Master, phone-er battery ekhon $pct percent ache."
                } else {
                    "Battery information pawa jacche na Master."
                }
                respond(raw, detectedLang, "QUERY_BATTERY", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, timeKeywords) -> {
                val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                val msg = "Master, ekhon shomoy $timeStr."
                respond(raw, detectedLang, "QUERY_TIME", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, helpKeywords) -> {
                val msg = "Master, apni bolte paren: open WhatsApp, read screen, phone lock koro, battery koto, ba ghumao."
                respond(raw, detectedLang, "HELP", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, config)
            }

            else -> {
                // Also support saying just a controlled app name directly (e.g. "WhatsApp")
                val directAppMatch = findBestControlledApp(cleaned, config.controlledApps)
                if (directAppMatch != null && directAppMatch.second <= 1) {
                    handleOpenApp(cleaned, raw, detectedLang, config, isOwnerVerified)
                } else {
                    val msg = "Master, ami eta bujhte parini: \"$raw\". Bolun open app, read screen, lock, ba message."
                    respond(raw, detectedLang, "UNKNOWN", msg, 0.35f, isOwnerVerified, AssistantMode.AWAKE, config)
                }
            }
        }
    }

    private suspend fun handleUnderstandScreenText(
        raw: String,
        detectedLang: String,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val extracted = actionBridge?.extractVisibleScreenText()?.trim().orEmpty()
        if (extracted.isEmpty()) {
            val msg = "Master, screen-er text porte Accessibility service on korun ba kono text screen khulun."
            respond(raw, detectedLang, "UNDERSTAND_SCREEN_EMPTY", msg, 0.85f, isOwnerVerified, AssistantMode.AWAKE, config)
            return
        }
        val cleanPreview = extracted.take(260)
        _snapshot.value = _snapshot.value.copy(lastUnderstoodScreenText = extracted)
        val msg = "Screen-e lekha ache: $cleanPreview"
        respond(raw, detectedLang, "UNDERSTAND_SCREEN_TEXT", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE, config)
    }

    private suspend fun handleOpenApp(
        spokenApp: String,
        raw: String,
        detectedLang: String,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val allowed = config.controlledApps
        if (allowed.isEmpty()) {
            val msg = "Master, age APK Control tab theke app add korun."
            respond(raw, detectedLang, "OPEN_APP_NONE_ALLOWED", msg, 0.90f, isOwnerVerified, AssistantMode.AWAKE, config)
            return
        }

        val match = findBestControlledApp(spokenApp, allowed)
        if (match == null || match.second > 3) {
            val msg = "Master, '$spokenApp' apnar controlled APK list-e nei."
            respond(raw, detectedLang, "OPEN_APP_DENIED", msg, 0.65f, isOwnerVerified, AssistantMode.AWAKE, config)
            return
        }

        val targetApp = match.first
        if (targetApp.requirePhonePassword) {
            val msg = "${targetApp.displayName} khulte apnar phone password din Master."
            _snapshot.value = _snapshot.value.copy(pendingProtectedApp = targetApp)
            respond(raw, detectedLang, "OPEN_APP_NEEDS_PASSWORD", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, config)
            actionBridge?.requestPhonePasswordForApp(targetApp)
            return
        }

        val opened = actionBridge?.openPackage(targetApp.packageName, targetApp.displayName)
            ?: launchFallbackDirectly(targetApp.packageName)

        val msg = if (opened) {
            "${targetApp.displayName} open kore diyechi Master."
        } else {
            "${targetApp.displayName} ei phone-e install kora nei Master."
        }
        respond(raw, detectedLang, "OPEN_APP", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, config)
    }

    private fun findBestControlledApp(spokenApp: String, allowed: List<ControlledAppInfo>): Pair<ControlledAppInfo, Int>? {
        val expanded = TextMatcher.expandBanglaAppAlias(spokenApp)
        val queryNorm = TextMatcher.normalizeLatinOrBangla(expanded)
        if (queryNorm.isEmpty()) return null

        return allowed.map { app ->
            val nameNorm = TextMatcher.normalizeLatinOrBangla(app.displayName)
            val aliasNorm = TextMatcher.normalizeLatinOrBangla(app.voiceAlias)
            val nameDist = TextMatcher.levenshtein(queryNorm, nameNorm)
            val aliasDist = TextMatcher.levenshtein(queryNorm, aliasNorm)
            val score = if (
                nameNorm.contains(queryNorm) ||
                aliasNorm.contains(queryNorm) ||
                queryNorm.contains(nameNorm)
            ) 0 else minOf(nameDist, aliasDist)
            app to score
        }.minByOrNull { it.second }
    }

    private suspend fun handleStartMessage(
        spokenContact: String,
        raw: String,
        detectedLang: String,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val whatsappPkg = "com.whatsapp"
        val isWhatsAppAllowed = config.controlledApps.any { it.packageName == whatsappPkg }
        if (!isWhatsAppAllowed) {
            val msg = "Message pathate APK Control-e WhatsApp allow korun Master."
            respond(raw, detectedLang, "MESSAGE_BLOCKED", msg, 0.90f, isOwnerVerified, AssistantMode.AWAKE, config)
            return
        }

        val contact = withContext(Dispatchers.IO) { findContactNumber(spokenContact) }
        if (contact == null) {
            val msg = "Master, contact-e '$spokenContact' khuje paini."
            respond(raw, detectedLang, "CONTACT_NOT_FOUND", msg, 0.70f, isOwnerVerified, AssistantMode.AWAKE, config)
            return
        }

        targetChatName = contact.first
        draftBuilder.clear()
        val digits = contact.second.filter { it.isDigit() }
        actionBridge?.openWhatsAppChat(digits)

        val msg = "${contact.first}-er chat khulechi Master. Message bolun, tarpor 'done' bolun."
        respond(raw, detectedLang, "START_MESSAGE", msg, 0.95f, isOwnerVerified, AssistantMode.COMPOSING, config)
    }

    private suspend fun handleComposing(
        raw: String,
        normalized: String,
        detectedLang: String,
        useBanglaScript: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        when {
            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelComposition(raw, detectedLang, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, doneKeywords) -> {
                val text = draftBuilder.toString().trim()
                if (text.isEmpty()) {
                    val msg = "Message draft khali ache Master."
                    respond(raw, detectedLang, "DRAFT_EMPTY", msg, 0.9f, isOwnerVerified, AssistantMode.COMPOSING, config)
                    return
                }
                actionBridge?.typeMessage(text)
                val msg = "Message likhe diyechi Master. Pathate 'send' ba 'cancel' bolun."
                respond(raw, detectedLang, "FINISH_DRAFT", msg, 0.97f, isOwnerVerified, AssistantMode.READY_TO_SEND, config)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                val msg = "Age 'done' bolun Master, tarpor 'send' bolben."
                respond(raw, detectedLang, "NEED_DONE_FIRST", msg, 0.9f, isOwnerVerified, AssistantMode.COMPOSING, config)
            }

            else -> {
                if (draftBuilder.isNotEmpty()) draftBuilder.append(' ')
                draftBuilder.append(raw)
                val msg = if (useBanglaScript) "খসড়া: \"$draftBuilder\"" else "Draft: \"$draftBuilder\""
                recordAndEmit(raw, detectedLang, "APPEND_DRAFT", msg, 0.93f, isOwnerVerified, AssistantMode.COMPOSING)
                actionBridge?.showOverlay(msg, AssistantMode.COMPOSING)
            }
        }
    }

    private suspend fun handleReadyToSend(
        raw: String,
        normalized: String,
        detectedLang: String,
        useBanglaScript: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        when {
            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                val sent = actionBridge?.clickSend() == true
                val msg = if (sent) {
                    draftBuilder.clear()
                    "$targetChatName-ke message pathiye diyechi Master!"
                } else {
                    "Send button khuje paini Master."
                }
                val nextMode = if (sent) AssistantMode.AWAKE else AssistantMode.READY_TO_SEND
                respond(raw, detectedLang, "SEND_MESSAGE", msg, 0.97f, isOwnerVerified, nextMode, config)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelComposition(raw, detectedLang, config, isOwnerVerified)
            }

            else -> {
                val msg = if (useBanglaScript) "'পাঠাও' অথবা 'বাতিল' বলুন।" else "Master, 'send' ba 'cancel' bolun."
                respond(raw, detectedLang, "AWAIT_SEND_CONFIRM", msg, 0.85f, isOwnerVerified, AssistantMode.READY_TO_SEND, config)
            }
        }
    }

    private fun cancelComposition(
        raw: String,
        detectedLang: String,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        actionBridge?.typeMessage("")
        draftBuilder.clear()
        targetChatName = ""
        val msg = "Message cancel kore diyechi Master."
        respond(raw, detectedLang, "CANCEL_MESSAGE", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, config)
    }

    private fun respond(
        raw: String,
        lang: String,
        intent: String,
        msg: String,
        confidence: Float,
        ownerVerified: Boolean,
        newMode: AssistantMode,
        config: AuraConfig
    ) {
        recordAndEmit(raw, lang, intent, msg, confidence, ownerVerified, newMode)
        actionBridge?.showOverlay(msg, newMode)
        if (config.voiceReplyEnabled) {
            actionBridge?.speak(msg)
        }
    }

    private fun goToSleep(reasonMsg: String, speakGoodbye: Boolean) {
        val config = configProvider()
        draftBuilder.clear()
        targetChatName = ""
        recordAndEmit(
            raw = "(Sleep)",
            lang = "en-US",
            intent = "SLEEP",
            response = reasonMsg,
            confidence = 1f,
            ownerVerified = true,
            newMode = AssistantMode.SLEEP
        )
        if (config.showOverlayWhileSleeping) {
            actionBridge?.showOverlay(reasonMsg, AssistantMode.SLEEP)
        } else {
            actionBridge?.hideOverlay()
        }
        if (speakGoodbye) {
            actionBridge?.speak(reasonMsg)
        }
    }

    private fun recordAndEmit(
        raw: String,
        lang: String,
        intent: String,
        response: String,
        confidence: Float,
        ownerVerified: Boolean,
        newMode: AssistantMode
    ) {
        val entry = BrainLogEntry(
            id = System.nanoTime(),
            timestampMs = System.currentTimeMillis(),
            spokenText = raw,
            detectedLanguage = lang,
            intentLabel = intent,
            responseText = response,
            confidence = confidence,
            ownerVerified = ownerVerified,
            resultingMode = newMode
        )
        val currentHistory = _snapshot.value.history
        _snapshot.value = _snapshot.value.copy(
            mode = newMode,
            statusBanner = response,
            draftMessage = draftBuilder.toString(),
            activeChatContact = targetChatName,
            lastIntent = intent,
            lastConfidence = confidence,
            history = (listOf(entry) + currentHistory).take(25)
        )
    }

    /**
     * Matches configured wakeName as well as "meo", "mio", "meow", "মিও", "মেও", "aura", "অরা".
     */
    private fun hearsWakeWord(normalized: String, wakeName: String): Boolean {
        val configured = wakeName.lowercase(Locale.ROOT).trim().ifEmpty { "meo" }
        val aliases = buildSet {
            add(configured)
            add("meo")
            add("mio")
            add("meow")
            add("mew")
            add("মিও")
            add("মেও")
            add("ম্যাও")
            add("aura")
            add("ora")
            add("অরা")
            add("ওরা")
        }
        if (aliases.any { normalized == it }) return true

        val words = normalized.split(Regex("[\\s,!.?]+")).filter { it.isNotBlank() }
        return words.any { word ->
            aliases.any { alias ->
                word == alias || (alias.length >= 3 && TextMatcher.levenshtein(word, alias) <= 1)
            }
        }
    }

    private fun stripWakePhrase(normalized: String, wakeName: String): String {
        var text = normalized.trim()
        for (prefix in wakePrefixes) {
            if (text.startsWith(prefix)) {
                text = text.removePrefix(prefix).trim()
            }
        }
        val targets = listOf(
            wakeName.lowercase(Locale.ROOT),
            "meo", "mio", "meow", "mew", "মিও", "মেও", "ম্যাও", "aura", "ora", "অরা", "ওরা"
        )
        for (target in targets) {
            if (text == target) return ""
            if (text.startsWith("$target ") || text.startsWith("$target,")) {
                text = text.removePrefix(target).trimStart(',', '.', '!', ' ', '-')
                break
            }
        }
        return text.trim()
    }

    private fun extractAppTarget(cleaned: String): String? {
        for (prefix in openPrefixes) {
            if (cleaned.startsWith(prefix)) {
                val target = cleaned.removePrefix(prefix).trim()
                if (target.isNotEmpty()) return target
            }
        }
        for (suffix in openSuffixes) {
            if (cleaned.endsWith(suffix)) {
                val target = cleaned.removeSuffix(suffix).trim()
                if (target.isNotEmpty()) return target
            }
        }
        return null
    }

    private fun extractMessageTarget(cleaned: String): String? {
        for (prefix in messagePrefixes) {
            if (cleaned.startsWith(prefix)) {
                val target = cleaned.removePrefix(prefix).trim()
                if (target.isNotEmpty()) return target
            }
        }
        if (cleaned.contains("কে মেসেজ")) {
            val target = cleaned.substringBefore("কে মেসেজ").trim()
            if (target.isNotEmpty()) return target
        }
        return null
    }

    private fun capitalizeWake(wake: String): String {
        return wake.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    private fun launchFallbackDirectly(packageName: String): Boolean {
        val intent = appContext.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun findContactNumber(spoken: String): Pair<String, String>? {
        if (appContext.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val query = TextMatcher.normalizeLatinOrBangla(spoken)
        val cursor = appContext.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            null,
            null,
            null
        ) ?: return null

        var best: Pair<String, String>? = null
        var bestDist = Int.MAX_VALUE
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                val num = it.getString(1) ?: continue
                val normName = TextMatcher.normalizeLatinOrBangla(name)
                if (normName.contains(query) || query.contains(normName)) {
                    return name to num
                }
                val d = TextMatcher.levenshtein(query, normName)
                if (d < bestDist) {
                    bestDist = d
                    best = name to num
                }
            }
        }
        return if (bestDist <= 3) best else null
    }
}
