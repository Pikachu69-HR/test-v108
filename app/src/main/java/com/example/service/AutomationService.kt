package com.example.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.example.data.AssistantMode
import com.example.data.AuraCharacter
import com.example.data.CharacterEmotion
import com.example.data.ScreenContext
import com.example.ui.character.LiveAnimeOverlayView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

/**
 * Accessibility service & Live 3D Transparent Anime Girl Floating Overlay.
 * Provides accurate cross-app screen reading & understanding, WhatsApp/Telegram searchbar
 * automation, contact chat launching, smooth typing, and voice-driven screen navigation.
 */
class AutomationService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutomationService? = null

        private val WHATSAPP_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")
        private val TELEGRAM_PACKAGES = listOf(
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thunderdog.challegram"
        )
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var typingJob: Job? = null

    @Volatile
    private var lastForegroundPackage: String = ""

    private lateinit var windowManager: WindowManager
    private var overlayParams: WindowManager.LayoutParams? = null
    private var rootOverlay: LinearLayout? = null
    private var liveCharacterView: LiveAnimeOverlayView? = null
    private var speechBubbleContainer: LinearLayout? = null
    private var titleTextView: TextView? = null
    private var statusTextView: TextView? = null

    private var lastBaseEmotion: CharacterEmotion = CharacterEmotion.SLEEPING

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        buildTransparentLiveOverlay()

        val coordinator = AuraRuntimeCoordinator.getInstance(applicationContext)
        coordinator.updateServiceStatus { it.copy(accessibilityConnected = true) }
        coordinator.refreshOverlayAppearance()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun buildTransparentLiveOverlay() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
        }

        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            elevation = dp(8).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(4)
            }
        }

        val titleView = TextView(this).apply {
            textSize = 12f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(0xFF1E1736.toInt())
            maxLines = 1
        }

        val statusView = TextView(this).apply {
            textSize = 11.5f
            setTextColor(0xFF3E355B.toInt())
            maxWidth = dp(185)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }

        bubble.addView(titleView)
        bubble.addView(statusView)

        val charView = LiveAnimeOverlayView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(98), dp(120))
            setBackgroundColor(Color.TRANSPARENT)
        }

        root.addView(bubble)
        root.addView(charView)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(10)
            y = dp(64)
        }

        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        root.setOnTouchListener { _, event ->
            val lp = overlayParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (touchStartX - event.rawX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    lp.x = (startX + dx).coerceAtLeast(0)
                    lp.y = (startY + dy).coerceAtLeast(0)
                    runCatching { windowManager.updateViewLayout(root, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val coordinator = AuraRuntimeCoordinator.getInstance(applicationContext)
                        serviceScope.launch {
                            if (coordinator.brain.snapshot.value.mode == AssistantMode.SLEEP) {
                                coordinator.brain.wakeManually()
                            } else {
                                coordinator.brain.sleepManually()
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(root, params)
            overlayParams = params
            rootOverlay = root
            liveCharacterView = charView
            speechBubbleContainer = bubble
            titleTextView = titleView
            statusTextView = statusView
        }
    }

    fun updateMouthLipSync(
        mouthLevel: Float,
        isSpeaking: Boolean,
        baseEmotion: CharacterEmotion = lastBaseEmotion
    ) {
        val charView = liveCharacterView ?: return
        lastBaseEmotion = baseEmotion
        charView.targetMouthOpen = mouthLevel
        charView.isSpeaking = isSpeaking
        charView.emotion = baseEmotion
    }

    fun updateLiveMicAndEmotion(
        micLevel: Float,
        emotion: CharacterEmotion,
        isSpeaking: Boolean
    ) {
        val charView = liveCharacterView ?: return
        charView.micLevel = micLevel
        charView.isSpeaking = isSpeaking
        charView.emotion = emotion
    }

    fun updateOverlay(
        character: AuraCharacter,
        wakeName: String,
        message: String,
        mode: AssistantMode,
        emotion: CharacterEmotion,
        keepVisibleWhenSleeping: Boolean,
        opacity: Float = 0.80f,
        clickThrough: Boolean = false
    ) {
        serviceScope.launch {
            val container = rootOverlay ?: return@launch
            if (mode == AssistantMode.SLEEP && !keepVisibleWhenSleeping) {
                container.visibility = View.GONE
                liveCharacterView?.stopLoop()
                return@launch
            }

            lastBaseEmotion = emotion
            liveCharacterView?.apply {
                this.character = character
                this.emotion = emotion
                this.alpha = if (mode == AssistantMode.SLEEP) {
                    (opacity * 0.92f).coerceIn(0.45f, 1f)
                } else {
                    opacity.coerceIn(0.45f, 1f)
                }
                startLoop()
            }

            val lp = overlayParams
            if (lp != null) {
                val targetFlags = if (clickThrough) {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                }
                if (lp.flags != targetFlags) {
                    lp.flags = targetFlags
                    runCatching { windowManager.updateViewLayout(container, lp) }
                }
            }

            val bubbleAlpha = (opacity.coerceIn(0.30f, 0.94f) * 230).toInt()
            val rgb = character.overlayBgRgb
            val bubbleBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.argb(bubbleAlpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb)))
                setStroke(dp(1), Color.argb(210, 255, 255, 255))
            }
            speechBubbleContainer?.background = bubbleBg

            val niceName = wakeName.replaceFirstChar { it.uppercase() }
            if (mode == AssistantMode.SLEEP) {
                titleTextView?.text = "$niceName • Zzz"
                statusTextView?.text = "Call '$niceName' or tap"
            } else {
                titleTextView?.text = "$niceName • ${emotion.displayLabel}"
                statusTextView?.text = message
            }

            container.visibility = View.VISIBLE
        }
    }

    fun hideOverlay() {
        serviceScope.launch {
            rootOverlay?.visibility = View.GONE
            liveCharacterView?.stopLoop()
        }
    }

    /**
     * Resolves the real active foreground application window, skipping Meo's floating overlay,
     * system bars, and soft keyboard windows.
     */
    private fun getBestApplicationRoot(): AccessibilityNodeInfo? {
        val active = runCatching { rootInActiveWindow }.getOrNull()
        if (active != null && !isIgnoredPackage(active.packageName?.toString())) {
            return active
        }

        val appWindows = runCatching { windows }.getOrNull().orEmpty()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }

        // Prefer focused or active application window outside Meo / SystemUI
        val preferred = appWindows
            .sortedByDescending { (if (it.isFocused) 4 else 0) + (if (it.isActive) 2 else 0) }
            .mapNotNull { runCatching { it.root }.getOrNull() }
            .firstOrNull { !isIgnoredPackage(it.packageName?.toString()) }

        return preferred ?: active ?: appWindows.firstOrNull()?.root
    }

    private fun isIgnoredPackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return true
        return pkg == "com.android.systemui" ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("gboard", ignoreCase = true)
    }

    fun getCurrentForegroundPackage(): String {
        val rootPkg = getBestApplicationRoot()?.packageName?.toString().orEmpty()
        return rootPkg.ifBlank { lastForegroundPackage }
    }

    fun extractScreenUnderstanding(): ScreenContext {
        val root = getBestApplicationRoot() ?: return ScreenContext()
        val pkg = root.packageName?.toString()?.takeIf { it.isNotBlank() } ?: lastForegroundPackage
        val appName = resolveReadableAppName(pkg)

        val collected = LinkedHashSet<String>()
        var hasSearch = false
        var hasChatInput = false
        var hasScroll = false

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 28) return
            if (!node.isVisibleToUser) return

            val cls = node.className?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val resId = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim().orEmpty()
            } else ""

            if (node.isScrollable || cls.contains("recyclerview") || cls.contains("listview")) {
                hasScroll = true
            }

            if (node.isEditable || cls.contains("edittext")) {
                val combined = "$resId $hint $desc".lowercase(Locale.ROOT)
                if (combined.contains("search") || combined.contains("খুঁজ") || combined.contains("সার্চ") || combined.contains("query")) {
                    hasSearch = true
                } else {
                    hasChatInput = true
                }
            } else if (resId.contains("search") || desc.equals("Search", ignoreCase = true)) {
                hasSearch = true
            }

            if (collected.size < 36) {
                if (txt.length >= 2 && txt != hint && !isNoisyUiToken(txt)) {
                    collected.add(txt)
                } else if (desc.length >= 2 && !isNoisyUiToken(desc)) {
                    collected.add(desc)
                }
            }

            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }

        walk(root, 0)

        return ScreenContext(
            packageName = pkg,
            appName = appName,
            isSearchBarOpen = hasSearch,
            isChatInputOpen = hasChatInput,
            hasScrollableList = hasScroll,
            visibleItems = collected.toList()
        )
    }

    fun extractScreenSummary(): String {
        return extractScreenUnderstanding().summaryText.take(900)
    }

    private fun isNoisyUiToken(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.length <= 1) return true
        if (trimmed.equals("Navigate up", ignoreCase = true)) return true
        return false
    }

    private fun resolveReadableAppName(pkg: String): String {
        if (pkg.isBlank()) return ""
        return when (pkg) {
            "com.whatsapp" -> "WhatsApp"
            "com.whatsapp.w4b" -> "WhatsApp Business"
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram" -> "Telegram"
            "com.google.android.apps.messaging" -> "Messages"
            "com.android.chrome" -> "Chrome"
            "com.google.android.youtube" -> "YouTube"
            else -> runCatching {
                val info = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(info).toString()
            }.getOrElse { pkg.substringAfterLast('.') }
        }
    }

    /**
     * Searches for a contact name or phone number inside WhatsApp, Telegram, or the current active app's searchbar.
     */
    suspend fun searchInAppOrScreen(query: String, targetPackage: String?): Boolean = withContext(Dispatchers.Main.immediate) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext false

        val resolvedPkg = resolveTargetPackageVariant(targetPackage)
        if (resolvedPkg != null) {
            val currentPkg = getCurrentForegroundPackage()
            if (!packagesBelongToSameFamily(currentPkg, resolvedPkg)) {
                val launched = openPackage(resolvedPkg, resolveReadableAppName(resolvedPkg))
                if (!launched) return@withContext false
                // Wait cleanly up to 2.2s for the app window to appear on screen
                repeat(12) {
                    delay(180L)
                    if (packagesBelongToSameFamily(getCurrentForegroundPackage(), resolvedPkg)) {
                        return@repeat
                    }
                }
                delay(220L)
            }
        }

        var root = getBestApplicationRoot() ?: return@withContext false
        var searchField = findSearchEditText(root)

        if (searchField == null) {
            val searchTrigger = findSearchButtonNode(root)
            if (searchTrigger != null) {
                searchTrigger.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                repeat(7) {
                    delay(160L)
                    root = getBestApplicationRoot() ?: return@repeat
                    searchField = findSearchEditText(root)
                    if (searchField != null) return@repeat
                }
            }
        }

        val targetField = searchField ?: findAnyEditableField(root) ?: return@withContext false
        targetField.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        delay(80L)
        targetField.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        delay(60L)
        setNodeTextReliable(targetField, cleanQuery)
    }

    /**
     * Taps a visible item / chat / search result on screen by name or "first" ordinal.
     */
    suspend fun clickMatchingScreenItem(query: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val root = getBestApplicationRoot() ?: return@withContext false
        val clean = query.trim().lowercase(Locale.ROOT)
        val wantFirst = clean in listOf("first", "first result", "first one", "1", "প্রথম", "প্রথমটা")

        if (wantFirst) {
            val listNode = findNode(root) {
                val cls = it.className?.toString()?.lowercase(Locale.ROOT).orEmpty()
                (cls.contains("recyclerview") || cls.contains("listview")) && it.childCount > 0
            }
            if (listNode != null) {
                for (i in 0 until listNode.childCount) {
                    val child = listNode.getChild(i) ?: continue
                    val clickable = findClickableAncestorOrSelf(child)
                    if (clickable != null && !isSearchOrEditNode(clickable)) {
                        if (clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@withContext true
                    }
                }
            }
        }

        val matchNode = findNode(root) { node ->
            if (!node.isVisibleToUser || isSearchOrEditNode(node)) return@findNode false
            val txt = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            (txt.isNotEmpty() && txt.contains(clean)) || (desc.isNotEmpty() && desc.contains(clean))
        } ?: return@withContext false

        val clickable = findClickableAncestorOrSelf(matchNode) ?: return@withContext false
        clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun resolveTargetPackageVariant(requested: String?): String? {
        if (requested.isNullOrBlank()) return null
        val candidates = when {
            requested in WHATSAPP_PACKAGES -> WHATSAPP_PACKAGES
            requested in TELEGRAM_PACKAGES -> TELEGRAM_PACKAGES
            else -> listOf(requested)
        }
        return candidates.firstOrNull { pkg ->
            packageManager.getLaunchIntentForPackage(pkg) != null
        } ?: requested
    }

    private fun packagesBelongToSameFamily(a: String, b: String): Boolean {
        if (a.equals(b, ignoreCase = true)) return true
        if (a in WHATSAPP_PACKAGES && b in WHATSAPP_PACKAGES) return true
        if (a in TELEGRAM_PACKAGES && b in TELEGRAM_PACKAGES) return true
        return false
    }

    private fun findSearchEditText(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && isEditableNode(focused)) {
            val meta = nodeMetaLower(focused)
            if (meta.contains("search") || meta.contains("খুঁজ") || meta.contains("সার্চ") || meta.contains("query")) {
                return focused
            }
        }
        return findNode(root) { node ->
            if (!node.isVisibleToUser || !isEditableNode(node)) return@findNode false
            val meta = nodeMetaLower(node)
            meta.contains("search") || meta.contains("ask meta ai") || meta.contains("খুঁজ") || meta.contains("সার্চ") || meta.contains("query")
        }
    }

    private fun findSearchButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val hit = findNode(root) { node ->
            if (!node.isVisibleToUser) return@findNode false
            val resId = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val txt = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            resId.contains("menuitem_search") ||
                resId.contains("menu_search") ||
                resId.endsWith(":id/search") ||
                resId.contains("search_bar") ||
                resId.contains("search_btn") ||
                resId.contains("action_search") ||
                desc == "search" ||
                desc.contains("ask meta ai or search") ||
                desc.contains("খুঁজুন") ||
                desc.contains("সার্চ") ||
                txt == "search" ||
                txt.contains("ask meta ai or search")
        } ?: return null
        return findClickableAncestorOrSelf(hit) ?: hit
    }

    private fun findAnyEditableField(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { isEditableNode(it) }
            ?: findNode(root) { it.isVisibleToUser && isEditableNode(it) }
    }

    private fun isEditableNode(node: AccessibilityNodeInfo): Boolean {
        return node.isEditable || node.className?.toString()?.contains("EditText", ignoreCase = true) == true
    }

    private fun isSearchOrEditNode(node: AccessibilityNodeInfo): Boolean {
        if (isEditableNode(node)) return true
        val meta = nodeMetaLower(node)
        return meta.contains("search_src_text") || meta.contains("menuitem_search")
    }

    private fun nodeMetaLower(node: AccessibilityNodeInfo): String {
        val resId = node.viewIdResourceName.orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString().orEmpty() else ""
        return "$resId $desc $hint".lowercase(Locale.ROOT)
    }

    private fun findClickableAncestorOrSelf(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = start
        var hops = 0
        while (cur != null && hops < 6) {
            if (cur.isClickable) return cur
            cur = cur.parent
            hops++
        }
        return null
    }

    private suspend fun setNodeTextReliable(field: AccessibilityNodeInfo, text: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val setOk = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        delay(120L)
        field.refresh()
        val after = field.text?.toString().orEmpty()
        if (after == text || (setOk && text.isEmpty())) return true

        // Fallback via Clipboard + ACTION_PASTE (essential for custom Telegram EditTextBoldCursor)
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("MeoInput", text))
            if (after.isNotEmpty()) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, after.length)
                }
                field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            }
            val pasteOk = field.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            if (pasteOk) return true
        }
        return setOk
    }

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun performGlobalNavigation(action: Int): Boolean {
        return runCatching { performGlobalAction(action) }.getOrDefault(false)
    }

    fun scrollActiveScreen(forward: Boolean): Boolean {
        val root = getBestApplicationRoot() ?: return false
        val scrollable = findNode(root) { it.isVisibleToUser && it.isScrollable } ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return scrollable.performAction(action)
    }

    fun openPackage(packageName: String, displayName: String): Boolean {
        val resolvedPkg = resolveTargetPackageVariant(packageName) ?: packageName
        val intent = packageManager.getLaunchIntentForPackage(resolvedPkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openWhatsAppChat(digitsOnlyNumber: String): Boolean {
        val waPkg = resolveTargetPackageVariant("com.whatsapp") ?: "com.whatsapp"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digitsOnlyNumber"))
            .setPackage(waPkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun placePhoneCall(phoneNumber: String): Boolean {
        val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleaned.isEmpty()) return false
        val hasCallPerm = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:$cleaned")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun readFocusedInputText(): String {
        val root = getBestApplicationRoot() ?: return ""
        val field = findComposeInputField(root) ?: findAnyEditableField(root) ?: return ""
        val txt = field.text?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) field.hintText?.toString()?.trim().orEmpty() else ""
        return if (txt.isNotEmpty() && txt != hint) txt else ""
    }

    private fun findComposeInputField(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findNode(root) { node ->
            if (!node.isVisibleToUser || !isEditableNode(node)) return@findNode false
            val meta = nodeMetaLower(node)
            meta.contains("entry") || meta.contains("message") || meta.contains("compose") ||
                meta.contains("type a message") || meta.contains("caption") || meta.contains("মেসেজ")
        }
    }

    fun typeTextSmoothly(text: String) {
        typingJob?.cancel()
        typingJob = serviceScope.launch {
            val root = getBestApplicationRoot() ?: return@launch
            val field = findComposeInputField(root) ?: findAnyEditableField(root) ?: return@launch

            field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            delay(50L)
            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

            if (text.isEmpty()) {
                setNodeTextReliable(field, "")
                return@launch
            }

            if (text.length <= 24) {
                val step = 2
                var i = step
                while (i < text.length) {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text.take(i))
                    }
                    field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    delay(22L)
                    i += step
                }
            }
            setNodeTextReliable(field, text)
        }
    }

    fun clickSend(): Boolean {
        val root = getBestApplicationRoot() ?: return false
        var node = findNode(root) {
            if (!it.isVisibleToUser) return@findNode false
            val resId = it.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val desc = it.contentDescription?.toString()?.trim().orEmpty()
            val txt = it.text?.toString()?.trim().orEmpty()
            resId.endsWith(":id/send") ||
                resId.endsWith(":id/send_button") ||
                resId.contains("chat_send") ||
                desc.equals("Send", ignoreCase = true) ||
                txt.equals("Send", ignoreCase = true) ||
                desc.contains("পাঠান")
        }
        while (node != null && !node.isClickable) {
            node = node.parent
        }
        return node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun findNode(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            findNode(node.getChild(i), predicate)?.let { return it }
        }
        return null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!isIgnoredPackage(pkg) && pkg != packageName) {
            lastForegroundPackage = pkg.orEmpty()
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        liveCharacterView?.stopLoop()
        typingJob?.cancel()
        rootOverlay?.let { runCatching { windowManager.removeView(it) } }
        AuraRuntimeCoordinator.getInstance(applicationContext)
            .updateServiceStatus { it.copy(accessibilityConnected = false) }
        serviceScope.cancel()
        super.onDestroy()
    }
}
