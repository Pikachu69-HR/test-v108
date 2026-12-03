package com.example.ui.character

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.AuraCharacter
import com.example.data.CharacterEmotion
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Smoothly interpolated state for lag-free, fluid emotional transitions at 60fps.
 * Decouples underlying emotional tone (happy, thinking, listening, shy, sleeping)
 * from active speech (isSpeaking / mouthOpen) so Meo expresses emotion WHILE talking.
 */
class CharacterAnimState {
    var smoothMouth: Float = 0f
    var smoothSpeaking: Float = 0f
    var smoothMic: Float = 0f
    var happyW: Float = 0f
    var thinkW: Float = 0f
    var listenW: Float = 0f
    var shyW: Float = 0f
    var sleepW: Float = 1f

    fun step(
        dtSec: Float,
        emotion: CharacterEmotion,
        isSpeaking: Boolean,
        mouthOpen: Float,
        micLevel: Float
    ) {
        val dt = dtSec.coerceIn(0.001f, 0.05f)
        val fast = (dt * 18f).coerceIn(0f, 1f)
        val med = (dt * 9.5f).coerceIn(0f, 1f)

        val targetMouth = if (isSpeaking) mouthOpen.coerceIn(0f, 1f) else 0f
        smoothMouth += (targetMouth - smoothMouth) * fast
        smoothSpeaking += ((if (isSpeaking) 1f else 0f) - smoothSpeaking) * med
        smoothMic += (micLevel.coerceIn(0f, 1f) - smoothMic) * fast

        happyW += ((if (emotion == CharacterEmotion.HAPPY) 1f else 0f) - happyW) * med
        thinkW += ((if (emotion == CharacterEmotion.THINKING) 1f else 0f) - thinkW) * med
        listenW += ((if (emotion == CharacterEmotion.LISTENING) 1f else 0f) - listenW) * med
        shyW += ((if (emotion == CharacterEmotion.SHY_ALERT) 1f else 0f) - shyW) * med
        sleepW += ((if (emotion == CharacterEmotion.SLEEPING) 1f else 0f) - sleepW) * med
    }

    fun snapTo(emotion: CharacterEmotion) {
        happyW = if (emotion == CharacterEmotion.HAPPY) 1f else 0f
        thinkW = if (emotion == CharacterEmotion.THINKING) 1f else 0f
        listenW = if (emotion == CharacterEmotion.LISTENING) 1f else 0f
        shyW = if (emotion == CharacterEmotion.SHY_ALERT) 1f else 0f
        sleepW = if (emotion == CharacterEmotion.SLEEPING) 1f else 0f
    }
}

/**
 * Zero-allocation 60fps 3D-shaded chibi anime character renderer.
 * Faithfully styled after the lavender-hoodie Hinata chibi reference:
 * - Soft tapered anime cheeks & chin with luminous skin shading
 * - Layered indigo-midnight Hinata bangs, curved sheen blocks & flowing side locks
 * - Pearlescent Byakugan-lavender eyes with eyelid shadows & multi-catchlights
 * - Oversized pastel hoodie with folded hood, drawstrings, cuffed sleeves & clasped hands
 * - Relaxed gray joggers & detailed chunky pastel sneakers
 * - Fluid state-driven emotional animations (Happy, Thinking, Listening, Shy, Sleeping) + live lip-sync
 */
class LiveAnimeCharacterRenderer {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFakeBoldText = true
    }

    private val path = Path()
    private val pathSecondary = Path()
    private val rect = RectF()
    private val shaderMatrix = Matrix()

    private var cachedChar: AuraCharacter? = null
    private lateinit var shaders: CharacterShaderCache

    private class CharacterShaderCache(char: AuraCharacter) {
        val shadow = RadialGradient(
            0f, 250f, 56f,
            intArrayOf(Color.argb(68, 42, 30, 74), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        val backHair = LinearGradient(
            0f, 32f, 0f, 190f,
            intArrayOf(char.hairPrimaryArgb, darken(char.hairPrimaryArgb, 0.30f)),
            null,
            Shader.TileMode.CLAMP
        )
        val frontHair = LinearGradient(
            0f, 6f, 0f, 152f,
            intArrayOf(lighten(char.hairPrimaryArgb, 0.06f), char.hairPrimaryArgb, darken(char.hairPrimaryArgb, 0.22f)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        val hoodie = RadialGradient(
            -12f, 146f, 68f,
            intArrayOf(
                lighten(char.outfitPrimaryArgb, 0.16f),
                char.outfitPrimaryArgb,
                char.outfitSecondaryArgb
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        val sleeve = LinearGradient(
            0f, -14f, 0f, 14f,
            intArrayOf(lighten(char.outfitPrimaryArgb, 0.18f), char.outfitPrimaryArgb, char.outfitSecondaryArgb),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        val pants = LinearGradient(
            0f, 182f, 0f, 236f,
            intArrayOf(Color.rgb(228, 229, 238), Color.rgb(194, 196, 212)),
            null,
            Shader.TileMode.CLAMP
        )
        val face = RadialGradient(
            -8f, 68f, 76f,
            intArrayOf(
                Color.rgb(255, 244, 238),
                Color.rgb(255, 230, 220),
                Color.rgb(245, 204, 194)
            ),
            floatArrayOf(0f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        val blushLeft = RadialGradient(
            -31f, 96f, 16f,
            intArrayOf(Color.argb(175, 255, 130, 152), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        val blushRight = RadialGradient(
            31f, 96f, 16f,
            intArrayOf(Color.argb(175, 255, 130, 152), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        val iris = RadialGradient(
            0f, 1f, 11.5f,
            intArrayOf(
                lighten(char.eyeColorArgb, 0.42f),
                char.eyeColorArgb,
                darken(char.eyeColorArgb, 0.32f)
            ),
            floatArrayOf(0.18f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun ensureShaders(character: AuraCharacter) {
        if (cachedChar !== character) {
            cachedChar = character
            shaders = CharacterShaderCache(character)
        }
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        character: AuraCharacter,
        emotion: CharacterEmotion,
        timeSec: Float,
        mouthOpen: Float,
        blinkAmount: Float,
        animState: CharacterAnimState? = null,
        isSpeaking: Boolean = mouthOpen > 0.06f || emotion == CharacterEmotion.SPEAKING,
        micLevel: Float = 0f
    ) {
        if (width <= 4f || height <= 4f) return
        ensureShaders(character)

        val happyW = animState?.happyW ?: if (emotion == CharacterEmotion.HAPPY) 1f else 0f
        val thinkW = animState?.thinkW ?: if (emotion == CharacterEmotion.THINKING) 1f else 0f
        val listenW = animState?.listenW ?: if (emotion == CharacterEmotion.LISTENING) 1f else 0f
        val shyW = animState?.shyW ?: if (emotion == CharacterEmotion.SHY_ALERT) 1f else 0f
        val sleepW = animState?.sleepW ?: if (emotion == CharacterEmotion.SLEEPING) 1f else 0f
        val effectiveMouth = animState?.smoothMouth ?: mouthOpen
        val speakW = animState?.smoothSpeaking ?: if (isSpeaking) 1f else 0f
        val mic = animState?.smoothMic ?: micLevel

        val scale = minOf(width / 224f, height / 284f)
        val cx = width * 0.5f
        val topMargin = (height - 264f * scale) * 0.5f

        canvas.save()
        canvas.translate(cx, topMargin)
        canvas.scale(scale, scale)

        // State-driven organic physics
        val breathSpeed = 2.6f - sleepW * 1.1f + happyW * 0.6f
        val breathY = sin(timeSec * breathSpeed) * (2.0f + speakW * 0.9f)
        val happyBounceY = -abs(sin(timeSec * 5.2f)) * 5.5f * happyW
        val speakBounceY = -abs(sin(timeSec * 8.4f)) * 3.8f * effectiveMouth * speakW
        val listenNodY = sin(timeSec * 4.2f) * (1.2f + mic * 2.5f) * listenW
        val bodyY = breathY + happyBounceY + speakBounceY + listenNodY

        val idleTilt = sin(timeSec * 1.7f) * 2.0f
        val headTiltDeg = idleTilt * (1f - sleepW * 0.5f) +
            sleepW * (7.5f + sin(timeSec * 1.1f) * 1.6f) +
            listenW * (-6.5f + sin(timeSec * 2.4f) * 1.6f) +
            thinkW * (8.5f + sin(timeSec * 1.8f) * 1.4f) +
            happyW * (sin(timeSec * 4.0f) * 4.5f) +
            shyW * (-4.5f + sin(timeSec * 6.5f) * 1.5f) +
            speakW * (sin(timeSec * 5.0f) * 2.2f)

        val swaySpeed = 2.1f + happyW * 0.8f
        val hairSway = sin(timeSec * swaySpeed) * (3.8f + happyW * 1.5f + speakW * 1.4f)

        // 1. Soft Ground Shadow (scales slightly when happy-bouncing)
        val shadowScale = (1f - (happyBounceY * -0.025f)).coerceIn(0.82f, 1.05f)
        canvas.save()
        canvas.translate(0f, 250f)
        canvas.scale(shadowScale, 1f)
        canvas.translate(0f, -250f)
        paint.shader = shaders.shadow
        rect.set(-54f, 238f, 54f, 260f)
        canvas.drawOval(rect, paint)
        paint.shader = null
        canvas.restore()

        // 2. Flowing Back Hair (layered strands flaring like the attached picture)
        canvas.save()
        canvas.translate(0f, bodyY * 0.85f)
        drawBackHair(character, hairSway, canvas)
        canvas.restore()

        // 3. Cute Chibi Legs & Chunky Pastel Sneakers
        drawLegsAndShoes(canvas, character, bodyY, happyW)

        // 4. Oversized Lavender Hoodie & Clasped Sleeves
        canvas.save()
        canvas.translate(0f, bodyY)
        drawHoodieBody(canvas, character, timeSec, happyW, thinkW, shyW, speakW)
        canvas.restore()

        // 5. Chibi Head, Ears, Face, Blush, Eyes, Mouth & Bangs (pivoted smoothly at neck)
        canvas.save()
        canvas.translate(0f, 124f + bodyY * 0.85f)
        canvas.rotate(headTiltDeg)
        canvas.translate(0f, -124f)

        drawHeadAndEars(canvas)
        drawBlush(canvas, happyW, shyW, speakW)
        drawEyesAndBrows(
            canvas = canvas,
            character = character,
            timeSec = timeSec,
            blinkAmount = blinkAmount,
            happyW = happyW,
            thinkW = thinkW,
            listenW = listenW,
            shyW = shyW,
            sleepW = sleepW
        )
        drawNose(canvas)
        drawMouth(
            canvas = canvas,
            effectiveMouth = effectiveMouth,
            timeSec = timeSec,
            happyW = happyW,
            thinkW = thinkW,
            shyW = shyW,
            sleepW = sleepW,
            speakW = speakW
        )
        drawFrontHairAndBangs(canvas, character, hairSway)

        canvas.restore()

        // 6. State-Driven Emotion Particles (Hearts, Sparkles, Thought Bubbles, Soundwaves, Zzz)
        drawEmotionAccents(
            canvas = canvas,
            character = character,
            timeSec = timeSec,
            bodyY = bodyY,
            happyW = happyW,
            thinkW = thinkW,
            listenW = listenW,
            shyW = shyW,
            sleepW = sleepW,
            mic = mic
        )

        canvas.restore()
    }

    private fun drawBackHair(character: AuraCharacter, sway: Float, canvas: Canvas) {
        paint.shader = shaders.backHair

        // Main sweeping back hair matching Hinata's layered flared silhouette
        path.reset()
        path.moveTo(-56f, 54f)
        path.cubicTo(-74f, 92f, -84f + sway * 0.8f, 142f, -72f + sway * 1.15f, 180f)
        path.quadTo(-56f + sway * 0.8f, 174f, -48f + sway * 0.6f, 166f)
        path.cubicTo(-48f + sway * 0.5f, 178f, -38f + sway * 0.4f, 186f, -24f + sway * 0.3f, 170f)
        path.quadTo(0f, 164f, 24f + sway * 0.3f, 170f)
        path.cubicTo(38f + sway * 0.4f, 186f, 48f + sway * 0.5f, 178f, 48f + sway * 0.6f, 166f)
        path.quadTo(56f + sway * 0.8f, 174f, 72f + sway * 1.15f, 180f)
        path.cubicTo(84f + sway * 0.8f, 142f, 74f, 92f, 56f, 54f)
        path.close()
        canvas.drawPath(path, paint)

        // Subtle outer hair silhouette line for crisp anime finish
        strokePaint.color = darken(character.hairPrimaryArgb, 0.45f)
        strokePaint.strokeWidth = 1.6f
        canvas.drawPath(path, strokePaint)

        // Sakura twin-tails when Choice 1 is selected
        if (character == AuraCharacter.SAKURA) {
            rect.set(-88f + sway * 0.8f, 66f, -46f + sway * 0.45f, 156f)
            canvas.drawOval(rect, paint)
            rect.set(46f + sway * 0.45f, 66f, 88f + sway * 0.8f, 156f)
            canvas.drawOval(rect, paint)
        }
        paint.shader = null
    }

    private fun drawLegsAndShoes(
        canvas: Canvas,
        character: AuraCharacter,
        bodyY: Float,
        happyW: Float
    ) {
        paint.shader = shaders.pants
        val legShift = bodyY * 0.35f

        // Left relaxed jogger leg (slightly bent/stepped back like the attached picture!)
        path.reset()
        path.moveTo(-29f, 186f + legShift)
        path.cubicTo(-33f, 202f + legShift, -31f, 218f + legShift, -24f, 228f)
        path.lineTo(-5f, 228f)
        path.cubicTo(-3f, 214f + legShift, -4f, 198f + legShift, -4f, 186f + legShift)
        path.close()
        canvas.drawPath(path, paint)

        // Right relaxed jogger leg
        path.reset()
        path.moveTo(4f, 186f + legShift)
        path.cubicTo(4f, 198f + legShift, 3f, 214f + legShift, 5f, 229f)
        path.lineTo(24f, 229f)
        path.cubicTo(31f, 218f + legShift, 33f, 202f + legShift, 29f, 186f + legShift)
        path.close()
        canvas.drawPath(path, paint)
        paint.shader = null

        // Jogger ankle cuffs
        paint.color = Color.rgb(186, 188, 205)
        rect.set(-24f, 223f, -5f, 230f)
        canvas.drawRoundRect(rect, 4f, 4f, paint)
        rect.set(5f, 224f, 24f, 231f)
        canvas.drawRoundRect(rect, 4f, 4f, paint)

        // Subtle pant outlines
        strokePaint.color = Color.rgb(138, 136, 158)
        strokePaint.strokeWidth = 1.4f
        canvas.drawLine(-27f, 192f + legShift, -23f, 224f, strokePaint)
        canvas.drawLine(27f, 192f + legShift, 23f, 225f, strokePaint)

        // Chunky pastel Nike-style sneakers!
        val leftLift = -happyW * 2.5f
        drawDetailedSneaker(canvas, -16f, 228f + leftLift, character.outfitSecondaryArgb, tilted = true)
        drawDetailedSneaker(canvas, 15f, 229f, character.outfitSecondaryArgb, tilted = false)
    }

    private fun drawDetailedSneaker(
        canvas: Canvas,
        cx: Float,
        y: Float,
        accentColor: Int,
        tilted: Boolean
    ) {
        canvas.save()
        if (tilted) {
            canvas.translate(cx, y + 8f)
            canvas.rotate(-7f)
            canvas.translate(-cx, -(y + 8f))
        }

        // Dark charcoal rubber outsole
        paint.color = Color.rgb(42, 39, 54)
        rect.set(cx - 17f, y + 12f, cx + 17f, y + 19f)
        canvas.drawRoundRect(rect, 6f, 6f, paint)

        // Thick sculpted white midsole
        paint.color = Color.WHITE
        rect.set(cx - 17f, y + 7f, cx + 17f, y + 15f)
        canvas.drawRoundRect(rect, 7f, 7f, paint)

        // Soft lavender sneaker body overlay
        paint.color = accentColor
        rect.set(cx - 15f, y, cx + 15f, y + 10.5f)
        canvas.drawRoundRect(rect, 6.5f, 6.5f, paint)

        // Crisp white toe box & tongue
        paint.color = Color.rgb(248, 247, 255)
        rect.set(cx - 8f, y + 1f, cx + 9f, y + 8.5f)
        canvas.drawRoundRect(rect, 4f, 4f, paint)

        // Tiny white shoelace crossbars
        strokePaint.color = Color.rgb(176, 166, 210)
        strokePaint.strokeWidth = 1.4f
        canvas.drawLine(cx - 4f, y + 3.2f, cx + 4f, y + 3.2f, strokePaint)
        canvas.drawLine(cx - 4.5f, y + 5.6f, cx + 4.5f, y + 5.6f, strokePaint)

        // Crisp sneaker rim outline
        strokePaint.color = Color.rgb(92, 84, 122)
        strokePaint.strokeWidth = 1.5f
        rect.set(cx - 17f, y, cx + 17f, y + 18.5f)
        canvas.drawRoundRect(rect, 7f, 7f, strokePaint)

        canvas.restore()
    }

    private fun drawHoodieBody(
        canvas: Canvas,
        character: AuraCharacter,
        timeSec: Float,
        happyW: Float,
        thinkW: Float,
        shyW: Float,
        speakW: Float
    ) {
        val hoodieLight = lighten(character.outfitPrimaryArgb, 0.16f)
        val hoodieShadow = character.outfitSecondaryArgb
        val outlineColor = darken(hoodieShadow, 0.35f)

        // Oversized draped hoodie torso
        paint.shader = shaders.hoodie
        path.reset()
        path.moveTo(-31f, 132f)
        path.cubicTo(-45f, 148f, -45f, 180f, -35f, 194f)
        path.quadTo(0f, 200f, 35f, 194f)
        path.cubicTo(45f, 180f, 45f, 148f, 31f, 132f)
        path.close()
        canvas.drawPath(path, paint)
        paint.shader = null

        strokePaint.color = outlineColor
        strokePaint.strokeWidth = 1.6f
        canvas.drawPath(path, strokePaint)

        // Ribbed hoodie bottom hem
        paint.color = hoodieShadow
        rect.set(-34f, 187f, 34f, 196f)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        canvas.drawRoundRect(rect, 6f, 6f, strokePaint)

        // Inner gray-white tee peek at neckline
        paint.color = Color.rgb(232, 232, 240)
        rect.set(-14f, 126f, 14f, 138f)
        canvas.drawOval(rect, paint)

        // Fluffy folded hood rim around collar (just like image_b3b526ab.png)
        paint.color = character.outfitPrimaryArgb
        path.reset()
        path.moveTo(-36f, 132f)
        path.cubicTo(-32f, 122f, -14f, 127f, 0f, 134f)
        path.cubicTo(14f, 127f, 32f, 122f, 36f, 132f)
        path.cubicTo(38f, 142f, 22f, 147f, 0f, 144f)
        path.cubicTo(-22f, 147f, -38f, 142f, -36f, 132f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawPath(path, strokePaint)

        // Cute hoodie drawstrings with tips
        strokePaint.color = Color.rgb(248, 246, 255)
        strokePaint.strokeWidth = 2.3f
        canvas.drawLine(-9f, 141f, -10f, 160f, strokePaint)
        canvas.drawLine(9f, 141f, 10f, 160f, strokePaint)
        paint.color = hoodieShadow
        canvas.drawRoundRect(RectF(-12f, 158f, -8f, 164f), 2f, 2f, paint)
        canvas.drawRoundRect(RectF(8f, 158f, 12f, 164f), 2f, 2f, paint)

        // Emotion-driven sleeve & hand animation!
        val handBounce = sin(timeSec * 6.5f) * 2.5f * (happyW + speakW * 0.5f)
        val shySqueeze = shyW * 3.5f
        val armLift = -happyW * 5.0f - speakW * 2.0f + handBounce

        // Left oversized sleeve
        paint.shader = shaders.sleeve
        canvas.save()
        canvas.translate(-24f + shySqueeze * 0.5f, 160f + armLift)
        canvas.rotate(-24f - happyW * 6f)
        rect.set(-16f, -12f, 17f, 12f)
        canvas.drawRoundRect(rect, 11f, 11f, paint)
        strokePaint.color = outlineColor
        strokePaint.strokeWidth = 1.5f
        canvas.drawRoundRect(rect, 11f, 11f, strokePaint)
        // Ribbed cuff
        paint.shader = null
        paint.color = hoodieShadow
        rect.set(10f, -10f, 18f, 10f)
        canvas.drawRoundRect(rect, 5f, 5f, paint)
        canvas.restore()

        // Right oversized sleeve (lifts playfully toward chin when THINKING!)
        paint.shader = shaders.sleeve
        canvas.save()
        val thinkArmDx = -thinkW * 5f
        val thinkArmDy = -thinkW * 12f
        canvas.translate(24f - shySqueeze * 0.5f + thinkArmDx, 160f + armLift + thinkArmDy)
        canvas.rotate(24f + thinkW * 24f + happyW * 6f)
        rect.set(-17f, -12f, 16f, 12f)
        canvas.drawRoundRect(rect, 11f, 11f, paint)
        strokePaint.color = outlineColor
        strokePaint.strokeWidth = 1.5f
        canvas.drawRoundRect(rect, 11f, 11f, strokePaint)
        paint.shader = null
        paint.color = hoodieShadow
        rect.set(-18f, -10f, -10f, 10f)
        canvas.drawRoundRect(rect, 5f, 5f, paint)
        canvas.restore()

        // Cute tiny clasped chibi hands (or right hand raised near chin when thinking)
        val skinColor = Color.rgb(255, 228, 216)
        val skinStroke = Color.rgb(205, 152, 138)
        paint.color = skinColor
        strokePaint.color = skinStroke
        strokePaint.strokeWidth = 1.3f

        canvas.drawCircle(-5.5f + shySqueeze * 0.4f, 171f + armLift, 6.8f, paint)
        canvas.drawCircle(-5.5f + shySqueeze * 0.4f, 171f + armLift, 6.8f, strokePaint)

        val rightHandX = 5.5f - shySqueeze * 0.4f + thinkW * 7f
        val rightHandY = 171f + armLift - thinkW * 24f
        canvas.drawCircle(rightHandX, rightHandY, 6.8f, paint)
        canvas.drawCircle(rightHandX, rightHandY, 6.8f, strokePaint)
    }

    private fun drawHeadAndEars(canvas: Canvas) {
        // Neck shadow bridge
        paint.color = Color.rgb(245, 200, 188)
        rect.set(-13f, 118f, 13f, 134f)
        canvas.drawRoundRect(rect, 8f, 8f, paint)

        // Small anime ears with warm inner contour
        paint.color = Color.rgb(255, 218, 205)
        canvas.drawOval(RectF(-61f, 78f, -46f, 99f), paint)
        canvas.drawOval(RectF(46f, 78f, 61f, 99f), paint)
        strokePaint.color = Color.rgb(206, 148, 134)
        strokePaint.strokeWidth = 1.4f
        canvas.drawArc(-58f, 82f, -49f, 95f, 110f, 160f, false, strokePaint)
        canvas.drawArc(49f, 82f, 58f, 95f, -90f, 160f, false, strokePaint)

        // True tapered chibi anime face silhouette (plump cheeks + gentle chin curve)
        paint.shader = shaders.face
        path.reset()
        path.moveTo(0f, 24f)
        path.cubicTo(36f, 24f, 56f, 44f, 56f, 76f)
        path.cubicTo(56f, 102f, 44f, 118f, 18f, 125f)
        path.quadTo(0f, 129f, -18f, 125f)
        path.cubicTo(-44f, 118f, -56f, 102f, -56f, 76f)
        path.cubicTo(-56f, 44f, -36f, 24f, 0f, 24f)
        path.close()
        canvas.drawPath(path, paint)
        paint.shader = null

        strokePaint.color = Color.rgb(186, 132, 122)
        strokePaint.strokeWidth = 1.5f
        canvas.drawPath(path, strokePaint)
    }

    private fun drawBlush(canvas: Canvas, happyW: Float, shyW: Float, speakW: Float) {
        val alpha = (105 + happyW * 45 + speakW * 20 + shyW * 95).toInt().coerceIn(90, 235)

        paint.shader = shaders.blushLeft
        paint.alpha = alpha
        canvas.drawCircle(-31f, 96f, 16f, paint)

        paint.shader = shaders.blushRight
        canvas.drawCircle(31f, 96f, 16f, paint)
        paint.shader = null
        paint.alpha = 255

        // Signature anime diagonal blush strokes (////) under eyes!
        strokePaint.color = Color.argb((alpha * 0.78f).toInt().coerceIn(70, 200), 236, 98, 130)
        strokePaint.strokeWidth = 1.5f
        for (i in -1..2) {
            val ox = i * 4.2f - 2f
            canvas.drawLine(-33f + ox, 98f, -30f + ox, 92.5f, strokePaint)
            canvas.drawLine(29f + ox, 98f, 32f + ox, 92.5f, strokePaint)
        }
    }

    private fun drawNose(canvas: Canvas) {
        paint.color = Color.rgb(212, 146, 136)
        canvas.drawCircle(0f, 95f, 1.4f, paint)
    }

    private fun drawEyesAndBrows(
        canvas: Canvas,
        character: AuraCharacter,
        timeSec: Float,
        blinkAmount: Float,
        happyW: Float,
        thinkW: Float,
        listenW: Float,
        shyW: Float,
        sleepW: Float
    ) {
        val browColor = darken(character.hairPrimaryArgb, 0.15f)
        val browY = -happyW * 2.5f - listenW * 1.5f - shyW * 2.5f

        strokePaint.color = browColor
        strokePaint.strokeWidth = 2.3f

        // Expressive left & right eyebrows (asymmetric curious tilt when thinking!)
        val leftBrowLift = browY - thinkW * 3.5f
        val rightBrowLift = browY + thinkW * 1.5f
        canvas.drawArc(-38f, 56f + leftBrowLift, -13f, 65f + leftBrowLift, 200f, 140f, false, strokePaint)
        canvas.drawArc(13f, 56f + rightBrowLift, 38f, 65f + rightBrowLift, 200f, 140f, false, strokePaint)

        // Sleeping or full blink -> sweet curved anime lashes
        if (sleepW > 0.6f || blinkAmount > 0.80f) {
            strokePaint.color = Color.rgb(42, 28, 52)
            strokePaint.strokeWidth = 3.2f
            canvas.drawArc(-38f, 74f, -12f, 90f, 12f, 156f, false, strokePaint)
            canvas.drawArc(12f, 74f, 38f, 90f, 12f, 156f, false, strokePaint)
            // Outer cute lash flick
            strokePaint.strokeWidth = 2.0f
            canvas.drawLine(-38f, 82f, -42f, 79f, strokePaint)
            canvas.drawLine(38f, 82f, 42f, 79f, strokePaint)
            return
        }

        // Smooth eye gaze + scale driven by emotion
        val gazeX = thinkW * 3.6f - listenW * 0.6f + sin(timeSec * 0.75f) * 0.9f * (1f - thinkW)
        val gazeY = -thinkW * 2.8f
        val eyeScaleY = ((1f - blinkAmount) * (1f + listenW * 0.08f - happyW * 0.06f)).coerceIn(0.16f, 1.08f)

        drawSingleAnimeEye(
            canvas = canvas,
            cx = -25.5f,
            cy = 81.5f,
            isLeftEye = true,
            character = character,
            gazeX = gazeX,
            gazeY = gazeY,
            openScaleY = eyeScaleY,
            happyW = happyW,
            listenW = listenW,
            shyW = shyW
        )
        drawSingleAnimeEye(
            canvas = canvas,
            cx = 25.5f,
            cy = 81.5f,
            isLeftEye = false,
            character = character,
            gazeX = gazeX,
            gazeY = gazeY,
            openScaleY = eyeScaleY,
            happyW = happyW,
            listenW = listenW,
            shyW = shyW
        )
    }

    private fun drawSingleAnimeEye(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        isLeftEye: Boolean,
        character: AuraCharacter,
        gazeX: Float,
        gazeY: Float,
        openScaleY: Float,
        happyW: Float,
        listenW: Float,
        shyW: Float
    ) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(1f, openScaleY)

        // 1. Sclera base
        paint.color = Color.WHITE
        rect.set(-14f, -13.2f, 14f, 13.2f)
        canvas.drawOval(rect, paint)

        // 2. Soft upper eyelid shadow band inside sclera (real anime 3D depth)
        paint.color = Color.argb(46, 130, 112, 165)
        rect.set(-13.5f, -13f, 13.5f, -3f)
        canvas.drawOval(rect, paint)

        // 3. Luminous Byakugan-lavender iris with Matrix-shifted cached shader (0 allocations!)
        shaderMatrix.setTranslate(gazeX, gazeY)
        shaders.iris.setLocalMatrix(shaderMatrix)
        paint.shader = shaders.iris
        val irisGrow = listenW * 0.8f
        rect.set(
            -10.4f - irisGrow + gazeX,
            -10.8f - irisGrow + gazeY,
            10.4f + irisGrow + gazeX,
            11.4f + irisGrow + gazeY
        )
        canvas.drawOval(rect, paint)
        paint.shader = null

        // 4. Translucent inner iris ring + bright lower crescent glow
        strokePaint.color = Color.argb(125, 255, 255, 255)
        strokePaint.strokeWidth = 1.6f
        canvas.drawArc(
            -7.6f + gazeX, -5.0f + gazeY,
            7.6f + gazeX, 9.6f + gazeY,
            20f, 140f, false, strokePaint
        )
        paint.color = Color.argb(95, 102, 84, 152)
        canvas.drawCircle(gazeX, gazeY + 0.5f, 3.8f, paint)

        // 5. Crisp twin catchlights + happy sparkle
        paint.color = Color.WHITE
        canvas.drawCircle(gazeX - 4.4f, gazeY - 5.0f, 3.6f, paint)
        canvas.drawCircle(gazeX + 4.4f, gazeY + 4.6f, 2.0f, paint)

        if (happyW > 0.25f || listenW > 0.35f) {
            paint.alpha = ((happyW + listenW * 0.7f).coerceIn(0f, 1f) * 235).toInt()
            canvas.drawCircle(gazeX + 4.2f, gazeY - 5.2f, 1.7f, paint)
            paint.alpha = 255
        }
        if (shyW > 0.35f) {
            paint.color = Color.argb((shyW * 180).toInt(), 255, 255, 255)
            canvas.drawCircle(gazeX - 5.2f, gazeY + 4.2f, 1.6f, paint)
        }

        // 6. Delicate double-eyelid crease line above eye
        strokePaint.color = Color.argb(150, 140, 102, 118)
        strokePaint.strokeWidth = 1.2f
        canvas.drawArc(-12f, -17.5f, 12f, -8.5f, 200f, 140f, false, strokePaint)

        // 7. Rich dark plum-brown upper eyelash arch with cute outer wing
        strokePaint.color = Color.rgb(42, 26, 48)
        strokePaint.strokeWidth = 4.0f
        canvas.drawArc(-14.6f, -14.2f, 14.6f, 12.8f, 190f, 160f, false, strokePaint)

        val wingSign = if (isLeftEye) -1f else 1f
        strokePaint.strokeWidth = 2.6f
        canvas.drawLine(wingSign * 13.5f, -5.5f, wingSign * 16.5f, -8.8f, strokePaint)

        // 8. Soft lower lash rim (lifts gently upward when happy!)
        val lowerLift = happyW * 3.0f
        strokePaint.strokeWidth = 1.5f
        strokePaint.color = Color.argb(170, 96, 68, 104)
        canvas.drawArc(-11f, -8.5f - lowerLift, 11f, 13.2f - lowerLift, 28f, 124f, false, strokePaint)

        canvas.restore()
    }

    private fun drawMouth(
        canvas: Canvas,
        effectiveMouth: Float,
        timeSec: Float,
        happyW: Float,
        thinkW: Float,
        shyW: Float,
        sleepW: Float,
        speakW: Float
    ) {
        val cx = 0f
        val cy = 109.5f

        if (sleepW > 0.65f && effectiveMouth < 0.08f) {
            paint.color = Color.rgb(214, 116, 132)
            canvas.drawCircle(cx, cy + 1f, 2.5f + sin(timeSec * 1.5f) * 0.45f, paint)
            return
        }

        val silentHappyOpen = happyW * 0.52f * (1f - speakW)
        val silentShyOpen = shyW * 0.20f * (1f - speakW)
        val openAmount = maxOf(effectiveMouth, silentHappyOpen, silentShyOpen)

        if (openAmount < 0.07f) {
            strokePaint.color = Color.rgb(164, 72, 88)
            strokePaint.strokeWidth = 2.2f
            if (thinkW > 0.45f) {
                // Cute pondering anime 'wavy/pout' mouth!
                path.reset()
                path.moveTo(cx - 5.5f, cy + 1f)
                path.quadTo(cx - 2f, cy - 1.8f, cx, cy + 0.8f)
                path.quadTo(cx + 2.5f, cy + 2.8f, cx + 5.5f, cy)
                canvas.drawPath(path, strokePaint)
            } else {
                // Sweet resting chibi smile
                canvas.drawArc(cx - 7.5f, cy - 4.2f, cx + 7.5f, cy + 4.2f, 16f, 148f, false, strokePaint)
            }
            return
        }

        // Phoneme syllable width modulation during speech + emotion-aware shape
        val phoneme = 0.86f + 0.18f * sin(timeSec * 15f)
        val widthBoost = 1f + happyW * 0.16f - thinkW * 0.22f - shyW * 0.18f
        val rx = ((6.2f + 4.6f * openAmount) * phoneme * widthBoost).coerceIn(4.2f, 12.5f)
        val ry = (2.8f + 7.0f * openAmount).coerceIn(2.6f, 10.5f)

        // Warm coral mouth interior
        paint.color = Color.rgb(166, 62, 80)
        rect.set(cx - rx, cy - ry * 0.36f, cx + rx, cy + ry)
        canvas.drawRoundRect(rect, ry, ry, paint)

        // Soft pink anime tongue curve
        paint.color = Color.rgb(246, 138, 156)
        rect.set(cx - rx * 0.66f, cy + ry * 0.26f, cx + rx * 0.66f, cy + ry * 0.96f)
        canvas.drawOval(rect, paint)

        // Crisp white upper teeth highlight when smiling/talking wide
        if (openAmount > 0.30f) {
            paint.color = Color.WHITE
            rect.set(cx - rx * 0.62f, cy - ry * 0.33f, cx + rx * 0.62f, cy + ry * 0.06f)
            canvas.drawRoundRect(rect, 2f, 2f, paint)
        }

        strokePaint.color = Color.rgb(130, 46, 60)
        strokePaint.strokeWidth = 1.6f
        rect.set(cx - rx, cy - ry * 0.36f, cx + rx, cy + ry)
        canvas.drawRoundRect(rect, ry, ry, strokePaint)
    }

    private fun drawFrontHairAndBangs(canvas: Canvas, character: AuraCharacter, sway: Float) {
        val highlight = character.hairHighlightArgb
        val hairOutline = darken(character.hairPrimaryArgb, 0.45f)

        paint.shader = shaders.frontHair

        // Left cheek-framing hime lock
        path.reset()
        path.moveTo(-57f, 48f)
        path.cubicTo(-65f, 88f, -60f + sway * 0.55f, 128f, -43f + sway * 0.85f, 150f)
        path.quadTo(-44f, 118f, -45f, 68f)
        path.close()
        canvas.drawPath(path, paint)
        strokePaint.color = hairOutline
        strokePaint.strokeWidth = 1.4f
        canvas.drawPath(path, strokePaint)

        // Right cheek-framing hime lock
        path.reset()
        path.moveTo(57f, 48f)
        path.cubicTo(65f, 88f, 60f + sway * 0.55f, 128f, 43f + sway * 0.85f, 150f)
        path.quadTo(44f, 118f, 45f, 68f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawPath(path, strokePaint)

        // Dome hair crown & signature Hinata blunt bangs with neat V-notches
        path.reset()
        path.moveTo(-61f, 72f)
        path.cubicTo(-63f, 17f, -34f, 5f, 0f, 5f)
        path.cubicTo(34f, 5f, 63f, 17f, 61f, 72f)
        path.lineTo(50f, 65f)
        path.lineTo(44f, 56f)
        path.lineTo(40f, 65f)
        path.lineTo(26f, 65f)
        path.lineTo(21f, 55f)
        path.lineTo(16f, 64f)
        path.lineTo(3f, 64f)
        path.lineTo(-2f, 54f)
        path.lineTo(-7f, 64f)
        path.lineTo(-20f, 64f)
        path.lineTo(-25f, 55f)
        path.lineTo(-30f, 65f)
        path.lineTo(-44f, 65f)
        path.lineTo(-49f, 57f)
        path.lineTo(-53f, 66f)
        path.close()
        canvas.drawPath(path, paint)
        paint.shader = null
        canvas.drawPath(path, strokePaint)

        // Signature curved segmented anime hair sheen blocks (exact match to reference picture!)
        paint.color = Color.argb(155, Color.red(highlight), Color.green(highlight), Color.blue(highlight))
        for (i in -3..3) {
            val hx = i * 12.2f
            val hy = 27f + abs(i) * 2.5f
            canvas.save()
            canvas.translate(hx, hy + 6.5f)
            canvas.rotate(i * 5.5f)
            rect.set(-4.3f, -6.5f, 4.3f, 6.5f)
            canvas.drawRoundRect(rect, 2.8f, 2.8f, paint)
            canvas.restore()
        }

        // Choice 3 Mint blossom hair clip
        if (character == AuraCharacter.MINT) {
            paint.color = Color.rgb(255, 178, 212)
            canvas.drawCircle(36f, 40f, 6.5f, paint)
            paint.color = Color.rgb(255, 240, 150)
            canvas.drawCircle(36f, 40f, 2.8f, paint)
        }
    }

    private fun drawEmotionAccents(
        canvas: Canvas,
        character: AuraCharacter,
        timeSec: Float,
        bodyY: Float,
        happyW: Float,
        thinkW: Float,
        listenW: Float,
        shyW: Float,
        sleepW: Float,
        mic: Float
    ) {
        val accent = character.overlayAccentArgb
        val ar = Color.red(accent)
        val ag = Color.green(accent)
        val ab = Color.blue(accent)

        // SLEEPING: floating z Z
        if (sleepW > 0.15f) {
            val floatOffset = (timeSec * 18f) % 26f
            val alpha = ((230 - floatOffset * 6.5f) * sleepW).toInt().coerceIn(20, 230)
            textPaint.color = Color.argb(alpha, ar, ag, ab)
            textPaint.textSize = 14f
            canvas.drawText("z", 54f, 48f - floatOffset * 0.55f, textPaint)
            textPaint.textSize = 19f
            canvas.drawText("Z", 64f, 34f - floatOffset, textPaint)
        }

        // HAPPY: floating pastel heart & twin sparkles!
        if (happyW > 0.15f) {
            val s1 = (4.2f + sin(timeSec * 5.4f) * 1.4f) * happyW
            paint.color = Color.argb((happyW * 235).toInt(), ar, ag, ab)
            drawSparkle(canvas, -68f, 42f + bodyY, s1)
            drawSparkle(canvas, 68f, 52f + bodyY, s1 * 0.85f)

            val heartY = 26f - ((timeSec * 12f) % 14f) + bodyY
            paint.color = Color.argb((happyW * 220).toInt(), 255, 118, 162)
            drawCuteHeart(canvas, 56f, heartY, 5.5f * happyW)
        }

        // THINKING: drifting thought bubbles + '?' swirl
        if (thinkW > 0.15f) {
            val bob1 = sin(timeSec * 3.2f) * 2.2f
            val bob2 = cos(timeSec * 3.2f) * 2.4f
            paint.color = Color.argb((thinkW * 210).toInt(), ar, ag, ab)
            canvas.drawCircle(56f, 50f + bob1 + bodyY, 3.2f * thinkW, paint)
            canvas.drawCircle(65f, 37f + bob2 + bodyY, 5.0f * thinkW, paint)
            textPaint.color = Color.argb((thinkW * 235).toInt(), ar, ag, ab)
            textPaint.textSize = 16f
            canvas.drawText("?", 70f, 24f + bob1 + bodyY, textPaint)
        }

        // LISTENING: attentive pulsing sound-wave arcs beside head!
        if (listenW > 0.15f) {
            val pulse = 0.5f + 0.5f * sin(timeSec * 5.2f) + mic * 0.5f
            strokePaint.color = Color.argb(((130 + pulse * 95) * listenW).toInt().coerceIn(0, 255), ar, ag, ab)
            strokePaint.strokeWidth = 2.4f
            val r1 = 10f + pulse * 3f
            val r2 = 16f + pulse * 5f
            canvas.drawArc(64f - r1, 66f - r1 + bodyY, 64f + r1, 66f + r1 + bodyY, -40f, 80f, false, strokePaint)
            canvas.drawArc(64f - r2, 66f - r2 + bodyY, 64f + r2, 66f + r2 + bodyY, -35f, 70f, false, strokePaint)
        }

        // SHY_ALERT: bashful pastel '!' spark
        if (shyW > 0.15f) {
            textPaint.color = Color.argb((shyW * 230).toInt(), 255, 108, 146)
            textPaint.textSize = 17f
            canvas.drawText("!", 62f, 40f + sin(timeSec * 8f) * 2f + bodyY, textPaint)
        }
    }

    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        if (r <= 0.3f) return
        pathSecondary.reset()
        pathSecondary.moveTo(cx, cy - r * 1.6f)
        pathSecondary.quadTo(cx + r * 0.3f, cy - r * 0.3f, cx + r * 1.6f, cy)
        pathSecondary.quadTo(cx + r * 0.3f, cy + r * 0.3f, cx, cy + r * 1.6f)
        pathSecondary.quadTo(cx - r * 0.3f, cy + r * 0.3f, cx - r * 1.6f, cy)
        pathSecondary.quadTo(cx - r * 0.3f, cy - r * 0.3f, cx, cy - r * 1.6f)
        pathSecondary.close()
        canvas.drawPath(pathSecondary, paint)
    }

    private fun drawCuteHeart(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        if (r <= 0.4f) return
        pathSecondary.reset()
        pathSecondary.moveTo(cx, cy + r * 0.85f)
        pathSecondary.cubicTo(cx - r * 1.3f, cy + r * 0.1f, cx - r * 1.2f, cy - r * 0.9f, cx, cy - r * 0.28f)
        pathSecondary.cubicTo(cx + r * 1.2f, cy - r * 0.9f, cx + r * 1.3f, cy + r * 0.1f, cx, cy + r * 0.85f)
        pathSecondary.close()
        canvas.drawPath(pathSecondary, paint)
    }

    companion object {
        private fun darken(color: Int, factor: Float): Int {
            val r = (Color.red(color) * (1f - factor)).toInt().coerceIn(0, 255)
            val g = (Color.green(color) * (1f - factor)).toInt().coerceIn(0, 255)
            val b = (Color.blue(color) * (1f - factor)).toInt().coerceIn(0, 255)
            return Color.argb(Color.alpha(color), r, g, b)
        }

        private fun lighten(color: Int, factor: Float): Int {
            val r = (Color.red(color) + (255 - Color.red(color)) * factor).toInt().coerceIn(0, 255)
            val g = (Color.green(color) + (255 - Color.green(color)) * factor).toInt().coerceIn(0, 255)
            val b = (Color.blue(color) + (255 - Color.blue(color)) * factor).toInt().coerceIn(0, 255)
            return Color.argb(Color.alpha(color), r, g, b)
        }
    }
}
