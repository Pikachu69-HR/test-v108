package com.example.service

import android.accessibilityservice.AccessibilityService
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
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
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.data.AssistantMode
import com.example.data.AuraCharacter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Accessibility service & Transparent Claymorphic Anime Girl Floating Overlay.
 * Supports smooth dragging, tap-to-wake/sleep, configurable glass transparency,
 * screen text understanding, screen lock, APK launching, and smooth typing.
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
    private var avatarView: ImageView? = null
    private var glowRingView: View? = null
    private var textColumnView: LinearLayout? = null
    private var titleTextView: TextView? = null
    private var statusTextView: TextView? = null
    private var pulseAnimator: ObjectAnimator? = null
    private var currentCharId: Int = -1

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        buildTransparentClayOverlay()

        val coordinator = AuraRuntimeCoordinator.getInstance(applicationContext)
        coordinator.updateServiceStatus { it.copy(accessibilityConnected = true) }
        coordinator.refreshOverlayAppearance()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun buildTransparentClayOverlay() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(14), dp(8))
            elevation = dp(12).toFloat()
            visibility = View.GONE
        }

        val avatarFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply {
                marginEnd = dp(8)
            }
        }

        val ring = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER)
        }

        val avatar = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
        }

        avatarFrame.addView(ring)
        avatarFrame.addView(avatar)

        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val titleView = TextView(this).apply {
            textSize = 12.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(0xFF1F1936.toInt())
            maxLines = 1
        }

        val statusView = TextView(this).apply {
            textSize = 11.5f
            setTextColor(0xFF3E355B.toInt())
            maxWidth = dp(210)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }

        textColumn.addView(titleView)
        textColumn.addView(statusView)

        container.addView(avatarFrame)
        container.addView(textColumn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(14)
            y = dp(56)
        }

        // Smooth drag & tap-to-wake/sleep
        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        container.setOnTouchListener { _, event ->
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
                    runCatching { windowManager.updateViewLayout(container, lp) }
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
            windowManager.addView(container, params)
            overlayParams = params
            rootOverlay = container
            avatarView = avatar
            glowRingView = ring
            textColumnView = textColumn
            titleTextView = titleView
            statusTextView = statusView
        }
    }

    fun updateOverlay(
        character: AuraCharacter,
        wakeName: String,
        message: String,
        mode: AssistantMode,
        keepVisibleWhenSleeping: Boolean,
        opacity: Float = 0.76f,
        clickThrough: Boolean = false
    ) {
        serviceScope.launch {
            val container = rootOverlay ?: return@launch
            if (mode == AssistantMode.SLEEP && !keepVisibleWhenSleeping) {
                container.visibility = View.GONE
                pulseAnimator?.pause()
                return@launch
            }

            if (currentCharId != character.id) {
                avatarView?.setImageResource(character.avatarRes)
                currentCharId = character.id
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

            // Transparent frosted-clay look controlled by opacity
            val bgAlpha = (opacity.coerceIn(0.30f, 0.96f) * 255).toInt()
            val rgb = character.overlayBgRgb
            val transparentBgColor = Color.argb(bgAlpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb))
            val borderAlpha = ((opacity + 0.15f).coerceIn(0.45f, 0.98f) * 255).toInt()

            val clayBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(transparentBgColor)
                setStroke(dp(2), Color.argb(borderAlpha, 255, 255, 255))
            }
            container.background = clayBg
            container.alpha = if (mode == AssistantMode.SLEEP) 0.85f else 1f

            val ringDrawable = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), character.overlayAccentArgb)
            }
            glowRingView?.background = ringDrawable

            val niceName = wakeName.replaceFirstChar { it.uppercase() }
            if (mode == AssistantMode.SLEEP) {
                titleTextView?.text = "$niceName • Listening"
                statusTextView?.text = "Sleeping (tap or call '$niceName')"
            } else {
                titleTextView?.text = "$niceName • ${mode.labelEn}"
                statusTextView?.text = message
            }
            textColumnView?.visibility = View.VISIBLE

            container.visibility = View.VISIBLE
            ensurePulseAnimation(isAlive = mode != AssistantMode.SLEEP)
        }
    }

    fun hideOverlay() {
        serviceScope.launch {
            rootOverlay?.visibility = View.GONE
            pulseAnimator?.pause()
        }
    }

    private fun ensurePulseAnimation(isAlive: Boolean) {
        val ring = glowRingView ?: return
        if (pulseAnimator == null) {
            val sx = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.10f)
            val sy = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.10f)
            val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.42f, 1f)
            pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(ring, sx, sy, alpha).apply {
                duration = 1000L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
            }
        }
        pulseAnimator?.duration = if (isAlive) 850L else 2400L
        if (pulseAnimator?.isStarted != true) {
            pulseAnimator?.start()
        } else if (pulseAnimator?.isPaused == true) {
            pulseAnimator?.resume()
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

    fun typeTextSmoothly(text: String) {
        typingJob?.cancel()
        typingJob = serviceScope.launch {
            val root = rootInActiveWindow ?: return@launch
            val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
                ?: findNode(root) { it.isEditable }
                ?: return@launch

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
                delay(35L)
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
            it.contentDescription?.toString().equals("Send", ignoreCase = true) ||
                it.text?.toString().equals("Send", ignoreCase = true) ||
                it.contentDescription?.toString()?.contains("পাঠান") == true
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
        pulseAnimator?.cancel()
        typingJob?.cancel()
        rootOverlay?.let { runCatching { windowManager.removeView(it) } }
        AuraRuntimeCoordinator.getInstance(applicationContext)
            .updateServiceStatus { it.copy(accessibilityConnected = false) }
        serviceScope.cancel()
        super.onDestroy()
    }
}
