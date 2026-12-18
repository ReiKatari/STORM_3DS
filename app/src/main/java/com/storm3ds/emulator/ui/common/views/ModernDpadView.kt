package com.storm3ds.emulator.ui.common.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import com.storm3ds.emulator.domain.model.Input
import kotlin.math.min

class ModernDpadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    private val customInputs: List<Input>? = null,
    private val centerMark: String? = null,
) : View(context, attrs, defStyleAttr), IAnimatedInputView {

    init {
        ButtonThemeManager.init(context)
    }

    // Stick-mode circular track (never used for cross D-Pad)
    private val stickTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#330F1117")
    }

    private val stickTrackStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#33FFFFFF")
    }

    // Authentic recessed cross socket housing (E282: zero Genesis circular disc behind Nintendo cross)
    private val crossSocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#D805070B")
    }

    private val crossSocketStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
        color = Color.parseColor("#4DFFFFFF")
    }

    // Main D-Pad Body
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E6232730")
    }

    private val bevelLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#80FFFFFF")
    }

    private val bevelDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#80000000")
    }

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#59000000")
    }

    // Center concave dish
    private val centerDishPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#CC1A1C22")
    }

    private val centerDishRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.parseColor("#4DFFFFFF")
    }

    // Active Arm Press Glow
    private val activeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#6600E5FF")
    }

    private val activeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#FF00E5FF")
    }

    // Directional Arrow Indicators
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F0F4F8")
    }

    private val arrowShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#80000000")
    }

    private val centerMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private val dpadInputs = customInputs ?: listOf(Input.UP, Input.LEFT, Input.DOWN, Input.RIGHT)
    private val directionScales = mutableMapOf<Input, Float>()
    private val directionGlows = mutableMapOf<Input, Float>()
    private val directionAnimators = mutableMapOf<Input, ValueAnimator>()
    private val directionTargetDown = mutableMapOf<Input, Boolean>()
    private var tiltX = 0f
    private var tiltY = 0f
    private var targetTiltX = 0f
    private var targetTiltY = 0f
    private var tiltAnimator: ValueAnimator? = null
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val stickyLockedInputs = mutableSetOf<Input>()
    private val holdTimerRunnables = mutableMapOf<Input, Runnable>()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var floatingStickActive = false
    private var floatingOriginX = 0f
    private var floatingOriginY = 0f
    private var floatingThumbX = 0f
    private var floatingThumbY = 0f

    fun setFloatingStickState(active: Boolean, originX: Float, originY: Float, thumbX: Float, thumbY: Float) {
        floatingStickActive = active
        floatingOriginX = originX
        floatingOriginY = originY
        floatingThumbX = thumbX
        floatingThumbY = thumbY
        invalidate()
    }

    init {
        dpadInputs.forEach { input ->
            directionScales[input] = 1.0f
            directionGlows[input] = 0.0f
            directionTargetDown[input] = false
        }
    }

    private fun animateDirection(input: Input, pressed: Boolean) {
        directionAnimators.remove(input)?.cancel()
        val startScale = directionScales[input] ?: 1.0f
        val startGlow = directionGlows[input] ?: 0.0f
        val endScale = if (pressed) 0.88f else 1.0f
        val endGlow = if (pressed || input in stickyLockedInputs) 1.0f else 0.0f
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (pressed) 75L else 165L
            interpolator = if (pressed) {
                android.view.animation.DecelerateInterpolator()
            } else {
                android.view.animation.OvershootInterpolator(2.1f)
            }
            addUpdateListener { va ->
                val t = va.animatedValue as Float
                directionScales[input] = startScale + (endScale - startScale) * t
                directionGlows[input] = (startGlow + (endGlow - startGlow) * t).coerceIn(0f, 1f)
                invalidate()
            }
        }
        directionAnimators[input] = anim
        anim.start()
    }

    private fun animateTilt(nx: Float, ny: Float) {
        if (nx == targetTiltX && ny == targetTiltY) return
        targetTiltX = nx
        targetTiltY = ny
        tiltAnimator?.cancel()
        val sx = tiltX
        val sy = tiltY
        tiltAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (nx == 0f && ny == 0f) 160L else 75L
            interpolator = if (nx == 0f && ny == 0f) {
                android.view.animation.OvershootInterpolator(1.8f)
            } else {
                android.view.animation.DecelerateInterpolator()
            }
            addUpdateListener { va ->
                val t = va.animatedValue as Float
                tiltX = sx + (nx - sx) * t
                tiltY = sy + (ny - sy) * t
                invalidate()
            }
        }
        tiltAnimator?.start()
    }

    override fun updatePressedInputs(pressedInputs: Set<Input>) {
        dpadInputs.forEach { input ->
            val isPressed = input in pressedInputs
            val wasDown = directionTargetDown[input] == true

            if (isPressed && !wasDown) {
                directionTargetDown[input] = true
                animateDirection(input, true)
                val holdRunnable = Runnable {
                    stickyLockedInputs.add(input)
                    invalidate()
                }
                holdTimerRunnables[input] = holdRunnable
                mainHandler.postDelayed(holdRunnable, 3000L)
            } else if (!isPressed && wasDown) {
                directionTargetDown[input] = false
                holdTimerRunnables.remove(input)?.let { mainHandler.removeCallbacks(it) }
                if (input in stickyLockedInputs) {
                    stickyLockedInputs.remove(input)
                }
                animateDirection(input, false)
            }
        }
        val upIn = dpadInputs.getOrNull(0)
        val leftIn = dpadInputs.getOrNull(1)
        val downIn = dpadInputs.getOrNull(2)
        val rightIn = dpadInputs.getOrNull(3)
        val nx = (if (rightIn != null && rightIn in pressedInputs) 1f else 0f) -
            (if (leftIn != null && leftIn in pressedInputs) 1f else 0f)
        val ny = (if (downIn != null && downIn in pressedInputs) 1f else 0f) -
            (if (upIn != null && upIn in pressedInputs) 1f else 0f)
        animateTilt(nx, ny)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val size = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val armWidth = size * 0.29f
        val armLength = size * 0.43f
        val cornerRadius = size * 0.05f

        val style = ButtonThemeManager.currentStyle
        when (style) {
            ButtonColorStyle.CLASSIC_WHITE -> {
                bodyPaint.color = Color.parseColor("#F2FFFFFF")
                bevelLightPaint.color = Color.parseColor("#80CBD5E1")
                centerDishPaint.color = Color.parseColor("#E2E8F0")
                stickTrackPaint.color = Color.parseColor("#33E2E8F0")
                stickTrackStrokePaint.color = Color.parseColor("#4DE2E8F0")
            }
            ButtonColorStyle.CLASSIC_GREY -> {
                bodyPaint.color = Color.parseColor("#E65A6577")
                bevelLightPaint.color = Color.parseColor("#80D1D5DB")
                centerDishPaint.color = Color.parseColor("#CC475569")
                stickTrackPaint.color = Color.parseColor("#33475569")
                stickTrackStrokePaint.color = Color.parseColor("#4D94A3B8")
            }
            ButtonColorStyle.CRIMSON_RUBY -> {
                bodyPaint.color = Color.parseColor("#E68F0E17")
                bevelLightPaint.color = Color.parseColor("#80FF2A37")
                centerDishPaint.color = Color.parseColor("#CC5C060D")
                stickTrackPaint.color = Color.parseColor("#332D0608")
                stickTrackStrokePaint.color = Color.parseColor("#4DE50914")
            }
            ButtonColorStyle.MIDNIGHT_PURPLE -> {
                bodyPaint.color = Color.parseColor("#E6491979")
                bevelLightPaint.color = Color.parseColor("#80C084FC")
                centerDishPaint.color = Color.parseColor("#CC2D0B4E")
                stickTrackPaint.color = Color.parseColor("#331F1738")
                stickTrackStrokePaint.color = Color.parseColor("#4DC084FC")
            }
            ButtonColorStyle.GOLD_LUXURY -> {
                bodyPaint.color = Color.parseColor("#E6B45309")
                bevelLightPaint.color = Color.parseColor("#80FBBF24")
                centerDishPaint.color = Color.parseColor("#CC78350F")
                stickTrackPaint.color = Color.parseColor("#332A200B")
                stickTrackStrokePaint.color = Color.parseColor("#4DD4A017")
            }
            ButtonColorStyle.EMERALD_MATRIX -> {
                bodyPaint.color = Color.parseColor("#E6047857")
                bevelLightPaint.color = Color.parseColor("#8034D399")
                centerDishPaint.color = Color.parseColor("#CC064E3B")
                stickTrackPaint.color = Color.parseColor("#33052614")
                stickTrackStrokePaint.color = Color.parseColor("#4D00E676")
            }
            ButtonColorStyle.WII_CRYSTAL -> {
                bodyPaint.color = Color.parseColor("#F2FFFFFF")
                bevelLightPaint.color = Color.parseColor("#80CBD5E1")
                centerDishPaint.color = Color.parseColor("#E2E8F0")
                stickTrackPaint.color = Color.parseColor("#33FFFFFF")
                stickTrackStrokePaint.color = Color.parseColor("#6600D2FF")
            }
            ButtonColorStyle.WII_U_DARK -> {
                bodyPaint.color = Color.parseColor("#E61E222B")
                bevelLightPaint.color = Color.parseColor("#80475569")
                centerDishPaint.color = Color.parseColor("#CC111318")
                stickTrackPaint.color = Color.parseColor("#331E222B")
                stickTrackStrokePaint.color = Color.parseColor("#4D38BDF8")
            }
            ButtonColorStyle.SWITCH_NEON, ButtonColorStyle.SWITCH_OLED -> {
                bodyPaint.color = Color.parseColor("#E61E293B")
                bevelLightPaint.color = Color.parseColor("#8064748B")
                centerDishPaint.color = Color.parseColor("#CC0F172A")
                stickTrackPaint.color = Color.parseColor("#330F172A")
                stickTrackStrokePaint.color = Color.parseColor("#4D38BDF8")
            }
            ButtonColorStyle.VIRTUAL_BOY -> {
                bodyPaint.color = Color.parseColor("#E61A0005")
                bevelLightPaint.color = Color.parseColor("#80FF0033")
                centerDishPaint.color = Color.parseColor("#CC0A0002")
                stickTrackPaint.color = Color.parseColor("#40000000")
                stickTrackStrokePaint.color = Color.parseColor("#66FF0033")
            }
            ButtonColorStyle.GAMECUBE_INDIGO -> {
                bodyPaint.color = Color.parseColor("#E63C3B6E")
                bevelLightPaint.color = Color.parseColor("#806C5CE7")
                centerDishPaint.color = Color.parseColor("#CC2A2952")
                stickTrackPaint.color = Color.parseColor("#333C3B6E")
                stickTrackStrokePaint.color = Color.parseColor("#4D6C5CE7")
            }
            ButtonColorStyle.GAMEBOY_DMG -> {
                bodyPaint.color = Color.parseColor("#E65A5A66")
                bevelLightPaint.color = Color.parseColor("#808E8E93")
                centerDishPaint.color = Color.parseColor("#CC3A3A44")
                stickTrackPaint.color = Color.parseColor("#338E8E93")
                stickTrackStrokePaint.color = Color.parseColor("#4D5856D6")
            }
            ButtonColorStyle.GBA_GLACIER -> {
                bodyPaint.color = Color.parseColor("#E64A69BD")
                bevelLightPaint.color = Color.parseColor("#80706FD3")
                centerDishPaint.color = Color.parseColor("#CC2C2C54")
                stickTrackPaint.color = Color.parseColor("#334A69BD")
                stickTrackStrokePaint.color = Color.parseColor("#4D6A89CC")
            }
            ButtonColorStyle.FAMICOM_RETRO -> {
                bodyPaint.color = Color.parseColor("#E68B0000")
                bevelLightPaint.color = Color.parseColor("#80FFD700")
                centerDishPaint.color = Color.parseColor("#CC4A0000")
                stickTrackPaint.color = Color.parseColor("#33B8860B")
                stickTrackStrokePaint.color = Color.parseColor("#4DDAA520")
            }
            ButtonColorStyle.NINTENDO_3DS_AQUA -> {
                bodyPaint.color = Color.parseColor("#E6004D40")
                bevelLightPaint.color = Color.parseColor("#8000D2D3")
                centerDishPaint.color = Color.parseColor("#CC002B24")
                stickTrackPaint.color = Color.parseColor("#33004E64")
                stickTrackStrokePaint.color = Color.parseColor("#4D00A896")
            }
            ButtonColorStyle.N3DS_SFC_COLORED -> {
                bodyPaint.color = Color.parseColor("#E6333742")
                bevelLightPaint.color = Color.parseColor("#8094A3B8")
                centerDishPaint.color = Color.parseColor("#CC22252D")
                stickTrackPaint.color = Color.parseColor("#33333742")
                stickTrackStrokePaint.color = Color.parseColor("#4D64748B")
            }
            ButtonColorStyle.STORM_CYBER_3D -> {
                bodyPaint.color = Color.parseColor("#E60A1E24")
                bevelLightPaint.color = Color.parseColor("#8000F5D4")
                centerDishPaint.color = Color.parseColor("#CC051216")
                stickTrackPaint.color = Color.parseColor("#330A1E24")
                stickTrackStrokePaint.color = Color.parseColor("#4D00F5D4")
            }
            ButtonColorStyle.HYRULE_GOLD_3D -> {
                bodyPaint.color = Color.parseColor("#E692620A")
                bevelLightPaint.color = Color.parseColor("#8010B981")
                centerDishPaint.color = Color.parseColor("#CC5C3D05")
                stickTrackPaint.color = Color.parseColor("#333B2A06")
                stickTrackStrokePaint.color = Color.parseColor("#4D10B981")
            }
            ButtonColorStyle.METROID_VISOR -> {
                bodyPaint.color = Color.parseColor("#E68F1616")
                bevelLightPaint.color = Color.parseColor("#80F59E0B")
                centerDishPaint.color = Color.parseColor("#CC5C0A0A")
                stickTrackPaint.color = Color.parseColor("#333B0A0A")
                stickTrackStrokePaint.color = Color.parseColor("#4DF59E0B")
            }
            ButtonColorStyle.GALAXY_NEBULA -> {
                bodyPaint.color = Color.parseColor("#E62E1065")
                bevelLightPaint.color = Color.parseColor("#80E879F9")
                centerDishPaint.color = Color.parseColor("#CC1A073B")
                stickTrackPaint.color = Color.parseColor("#332E1065")
                stickTrackStrokePaint.color = Color.parseColor("#4DE879F9")
            }
            ButtonColorStyle.ANIMAL_LEAF -> {
                bodyPaint.color = Color.parseColor("#E6A7F3D0")
                bevelLightPaint.color = Color.parseColor("#80059669")
                centerDishPaint.color = Color.parseColor("#CCFEF3C7")
                stickTrackPaint.color = Color.parseColor("#336EE7B7")
                stickTrackStrokePaint.color = Color.parseColor("#4D34D399")
            }
            ButtonColorStyle.MONSTER_HUNTER_FORGE -> {
                bodyPaint.color = Color.parseColor("#E61F242D")
                bevelLightPaint.color = Color.parseColor("#80F97316")
                centerDishPaint.color = Color.parseColor("#CC111419")
                stickTrackPaint.color = Color.parseColor("#331F242D")
                stickTrackStrokePaint.color = Color.parseColor("#4DF97316")
            }
            ButtonColorStyle.POKEMON_POKEBALL -> {
                bodyPaint.color = Color.parseColor("#E6DC2626")
                bevelLightPaint.color = Color.parseColor("#99FFFFFF")
                centerDishPaint.color = Color.parseColor("#E6F8FAFC")
                stickTrackPaint.color = Color.parseColor("#333F0E12")
                stickTrackStrokePaint.color = Color.parseColor("#66FFFFFF")
            }
            ButtonColorStyle.PERSONA_VELVET -> {
                bodyPaint.color = Color.parseColor("#E617255A")
                bevelLightPaint.color = Color.parseColor("#80CBD5E1")
                centerDishPaint.color = Color.parseColor("#CC0C1538")
                stickTrackPaint.color = Color.parseColor("#3317255A")
                stickTrackStrokePaint.color = Color.parseColor("#4DCBD5E1")
            }
            ButtonColorStyle.CRYSTAL_PRISM_3D -> {
                bodyPaint.color = Color.parseColor("#B31E293B")
                bevelLightPaint.color = Color.parseColor("#80BAE6FD")
                centerDishPaint.color = Color.parseColor("#990F172A")
                stickTrackPaint.color = Color.parseColor("#2E1E293B")
                stickTrackStrokePaint.color = Color.parseColor("#667DD3FC")
            }
            else -> {
                val p = ButtonThemeManager.paletteFor(style)
                bodyPaint.color = p.thumbDark
                bevelLightPaint.color = p.housingStroke
                centerDishPaint.color = p.housingBg
                stickTrackPaint.color = p.housingBg
                stickTrackStrokePaint.color = p.housingStroke
            }
        }

        val sp = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val dpadMode = sp.getString("pref_touch_dpad_mode", null)?.toIntOrNull()?.coerceIn(0, 2)
            ?: if (sp.getBoolean("pref_touch_dpad_stick_mode", false)) 1 else 0

        if (dpadMode == 2) {
            if (!floatingStickActive) {
                return
            }
            val maxR = armLength * 0.92f
            val dx = floatingThumbX - floatingOriginX
            val dy = floatingThumbY - floatingOriginY
            val dist = kotlin.math.hypot(dx, dy)
            val clampedX = if (dist > maxR && dist > 0f) floatingOriginX + dx / dist * maxR else floatingThumbX
            val clampedY = if (dist > maxR && dist > 0f) floatingOriginY + dy / dist * maxR else floatingThumbY
            canvas.drawCircle(floatingOriginX, floatingOriginY, maxR, stickTrackPaint)
            canvas.drawCircle(floatingOriginX, floatingOriginY, maxR, stickTrackStrokePaint)
            val knobR = armLength * 0.46f
            canvas.drawCircle(clampedX + 2f, clampedY + 3f, knobR, shadowPaint)
            canvas.drawCircle(clampedX, clampedY, knobR, bodyPaint)
            canvas.drawCircle(clampedX, clampedY, knobR, bevelLightPaint)
            canvas.drawCircle(clampedX, clampedY, knobR * 0.62f, centerDishPaint)
            return
        }

        val isStickMode = dpadMode == 1

        if (isStickMode) {
            // Draw outer circular track
            canvas.drawCircle(cx, cy, armLength * 1.05f, stickTrackPaint)
            canvas.drawCircle(cx, cy, armLength * 1.05f, stickTrackStrokePaint)

            // Draw directional tick marks on ring
            val tickLen = armLength * 0.12f
            canvas.drawLine(cx, cy - armLength * 1.05f, cx, cy - armLength * 1.05f + tickLen, stickTrackStrokePaint)
            canvas.drawLine(cx, cy + armLength * 1.05f, cx, cy + armLength * 1.05f - tickLen, stickTrackStrokePaint)
            canvas.drawLine(cx - armLength * 1.05f, cy, cx - armLength * 1.05f + tickLen, cy, stickTrackStrokePaint)
            canvas.drawLine(cx + armLength * 1.05f, cy, cx + armLength * 1.05f - tickLen, cy, stickTrackStrokePaint)

            val offsetX = ((directionGlows[Input.RIGHT] ?: 0f) - (directionGlows[Input.LEFT] ?: 0f)) * (armLength * 0.38f)
            val offsetY = ((directionGlows[Input.DOWN] ?: 0f) - (directionGlows[Input.UP] ?: 0f)) * (armLength * 0.38f)
            val stickCx = cx + offsetX
            val stickCy = cy + offsetY
            val stickRadius = armLength * 0.58f

            // Shadow
            canvas.drawCircle(stickCx + 2.5f, stickCy + 4.5f, stickRadius, shadowPaint)

            // Active glow
            val hasGlow = dpadInputs.any { (directionGlows[it] ?: 0f) > 0f }
            if (hasGlow) {
                activeGlowPaint.color = Color.parseColor("#6600E5FF")
                canvas.drawCircle(stickCx, stickCy, stickRadius * 1.15f, activeGlowPaint)
            }

            // Cap body & bevel
            canvas.drawCircle(stickCx, stickCy, stickRadius, bodyPaint)
            canvas.drawCircle(stickCx, stickCy, stickRadius, bevelLightPaint)

            // Concave thumb dish
            canvas.drawCircle(stickCx, stickCy, stickRadius * 0.68f, centerDishPaint)
            canvas.drawCircle(stickCx, stickCy, stickRadius * 0.68f, centerDishRimPaint)
            canvas.drawCircle(stickCx, stickCy, stickRadius * 0.25f, bevelLightPaint)
            return
        }

        val hw = armWidth / 2f
        val hl = armLength

        // E282: Recessed rounded-cross socket housing (zero circular outer disc behind Nintendo cross)
        val socketPad = (armWidth * 0.14f).coerceIn(4f, 11f)
        val socketPath = buildRoundedCrossPath(
            cx = cx,
            cy = cy + 1.5f,
            hw = hw + socketPad,
            hl = hl + socketPad,
            cornerRadius = cornerRadius + socketPad * 0.35f,
        )
        crossSocketStrokePaint.color = (bevelLightPaint.color and 0x00FFFFFF) or 0x55000000
        canvas.drawPath(socketPath, crossSocketPaint)
        canvas.drawPath(socketPath, crossSocketStrokePaint)

        // Build authentic cross path
        val crossPath = buildRoundedCrossPath(
            cx = cx,
            cy = cy,
            hw = hw,
            hl = hl,
            cornerRadius = cornerRadius,
        )

        // 3D volumetric depression & quadrant/diagonal tilt + dynamic shadow compression
        val maxGlow = dpadInputs.maxOf { directionGlows[it] ?: 0f }.coerceIn(0f, 1f)
        val avgScale = dpadInputs.map { directionScales[it] ?: 1f }.average().toFloat().coerceIn(0.86f, 1.05f)
        val pressDepth = ((1.0f - avgScale) / 0.12f).coerceIn(0f, 1f)
        val shadowOffX = 2.5f * (1f - 0.55f * pressDepth) - tiltX * 1.2f
        val shadowOffY = 4.5f * (1f - 0.65f * pressDepth) - tiltY * 1.2f
        val oldShadowAlpha = shadowPaint.alpha
        shadowPaint.alpha = (89 * (1f - 0.35f * pressDepth)).toInt().coerceIn(24, 120)

        canvas.save()
        canvas.translate(shadowOffX, shadowOffY)
        canvas.scale(0.98f + 0.02f * avgScale, 0.98f + 0.02f * avgScale, cx, cy)
        canvas.drawPath(crossPath, shadowPaint)
        canvas.restore()
        shadowPaint.alpha = oldShadowAlpha

        canvas.save()
        canvas.scale(avgScale, avgScale, cx, cy)
        canvas.translate(0f, pressDepth * 2.0f) // Straight inward depression without sideways skew

        // Draw main body with subtle 3D tilt shading & bevels
        canvas.drawPath(crossPath, bodyPaint)
        val specCx = cx - armLength * 0.28f + tiltX * armLength * 0.36f
        val specCy = cy - armLength * 0.28f + tiltY * armLength * 0.36f
        specularPaint.shader = RadialGradient(
            specCx, specCy, armLength * 1.2f,
            intArrayOf(Color.argb((48 + 30 * maxGlow).toInt(), 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(crossPath, specularPaint)
        canvas.drawPath(crossPath, bevelLightPaint)

        // Draw individual arm active states / glows
        dpadInputs.forEach { input ->
            val glow = directionGlows[input] ?: 0.0f
            if (glow > 0f) {
                val glowCol = when (style) {
                    ButtonColorStyle.CLASSIC_WHITE -> Color.parseColor("#6638BDF8")
                    ButtonColorStyle.CLASSIC_GREY -> Color.parseColor("#6694A3B8")
                    ButtonColorStyle.CRIMSON_RUBY -> Color.parseColor("#66FF1744")
                    ButtonColorStyle.MIDNIGHT_PURPLE -> Color.parseColor("#66C084FC")
                    ButtonColorStyle.GOLD_LUXURY -> Color.parseColor("#66FFD700")
                    ButtonColorStyle.EMERALD_MATRIX -> Color.parseColor("#6600E676")
                    ButtonColorStyle.WII_CRYSTAL -> Color.parseColor("#6600D2FF")
                    ButtonColorStyle.WII_U_DARK -> Color.parseColor("#6638BDF8")
                    ButtonColorStyle.SWITCH_NEON -> when (input) {
                        dpadInputs[3], dpadInputs[2] -> Color.parseColor("#66FF3E3E")
                        else -> Color.parseColor("#660AB9E6")
                    }
                    ButtonColorStyle.SWITCH_OLED -> Color.parseColor("#6694A3B8")
                    ButtonColorStyle.VIRTUAL_BOY -> Color.parseColor("#80FF0033")
                    ButtonColorStyle.GAMECUBE_INDIGO -> Color.parseColor("#666C5CE7")
                    ButtonColorStyle.GAMEBOY_DMG -> Color.parseColor("#66C70039")
                    ButtonColorStyle.GBA_GLACIER -> Color.parseColor("#66706FD3")
                    ButtonColorStyle.FAMICOM_RETRO -> Color.parseColor("#66FFD700")
                    ButtonColorStyle.NINTENDO_3DS_AQUA -> Color.parseColor("#6600D2D3")
                    ButtonColorStyle.N3DS_SFC_COLORED -> when (input) {
                        dpadInputs[3] -> Color.parseColor("#66EF4444")
                        dpadInputs[2] -> Color.parseColor("#66FACC15")
                        dpadInputs[0] -> Color.parseColor("#663B82F6")
                        else -> Color.parseColor("#6622C55E")
                    }
                    ButtonColorStyle.STORM_CYBER_3D -> Color.parseColor("#6600F5D4")
                    ButtonColorStyle.HYRULE_GOLD_3D -> Color.parseColor("#6610B981")
                    ButtonColorStyle.METROID_VISOR -> Color.parseColor("#66F59E0B")
                    ButtonColorStyle.GALAXY_NEBULA -> Color.parseColor("#66E879F9")
                    ButtonColorStyle.ANIMAL_LEAF -> Color.parseColor("#6634D399")
                    ButtonColorStyle.MONSTER_HUNTER_FORGE -> Color.parseColor("#66F97316")
                    ButtonColorStyle.POKEMON_POKEBALL -> Color.parseColor("#66EF4444")
                    ButtonColorStyle.PERSONA_VELVET -> Color.parseColor("#66CBD5E1")
                    ButtonColorStyle.CRYSTAL_PRISM_3D -> Color.parseColor("#667DD3FC")
                    else -> (ButtonThemeManager.paletteFor(style).accentGlow and 0x00FFFFFF) or 0x66000000
                }
                activeGlowPaint.color = glowCol
                activeGlowPaint.alpha = (glow * 180).toInt()

                val armRect = when (input) {
                    dpadInputs[0] -> RectF(cx - hw, cy - hl, cx + hw, cy - hw)
                    dpadInputs[2] -> RectF(cx - hw, cy + hw, cx + hw, cy + hl)
                    dpadInputs[1] -> RectF(cx - hl, cy - hw, cx - hw, cy + hw)
                    dpadInputs[3] -> RectF(cx + hw, cy - hw, cx + hl, cy + hw)
                    else -> null
                }
                if (armRect != null) {
                    val recessPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.style = Paint.Style.FILL
                        shader = when (input) {
                            Input.UP -> LinearGradient(cx, cy - hl, cx, cy - hw, Color.argb((glow * 135).toInt(), 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                            Input.DOWN -> LinearGradient(cx, cy + hl, cx, cy + hw, Color.argb((glow * 135).toInt(), 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                            Input.LEFT -> LinearGradient(cx - hl, cy, cx - hw, cy, Color.argb((glow * 135).toInt(), 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                            Input.RIGHT -> LinearGradient(cx + hl, cy, cx + hw, cy, Color.argb((glow * 135).toInt(), 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                            else -> null
                        }
                    }
                    canvas.drawRoundRect(armRect, cornerRadius, cornerRadius, recessPaint)
                    canvas.drawRoundRect(armRect, cornerRadius, cornerRadius, activeGlowPaint)
                }
            }
        }

        // Center concave circular dish (Nintendo 3DS authentic)
        val dishRadius = size * 0.13f
        canvas.drawCircle(cx, cy, dishRadius, centerDishPaint)
        canvas.drawCircle(cx, cy, dishRadius, centerDishRimPaint)
        if (!centerMark.isNullOrEmpty()) {
            centerMarkPaint.textSize = (dishRadius * 1.15f).coerceAtLeast(10f)
            centerMarkPaint.color = arrowPaint.color
            val fm = centerMarkPaint.fontMetrics
            val textY = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(centerMark, cx, textY, centerMarkPaint)
        }

        // Draw arrows on each arm
        val arrowDist = (hl + hw) / 2f * 0.95f
        val arrowSize = size * 0.055f

        arrowPaint.color = when (style) {
            ButtonColorStyle.CLASSIC_WHITE, ButtonColorStyle.WII_CRYSTAL -> Color.parseColor("#0F172A")
            ButtonColorStyle.ANIMAL_LEAF -> Color.parseColor("#064E3B")
            ButtonColorStyle.VIRTUAL_BOY -> Color.parseColor("#FF0033")
            ButtonColorStyle.FAMICOM_RETRO -> Color.parseColor("#FFD700")
            ButtonColorStyle.NINTENDO_3DS_AQUA -> Color.parseColor("#00FFFF")
            ButtonColorStyle.STORM_CYBER_3D -> Color.parseColor("#00F5D4")
            ButtonColorStyle.HYRULE_GOLD_3D -> Color.parseColor("#FFFBEB")
            ButtonColorStyle.METROID_VISOR -> Color.parseColor("#FBBF24")
            ButtonColorStyle.MONSTER_HUNTER_FORGE -> Color.parseColor("#FB923C")
            ButtonColorStyle.CRYSTAL_PRISM_3D -> Color.parseColor("#BAE6FD")
            else -> ButtonThemeManager.paletteFor(style).labelText
        }

        drawArrow(canvas, cx, cy - arrowDist, arrowSize, 0f)
        drawArrow(canvas, cx + arrowDist, cy, arrowSize, 90f)
        drawArrow(canvas, cx, cy + arrowDist, arrowSize, 180f)
        drawArrow(canvas, cx - arrowDist, cy, arrowSize, 270f)
        canvas.restore()
    }

    private fun buildRoundedCrossPath(
        cx: Float,
        cy: Float,
        hw: Float,
        hl: Float,
        cornerRadius: Float,
    ): Path {
        return Path().apply {
            moveTo(cx - hw + cornerRadius, cy - hl)
            lineTo(cx + hw - cornerRadius, cy - hl)
            quadTo(cx + hw, cy - hl, cx + hw, cy - hl + cornerRadius)
            lineTo(cx + hw, cy - hw)
            lineTo(cx + hl - cornerRadius, cy - hw)
            quadTo(cx + hl, cy - hw, cx + hl, cy - hw + cornerRadius)
            lineTo(cx + hl, cy + hw - cornerRadius)
            quadTo(cx + hl, cy + hw, cx + hl - cornerRadius, cy + hw)
            lineTo(cx + hw, cy + hw)
            lineTo(cx + hw, cy + hl - cornerRadius)
            quadTo(cx + hw, cy + hl, cx + hw - cornerRadius, cy + hl)
            lineTo(cx - hw + cornerRadius, cy + hl)
            quadTo(cx - hw, cy + hl, cx - hw, cy + hl - cornerRadius)
            lineTo(cx - hw, cy + hw)
            lineTo(cx - hl + cornerRadius, cy + hw)
            quadTo(cx - hl, cy + hw, cx - hl, cy + hw - cornerRadius)
            lineTo(cx - hl, cy - hw + cornerRadius)
            quadTo(cx - hl, cy - hw, cx - hl + cornerRadius, cy - hw)
            lineTo(cx - hw, cy - hw)
            lineTo(cx - hw, cy - hl + cornerRadius)
            quadTo(cx - hw, cy - hl, cx - hw + cornerRadius, cy - hl)
            close()
        }
    }

    private fun drawArrow(canvas: Canvas, x: Float, y: Float, size: Float, angle: Float) {
        canvas.save()
        canvas.rotate(angle, x, y)

        val path = Path().apply {
            moveTo(x, y - size)
            lineTo(x + size * 0.85f, y + size * 0.6f)
            lineTo(x, y + size * 0.2f)
            lineTo(x - size * 0.85f, y + size * 0.6f)
            close()
        }

        canvas.drawPath(path, arrowShadowPaint)
        canvas.drawPath(path, arrowPaint)

        canvas.restore()
    }

    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "pref_touch_dpad_stick_mode" || key == "pref_touch_dpad_mode" || key == "button_color_theme") {
            postInvalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
            .registerOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onDetachedFromWindow() {
        directionAnimators.values.forEach { it.cancel() }
        directionAnimators.clear()
        tiltAnimator?.cancel()
        tiltAnimator = null
        holdTimerRunnables.values.forEach { mainHandler.removeCallbacks(it) }
        holdTimerRunnables.clear()
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
            .unregisterOnSharedPreferenceChangeListener(prefListener)
        super.onDetachedFromWindow()
    }
}
