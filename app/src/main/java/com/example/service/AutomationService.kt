package com.example.service

import android.accessibilityservice.AccessibilityService
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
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

/**
 * Accessibility service & Floating Claymorphic Cute Anime Girl Overlay.
 * Handles screen locking, launching allowed APKs, smooth typing, Send clicking,
 * and displaying the selected claymorphic anime companion (Choice 1..3).
 */
class AutomationService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutomationService? = null
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var typingJob: Job? = null

    private lateinit var windowManager: WindowManager
    private var rootOverlay: LinearLayout? = null
    private var avatarView: ImageView? = null
    private var glowRingView: View? = null
    private var titleTextView: TextView? = null
    private var statusTextView: TextView? = null
    private var pulseAnimator: ObjectAnimator? = null
    private var currentCharId: Int = -1

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        buildClaymorphicOverlay()

        val coordinator = AuraRuntimeCoordinator.getInstance(applicationContext)
        coordinator.updateServiceStatus { it.copy(accessibilityConnected = true) }
        coordinator.refreshOverlayAppearance()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildClaymorphicOverlay() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(16), dp(10))
            elevation = dp(14).toFloat()
            visibility = View.GONE
        }

        val avatarFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply {
                marginEnd = dp(10)
            }
        }

        val ring = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER)
        }

        val avatar = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER)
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
            textSize = 13f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(0xFF231D3A.toInt())
            maxLines = 1
        }

        val statusView = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF564D75.toInt())
            maxWidth = dp(200)
            maxLines = 2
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
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(14)
            y = dp(52)
        }

        runCatching {
            windowManager.addView(container, params)
            rootOverlay = container
            avatarView = avatar
            glowRingView = ring
            titleTextView = titleView
            statusTextView = statusView
        }
    }

    fun updateOverlay(
        character: AuraCharacter,
        wakeName: String,
        message: String,
        mode: AssistantMode,
        keepVisibleWhenSleeping: Boolean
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

            val clayBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(character.overlayBgArgb)
                setStroke(dp(2), Color.WHITE)
            }
            container.background = clayBg

            val ringDrawable = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), character.overlayAccentArgb)
            }
            glowRingView?.background = ringDrawable

            val niceName = wakeName.replaceFirstChar { it.uppercase() }
            titleTextView?.text = "$niceName • ${mode.labelEn}"
            titleTextView?.setTextColor(0xFF231D3A.toInt())
            statusTextView?.text = message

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
            val sx = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.09f)
            val sy = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.09f)
            val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 0.45f, 1f)
            pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(ring, sx, sy, alpha).apply {
                duration = 1100L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
            }
        }
        pulseAnimator?.duration = if (isAlive) 950L else 2200L
        if (pulseAnimator?.isStarted != true) {
            pulseAnimator?.start()
        } else if (pulseAnimator?.isPaused == true) {
            pulseAnimator?.resume()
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

            // Smooth fast typing via Coroutines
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
