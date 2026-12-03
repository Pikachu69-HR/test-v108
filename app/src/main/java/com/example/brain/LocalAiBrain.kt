package com.example.brain

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.example.data.AssistantMode
import com.example.data.AuraConfig
import com.example.data.BrainLanguage
import com.example.data.BrainLogEntry
import com.example.data.CharacterEmotion
import com.example.data.ContactCandidate
import com.example.data.ControlledAppInfo
import com.example.data.ScreenContext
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
    val emotion: CharacterEmotion = CharacterEmotion.SLEEPING,
    val emotionToneLabel: String = "Sleepy • Resting",
    val statusBanner: String = "Engine asleep • Call 'Meo' to wake",
    val draftMessage: String = "",
    val activeChatContact: String = "",
    val callCandidates: List<ContactCandidate> = emptyList(),
    val pendingCallContact: ContactCandidate? = null,
    val pendingProtectedApp: ControlledAppInfo? = null,
    val lastIntent: String = "Idle",
    val lastConfidence: Float = 1f,
    val lastUnderstoodScreenText: String = "",
    val history: List<BrainLogEntry> = emptyList()
) {
    val isDraftTyped: Boolean get() = draftMessage.isNotBlank()
}

interface BrainActionBridge {
    fun showOverlay(message: String, mode: AssistantMode, emotion: CharacterEmotion)
    fun hideOverlay()
    fun speak(message: String)
    fun lockScreen(): Boolean
    fun openPackage(packageName: String, displayName: String): Boolean
    fun openWhatsAppChat(digitsOnlyNumber: String): Boolean
    fun typeMessage(text: String)
    fun readFocusedInputText(): String
    fun clickSend(): Boolean
    fun placePhoneCall(phoneNumber: String): Boolean
    fun extractVisibleScreenText(): String
    fun extractScreenContext(): ScreenContext
    suspend fun searchInAppOrScreen(query: String, targetPackage: String?): Boolean
    suspend fun clickScreenItem(query: String): Boolean
    fun scrollScreen(forward: Boolean): Boolean
    fun goBack(): Boolean
    fun goHome(): Boolean
    fun requestPhonePasswordForApp(app: ControlledAppInfo)
}

/**
 * Formats extracted screen structure into natural, concise English or Bangla spoken understanding.
 */
object ScreenUnderstandingFormatter {
    fun formatReply(ctx: ScreenContext, fallbackText: String, replyInBangla: Boolean): String {
        val items = ctx.visibleItems.ifEmpty {
            fallbackText.split(Regex("[.\\n]+")).map { it.trim() }.filter { it.length >= 2 }
        }
        val cleanPreview = items.take(18).joinToString(", ").take(360)
        val appLabel = ctx.appName.ifBlank { "current app" }

        if (cleanPreview.isBlank()) {
            return if (replyInBangla) {
                "মাস্টার, স্ক্রিনের লেখা পড়তে অ্যাক্সেসিবিলিটি সেবা চালু করুন।"
            } else {
                "Master, please enable Accessibility service so I can read and understand the screen."
            }
        }

        return if (replyInBangla) {
            val stateHint = when {
                ctx.isSearchBarOpen -> "সার্চ বার খোলা আছে"
                ctx.isChatInputOpen -> "মেসেজ বক্স খোলা আছে"
                ctx.hasScrollableList -> "তালিকা দেখা যাচ্ছে"
                else -> "তথ্য দেখা যাচ্ছে"
            }
            val appPrefix = if (ctx.appName.isNotBlank()) "আপনি এখন ${ctx.appName}-এ আছেন, $stateHint। " else ""
            "${appPrefix}স্ক্রিনে লেখা আছে: $cleanPreview"
        } else {
            val stateHint = when {
                ctx.isSearchBarOpen -> "with the search bar open"
                ctx.isChatInputOpen -> "with a message box open"
                ctx.hasScrollableList -> "showing a list"
                else -> ""
            }
            val appPrefix = if (ctx.appName.isNotBlank()) {
                if (stateHint.isNotEmpty()) "You are in $appLabel $stateHint. " else "You are in $appLabel. "
            } else ""
            "${appPrefix}On your screen I see: $cleanPreview"
        }
    }
}

/**
 * Pure Bilingual Local AI Brain (English + Bangla Unicode + Banglish):
 * - Screen reading & contextual understanding ("Read screen", "স্ক্রিন পড়ো", "What app is open?")
 * - WhatsApp & Telegram searchbar control by contact name or phone number
 * - Screen item tapping, scrolling, back/home navigation
 * - Step-by-step Calls, WhatsApp chat drafting, readback, Send & Clear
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
    private var currentCallCandidates: List<ContactCandidate> = emptyList()
    private var currentPendingCall: ContactCandidate? = null

    private val wakePrefixes = listOf("hey ", "hi ", "hello ", "ok ", "এই ", "হেই ", "ওহে ", "হ্যালো ", "sun ", "shuno ", "শুনো ")

    private val banglishMarkers = listOf(
        "kemon", "achen", "acho", "ami", "apnar", "koro", "kholo", "ghumao",
        "shuno", "bolo", "pathao", "batil", "shesh", "baje", "koyta", "lekha", "poro", "tala", "khujo", "ache"
    )

    private val sleepKeywords = listOf(
        "sleep", "go to sleep", "bye meo", "bye aura", "goodnight", "rest", "স্লিপ",
        "ঘুমাও", "বন্ধ হও", "যাও", "বিদায়", "ghumao", "ghuma", "bondho koro"
    )

    private val lockKeywords = listOf(
        "lock", "lock phone", "lock screen", "lock my phone", "লক ফোন",
        "ফোন লক করো", "লক করো", "স্ক্রিন লক", "lock koro", "phone lock koro", "tala dao"
    )

    private val unlockKeywords = listOf(
        "unlock", "unlock phone", "open lock", "আনলক", "ফোন আনলক করো", "খোলো ফোন", "unlock koro"
    )

    private val readScreenKeywords = listOf(
        "read screen", "read the screen", "read this screen", "read my screen",
        "understand screen", "understand this screen", "understand text", "read text",
        "read page", "read this page", "what is on screen", "what's on screen", "whats on screen",
        "what's on the screen", "what is on the screen", "what is written on screen",
        "summarize screen", "scan screen", "check screen", "read aloud screen",
        "রিড স্ক্রিন", "স্ক্রিন পড়ো", "স্ক্রিন পড়ো", "স্ক্রিন পড়", "স্ক্রিন পড়",
        "স্ক্রিন দেখে বলো", "স্ক্রিন রিড করো", "স্ক্রিন বুঝে বলো",
        "লেখা পড়ো", "লেখা পড়ো", "লেখা বোঝো", "পড়ে শোনাও", "পড়ে শোনাও",
        "স্ক্রিনে কি লেখা", "স্ক্রিনে কী লেখা", "স্ক্রিনে কি আছে", "স্ক্রিনে কী আছে", "এখানে কি লেখা",
        "ekhane ki lekha", "screen poro", "lekha poro", "ki lekha ache", "screen pore shonao"
    )

    private val whatAppOpenKeywords = listOf(
        "what app is open", "which app is open", "which app is this", "what app is this",
        "where am i", "কোন অ্যাপ খোলা", "এটা কোন অ্যাপ", "কোন অ্যাপে আছি"
    )

    private val scrollDownKeywords = listOf("scroll down", "go down", "নিচে যাও", "নিচে নামো", "স্ক্রল ডাউন")
    private val scrollUpKeywords = listOf("scroll up", "go up", "উপরে যাও", "উপরে ওঠো", "স্ক্রল আপ")
    private val backKeywords = listOf("go back", "back", "পিছনে যাও", "ব্যাক করো", "গো ব্যাক", "ফিরে যাও")
    private val homeKeywords = listOf("go home", "home screen", "হোমে যাও", "গো হোম")

    private val tapPrefixes = listOf(
        "tap ", "click ", "press ", "select ", "open chat ", "open result ",
        "ক্লিক করো ", "ট্যাপ করো ", "ক্লিক ", "ট্যাপ ", "সিলেক্ট "
    )
    private val tapFirstKeywords = listOf("open first", "tap first", "click first", "open first result", "প্রথমটা খোলো", "প্রথমটা")

    private val openPrefixes = listOf(
        "open ", "start ", "launch ", "run ", "apk start ",
        "ওপেন ", "খোলো ", "চালু করো ", "স্টার্ট "
    )

    private val openSuffixes = listOf(
        " খোলো", " চালু করো", " ওপেন করো", " kholo", " chalu koro", " open koro", " open"
    )

    private val callPrefixes = listOf(
        "call ", "phone ", "dial ", "ring ",
        "কল করো ", "কল ", "ফোন করো "
    )

    private val callSuffixes = listOf(
        " কে কল করো", " কে ফোন করো", " কে কল", " কল করো", " ke call koro", " call koro"
    )

    private val typePrefixes = listOf(
        "type message ", "type the message ", "type a message ", "type ",
        "write message ", "write ", "টাইপ মেসেজ ", "টাইপ ", "মেসেজ লিখো ", "লিখো "
    )

    private val messagePrefixes = listOf(
        "send message to ", "send a message to ", "message to ", "message ", "text ",
        "মেসেজ পাঠাও ", "মেসেজ ", "বার্তা পাঠাও "
    )

    private val areYouTypingQueries = listOf(
        "are you typing the message", "are you typing a message", "are you typing",
        "is there a draft", "did you type", "তুমি কি মেসেজ লিখছ", "মেসেজ লেখা আছে"
    )

    private val whatAreYouTypingQueries = listOf(
        "what are you typing", "whats in the draft", "what is the draft", "read draft",
        "read the draft", "read what you typed", "তুমি কি লিখছ", "কি লিখছ", "ড্রাফট পড়ো"
    )

    private val doneKeywords = listOf(
        "done", "finish", "finished", "complete", "ready",
        "শেষ", "হয়েছে", "সম্পন্ন", "shesh", "hoyeche"
    )

    private val sendKeywords = listOf(
        "send", "send it", "sent", "go ahead", "send now", "সেন্ড",
        "পাঠাও", "পাঠিয়ে দাও", "pathao"
    )

    private val cancelKeywords = listOf(
        "cancel", "clear", "clear draft", "discard", "stop", "reset",
        "ক্যান্সেল", "ক্লিয়ার", "বাতিল", "বাতিল করো", "মুছে ফেলো", "থামো", "batil"
    )

    private val yesKeywords = listOf("yes", "yeah", "yup", "sure", "ok", "okay", "confirm", "call", "do it", "ইয়েস", "হ্যাঁ", "জি", "জ্বী", "কল করো")
    private val noKeywords = listOf("no", "nope", "cancel", "clear", "stop", "don't", "dont", "নো", "না", "বাতিল")

    private val batteryKeywords = listOf("battery", "charge", "power", "ব্যাটারি", "চার্জ", "battery koto")
    private val timeKeywords = listOf("time", "clock", "what time", "সময়", "কয়টা বাজে", "সময়", "koyta baje")
    private val helpKeywords = listOf("help", "commands", "what can you do", "সাহায্য", "তুমি কি করতে পারো", "ki korte paro")
    private val greetingKeywords = listOf("how are you", "kemon acho", "kemon achen", "কেমন আছো", "কেমন আছেন")
    private val identityKeywords = listOf("who are you", "your name", "tomar nam ki", "তোমার নাম কি", "তুমি কে")

    private val wellKnownAppPackages = mapOf(
        "whatsapp" to "com.whatsapp",
        "হোয়াটসঅ্যাপ" to "com.whatsapp",
        "হোয়াটসঅ্যাপ" to "com.whatsapp",
        "whatsapp business" to "com.whatsapp.w4b",
        "youtube" to "com.google.android.youtube",
        "ইউটিউব" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "ক্রোম" to "com.android.chrome",
        "telegram" to "org.telegram.messenger",
        "টেলিগ্রাম" to "org.telegram.messenger",
        "tg" to "org.telegram.messenger",
        "messages" to "com.google.android.apps.messaging",
        "মেসেজ" to "com.google.android.apps.messaging",
        "facebook" to "com.facebook.katana",
        "ফেসবুক" to "com.facebook.katana",
        "instagram" to "com.instagram.android",
        "ইনস্টাগ্রাম" to "com.instagram.android",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "camera" to "com.android.camera",
        "ক্যামেরা" to "com.android.camera",
        "settings" to "com.android.settings",
        "সেটিংস" to "com.android.settings"
    )

    suspend fun enterSleepListeningMode() = mutex.withLock {
        val config = configProvider()
        val niceName = capitalizeWake(config.wakeName)
        draftBuilder.clear()
        targetChatName = ""
        currentCallCandidates = emptyList()
        currentPendingCall = null
        val sleepBanner = if (config.brainLanguage == BrainLanguage.BANGLA) {
            "ঘুমাচ্ছি • '$niceName' বলে ডাকুন"
        } else {
            "Sleeping • Call '$niceName' to wake me"
        }
        _snapshot.value = _snapshot.value.copy(
            mode = AssistantMode.SLEEP,
            emotion = CharacterEmotion.SLEEPING,
            emotionToneLabel = "Sleepy • Listening for '$niceName'",
            statusBanner = sleepBanner,
            draftMessage = "",
            callCandidates = emptyList(),
            pendingCallContact = null,
            lastIntent = "ENGINE_SLEEP_LISTEN"
        )
        if (config.showOverlayWhileSleeping) {
            actionBridge?.showOverlay(sleepBanner, AssistantMode.SLEEP, CharacterEmotion.SLEEPING)
        } else {
            actionBridge?.hideOverlay()
        }
    }

    suspend fun reactToCharacterTap() = mutex.withLock {
        val config = configProvider()
        val niceName = capitalizeWake(config.wakeName)
        val banglaName = banglaDisplayName(niceName)
        if (_snapshot.value.mode == AssistantMode.SLEEP) {
            lastActivityMs = System.currentTimeMillis()
            lastWakeTimestampMs = lastActivityMs
            val greet = if (config.brainLanguage == BrainLanguage.BANGLA) {
                "কেমন আছেন মাস্টার? আমি $banglaName, আমি রেডি আপনার কমান্ড মানার জন্য।"
            } else {
                "Hello Master! I'm $niceName, and I'm ready for your command."
            }
            respond(
                raw = "(Tap Wake)",
                lang = config.brainLanguage.code,
                intent = "MANUAL_WAKE",
                msg = greet,
                confidence = 1f,
                ownerVerified = true,
                newMode = AssistantMode.AWAKE,
                emotion = CharacterEmotion.HAPPY,
                config = config
            )
            return@withLock
        }

        val current = _snapshot.value.emotion
        val (nextEmotion, msgEn, msgBn) = when (current) {
            CharacterEmotion.HAPPY -> Triple(
                CharacterEmotion.SHY_ALERT,
                "E-eh? Master, I'm trying my best for you!",
                "ই-ইয়ে মাস্টার, আমি আপনার জন্য সবসময় প্রস্তুত আছি!"
            )
            CharacterEmotion.SHY_ALERT -> Triple(
                CharacterEmotion.LISTENING,
                "Yes Master? I'm listening closely to you!",
                "জ্বী মাস্টার? আমি মনোযোগ দিয়ে আপনার কথা শুনছি!"
            )
            CharacterEmotion.LISTENING -> Triple(
                CharacterEmotion.THINKING,
                "Hmm, tell me what task we should do next, Master!",
                "হুমম, এখন কোন কাজটি করব মাস্টার বলুন!"
            )
            else -> Triple(
                CharacterEmotion.HAPPY,
                "Yay! Ready to help you, Master!",
                "ইয়ে! আপনার সাহায্য করতে আমি একদম তৈরি, মাস্টার!"
            )
        }
        lastActivityMs = System.currentTimeMillis()
        val reply = if (config.brainLanguage == BrainLanguage.BANGLA) msgBn else msgEn
        val tone = ResponseToneAnalyzer.ToneDecision(nextEmotion, "${nextEmotion.displayLabel} • Interactive")
        _snapshot.value = _snapshot.value.copy(
            emotion = nextEmotion,
            emotionToneLabel = tone.toneLabel,
            statusBanner = reply,
            lastIntent = "CHARACTER_REACTION"
        )
        actionBridge?.showOverlay(reply, _snapshot.value.mode, nextEmotion)
        if (config.voiceReplyEnabled) {
            actionBridge?.speak(reply)
        }
    }

    fun tryQuickPartialWakeAsync(hypotheses: List<String>, isOwnerVerified: Boolean) {
        if (_snapshot.value.mode != AssistantMode.SLEEP) return
        val now = System.currentTimeMillis()
        if (now - lastWakeTimestampMs < 1800L) return
        val config = configProvider()
        val matched = hypotheses.firstOrNull { hearsWakeWord(it.lowercase(Locale.ROOT), config.wakeName) }
        if (matched != null) {
            val stripped = stripWakePhrase(matched.lowercase(Locale.ROOT), config.wakeName)
            if (stripped.isBlank()) {
                processSpeechAsync(matched, isOwnerVerified)
            }
        }
    }

    fun processSpeechAsync(rawInput: String, isOwnerVerified: Boolean, fromConsole: Boolean = false) {
        brainScope.launch {
            processSpeech(rawInput, isOwnerVerified, fromConsole)
        }
    }

    fun processHypothesesAsync(hypotheses: List<String>, isOwnerVerified: Boolean) {
        brainScope.launch {
            if (hypotheses.isEmpty()) return@launch
            val config = configProvider()
            val bestMatch = hypotheses.firstOrNull { hearsWakeWord(it.lowercase(Locale.ROOT), config.wakeName) }
                ?: hypotheses.firstOrNull { isRecognizableCommandHypothesis(it.lowercase(Locale.ROOT), config.wakeName) }
                ?: hypotheses.first()
            processSpeech(bestMatch, isOwnerVerified, fromConsole = false)
        }
    }

    private fun isRecognizableCommandHypothesis(normalized: String, wakeName: String): Boolean {
        val cleaned = stripWakePhrase(normalized, wakeName).ifBlank { normalized }
        return TextMatcher.fuzzyMatchesKeyword(cleaned, readScreenKeywords) ||
            TextMatcher.parseSearchCommand(cleaned, cleaned) != null ||
            extractAppTarget(cleaned) != null ||
            extractCallTarget(cleaned) != null ||
            extractTypePayload(cleaned, cleaned) != null ||
            TextMatcher.fuzzyMatchesKeyword(cleaned, sendKeywords) ||
            TextMatcher.fuzzyMatchesKeyword(cleaned, cancelKeywords)
    }

    suspend fun processSpeech(
        rawInput: String,
        isOwnerVerified: Boolean,
        fromConsole: Boolean = false
    ) = mutex.withLock {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return@withLock

        val config = configProvider()
        val normalized = raw.lowercase(Locale.ROOT)
        val replyInBangla = shouldReplyInPureBangla(raw, normalized, config.brainLanguage)
        val detectedLang = if (TextMatcher.containsBanglaScript(raw)) "bn-BD" else "en-US"
        val currentMode = _snapshot.value.mode

        if (currentMode == AssistantMode.SLEEP) {
            val heardWake = hearsWakeWord(normalized, config.wakeName)
            if (!heardWake && !fromConsole) return@withLock

            val now = System.currentTimeMillis()
            if (heardWake && !fromConsole && now - lastWakeTimestampMs < 1800L) return@withLock

            if (config.requireOwnerVoice && !isOwnerVerified && !fromConsole) {
                val deniedMsg = if (replyInBangla) {
                    "মালিকের কণ্ঠস্বর মেলেনি।"
                } else {
                    "Owner voiceprint mismatch. Access locked."
                }
                recordAndEmit(raw, detectedLang, "VOICEPRINT_DENIED", deniedMsg, 0.88f, false, AssistantMode.SLEEP, CharacterEmotion.SHY_ALERT)
                actionBridge?.showOverlay(deniedMsg, AssistantMode.SLEEP, CharacterEmotion.SHY_ALERT)
                if (config.voiceReplyEnabled) actionBridge?.speak(deniedMsg)
                return@withLock
            }

            lastWakeTimestampMs = now
            lastActivityMs = now
            val trailingCommand = if (heardWake) stripWakePhrase(normalized, config.wakeName) else normalized
            if (trailingCommand.isNotBlank()) {
                _snapshot.value = _snapshot.value.copy(mode = AssistantMode.AWAKE, emotion = CharacterEmotion.THINKING)
                handleAwakeCommand(trailingCommand, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            } else {
                val niceName = capitalizeWake(config.wakeName)
                val banglaName = banglaDisplayName(niceName)
                val greet = if (replyInBangla) {
                    "কেমন আছেন মাস্টার? আমি $banglaName, আমি রেডি আপনার কমান্ড মানার জন্য।"
                } else {
                    "Hello Master! I'm $niceName, and I'm ready for your command."
                }
                respond(raw, detectedLang, "WAKE_GREETING", greet, 0.99f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }
            return@withLock
        }

        if (config.requireOwnerVoice && !isOwnerVerified && !fromConsole) {
            val deniedMsg = if (replyInBangla) {
                "শুধুমাত্র মালিকের কণ্ঠস্বর অনুমোদিত।"
            } else {
                "Only the owner's voice is allowed."
            }
            recordAndEmit(raw, detectedLang, "OWNER_GATE_BLOCKED", deniedMsg, 0.84f, false, currentMode, CharacterEmotion.SHY_ALERT)
            actionBridge?.showOverlay(deniedMsg, currentMode, CharacterEmotion.SHY_ALERT)
            if (config.voiceReplyEnabled) actionBridge?.speak(deniedMsg)
            return@withLock
        }

        lastActivityMs = System.currentTimeMillis()
        _snapshot.value = _snapshot.value.copy(
            emotion = CharacterEmotion.THINKING,
            emotionToneLabel = "Analyzing • Thinking"
        )

        when (currentMode) {
            AssistantMode.AWAKE -> handleAwakeCommand(normalized, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            AssistantMode.COMPOSING -> handleComposing(raw, normalized, detectedLang, replyInBangla, config, isOwnerVerified)
            AssistantMode.READY_TO_SEND -> handleReadyToSend(raw, normalized, detectedLang, replyInBangla, config, isOwnerVerified)
            AssistantMode.CHOOSING_CALL_CONTACT -> handleChoosingCallContact(raw, normalized, detectedLang, replyInBangla, config, isOwnerVerified)
            AssistantMode.CONFIRMING_CALL -> handleConfirmingCall(raw, normalized, detectedLang, replyInBangla, config, isOwnerVerified)
            AssistantMode.SLEEP -> Unit
        }
    }

    suspend fun selectCallCandidate(candidate: ContactCandidate) = mutex.withLock {
        val config = configProvider()
        val replyInBangla = config.brainLanguage == BrainLanguage.BANGLA
        lastActivityMs = System.currentTimeMillis()
        currentPendingCall = candidate
        currentCallCandidates = emptyList()
        val msg = if (replyInBangla) {
            "${candidate.displayName}-কে কল করব, হ্যাঁ না না?"
        } else {
            "Call ${candidate.displayName}, yes or no?"
        }
        respond("(Selected Contact)", config.brainLanguage.code, "CALL_CONFIRM", msg, 0.99f, true, AssistantMode.CONFIRMING_CALL, CharacterEmotion.LISTENING, config)
    }

    suspend fun confirmPendingCall(confirm: Boolean) = mutex.withLock {
        val config = configProvider()
        val replyInBangla = config.brainLanguage == BrainLanguage.BANGLA
        val candidate = currentPendingCall ?: return@withLock
        lastActivityMs = System.currentTimeMillis()
        if (confirm) {
            placeCallAndRespond("(Confirm Yes)", config.brainLanguage.code, replyInBangla, candidate, config, true)
        } else {
            currentPendingCall = null
            currentCallCandidates = emptyList()
            val msg = if (replyInBangla) "কল বাতিল করা হয়েছে।" else "Call cancelled."
            respond("(Confirm No)", config.brainLanguage.code, "CALL_CANCELLED", msg, 0.99f, true, AssistantMode.AWAKE, CharacterEmotion.IDLE_AWAKE, config)
        }
    }

    suspend fun clearDraftAndPending() = mutex.withLock {
        val config = configProvider()
        val replyInBangla = config.brainLanguage == BrainLanguage.BANGLA
        cancelDraftAndPending("(Clear Button)", config.brainLanguage.code, replyInBangla, config, true)
    }

    suspend fun readCurrentDraftAloud() = mutex.withLock {
        val config = configProvider()
        val replyInBangla = config.brainLanguage == BrainLanguage.BANGLA
        handleWhatAreYouTyping("(Read Draft)", config.brainLanguage.code, replyInBangla, config, true)
    }

    suspend fun sendCurrentDraftNow() = mutex.withLock {
        val config = configProvider()
        val replyInBangla = config.brainLanguage == BrainLanguage.BANGLA
        handleSendNow("(Send Button)", config.brainLanguage.code, replyInBangla, config, true)
    }

    suspend fun tickInactivity() = mutex.withLock {
        val mode = _snapshot.value.mode
        if (mode == AssistantMode.SLEEP) return@withLock
        val limitMs = if (mode == AssistantMode.AWAKE) 35_000L else 120_000L
        if (System.currentTimeMillis() - lastActivityMs > limitMs) {
            val config = configProvider()
            val niceName = capitalizeWake(config.wakeName)
            val msg = if (config.brainLanguage == BrainLanguage.BANGLA) {
                "ঘুমাচ্ছি • '$niceName' বলে ডাকুন"
            } else {
                "Sleeping • Call '$niceName' anytime"
            }
            goToSleep(msg, speakGoodbye = false)
        }
    }

    suspend fun wakeManually() = mutex.withLock {
        val config = configProvider()
        val niceName = capitalizeWake(config.wakeName)
        val banglaName = banglaDisplayName(niceName)
        lastActivityMs = System.currentTimeMillis()
        lastWakeTimestampMs = lastActivityMs
        val greet = if (config.brainLanguage == BrainLanguage.BANGLA) {
            "কেমন আছেন মাস্টার? আমি $banglaName, আমি রেডি আপনার কমান্ড মানার জন্য।"
        } else {
            "Hello Master! I'm $niceName, and I'm ready for your command."
        }
        respond("(Manual Wake)", config.brainLanguage.code, "MANUAL_WAKE", greet, 1f, true, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
    }

    suspend fun sleepManually() = mutex.withLock {
        val config = configProvider()
        val niceName = capitalizeWake(config.wakeName)
        val msg = if (config.brainLanguage == BrainLanguage.BANGLA) {
            "ঘুমাচ্ছি • '$niceName' বলে ডাকুন"
        } else {
            "Sleeping • Call '$niceName' anytime"
        }
        goToSleep(msg, speakGoodbye = false)
    }

    suspend fun authorizePendingProtectedApp(app: ControlledAppInfo) = mutex.withLock {
        val config = configProvider()
        _snapshot.value = _snapshot.value.copy(pendingProtectedApp = null)
        val launched = actionBridge?.openPackage(app.packageName, app.displayName) ?: false
        val msg = if (config.brainLanguage == BrainLanguage.BANGLA) {
            if (launched) "পাসওয়ার্ড যাচাই সম্পন্ন। ${app.displayName} চালু করা হচ্ছে।" else "${app.displayName} চালু করা যায়নি।"
        } else {
            if (launched) "Verified Master. Starting ${app.displayName}." else "Could not launch ${app.displayName}."
        }
        respond("(Verified)", "en-US", "PROTECTED_APK_UNLOCKED", msg, 1f, true, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
    }

    suspend fun dismissPendingProtectedApp() = mutex.withLock {
        _snapshot.value = _snapshot.value.copy(pendingProtectedApp = null)
    }

    private suspend fun handleAwakeCommand(
        normalized: String,
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val cleaned = stripWakePhrase(normalized, config.wakeName).ifBlank { normalized }
        val rawCleaned = preserveCaseAfterWake(raw, config.wakeName).ifBlank { raw }

        when {
            // 1. Draft inspection & typing queries
            matchesAnyPhrase(cleaned, areYouTypingQueries) -> {
                handleAreYouTyping(raw, detectedLang, config, isOwnerVerified, replyInBangla)
            }

            matchesAnyPhrase(cleaned, whatAreYouTypingQueries) -> {
                handleWhatAreYouTyping(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            // 2. Direct typing before send/call/cancel collisions
            extractTypePayload(cleaned, rawCleaned) != null -> {
                val payload = extractTypePayload(cleaned, rawCleaned)!!
                handleTypeDirectMessage(payload, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            // 3. Read & Understand Screen (high priority so "read screen" always reads aloud!)
            TextMatcher.fuzzyMatchesKeyword(cleaned, readScreenKeywords) -> {
                handleUnderstandScreenText(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, whatAppOpenKeywords) -> {
                handleWhatAppIsOpen(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            // 4. Searchbar in WhatsApp / Telegram / Current screen (contact name OR number)
            TextMatcher.parseSearchCommand(cleaned, rawCleaned) != null -> {
                val parsed = TextMatcher.parseSearchCommand(cleaned, rawCleaned)!!
                handleSearchCommand(parsed, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            // 5. Guided WhatsApp chat ("send message to Ali" MUST come before standalone "send"!)
            extractMessageTarget(cleaned) != null -> {
                val contactQuery = extractMessageTarget(cleaned)!!
                handleStartMessage(contactQuery, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, cancelKeywords) -> {
                cancelDraftAndPending(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, sendKeywords) -> {
                handleSendNow(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            // 6. Tap/Click visible search result or item, Scroll, Back, Home
            matchesAnyPhrase(cleaned, tapFirstKeywords) -> {
                handleClickScreenItem("first", raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            extractTapTarget(cleaned, rawCleaned) != null -> {
                val target = extractTapTarget(cleaned, rawCleaned)!!
                handleClickScreenItem(target, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, scrollDownKeywords) -> {
                val ok = actionBridge?.scrollScreen(forward = true) == true
                val msg = if (ok) {
                    if (replyInBangla) "নিচে স্ক্রল করেছি মাস্টার।" else "Scrolled down."
                } else {
                    if (replyInBangla) "স্ক্রল করার জায়গা পাইনি।" else "Nothing to scroll down on this screen."
                }
                respond(raw, detectedLang, "SCREEN_NAVIGATION", msg, 0.94f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, scrollUpKeywords) -> {
                val ok = actionBridge?.scrollScreen(forward = false) == true
                val msg = if (ok) {
                    if (replyInBangla) "উপরে স্ক্রল করেছি মাস্টার।" else "Scrolled up."
                } else {
                    if (replyInBangla) "উপরে স্ক্রল করার জায়গা পাইনি।" else "Nothing to scroll up on this screen."
                }
                respond(raw, detectedLang, "SCREEN_NAVIGATION", msg, 0.94f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, backKeywords) -> {
                val ok = actionBridge?.goBack() == true
                val msg = if (ok) {
                    if (replyInBangla) "পিছনে ফিরে গেছি।" else "Going back."
                } else {
                    if (replyInBangla) "পিছনে যেতে অ্যাক্সেসিবিলিটি চালু করুন।" else "Please enable Accessibility service to navigate back."
                }
                respond(raw, detectedLang, "SCREEN_NAVIGATION", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, homeKeywords) -> {
                val ok = actionBridge?.goHome() == true
                val msg = if (ok) {
                    if (replyInBangla) "হোম স্ক্রিনে যাচ্ছি।" else "Going to Home screen."
                } else {
                    if (replyInBangla) "হোমে যেতে অ্যাক্সেসিবিলিটি চালু করুন।" else "Please enable Accessibility service to go Home."
                }
                respond(raw, detectedLang, "SCREEN_NAVIGATION", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }

            // 7. Step-by-step "Call <contact>"
            extractCallTarget(cleaned) != null -> {
                val contactQuery = extractCallTarget(cleaned)!!
                handleCallCommand(contactQuery, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            // 8. Sleep
            TextMatcher.fuzzyMatchesKeyword(cleaned, sleepKeywords) -> {
                val msg = if (replyInBangla) {
                    "আচ্ছা মাস্টার, আমি ঘুমাচ্ছি। ডাকলেই আবার চলে আসব।"
                } else {
                    "Okay Master, going to sleep now. Call me anytime."
                }
                goToSleep(msg, speakGoodbye = config.voiceReplyEnabled)
            }

            // 9. Chat / Identity / Lock
            TextMatcher.fuzzyMatchesKeyword(cleaned, greetingKeywords) -> {
                val msg = if (replyInBangla) {
                    "আমি খুব ভালো আছি মাস্টার! আপনার কী সাহায্য লাগবে বলুন?"
                } else {
                    "I'm doing great, Master! How can I help you today?"
                }
                respond(raw, detectedLang, "GREETING_CHAT", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, identityKeywords) -> {
                val niceName = capitalizeWake(config.wakeName)
                val banglaName = banglaDisplayName(niceName)
                val msg = if (replyInBangla) {
                    "আমার নাম $banglaName, মাস্টার। আমি আপনার পার্সোনাল অফলাইন ভয়েস সঙ্গী।"
                } else {
                    "My name is $niceName, Master. I am your personal offline voice companion."
                }
                respond(raw, detectedLang, "IDENTITY", msg, 0.98f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, unlockKeywords) -> {
                val msg = if (replyInBangla) {
                    "মাস্টার, অ্যান্ড্রয়েড নিরাপত্তার কারণে ভয়েস দিয়ে ফোন আনলক করা যায় না। ফিংগারপ্রিন্ট বা পাসওয়ার্ড ব্যবহার করুন।"
                } else {
                    "Master, Android blocks voice unlock for your safety. Please use your fingerprint or phone password."
                }
                respond(raw, detectedLang, "UNLOCK_POLICY_INFO", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.SHY_ALERT, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, lockKeywords) -> {
                val locked = actionBridge?.lockScreen() == true
                val msg = if (locked) {
                    if (replyInBangla) "ফোন লক করে দিয়েছি মাস্টার।" else "Phone locked, Master."
                } else {
                    if (replyInBangla) "ফোন লক করতে অ্যাক্সেসিবিলিটি সেবা চালু করুন মাস্টার।" else "Please enable Accessibility service to lock the screen, Master."
                }
                respond(raw, detectedLang, "LOCK_SCREEN", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.IDLE_AWAKE, config)
            }

            // 10. Open Apps ("Open WhatsApp", "Open Telegram", etc.)
            extractAppTarget(cleaned) != null -> {
                val appQuery = extractAppTarget(cleaned)!!
                handleOpenApp(appQuery, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, batteryKeywords) -> {
                val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                val msg = if (pct >= 0) {
                    if (replyInBangla) "মাস্টার, ফোনের ব্যাটারি এখন $pct শতাংশ আছে।" else "Master, battery level is at $pct percent."
                } else {
                    if (replyInBangla) "ব্যাটারির তথ্য পাওয়া যাচ্ছে না মাস্টার।" else "Battery information is unavailable right now, Master."
                }
                respond(raw, detectedLang, "QUERY_BATTERY", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, timeKeywords) -> {
                val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                val msg = if (replyInBangla) "মাস্টার, এখন সময় $timeStr।" else "Master, the current time is $timeStr."
                respond(raw, detectedLang, "QUERY_TIME", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.IDLE_AWAKE, config)
            }

            TextMatcher.fuzzyMatchesKeyword(cleaned, helpKeywords) -> {
                val msg = if (replyInBangla) {
                    "বলতে পারেন: স্ক্রিন পড়ো, হোয়াটসঅ্যাপে আলি খুঁজো, টেলিগ্রামে সার্চ করো, কল আলি, লিখো হ্যালো, পাঠাও।"
                } else {
                    "You can say: Read screen, Search Ali in WhatsApp, Search Ali in Telegram, Call Ali, Type hello, Sent, or Clear."
                }
                respond(raw, detectedLang, "HELP", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
            }

            else -> {
                val directAppMatch = findBestControlledApp(cleaned, config.controlledApps)
                if (directAppMatch != null && directAppMatch.second <= 1) {
                    handleOpenApp(cleaned, raw, detectedLang, replyInBangla, config, isOwnerVerified)
                } else {
                    val msg = if (replyInBangla) {
                        "মাস্টার, আমি কথাটি ঠিক বুঝতে পারিনি: \"$raw\"। 'সাহায্য' বলে কমান্ড দেখতে পারেন।"
                    } else {
                        "Master, I didn't quite catch that: \"$raw\". Say 'Help' to hear commands."
                    }
                    respond(raw, detectedLang, "UNKNOWN", msg, 0.35f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
                }
            }
        }
    }

    private suspend fun handleSearchCommand(
        parsed: SearchCommandParsed,
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val screenCtx = actionBridge?.extractScreenContext() ?: ScreenContext()
        val effectiveTargetPkg = parsed.targetPackage ?: when (screenCtx.packageName) {
            "com.whatsapp", "com.whatsapp.w4b" -> screenCtx.packageName
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram" -> screenCtx.packageName
            else -> null
        }

        val searchedOnScreen = actionBridge?.searchInAppOrScreen(parsed.query, effectiveTargetPkg) == true
        if (searchedOnScreen) {
            val targetName = when (effectiveTargetPkg) {
                "com.whatsapp", "com.whatsapp.w4b" -> if (replyInBangla) "হোয়াটসঅ্যাপে" else "in WhatsApp"
                "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram" ->
                    if (replyInBangla) "টেলিগ্রামে" else "in Telegram"
                else -> if (replyInBangla) "সার্চবারে" else "in the search bar"
            }
            val msg = if (replyInBangla) {
                "$targetName '${parsed.query}' খুঁজে দিচ্ছি। প্রথম ফলাফল খুলতে 'প্রথমটা খোলো' বলুন।"
            } else {
                "Searching for '${parsed.query}' $targetName. Say 'open first' to open the top result."
            }
            respond(raw, detectedLang, "SEARCH_IN_APP", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            return
        }

        // Fallback: if no Accessibility search bar was reachable (e.g. Accessibility off or inside Meo), search Contacts!
        val contactMatches = withContext(Dispatchers.IO) { findAllMatchingContacts(parsed.query) }
        if (contactMatches.isNotEmpty()) {
            val top = contactMatches.first()
            currentPendingCall = top
            currentCallCandidates = if (contactMatches.size > 1) contactMatches.take(5) else emptyList()
            val msg = if (replyInBangla) {
                "কন্ট্যাক্টে ${top.displayName} (${top.phoneNumber}) পেয়েছি। হোয়াটসঅ্যাপ বা টেলিগ্রামে খুঁজতে অ্যাক্সেসিবিলিটি চালু করুন, অথবা কল করতে 'হ্যাঁ' বলুন।"
            } else {
                "Found contact ${top.displayName} (${top.phoneNumber}). Enable Accessibility to search inside WhatsApp or Telegram, or say 'yes' to call."
            }
            respond(raw, detectedLang, "SEARCH_IN_APP", msg, 0.88f, isOwnerVerified, AssistantMode.CONFIRMING_CALL, CharacterEmotion.THINKING, config)
        } else {
            val msg = if (replyInBangla) {
                "'${parsed.query}' খুঁজতে পারিনি। হোয়াটসঅ্যাপ বা টেলিগ্রাম সার্চের জন্য অ্যাক্সেসিবিলিটি সেবা চালু আছে কিনা দেখুন।"
            } else {
                "Couldn't access the search bar for '${parsed.query}'. Make sure Accessibility service is enabled for Meo."
            }
            respond(raw, detectedLang, "SEARCH_NOT_FOUND", msg, 0.72f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
        }
    }

    private suspend fun handleClickScreenItem(
        query: String,
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val clicked = actionBridge?.clickScreenItem(query) == true
        val msg = if (clicked) {
            if (replyInBangla) "'$query' খুলে দিয়েছি মাস্টার।" else "Opened '$query'."
        } else {
            if (replyInBangla) "স্ক্রিনে '$query' খুঁজে পাইনি।" else "I couldn't find '$query' on the screen."
        }
        respond(raw, detectedLang, "CLICK_SCREEN_ITEM", msg, if (clicked) 0.95f else 0.70f, isOwnerVerified, AssistantMode.AWAKE, if (clicked) CharacterEmotion.HAPPY else CharacterEmotion.THINKING, config)
    }

    private fun handleWhatAppIsOpen(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val ctx = actionBridge?.extractScreenContext() ?: ScreenContext()
        val msg = if (ctx.appName.isNotBlank()) {
            if (replyInBangla) "এখন স্ক্রিনে ${ctx.appName} খোলা আছে।" else "You currently have ${ctx.appName} open."
        } else {
            if (replyInBangla) "কোন অ্যাপ খোলা আছে বুঝতে অ্যাক্সেসিবিলিটি চালু করুন।" else "Enable Accessibility service so I can detect the active app."
        }
        respond(raw, detectedLang, "APP_CONTEXT_INFO", msg, 0.94f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
    }

    private suspend fun handleCallCommand(
        contactQuery: String,
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        if (appContext.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            val msg = if (replyInBangla) {
                "কন্ট্যাক্ট খুঁজতে কন্ট্যাক্টস পারমিশন দিন মাস্টার।"
            } else {
                "Please grant Contacts permission so I can search for $contactQuery."
            }
            respond(raw, detectedLang, "CONTACTS_PERMISSION_NEEDED", msg, 0.90f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.SHY_ALERT, config)
            return
        }

        val matches = withContext(Dispatchers.IO) { findAllMatchingContacts(contactQuery) }
        if (matches.isEmpty()) {
            currentCallCandidates = emptyList()
            currentPendingCall = null
            val msg = if (replyInBangla) {
                "'$contactQuery' নামে কোনো কন্ট্যাক্ট পাওয়া যায়নি।"
            } else {
                "I couldn't find any contact named $contactQuery."
            }
            respond(raw, detectedLang, "CONTACT_NOT_FOUND", msg, 0.72f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
            return
        }

        if (matches.size == 1) {
            val single = matches.first()
            currentCallCandidates = emptyList()
            currentPendingCall = single
            val msg = if (replyInBangla) {
                "${single.displayName}-কে কল করব, হ্যাঁ না না?"
            } else {
                "Call ${single.displayName}, yes or no?"
            }
            respond(raw, detectedLang, "CALL_CONFIRM", msg, 0.98f, isOwnerVerified, AssistantMode.CONFIRMING_CALL, CharacterEmotion.LISTENING, config)
            return
        }

        val top = matches.take(5)
        currentCallCandidates = top
        currentPendingCall = null
        val listSummary = top.mapIndexed { idx, c -> "${idx + 1}. ${c.displayName} (${c.phoneNumber})" }.joinToString(", ")
        val msg = if (replyInBangla) {
            "${top.size}টি কন্ট্যাক্ট পেয়েছি: $listSummary। নাম বা নম্বর বলুন।"
        } else {
            "I found ${top.size} matches: $listSummary. Say the name or number to choose."
        }
        respond(raw, detectedLang, "CALL_DISAMBIGUATE", msg, 0.95f, isOwnerVerified, AssistantMode.CHOOSING_CALL_CONTACT, CharacterEmotion.THINKING, config)
    }

    private suspend fun handleChoosingCallContact(
        raw: String,
        normalized: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        if (TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) || TextMatcher.fuzzyMatchesKeyword(normalized, noKeywords)) {
            currentCallCandidates = emptyList()
            currentPendingCall = null
            val msg = if (replyInBangla) "কল বাতিল করা হয়েছে।" else "Call cancelled."
            respond(raw, detectedLang, "CALL_CANCELLED", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.IDLE_AWAKE, config)
            return
        }

        val picked = matchCandidateSelection(normalized, currentCallCandidates)
        if (picked == null) {
            val msg = if (replyInBangla) {
                "ঠিক বুঝতে পারিনি। তালিকা থেকে নাম বা নম্বর বলুন, অথবা বাতিল বলুন।"
            } else {
                "Please say the name or phone number from the list, or say cancel."
            }
            respond(raw, detectedLang, "CALL_DISAMBIGUATE", msg, 0.60f, isOwnerVerified, AssistantMode.CHOOSING_CALL_CONTACT, CharacterEmotion.THINKING, config)
            return
        }

        currentCallCandidates = emptyList()
        currentPendingCall = picked
        val msg = if (replyInBangla) {
            "${picked.displayName}-কে কল করব, হ্যাঁ না না?"
        } else {
            "Call ${picked.displayName}, yes or no?"
        }
        respond(raw, detectedLang, "CALL_CONFIRM", msg, 0.98f, isOwnerVerified, AssistantMode.CONFIRMING_CALL, CharacterEmotion.LISTENING, config)
    }

    private suspend fun handleConfirmingCall(
        raw: String,
        normalized: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val candidate = currentPendingCall
        if (candidate == null) {
            handleAwakeCommand(normalized, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            return
        }

        when {
            matchesAnyWord(normalized, yesKeywords) -> {
                placeCallAndRespond(raw, detectedLang, replyInBangla, candidate, config, isOwnerVerified)
            }

            matchesAnyWord(normalized, noKeywords) || TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                currentPendingCall = null
                currentCallCandidates = emptyList()
                val msg = if (replyInBangla) "কল বাতিল করা হয়েছে।" else "Call cancelled."
                respond(raw, detectedLang, "CALL_CANCELLED", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.IDLE_AWAKE, config)
            }

            else -> {
                val msg = if (replyInBangla) {
                    "${candidate.displayName}-কে কল করব, হ্যাঁ না না বলুন।"
                } else {
                    "Please say yes or no to call ${candidate.displayName}."
                }
                respond(raw, detectedLang, "CALL_CONFIRM", msg, 0.78f, isOwnerVerified, AssistantMode.CONFIRMING_CALL, CharacterEmotion.LISTENING, config)
            }
        }
    }

    private fun placeCallAndRespond(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        candidate: ContactCandidate,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val called = actionBridge?.placePhoneCall(candidate.phoneNumber) ?: placeCallFallback(candidate.phoneNumber)
        currentPendingCall = null
        currentCallCandidates = emptyList()
        val msg = if (called) {
            if (replyInBangla) "${candidate.displayName}-কে কল করছি।" else "Calling ${candidate.displayName}."
        } else {
            if (replyInBangla) "${candidate.displayName}-কে কল করা যায়নি।" else "Could not place call to ${candidate.displayName}."
        }
        respond(raw, detectedLang, "CALL_PLACED", msg, 0.99f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
    }

    private fun handleTypeDirectMessage(
        messageText: String,
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        draftBuilder.clear()
        draftBuilder.append(messageText)
        actionBridge?.typeMessage(messageText)
        val msg = if (replyInBangla) {
            "লিখে দিয়েছি: \"$messageText\""
        } else {
            "Typed: \"$messageText\""
        }
        respond(raw, detectedLang, "TYPE_MESSAGE", msg, 0.98f, isOwnerVerified, AssistantMode.READY_TO_SEND, CharacterEmotion.HAPPY, config)
    }

    private fun handleAreYouTyping(
        raw: String,
        detectedLang: String,
        config: AuraConfig,
        isOwnerVerified: Boolean,
        replyInBangla: Boolean
    ) {
        val currentDraft = resolveCurrentDraft()
        val hasDraft = currentDraft.isNotBlank()
        val msg = if (replyInBangla) {
            if (hasDraft) "হ্যাঁ" else "না"
        } else {
            if (hasDraft) "Yes" else "No"
        }
        val emotion = if (hasDraft) CharacterEmotion.HAPPY else CharacterEmotion.IDLE_AWAKE
        respond(raw, detectedLang, "ASK_IS_TYPING", msg, 0.99f, isOwnerVerified, _snapshot.value.mode, emotion, config)
    }

    private fun handleWhatAreYouTyping(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val currentDraft = resolveCurrentDraft()
        val msg = if (currentDraft.isNotBlank()) {
            if (replyInBangla) "আমি লিখছি: $currentDraft" else "I am typing: $currentDraft"
        } else {
            if (replyInBangla) "এখন কিছু লিখছি না, ড্রাফট খালি আছে।" else "Nothing right now, the draft is empty."
        }
        respond(raw, detectedLang, "READ_DRAFT", msg, 0.98f, isOwnerVerified, _snapshot.value.mode, CharacterEmotion.THINKING, config)
    }

    private fun handleSendNow(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val sent = actionBridge?.clickSend() == true
        if (sent) {
            draftBuilder.clear()
            targetChatName = ""
            val msg = if (replyInBangla) "মেসেজ পাঠানো হয়েছে" else "Message sent"
            respond(raw, detectedLang, "SEND_MESSAGE", msg, 0.99f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
        } else {
            val msg = if (replyInBangla) {
                "সেন্ড বোতাম খুঁজে পাইনি। হোয়াটসঅ্যাপ বা টেলিগ্রাম চ্যাট ও অ্যাক্সেসিবিলিটি চালু আছে কিনা দেখুন।"
            } else {
                "I couldn't find the Send button. Make sure the chat and Accessibility service are active."
            }
            respond(raw, detectedLang, "SEND_BUTTON_NOT_FOUND", msg, 0.72f, isOwnerVerified, _snapshot.value.mode, CharacterEmotion.THINKING, config)
        }
    }

    private fun cancelDraftAndPending(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        actionBridge?.typeMessage("")
        draftBuilder.clear()
        targetChatName = ""
        currentCallCandidates = emptyList()
        currentPendingCall = null
        val msg = if (replyInBangla) "ড্রাফট মুছে ফেলা হয়েছে।" else "Draft cleared."
        respond(raw, detectedLang, "CLEAR_DRAFT", msg, 0.98f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.IDLE_AWAKE, config)
    }

    private fun resolveCurrentDraft(): String {
        val local = draftBuilder.toString().trim()
        if (local.isNotEmpty()) return local
        val screenInput = actionBridge?.readFocusedInputText()?.trim().orEmpty()
        if (screenInput.isNotEmpty()) {
            draftBuilder.clear()
            draftBuilder.append(screenInput)
        }
        return screenInput
    }

    private suspend fun handleUnderstandScreenText(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val screenCtx = actionBridge?.extractScreenContext() ?: ScreenContext()
        val fallbackRaw = if (screenCtx.visibleItems.isEmpty()) {
            actionBridge?.extractVisibleScreenText()?.trim().orEmpty()
        } else {
            screenCtx.summaryText
        }

        val fullCaptured = fallbackRaw.ifBlank { screenCtx.summaryText }
        if (fullCaptured.isEmpty()) {
            val msg = ScreenUnderstandingFormatter.formatReply(screenCtx, fallbackRaw, replyInBangla)
            respond(raw, detectedLang, "UNDERSTAND_SCREEN_EMPTY", msg, 0.85f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
            return
        }

        _snapshot.value = _snapshot.value.copy(lastUnderstoodScreenText = fullCaptured)
        val msg = ScreenUnderstandingFormatter.formatReply(screenCtx, fallbackRaw, replyInBangla)
        respond(raw, detectedLang, "UNDERSTAND_SCREEN_TEXT", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
    }

    private suspend fun handleOpenApp(
        spokenApp: String,
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val controlledMatch = findBestControlledApp(spokenApp, config.controlledApps)
        if (controlledMatch != null && controlledMatch.second <= 2) {
            val targetApp = controlledMatch.first
            if (targetApp.requirePhonePassword && !config.isOwnerIdentityVerified) {
                val msg = if (replyInBangla) {
                    "${targetApp.displayName} খুলতে একবার আপনার ফিংগারপ্রিন্ট বা পাসওয়ার্ড দিন মাস্টার।"
                } else {
                    "Please verify your fingerprint or phone password once to open ${targetApp.displayName}, Master."
                }
                _snapshot.value = _snapshot.value.copy(pendingProtectedApp = targetApp)
                respond(raw, detectedLang, "OPEN_APP_NEEDS_PASSWORD", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.SHY_ALERT, config)
                actionBridge?.requestPhonePasswordForApp(targetApp)
                return
            }

            val opened = actionBridge?.openPackage(targetApp.packageName, targetApp.displayName)
                ?: launchFallbackDirectly(targetApp.packageName)
            val msg = if (opened) {
                if (replyInBangla) "${targetApp.displayName} খুলে দিয়েছি মাস্টার।" else "Opening ${targetApp.displayName}."
            } else {
                if (replyInBangla) "${targetApp.displayName} ফোনে ইনস্টল করা নেই।" else "${targetApp.displayName} is not installed on this device."
            }
            respond(raw, detectedLang, "OPEN_APP", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            return
        }

        val installedMatch = findInstalledLaunchableApp(spokenApp)
        if (installedMatch != null) {
            val (pkg, label) = installedMatch
            val opened = actionBridge?.openPackage(pkg, label) ?: launchFallbackDirectly(pkg)
            val msg = if (opened) {
                if (replyInBangla) "$label খুলে দিয়েছি মাস্টার।" else "Opening $label."
            } else {
                if (replyInBangla) "$label চালু করা যায়নি।" else "$label is not installed on this device."
            }
            respond(raw, detectedLang, "OPEN_APP", msg, 0.96f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
            return
        }

        val msg = if (replyInBangla) {
            "'$spokenApp' অ্যাপটি ফোনে খুঁজে পাইনি।"
        } else {
            "I couldn't find an installed app named '$spokenApp'."
        }
        respond(raw, detectedLang, "OPEN_APP_DENIED", msg, 0.65f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
    }

    private fun findInstalledLaunchableApp(spokenApp: String): Pair<String, String>? {
        val query = TextMatcher.normalizeLatinOrBangla(TextMatcher.expandBanglaAppAlias(spokenApp))
        if (query.isEmpty()) return null

        val knownPkg = wellKnownAppPackages[query] ?: wellKnownAppPackages[spokenApp.trim().lowercase(Locale.ROOT)]
        if (knownPkg != null) {
            val prettyName = spokenApp.trim().replaceFirstChar { it.uppercase() }
            if (appContext.packageManager.getLaunchIntentForPackage(knownPkg) != null) {
                return knownPkg to prettyName
            }
        }

        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = appContext.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        var bestPair: Pair<String, String>? = null
        var bestScore = Int.MAX_VALUE
        for (ri in resolved) {
            val label = ri.loadLabel(pm)?.toString() ?: continue
            val normLabel = TextMatcher.normalizeLatinOrBangla(label)
            if (normLabel == query || normLabel.contains(query) || query.contains(normLabel)) {
                return ri.activityInfo.packageName to label
            }
            val d = TextMatcher.levenshtein(query, normLabel)
            if (d < bestScore) {
                bestScore = d
                bestPair = ri.activityInfo.packageName to label
            }
        }
        return if (bestScore <= 2) bestPair else null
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
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val matches = withContext(Dispatchers.IO) { findAllMatchingContacts(spokenContact) }
        if (matches.isEmpty()) {
            val msg = if (replyInBangla) {
                "মাস্টার, '$spokenContact' নামের কোনো কন্ট্যাক্ট পাওয়া যায়নি।"
            } else {
                "Master, I couldn't find '$spokenContact' in your contacts."
            }
            respond(raw, detectedLang, "CONTACT_NOT_FOUND", msg, 0.70f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
            return
        }

        val contact = matches.first()
        targetChatName = contact.displayName
        draftBuilder.clear()
        val digits = contact.phoneNumber.filter { it.isDigit() }
        actionBridge?.openWhatsAppChat(digits)

        val msg = if (replyInBangla) {
            "${contact.displayName}-এর চ্যাট খোলা হয়েছে। মেসেজ বলুন, তারপর 'শেষ' বা 'পাঠাও' বলুন।"
        } else {
            "Opened chat with ${contact.displayName}. Speak your message, or say 'Type ...'."
        }
        respond(raw, detectedLang, "START_MESSAGE", msg, 0.95f, isOwnerVerified, AssistantMode.COMPOSING, CharacterEmotion.HAPPY, config)
    }

    private suspend fun handleComposing(
        raw: String,
        normalized: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val rawCleaned = preserveCaseAfterWake(raw, config.wakeName).ifBlank { raw }
        when {
            matchesAnyPhrase(normalized, areYouTypingQueries) -> {
                handleAreYouTyping(raw, detectedLang, config, isOwnerVerified, replyInBangla)
            }

            matchesAnyPhrase(normalized, whatAreYouTypingQueries) -> {
                handleWhatAreYouTyping(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelDraftAndPending(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            extractTypePayload(normalized, rawCleaned) != null -> {
                val payload = extractTypePayload(normalized, rawCleaned)!!
                handleTypeDirectMessage(payload, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, doneKeywords) -> {
                val text = draftBuilder.toString().trim()
                if (text.isEmpty()) {
                    val msg = if (replyInBangla) "মেসেজ খালি আছে মাস্টার।" else "Your message draft is empty, Master."
                    respond(raw, detectedLang, "DRAFT_EMPTY", msg, 0.9f, isOwnerVerified, AssistantMode.COMPOSING, CharacterEmotion.THINKING, config)
                    return
                }
                actionBridge?.typeMessage(text)
                val msg = if (replyInBangla) {
                    "মেসেজ লিখে দিয়েছি মাস্টার। পাঠাতে 'পাঠাও' বা 'বাতিল' বলুন।"
                } else {
                    "Typed \"$text\". Say 'sent' or 'cancel'."
                }
                respond(raw, detectedLang, "FINISH_DRAFT", msg, 0.97f, isOwnerVerified, AssistantMode.READY_TO_SEND, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                val text = draftBuilder.toString().trim()
                if (text.isNotEmpty()) {
                    actionBridge?.typeMessage(text)
                }
                handleSendNow(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            else -> {
                if (draftBuilder.isNotEmpty()) draftBuilder.append(' ')
                draftBuilder.append(raw)
                val text = draftBuilder.toString()
                actionBridge?.typeMessage(text)
                val msg = if (replyInBangla) "খসড়া: \"$text\"" else "Draft: \"$text\""
                recordAndEmit(raw, detectedLang, "APPEND_DRAFT", msg, 0.93f, isOwnerVerified, AssistantMode.COMPOSING, CharacterEmotion.LISTENING)
                actionBridge?.showOverlay(msg, AssistantMode.COMPOSING, CharacterEmotion.LISTENING)
            }
        }
    }

    private suspend fun handleReadyToSend(
        raw: String,
        normalized: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val rawCleaned = preserveCaseAfterWake(raw, config.wakeName).ifBlank { raw }
        when {
            matchesAnyPhrase(normalized, areYouTypingQueries) -> {
                handleAreYouTyping(raw, detectedLang, config, isOwnerVerified, replyInBangla)
            }

            matchesAnyPhrase(normalized, whatAreYouTypingQueries) -> {
                handleWhatAreYouTyping(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            extractTypePayload(normalized, rawCleaned) != null -> {
                val payload = extractTypePayload(normalized, rawCleaned)!!
                handleTypeDirectMessage(payload, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                handleSendNow(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelDraftAndPending(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            else -> {
                handleAwakeCommand(normalized, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }
        }
    }

    private fun respond(
        raw: String,
        lang: String,
        intent: String,
        msg: String,
        confidence: Float,
        ownerVerified: Boolean,
        newMode: AssistantMode,
        emotion: CharacterEmotion,
        config: AuraConfig
    ) {
        val tone = ResponseToneAnalyzer.analyze(intent, msg, confidence, newMode)
        val resolvedEmotion = if (emotion != CharacterEmotion.IDLE_AWAKE) emotion else tone.emotion
        recordAndEmit(raw, lang, intent, msg, confidence, ownerVerified, newMode, resolvedEmotion, tone.toneLabel)
        actionBridge?.showOverlay(msg, newMode, resolvedEmotion)
        if (config.voiceReplyEnabled) {
            actionBridge?.speak(msg)
        }
    }

    private fun goToSleep(reasonMsg: String, speakGoodbye: Boolean) {
        val config = configProvider()
        draftBuilder.clear()
        targetChatName = ""
        currentCallCandidates = emptyList()
        currentPendingCall = null
        recordAndEmit(
            raw = "(Sleep)",
            lang = if (TextMatcher.containsBanglaScript(reasonMsg)) "bn-BD" else "en-US",
            intent = "SLEEP",
            response = reasonMsg,
            confidence = 1f,
            ownerVerified = true,
            newMode = AssistantMode.SLEEP,
            emotion = CharacterEmotion.SLEEPING,
            toneLabel = "Sleepy • Resting"
        )
        if (config.showOverlayWhileSleeping) {
            actionBridge?.showOverlay(reasonMsg, AssistantMode.SLEEP, CharacterEmotion.SLEEPING)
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
        newMode: AssistantMode,
        emotion: CharacterEmotion,
        toneLabel: String? = null
    ) {
        val analyzed = ResponseToneAnalyzer.analyze(intent, response, confidence, newMode)
        val resolvedEmotion = if (emotion == CharacterEmotion.IDLE_AWAKE) analyzed.emotion else emotion
        val resolvedLabel = toneLabel ?: analyzed.toneLabel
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
            emotion = resolvedEmotion,
            emotionToneLabel = resolvedLabel,
            statusBanner = response,
            draftMessage = draftBuilder.toString(),
            activeChatContact = targetChatName,
            callCandidates = currentCallCandidates,
            pendingCallContact = currentPendingCall,
            lastIntent = intent,
            lastConfidence = confidence,
            history = (listOf(entry) + currentHistory).take(25)
        )
    }

    private fun shouldReplyInPureBangla(raw: String, normalized: String, lang: BrainLanguage): Boolean {
        return when (lang) {
            BrainLanguage.BANGLA -> true
            BrainLanguage.ENGLISH -> false
            BrainLanguage.BILINGUAL -> {
                if (TextMatcher.containsBanglaScript(raw)) return true
                val words = normalized.split(Regex("[\\s,!.?]+")).filter { it.isNotBlank() }
                words.any { it in banglishMarkers }
            }
        }
    }

    private fun banglaDisplayName(wake: String): String {
        return when (wake.lowercase(Locale.ROOT)) {
            "meo", "mio" -> "মিও"
            "aura" -> "অরা"
            "hinata" -> "হিনাতা"
            else -> wake
        }
    }

    private fun hearsWakeWord(normalized: String, wakeName: String): Boolean {
        val configured = wakeName.lowercase(Locale.ROOT).trim().ifEmpty { "meo" }
        val aliases = buildSet {
            add(configured)
            add("meo"); add("mio"); add("meow"); add("mew"); add("neo")
            add("মিও"); add("মেও"); add("ম্যাও")
            add("aura"); add("ora"); add("অরা"); add("ওরা")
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
            "meo", "mio", "meow", "mew", "neo", "মিও", "মেও", "ম্যাও", "aura", "ora", "অরা", "ওরা"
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

    private fun preserveCaseAfterWake(raw: String, wakeName: String): String {
        val lower = raw.lowercase(Locale.ROOT).trim()
        val strippedLower = stripWakePhrase(lower, wakeName)
        if (strippedLower.isEmpty()) return ""
        val idx = lower.lastIndexOf(strippedLower)
        return if (idx >= 0 && idx + strippedLower.length <= raw.trim().length) {
            raw.trim().substring(idx, idx + strippedLower.length).trim()
        } else {
            raw.trim()
        }
    }

    private fun extractTypePayload(cleanedLower: String, rawPreserved: String): String? {
        for (prefix in typePrefixes) {
            if (cleanedLower.startsWith(prefix)) {
                val idx = rawPreserved.lowercase(Locale.ROOT).indexOf(prefix)
                val payload = if (idx >= 0) {
                    rawPreserved.substring(idx + prefix.length).trim()
                } else {
                    cleanedLower.removePrefix(prefix).trim()
                }
                if (payload.isNotEmpty()) return payload
            }
        }
        return null
    }

    private fun extractTapTarget(cleanedLower: String, rawPreserved: String): String? {
        for (prefix in tapPrefixes) {
            if (cleanedLower.startsWith(prefix)) {
                val idx = rawPreserved.lowercase(Locale.ROOT).indexOf(prefix)
                val target = if (idx >= 0) {
                    rawPreserved.substring(idx + prefix.length).trim()
                } else {
                    cleanedLower.removePrefix(prefix).trim()
                }
                if (target.isNotEmpty()) return target
            }
        }
        return null
    }

    private fun extractCallTarget(cleaned: String): String? {
        for (prefix in callPrefixes) {
            if (cleaned.startsWith(prefix)) {
                val target = cleaned.removePrefix(prefix).trim()
                if (target.isNotEmpty()) return target
            }
        }
        for (suffix in callSuffixes) {
            if (cleaned.endsWith(suffix)) {
                val target = cleaned.removeSuffix(suffix).trim()
                if (target.isNotEmpty()) return target
            }
        }
        return null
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

    private fun matchesAnyPhrase(text: String, phrases: List<String>): Boolean {
        val clean = text.trimEnd('?', '.', '!', ' ')
        return phrases.any { p -> clean == p || clean.contains(p) }
    }

    private fun matchesAnyWord(text: String, wordsList: List<String>): Boolean {
        val tokens = text.split(Regex("[\\s,!.?]+")).filter { it.isNotBlank() }
        return tokens.any { t -> t in wordsList } || wordsList.any { text.trim() == it }
    }

    private fun matchCandidateSelection(
        normalized: String,
        candidates: List<ContactCandidate>
    ): ContactCandidate? {
        if (candidates.isEmpty()) return null

        val ordinalMap = mapOf(
            "1" to 0, "one" to 0, "first" to 0, "প্রথম" to 0,
            "2" to 1, "two" to 1, "second" to 1, "দ্বিতীয়" to 1,
            "3" to 2, "three" to 2, "third" to 2, "তৃতীয়" to 2,
            "4" to 3, "four" to 3, "fourth" to 3,
            "5" to 4, "five" to 4, "fifth" to 4
        )
        val tokens = normalized.split(Regex("[\\s,!.?]+")).filter { it.isNotBlank() }
        for (token in tokens) {
            val idx = ordinalMap[token]
            if (idx != null && idx in candidates.indices) return candidates[idx]
        }

        val spokenDigits = normalized.filter { it.isDigit() }
        if (spokenDigits.length >= 3) {
            val byDigits = candidates.firstOrNull { c ->
                val numDigits = c.phoneNumber.filter { it.isDigit() }
                numDigits.contains(spokenDigits) || numDigits.endsWith(spokenDigits)
            }
            if (byDigits != null) return byDigits
        }

        val queryNorm = TextMatcher.normalizeLatinOrBangla(normalized)
        val directName = candidates.firstOrNull {
            val cn = TextMatcher.normalizeLatinOrBangla(it.displayName)
            cn.contains(queryNorm) || queryNorm.contains(cn)
        }
        if (directName != null) return directName

        return candidates.minByOrNull {
            TextMatcher.levenshtein(queryNorm, TextMatcher.normalizeLatinOrBangla(it.displayName))
        }?.takeIf {
            TextMatcher.levenshtein(queryNorm, TextMatcher.normalizeLatinOrBangla(it.displayName)) <= 3
        }
    }

    private fun capitalizeWake(wake: String): String {
        return wake.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    private fun launchFallbackDirectly(packageName: String): Boolean {
        val intent = appContext.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun placeCallFallback(phoneNumber: String): Boolean {
        val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleaned.isEmpty()) return false
        val hasCallPerm = appContext.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:$cleaned")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun findAllMatchingContacts(spoken: String): List<ContactCandidate> {
        if (appContext.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val query = TextMatcher.normalizeLatinOrBangla(spoken)
        if (query.isEmpty()) return emptyList()

        val cursor = appContext.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            null,
            null,
            "${Phone.DISPLAY_NAME} ASC"
        ) ?: return emptyList()

        val scored = mutableListOf<Pair<ContactCandidate, Int>>()
        val seenKeys = HashSet<String>()

        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(0)?.trim() ?: continue
                val num = it.getString(1)?.trim() ?: continue
                val normDigits = num.filter { ch -> ch.isDigit() || ch == '+' }
                if (normDigits.isEmpty()) continue
                val dedupKey = "${name.lowercase(Locale.ROOT)}|$normDigits"
                if (!seenKeys.add(dedupKey)) continue

                val normName = TextMatcher.normalizeLatinOrBangla(name)
                val nameTokens = normName.split(' ').filter { t -> t.isNotBlank() }
                val score = when {
                    normName == query -> 0
                    normName.startsWith(query) || nameTokens.any { t -> t == query } -> 1
                    normName.contains(query) || query.contains(normName) -> 2
                    else -> {
                        val d = minOf(
                            TextMatcher.levenshtein(query, normName),
                            nameTokens.minOfOrNull { t -> TextMatcher.levenshtein(query, t) } ?: 99
                        )
                        if (d <= 2) 3 + d else 999
                    }
                }
                if (score < 999) {
                    scored.add(ContactCandidate(displayName = name, phoneNumber = num) to score)
                }
            }
        }
        return scored.sortedBy { it.second }.map { it.first }.take(6)
    }
}
