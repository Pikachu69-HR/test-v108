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
import com.example.data.CharacterEmotion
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
    val emotion: CharacterEmotion = CharacterEmotion.SLEEPING,
    val emotionToneLabel: String = "Sleepy • Resting",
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
    fun showOverlay(message: String, mode: AssistantMode, emotion: CharacterEmotion)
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
 * Pure Bilingual Local AI Brain:
 * - Replies in pure Bengali Unicode (বাংলা) when spoken to in Bangla/Banglish or Bangla-Only mode.
 * - Replies in clean natural English when spoken to in English or English-Only mode.
 * - Never mixes Romanized Banglish into an English TTS voice!
 * - Drives live 3D character emotions (Sleeping, Awake, Listening, Speaking, Happy, Thinking, Shy/Alert).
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

    private val wakePrefixes = listOf("hey ", "hi ", "hello ", "ok ", "এই ", "হেই ", "ওহে ", "হ্যালো ", "sun ", "shuno ", "শুনো ")

    private val banglishMarkers = listOf(
        "kemon", "achen", "acho", "ami", "apnar", "koro", "kholo", "ghumao",
        "shuno", "bolo", "pathao", "batil", "shesh", "baje", "koyta", "lekha", "poro", "tala"
    )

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
        "স্ক্রিন পড়ো", "স্ক্রিন পড়ো", "লেখা পড়ো", "লেখা পড়ো", "লেখা বোঝো", "স্ক্রিনে কি লেখা",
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

    suspend fun enterSleepListeningMode() = mutex.withLock {
        val config = configProvider()
        val niceName = capitalizeWake(config.wakeName)
        draftBuilder.clear()
        targetChatName = ""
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

        // Cycle cute interactive moods when already awake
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
        val replyInBangla = shouldReplyInPureBangla(raw, normalized, config.brainLanguage)
        val detectedLang = if (TextMatcher.containsBanglaScript(raw)) "bn-BD" else "en-US"
        val currentMode = _snapshot.value.mode

        // 1. SLEEP mode: listen continuously until owner calls wake name
        if (currentMode == AssistantMode.SLEEP) {
            if (!hearsWakeWord(normalized, config.wakeName)) return@withLock

            val now = System.currentTimeMillis()
            if (now - lastWakeTimestampMs < 1800L) return@withLock

            if (config.requireOwnerVoice && !isOwnerVerified) {
                val deniedMsg = if (replyInBangla) {
                    "মালিকের কণ্ঠস্বর মেলেনি।"
                } else {
                    "Owner voiceprint mismatch. Access locked."
                }
                recordAndEmit(
                    raw = raw,
                    lang = detectedLang,
                    intent = "VOICEPRINT_DENIED",
                    response = deniedMsg,
                    confidence = 0.88f,
                    ownerVerified = false,
                    newMode = AssistantMode.SLEEP,
                    emotion = CharacterEmotion.SHY_ALERT
                )
                actionBridge?.showOverlay(deniedMsg, AssistantMode.SLEEP, CharacterEmotion.SHY_ALERT)
                if (config.voiceReplyEnabled) actionBridge?.speak(deniedMsg)
                return@withLock
            }

            lastWakeTimestampMs = now
            lastActivityMs = now
            val trailingCommand = stripWakePhrase(normalized, config.wakeName)
            if (trailingCommand.isNotBlank()) {
                _snapshot.value = _snapshot.value.copy(mode = AssistantMode.AWAKE, emotion = CharacterEmotion.HAPPY)
                handleAwakeCommand(trailingCommand, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            } else {
                val niceName = capitalizeWake(config.wakeName)
                val banglaName = banglaDisplayName(niceName)
                val greet = if (replyInBangla) {
                    "কেমন আছেন মাস্টার? আমি $banglaName, আমি রেডি আপনার কমান্ড মানার জন্য।"
                } else {
                    "Hello Master! I'm $niceName, and I'm ready for your command."
                }
                respond(
                    raw = raw,
                    lang = detectedLang,
                    intent = "WAKE_GREETING",
                    msg = greet,
                    confidence = 0.99f,
                    ownerVerified = isOwnerVerified,
                    newMode = AssistantMode.AWAKE,
                    emotion = CharacterEmotion.HAPPY,
                    config = config
                )
            }
            return@withLock
        }

        // 2. Active modes: enforce owner voiceprint if enabled
        if (config.requireOwnerVoice && !isOwnerVerified) {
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
            AssistantMode.SLEEP -> Unit
        }
    }

    suspend fun tickInactivity() = mutex.withLock {
        val mode = _snapshot.value.mode
        if (mode == AssistantMode.SLEEP) return@withLock
        val limitMs = if (mode == AssistantMode.AWAKE) 28_000L else 120_000L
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
        respond(
            raw = "(Manual Wake)",
            lang = config.brainLanguage.code,
            intent = "MANUAL_WAKE",
            msg = greet,
            confidence = 1f,
            ownerVerified = true,
            newMode = AssistantMode.AWAKE,
            emotion = CharacterEmotion.HAPPY,
            config = config
        )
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

        when {
            TextMatcher.fuzzyMatchesKeyword(cleaned, sleepKeywords) -> {
                val msg = if (replyInBangla) {
                    "আচ্ছা মাস্টার, আমি ঘুমাচ্ছি। ডাকলেই আবার চলে আসব।"
                } else {
                    "Okay Master, going to sleep now. Call me anytime."
                }
                goToSleep(msg, speakGoodbye = config.voiceReplyEnabled)
            }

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

            TextMatcher.fuzzyMatchesKeyword(cleaned, readScreenKeywords) -> {
                handleUnderstandScreenText(raw, detectedLang, replyInBangla, config, isOwnerVerified)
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

            extractAppTarget(cleaned) != null -> {
                val appQuery = extractAppTarget(cleaned)!!
                handleOpenApp(appQuery, raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            extractMessageTarget(cleaned) != null -> {
                val contactQuery = extractMessageTarget(cleaned)!!
                handleStartMessage(contactQuery, raw, detectedLang, replyInBangla, config, isOwnerVerified)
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
                    "মাস্টার, আপনি বলতে পারেন: হোয়াটসঅ্যাপ খোলো, স্ক্রিন পড়ো, ফোন লক করো, ব্যাটারি কত, অথবা ঘুমাও।"
                } else {
                    "Master, you can say: open WhatsApp, read screen, lock phone, battery level, or go to sleep."
                }
                respond(raw, detectedLang, "HELP", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
            }

            else -> {
                val directAppMatch = findBestControlledApp(cleaned, config.controlledApps)
                if (directAppMatch != null && directAppMatch.second <= 1) {
                    handleOpenApp(cleaned, raw, detectedLang, replyInBangla, config, isOwnerVerified)
                } else {
                    val msg = if (replyInBangla) {
                        "মাস্টার, আমি কথাটি ঠিক বুঝতে পারিনি: \"$raw\"।"
                    } else {
                        "Master, I didn't quite catch that: \"$raw\"."
                    }
                    respond(raw, detectedLang, "UNKNOWN", msg, 0.35f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
                }
            }
        }
    }

    private suspend fun handleUnderstandScreenText(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        val extracted = actionBridge?.extractVisibleScreenText()?.trim().orEmpty()
        if (extracted.isEmpty()) {
            val msg = if (replyInBangla) {
                "মাস্টার, স্ক্রিনের লেখা পড়তে অ্যাক্সেসিবিলিটি সেবা চালু করুন।"
            } else {
                "Master, please enable Accessibility service so I can read the screen."
            }
            respond(raw, detectedLang, "UNDERSTAND_SCREEN_EMPTY", msg, 0.85f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
            return
        }
        val cleanPreview = extracted.take(240)
        _snapshot.value = _snapshot.value.copy(lastUnderstoodScreenText = extracted)
        val msg = if (replyInBangla) {
            "স্ক্রিনে লেখা আছে: $cleanPreview"
        } else {
            "Here is what I see on your screen: $cleanPreview"
        }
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
        val allowed = config.controlledApps
        if (allowed.isEmpty()) {
            val msg = if (replyInBangla) {
                "মাস্টার, আগে অ্যাপ কন্ট্রোল থেকে অনুমোদিত অ্যাপ যোগ করুন।"
            } else {
                "Master, please add allowed apps in APK Control first."
            }
            respond(raw, detectedLang, "OPEN_APP_NONE_ALLOWED", msg, 0.90f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.SHY_ALERT, config)
            return
        }

        val match = findBestControlledApp(spokenApp, allowed)
        if (match == null || match.second > 3) {
            val msg = if (replyInBangla) {
                "মাস্টার, '$spokenApp' আপনার অনুমোদিত তালিকায় নেই।"
            } else {
                "Master, '$spokenApp' is not in your controlled APK list."
            }
            respond(raw, detectedLang, "OPEN_APP_DENIED", msg, 0.65f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.SHY_ALERT, config)
            return
        }

        val targetApp = match.first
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
            if (replyInBangla) "${targetApp.displayName} খুলে দিয়েছি মাস্টার।" else "Opening ${targetApp.displayName}, Master."
        } else {
            if (replyInBangla) "${targetApp.displayName} ফোনে ইনস্টল করা নেই মাস্টার।" else "${targetApp.displayName} is not installed on this device, Master."
        }
        respond(raw, detectedLang, "OPEN_APP", msg, 0.97f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.HAPPY, config)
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
        val whatsappPkg = "com.whatsapp"
        val isWhatsAppAllowed = config.controlledApps.any { it.packageName == whatsappPkg }
        if (!isWhatsAppAllowed) {
            val msg = if (replyInBangla) {
                "মেসেজ পাঠাতে অ্যাপ কন্ট্রোলে হোয়াটসঅ্যাপ চালু করুন মাস্টার।"
            } else {
                "Please allow WhatsApp in APK Control to send messages, Master."
            }
            respond(raw, detectedLang, "MESSAGE_BLOCKED", msg, 0.90f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.SHY_ALERT, config)
            return
        }

        val contact = withContext(Dispatchers.IO) { findContactNumber(spokenContact) }
        if (contact == null) {
            val msg = if (replyInBangla) {
                "মাস্টার, '$spokenContact' নামের কোনো কন্ট্যাক্ট পাওয়া যায়নি।"
            } else {
                "Master, I couldn't find '$spokenContact' in your contacts."
            }
            respond(raw, detectedLang, "CONTACT_NOT_FOUND", msg, 0.70f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.THINKING, config)
            return
        }

        targetChatName = contact.first
        draftBuilder.clear()
        val digits = contact.second.filter { it.isDigit() }
        actionBridge?.openWhatsAppChat(digits)

        val msg = if (replyInBangla) {
            "${contact.first}-এর চ্যাট খোলা হয়েছে। মেসেজ বলুন, তারপর 'শেষ' বলুন।"
        } else {
            "Opened chat with ${contact.first}, Master. Speak your message, then say 'done'."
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
        when {
            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelComposition(raw, detectedLang, replyInBangla, config, isOwnerVerified)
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
                    "I've typed the message, Master. Say 'send' or 'cancel'."
                }
                respond(raw, detectedLang, "FINISH_DRAFT", msg, 0.97f, isOwnerVerified, AssistantMode.READY_TO_SEND, CharacterEmotion.HAPPY, config)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                val msg = if (replyInBangla) "আগে 'শেষ' বলুন মাস্টার, তারপর 'পাঠাও' বলবেন।" else "Say 'done' first, Master, then 'send'."
                respond(raw, detectedLang, "NEED_DONE_FIRST", msg, 0.9f, isOwnerVerified, AssistantMode.COMPOSING, CharacterEmotion.THINKING, config)
            }

            else -> {
                if (draftBuilder.isNotEmpty()) draftBuilder.append(' ')
                draftBuilder.append(raw)
                val msg = if (replyInBangla) "খসড়া: \"$draftBuilder\"" else "Draft: \"$draftBuilder\""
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
        when {
            TextMatcher.fuzzyMatchesKeyword(normalized, sendKeywords) -> {
                val sent = actionBridge?.clickSend() == true
                val msg = if (sent) {
                    draftBuilder.clear()
                    if (replyInBangla) "$targetChatName-কে মেসেজ পাঠানো হয়েছে মাস্টার!" else "Message sent to $targetChatName, Master!"
                } else {
                    if (replyInBangla) "সেন্ড বোতাম খুঁজে পাইনি মাস্টার।" else "I couldn't find the Send button, Master."
                }
                val nextMode = if (sent) AssistantMode.AWAKE else AssistantMode.READY_TO_SEND
                val emotion = if (sent) CharacterEmotion.HAPPY else CharacterEmotion.THINKING
                respond(raw, detectedLang, "SEND_MESSAGE", msg, 0.97f, isOwnerVerified, nextMode, emotion, config)
            }

            TextMatcher.fuzzyMatchesKeyword(normalized, cancelKeywords) -> {
                cancelComposition(raw, detectedLang, replyInBangla, config, isOwnerVerified)
            }

            else -> {
                val msg = if (replyInBangla) "'পাঠাও' অথবা 'বাতিল' বলুন মাস্টার।" else "Say 'send' or 'cancel', Master."
                respond(raw, detectedLang, "AWAIT_SEND_CONFIRM", msg, 0.85f, isOwnerVerified, AssistantMode.READY_TO_SEND, CharacterEmotion.LISTENING, config)
            }
        }
    }

    private fun cancelComposition(
        raw: String,
        detectedLang: String,
        replyInBangla: Boolean,
        config: AuraConfig,
        isOwnerVerified: Boolean
    ) {
        actionBridge?.typeMessage("")
        draftBuilder.clear()
        targetChatName = ""
        val msg = if (replyInBangla) "মেসেজ বাতিল করেছি মাস্টার।" else "Message cancelled, Master."
        respond(raw, detectedLang, "CANCEL_MESSAGE", msg, 0.95f, isOwnerVerified, AssistantMode.AWAKE, CharacterEmotion.IDLE_AWAKE, config)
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
            add("meo")
            add("mio")
            add("meow")
            add("mew")
            add("neo")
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
