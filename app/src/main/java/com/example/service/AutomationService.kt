package com.example.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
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
import android.widget.LinearLayout
import android.widget.TextView
import com.example.data.AssistantMode
import com.example.data.AuraCharacter
import com.example.data.CharacterEmotion
import com.example.ui.character.LiveAnimeOverlayView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Accessibility service & Live 3D Transparent Anime Girl Floating Overlay.
 * Renders the animated 3D-shaded character directly on a transparent window
 * with real-time mouth lip-sync, eye blinking, hair sway, and emotion reactions.
 */
class AutomationService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutomationService? = null
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var typingJob: Job? = null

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

        // Translucent floating speech bubble (shown cleanly beside the 3D character when awake/speaking)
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

        // Full-body 3D Live Animated Character View (transparent background)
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

            // Frosted transparent speech bubble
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

    fun extractScreenSummary(): String {
        val root = rootInActiveWindow ?: return ""
        val collected = LinkedHashSet<String>()
        collectNodeText(root, collected, maxItems = 20)
        return collected.joinToString(". ").take(500)
    }

    private fun collectNodeText(
        node: AccessibilityNodeInfo?,
        out: MutableSet<String>,
        maxItems: Int
    ) {
        if (node == null || out.size >= maxItems) return
        val txt = node.text?.toString()?.trim()
        val desc = node.contentDescription?.toString()?.trim()
        if (!txt.isNullOrEmpty() && txt.length >= 2) {
            out.add(txt)
        } else if (!desc.isNullOrEmpty() && desc.length >= 2) {
            out.add(desc)
        }
        for (i in 0 until node.childCount) {
            if (out.size >= maxItems) break
            collectNodeText(node.getChild(i), out, maxItems)
        }
    }

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun openPackage(packageName: String, displayName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openWhatsAppChat(digitsOnlyNumber: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digitsOnlyNumber"))
            .setPackage("com.whatsapp")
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
        val root = rootInActiveWindow ?: return ""
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf {
            it.isEditable || it.className?.toString()?.contains("EditText", ignoreCase = true) == true
        } ?: findNode(root) {
            it.isEditable || it.className?.toString()?.contains("EditText", ignoreCase = true) == true
        } ?: return ""
        val txt = field.text?.toString()?.trim().orEmpty()
        val hint = field.hintText?.toString()?.trim().orEmpty()
        return if (txt.isNotEmpty() && txt != hint) txt else ""
    }

    fun typeTextSmoothly(text: String) {
        typingJob?.cancel()
        typingJob = serviceScope.launch {
            val root = rootInActiveWindow ?: return@launch
            val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf {
                it.isEditable || it.className?.toString()?.contains("EditText", ignoreCase = true) == true
            } ?: findNode(root) {
                it.isEditable || it.className?.toString()?.contains("EditText", ignoreCase = true) == true
            } ?: return@launch

            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (text.isEmpty()) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                return@launch
            }

            val step = if (text.length > 40) 3 else 1
            var i = step
            while (i <= text.length) {
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        text.take(minOf(i, text.length))
                    )
                }
                field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                delay(28L)
                if (i >= text.length) break
                i += step
            }
            val finalArgs = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, finalArgs)
        }
    }

    fun clickSend(): Boolean {
        val root = rootInActiveWindow ?: return false
        var node = findNode(root) {
            val resId = it.viewIdResourceName?.lowercase().orEmpty()
            val desc = it.contentDescription?.toString()?.trim().orEmpty()
            val txt = it.text?.toString()?.trim().orEmpty()
            resId.endsWith(":id/send") ||
                resId.endsWith(":id/send_button") ||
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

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
