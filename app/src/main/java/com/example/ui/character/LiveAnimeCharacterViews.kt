package com.example.ui.character

import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.AuraCharacter
import com.example.data.CharacterEmotion

/**
 * Jetpack Compose 60fps Live 3D Anime Character View.
 * Uses zero-recomposition Draw-phase updates + smooth emotion/lip-sync interpolation.
 */
@Composable
fun Live3DAnimeCharacter(
    character: AuraCharacter,
    emotion: CharacterEmotion,
    mouthOpenLevel: Float,
    size: Dp = 128.dp,
    isSpeaking: Boolean = mouthOpenLevel > 0.06f,
    micLevel: Float = 0f,
    animate: Boolean = true,
    modifier: Modifier = Modifier
) {
    val renderer = remember { LiveAnimeCharacterRenderer() }
    val animState = remember { CharacterAnimState().apply { snapTo(emotion) } }
    var frameTickNs by remember { mutableLongStateOf(0L) }

    val latestEmotion by rememberUpdatedState(emotion)
    val latestSpeaking by rememberUpdatedState(isSpeaking)
    val latestMouth by rememberUpdatedState(mouthOpenLevel)
    val latestMic by rememberUpdatedState(micLevel)

    LaunchedEffect(animate) {
        if (!animate) {
            animState.snapTo(latestEmotion)
            return@LaunchedEffect
        }
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs == 0L) lastNs = frameNs
                val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = frameNs
                animState.step(
                    dtSec = dt,
                    emotion = latestEmotion,
                    isSpeaking = latestSpeaking,
                    mouthOpen = latestMouth,
                    micLevel = latestMic
                )
                frameTickNs = frameNs
            }
        }
    }

    Box(
        modifier = modifier.size(width = size, height = size * 1.18f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read frameTickNs only inside DrawScope to avoid triggering Compose recomposition
            val tick = frameTickNs
            val t = if (animate && tick > 0L) (tick % 3_600_000_000_000L) / 1_000_000_000f else 0.4f
            val cycle = t % 3.4f
            val blinkAmount = if (animate) {
                when {
                    cycle in 3.22f..3.30f -> (cycle - 3.22f) / 0.08f
                    cycle in 3.30f..3.38f -> 1f - (cycle - 3.30f) / 0.08f
                    else -> 0f
                }
            } else {
                0f
            }

            drawIntoCanvas { canvas ->
                renderer.draw(
                    canvas = canvas.nativeCanvas,
                    width = this.size.width,
                    height = this.size.height,
                    character = character,
                    emotion = latestEmotion,
                    timeSec = t,
                    mouthOpen = latestMouth,
                    blinkAmount = blinkAmount,
                    animState = animState,
                    isSpeaking = latestSpeaking,
                    micLevel = latestMic
                )
            }
        }
    }
}

/**
 * Native Android View for WindowManager transparent floating overlay.
 * Renders at display vsync via Choreographer with zero per-frame allocations.
 */
class LiveAnimeOverlayView(context: Context) : View(context), Choreographer.FrameCallback {

    private val renderer = LiveAnimeCharacterRenderer()
    private val animState = CharacterAnimState()
    private var startTimeNs = System.nanoTime()
    private var lastFrameNs = 0L
    private var timeSec = 0f
    private var blinkAmount = 0f
    private var running = false

    var character: AuraCharacter = AuraCharacter.SKY
    var emotion: CharacterEmotion = CharacterEmotion.SLEEPING
    var isSpeaking: Boolean = false
    var targetMouthOpen: Float = 0f
    var micLevel: Float = 0f

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animState.snapTo(emotion)
        startLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    fun startLoop() {
        if (running) return
        running = true
        val now = System.nanoTime()
        startTimeNs = now
        lastFrameNs = now
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stopLoop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNs = frameTimeNanos
        timeSec = (frameTimeNanos - startTimeNs) / 1_000_000_000f

        animState.step(
            dtSec = dt,
            emotion = emotion,
            isSpeaking = isSpeaking,
            mouthOpen = targetMouthOpen,
            micLevel = micLevel
        )

        val cycle = timeSec % 3.4f
        blinkAmount = when {
            cycle in 3.22f..3.30f -> (cycle - 3.22f) / 0.08f
            cycle in 3.30f..3.38f -> 1f - (cycle - 3.30f) / 0.08f
            else -> 0f
        }
        if (visibility == VISIBLE) {
            invalidate()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        renderer.draw(
            canvas = canvas,
            width = width.toFloat(),
            height = height.toFloat(),
            character = character,
            emotion = emotion,
            timeSec = timeSec,
            mouthOpen = targetMouthOpen,
            blinkAmount = blinkAmount,
            animState = animState,
            isSpeaking = isSpeaking,
            micLevel = micLevel
        )
    }
}
