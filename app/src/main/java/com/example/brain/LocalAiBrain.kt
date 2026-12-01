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
    val statusBanner: String = "Aura is resting",
    val draftMessage: String = "",
    val activeChatContact: String = "",
    val pendingProtectedApp: ControlledAppInfo? = null,
    val lastIntent: String = "Idle",
    val lastConfidence: Float = 1f,
    val history: List<BrainLogEntry> = emptyList()
)

interface BrainActionBridge {
    fun showOverlay(message: String, mode: AssistantMode)
    fun hideOverlay()
    fun lockScreen(): Boolean
    fun openPackage(packageName: String, displayName: String): Boolean
    fun openWhatsAppChat(digitsOnlyNumber: String): Boolean
    fun typeMessage(text: String)
    fun clickSend(): Boolean
    fun requestPhonePasswordForApp(app: ControlledAppInfo)
}

/**
 * High-performance asynchronous Local AI Brain.
 * Runs all NLU classification, fuzzy contact/APK matching, and state transitions off the main thread.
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
    private val draftBuilder = StringBuilder()
    private var targetChatName: String = ""

    private val wakePrefixes = listOf("hey ", "hi ", "hello ", "ok ", "এই ", "হেই ", "ওহে ", "হ্যালো ")

    private val sleepKeywords = listOf(
        "sleep", "go to sleep", "bye aura", "goodnight", "rest",
        "ঘুমাও", "বন্ধ হও", "যাও", "বিদায়", "ghumao", "bondho koro"
    )

    private val lockKeywords = listOf(
        "lock", "lock phone", "lock screen", "lock my phone",
        "ফোন লক করো", "লক করো", "স্ক্রিন লক", "লক", "lock koro", "tala dao"
    )

    private val unlockKeywords = listOf(
        "unlock", "unlock phone", "open lock",
        "আনলক", "ফোন আনলক করো", "খোলো ফোন"
    )

    private val openPrefixes = listOf(
        "open ", "start ", "launch ", "run ", "apk start ",
        "খোলো ", "চালু করো ", "ওপেন ", "স্টার্ট "
    )

    private val openSuffixes = listOf(
        " খোলো", " চালু করো", " ওপেন করো", " kholo", " chalu koro", " open koro"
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

    private val batteryKeywords = listOf("battery", "charge", "power", "ব্যাটারি", "চার্জ")
    private val timeKeywords = listOf("time", "clock", "what time", "সময়", "কয়টা বাজে", "সময়")
    private val helpKeywords = listOf("help", "commands", "what can you do", "সাহায্য", "তুমি কি করতে পারো")

    fun processSpeechAsync(rawInput: String, isOwnerVerified: Boolean) {
        brainScope.launch {
            processSpeech(rawInput, isOwnerVerified)
        }
    }

    suspend fun processSpeech(rawInput: String, isOwnerVerified: Boolean) = mutex.withLock {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return@withLock

        val config = configProvider()
        val normalized = raw.lowercase(Locale.ROOT)
        val useBangla = shouldRespondInBangla(raw, config.brainLanguage)
        val detectedLang = if (TextMatcher.containsBanglaScript(raw)) "bn-BD" else "en-US"

        val currentMode = _snapshot.value.mode

        // 1. SLEEP mode: strictly wait for wake word from verified owner (if required)
        if (currentMode == AssistantMode.SLEEP) {
            val heardWake = hearsWakeWord(normalized, config.wakeName)
            if (heardWake) {
                if (config.requireOwnerVoice && !isOwnerVerified) {
                    val deniedMsg = if (useBangla) {
                        "মালিকের কণ্ঠস্বর মেলেনি। প্রবেশাধিকার সংরক্ষিত।"
                    } else {
                        "Owner voiceprint mismatch. Access locked."
                    }
                    recordAndEmit(
                        raw = raw,
                        lang = detectedLang,
                        intent = "VOICEPRINT_DENIED",
                        response = deniedMsg,
                        confidence = 0.85f,
                        ownerVerified = false,
                        newMode = AssistantMode.SLEEP
                    )
                    actionBridge?.showOverlay(deniedMsg, AssistantMode.SLEEP)
                    return@withLock
                }

                lastActivityMs = System.currentTimeMillis()
                val trailingCommand = stripWakePhrase(normalized, config.wakeName)
                if (trailingCommand.isNotBlank()) {
                    // Wake and immediately execute the chained command!
                    _snapshot.value = _snapshot.value.copy(mode = AssistantMode.AWAKE)
                    handleAwakeCommand(trailingCommand, raw, detectedLang, useBangla, config, isOwnerVerified)
                } else {
                    val greet = if (useBangla) {
                        "${capitalizeWake(config.wakeName)}: হ্যাঁ, আমি শুনছি!"
                    } else {
                        "${capitalizeWake(config.wakeName)}: I'm alive and listening!"
                    }
                    recordAndEmit(
                        raw = raw,
                        lang = detectedLang,
                        intent = "WAKE",
                        response = greet,
                        confidence = 0.98f,
                        ownerVerified = isOwnerVerified,
                        newMode = AssistantMode.AWAKE
                    )
                    actionBridge?.showOverlay(greet, AssistantMode.AWAKE)
                }
            }
            return@withLock
        }

        // 2. Active modes: enforce owner voiceprint if enabled
        if (config.requireOwnerVoice && !isOwnerVerified) {
            val deniedMsg = if (useBangla) {
                "শুধুমাত্র মালিকের কণ্ঠস্বর অনুমোদিত।"
            } else {
                "Unauthorized voice ignored."
            }
            recordAndEmit(
                raw = raw,
                lang = detectedLang,
                intent = "OWNER_GATE_BLOCKED",
                response = deniedMsg,
                confidence = 0.82f,
                ownerVerified = false,
                newMode = currentMode
            )
            actionBridge?.showOverlay(deniedMsg, currentMode)
            return@withLock
        }

        lastActivityMs = System.currentTimeMillis()

        when (currentMode) {
            AssistantMode.AWAKE -> handleAwakeCommand(normalized, raw, detectedLang, useBangla, config, isOwnerVerified)
            AssistantMode.COMPOSING -> handleComposing(raw, normalized, detectedLang, useBangla, isOwnerVerified)
            AssistantMode.READY_TO_SEND -> handleReadyToSend(raw, normalized, detectedLang, useBangla, isOwnerVerified)
            AssistantMode.SLEEP -> Unit
        }
    }

    suspend fun tickInactivity() = mutex.withLock {
        val mode = _snapshot.value.mode
        if (mode == AssistantMode.SLEEP) return@withLock
        val limitMs = if (mode == AssistantMode.AWAKE) 22_000L else 120_000L
        if (System.currentTimeMillis() - lastActivityMs > limitMs) {
            goToSleep("Auto-sleep after inactivity", useBangla = false)
        }
    }

    suspend fun wakeManually() = mutex.withLock {
        val config = configProvider()
        lastActivityMs = System.currentTimeMillis()
        val msg = "${capitalizeWake(config.wakeName)}: Ready for Bangla or English commands!"
        recordAndEmit(
            raw = "(Manual Wake)",
            lang = config.brainLanguage.code,
            intent = "MANUAL_WAKE",
            response = msg,
            confidence = 1f,
            ownerVerified = true,
            newMode = AssistantMode.AWAKE
        )
        actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
    }

    suspend fun sleepManually() = mutex.withLock {
        goToSleep("Aura went to sleep", useBangla = false)
    }

    suspend fun authorizePendingProtectedApp(app: ControlledAppInfo) = mutex.withLock {
        _snapshot.value = _snapshot.value.copy(pendingProtectedApp = null)
        val launched = actionBridge?.openPackage(app.packageName, app.displayName) ?: false
        val msg = if (launched) "Verified & started ${app.displayName}" else "Could not launch ${app.displayName}"
        recordAndEmit(
            raw = "(Phone Password Verified)",
            lang = "en-US",
            intent = "PROTECTED_APK_UNLOCKED",
            response = msg,
            confidence = 1f,
            ownerVerified = true,
            newMode = AssistantMode.AWAKE
        )
        actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
    }

    suspend fun dismissPendingProtectedApp() = mutex.withLock {
        _snapshot.value = _snapshot.value.copy(pendingProtectedApp = null)
    }

    private suspend fun handleAwakeCommand(
        normalized: String,
        raw: String,
        detectedLang: String,
        useBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val cleaned = stripWakePhrase(normalized, config.wakeName).ifBlank { normalized }

        when {
            TextMatcher.fuzzyMatchesKeyword(cleaned, sleepKeywords) -> {
                val msg = if (useBangla) "আচ্ছা, আমি ঘুমাচ্ছি।" else "Going to sleep now."
                goToSleep(msg, useBangla)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, unlockKeywords) -> {
                val msg = if (useBangla) {
                    "অ্যান্ড্রয়েড নিরাপত্তার কারণে ভয়েস দিয়ে ফোন আনলক করা যায় না। ফিংগারপ্রিন্ট বা পিন ব্যবহার করুন।"
                } else {
                    "Android blocks voice unlock for security. Use your fingerprint or phone password."
                }
                recordAndEmit(raw, detectedLang, "UNLOCK_POLICY_INFO", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE)
                actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, lockKeywords) -> {
                val locked = actionBridge?.lockScreen() == true
                val msg = if (locked) {
                    if (useBangla) "ফোন লক করা হয়েছে।" else "Phone locked."
                } else {
                    if (useBangla) "লক করতে অ্যাক্সেসিবিলিটি সেবা চালু করুন।" else "Enable Accessibility service to lock screen."
                }
                recordAndEmit(raw, detectedLang, "LOCK_SCREEN", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE)
                actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            }

            extractAppTarget(cleaned) != null -> {
                val appQuery = extractAppTarget(cleaned)!!
                handleOpenApp(appQuery, raw, detectedLang, useBangla, config, isOwnerVerified)
            }

            extractMessageTarget(cleaned) != null -> {
                val contactQuery = extractMessageTarget(cleaned)!!
                handleStartMessage(contactQuery, raw, detectedLang, useBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, batteryKeywords) -> {
                val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                val msg = if (pct >= 0) {
                    if (useBangla) "ফোনের ব্যাটারি এখন $pct% আছে।" else "Battery level is $pct%."
                } else {
                    if (useBangla) "ব্যাটারির তথ্য পাওয়া যায়নি।" else "Battery status unavailable."
                }
                recordAndEmit(raw, detectedLang, "QUERY_BATTERY", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE)
                actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, timeKeywords) -> {
                val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                val msg = if (useBangla) "এখন সময় $timeStr।" else "The current time is $timeStr."
                recordAndEmit(raw, detectedLang, "QUERY_TIME", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE)
                actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, helpKeywords) -> {
                val msg = if (useBangla) {
                    "বলুন: 'হোয়াটসঅ্যাপ খোলো', 'ফোন লক করো', 'মেসেজ [নাম]', 'ব্যাটারি', বা 'ঘুমাও'।"
                } else {
                    "Try: 'open WhatsApp', 'lock phone', 'message [name]', 'battery', 'time', or 'sleep'."
                }
                recordAndEmit(raw, detectedLang, "HELP", msg, 0.94f, isOwnerVerified, AssistantMode.AWAKE)
                actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            }

            else -> {
                val msg = if (useBangla) {
                    "বুঝতে পারিনি: \"$raw\""
                } else {
                    "Command not recognized: \"$raw\""
                }
                recordAndEmit(raw, detectedLang, "UNKNOWN", msg, 0.30f, isOwnerVerified, AssistantMode.AWAKE)
                actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            }
        }
    }

    private suspend fun handleOpenApp(
        spokenApp: String,
        raw: String,
        detectedLang: String,
        useBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val allowed = config.controlledApps
        if (allowed.isEmpty()) {
            val msg = if (useBangla) {
                "প্রথমে APK Control ট্যাব থেকে অনুমোদিত অ্যাপ যোগ করুন।"
            } else {
                "Import or enable apps in APK Control first."
            }
            recordAndEmit(raw, detectedLang, "OPEN_APP_NONE_ALLOWED", msg, 0.90f, isOwnerVerified, AssistantMode.AWAKE)
            actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            return
        }

        val expanded = TextMatcher.expandBanglaAppAlias(spokenApp)
        val queryNorm = TextMatcher.normalizeLatinOrBangla(expanded)

        val match = allowed.mapNotNull { app ->
            val nameDist = TextMatcher.levenshtein(queryNorm, TextMatcher.normalizeLatinOrBangla(app.displayName))
            val aliasDist = TextMatcher.levenshtein(queryNorm, TextMatcher.normalizeLatinOrBangla(app.voiceAlias))
            val containsBonus = if (
                app.displayName.lowercase().contains(expanded) ||
                app.voiceAlias.lowercase().contains(expanded) ||
                expanded.contains(app.displayName.lowercase())
            ) 0 else minOf(nameDist, aliasDist)
            app to containsBonus
        }.minByOrNull { it.second }

        if (match == null || match.second > 3) {
            val msg = if (useBangla) {
                "'$spokenApp' অনুমোদিত APK তালিকায় নেই।"
            } else {
                "'$spokenApp' is not in your controlled APK list."
            }
            recordAndEmit(raw, detectedLang, "OPEN_APP_DENIED", msg, 0.65f, isOwnerVerified, AssistantMode.AWAKE)
            actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            return
        }

        val targetApp = match.first
        if (targetApp.requirePhonePassword) {
            val msg = if (useBangla) {
                "${targetApp.displayName} চালু করতে ফোনের পাসওয়ার্ড প্রয়োজন।"
            } else {
                "Phone password required to open ${targetApp.displayName}."
            }
            _snapshot.value = _snapshot.value.copy(pendingProtectedApp = targetApp)
            recordAndEmit(raw, detectedLang, "OPEN_APP_NEEDS_PASSWORD", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE)
            actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            actionBridge?.requestPhonePasswordForApp(targetApp)
            return
        }

        val opened = actionBridge?.openPackage(targetApp.packageName, targetApp.displayName)
            ?: launchFallbackDirectly(targetApp.packageName)

        val msg = if (opened) {
            if (useBangla) "${targetApp.displayName} চালু করা হয়েছে।" else "Started ${targetApp.displayName}."
        } else {
            if (useBangla) "${targetApp.displayName} ইনস্টল করা নেই।" else "${targetApp.displayName} is not installed on this device."
        }
        recordAndEmit(raw, detectedLang, "OPEN_APP", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE)
        actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
    }

    private suspend fun handleStartMessage(
        spokenContact: String,
        raw: String,
        detectedLang: String,
        useBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val whatsappPkg = "com.whatsapp"
        val isWhatsAppAllowed = config.controlledApps.any { it.packageName == whatsappPkg }
        if (!isWhatsAppAllowed) {
            val msg = if (useBangla) {
                "মেসেজ পাঠাতে APK Control-এ WhatsApp অনুমোদন করুন।"
            } else {
                "Allow WhatsApp in APK Control to send voice messages."
            }
            recordAndEmit(raw, detectedLang, "MESSAGE_BLOCKED", msg, 0.90f, isOwnerVerified, AssistantMode.AWAKE)
            actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            return
        }

        val contact = withContext(Dispatchers.IO) { findContactNumber(spokenContact) }
        if (contact == null) {
            val msg = if (useBangla) {
                "কন্ট্যাক্টে '$spokenContact' পাওয়া যায়নি।"
            } else {
                "Contact not found: $spokenContact"
            }
            recordAndEmit(raw, detectedLang, "CONTACT_NOT_FOUND", msg, 0.70f, isOwnerVerified, AssistantMode.AWAKE)
            actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
            return
        }

        targetChatName = contact.first
        draftBuilder.clear()
        val digits = contact.second.filter { it.isDigit() }
        actionBridge?.openWhatsAppChat(digits)

        val msg = if (useBangla) {
            "${contact.first}-এর সাথে চ্যাট খোলা হয়েছে। মেসেজ বলুন, তারপর 'শেষ' বলুন।"
        } else {
            "Chat with ${contact.first}. Speak your message, then say 'done'."
        }
        recordAndEmit(raw, detectedLang, "START_MESSAGE", msg, 0.94f, isOwnerVerified, AssistantMode.COMPOSING)
        actionBridge?.showOverlay(msg, AssistantMode.COMPOSING)
    }

    private suspend fun handleComposing(
        raw: String,
        normalized: String,
        detectedLang: String,
        useBangla: Boolean,
        isOwnerVerified: Boolean
    ) {
        when {
            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelComposition(raw, detectedLang, useBangla, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, doneKeywords) -> {
                val text = draftBuilder.toString().trim()
                if (text.isEmpty()) {
                    val msg = if (useBangla) "মেসেজ খালি আছে।" else "Message draft is empty."
                    recordAndEmit(raw, detectedLang, "DRAFT_EMPTY", msg, 0.9f, isOwnerVerified, AssistantMode.COMPOSING)
                    actionBridge?.showOverlay(msg, AssistantMode.COMPOSING)
                    return
                }
                actionBridge?.typeMessage(text)
                val msg = if (useBangla) {
                    "মেসেজ টাইপ করা হয়েছে। পাঠাতে 'পাঠাও' বা বাতিল করতে 'বাতিল' বলুন।"
                } else {
                    "Typed message. Say 'send' to deliver or 'cancel'."
                }
                recordAndEmit(raw, detectedLang, "FINISH_DRAFT", msg, 0.97f, isOwnerVerified, AssistantMode.READY_TO_SEND)
                actionBridge?.showOverlay(msg, AssistantMode.READY_TO_SEND)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                val msg = if (useBangla) "আগে 'শেষ' বলুন, তারপর 'পাঠাও' বলুন।" else "Say 'done' first, then 'send'."
                recordAndEmit(raw, detectedLang, "NEED_DONE_FIRST", msg, 0.9f, isOwnerVerified, AssistantMode.COMPOSING)
                actionBridge?.showOverlay(msg, AssistantMode.COMPOSING)
            }

            else -> {
                if (draftBuilder.isNotEmpty()) draftBuilder.append(' ')
                draftBuilder.append(raw)
                val msg = if (useBangla) "খসড়া: \"${draftBuilder}\"" else "Draft: \"${draftBuilder}\""
                recordAndEmit(raw, detectedLang, "APPEND_DRAFT", msg, 0.93f, isOwnerVerified, AssistantMode.COMPOSING)
                actionBridge?.showOverlay(msg, AssistantMode.COMPOSING)
            }
        }
    }

    private suspend fun handleReadyToSend(
        raw: String,
        normalized: String,
        detectedLang: String,
        useBangla: Boolean,
        isOwnerVerified: Boolean
    ) {
        when {
            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                val sent = actionBridge?.clickSend() == true
                val msg = if (sent) {
                    draftBuilder.clear()
                    if (useBangla) "$targetChatName-কে মেসেজ পাঠানো হয়েছে!" else "Message sent to $targetChatName!"
                } else {
                    if (useBangla) "Send বোতাম পাওয়া যায়নি।" else "Send button not found in active chat."
                }
                val nextMode = if (sent) AssistantMode.AWAKE else AssistantMode.READY_TO_SEND
                recordAndEmit(raw, detectedLang, "SEND_MESSAGE", msg, 0.97f, isOwnerVerified, nextMode)
                actionBridge?.showOverlay(msg, nextMode)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelComposition(raw, detectedLang, useBangla, isOwnerVerified)
            }

            else -> {
                val msg = if (useBangla) "'পাঠাও' অথবা 'বাতিল' বলুন।" else "Say 'send' or 'cancel'."
                recordAndEmit(raw, detectedLang, "AWAIT_SEND_CONFIRM", msg, 0.85f, isOwnerVerified, AssistantMode.READY_TO_SEND)
                actionBridge?.showOverlay(msg, AssistantMode.READY_TO_SEND)
            }
        }
    }

    private fun cancelComposition(
        raw: String,
        detectedLang: String,
        useBangla: Boolean,
        isOwnerVerified: Boolean
    ) {
        actionBridge?.typeMessage("")
        draftBuilder.clear()
        targetChatName = ""
        val msg = if (useBangla) "মেসেজ বাতিল করা হয়েছে।" else "Cancelled draft."
        recordAndEmit(raw, detectedLang, "CANCEL_MESSAGE", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE)
        actionBridge?.showOverlay(msg, AssistantMode.AWAKE)
    }

    private fun goToSleep(reasonMsg: String, useBangla: Boolean) {
        draftBuilder.clear()
        targetChatName = ""
        recordAndEmit(
            raw = "(Sleep)",
            lang = if (useBangla) "bn-BD" else "en-US",
            intent = "SLEEP",
            response = reasonMsg,
            confidence = 1f,
            ownerVerified = true,
            newMode = AssistantMode.SLEEP
        )
        actionBridge?.hideOverlay()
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

    private fun hearsWakeWord(normalized: String, wakeName: String): Boolean {
        val wake = wakeName.lowercase(Locale.ROOT).trim().ifEmpty { "aura" }
        val banglaWakeAliases = if (wake == "aura") listOf("অরা", "ওরা", "aura", "ora") else listOf(wake)
        val words = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.any { word ->
            banglaWakeAliases.any { alias ->
                word == alias || (alias.length >= 4 && TextMatcher.levenshtein(word, alias) <= 1)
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
        val targets = listOf(wakeName.lowercase(Locale.ROOT), "aura", "অরা", "ওরা")
        for (target in targets) {
            if (text.startsWith(target)) {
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

    private fun shouldRespondInBangla(raw: String, lang: BrainLanguage): Boolean {
        return when (lang) {
            BrainLanguage.BANGLA -> true
            BrainLanguage.ENGLISH -> false
            BrainLanguage.BILINGUAL -> TextMatcher.containsBanglaScript(raw)
        }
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
