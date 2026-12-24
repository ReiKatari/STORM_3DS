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

    private val dpadCamera = Camera()
    private val dpadMatrix = Matrix()
    private val skirtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val innerBevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val innerBevelStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val socketFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xD805070B.toInt()
    }
    private val socketShadowStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(184, 0, 0, 0)
    }
    private val socketRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val arrowActiveStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val cradleCrescentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val cradleBounds = RectF()
    private val arrowPathCache = Path()
    private var cachedArrowSize = -1f
    private var cachedArrowX = -1f
    private var cachedArrowY = -1f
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
        val density = resources.displayMetrics.density
        val upIn = dpadInputs.getOrNull(0)
        val leftIn = dpadInputs.getOrNull(1)
        val downIn = dpadInputs.getOrNull(2)
        val rightIn = dpadInputs.getOrNull(3)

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
            val trackAccent = (ButtonThemeManager.paletteFor(style).accentGlow and 0x00FFFFFF) or 0xFF000000.toInt()
            stickTrackPaint.color = withAlpha(lerpColor(centerDishPaint.color, Color.BLACK, 0.52f), 0.72f)
            stickTrackStrokePaint.strokeWidth = (1.5f * density).coerceAtLeast(1.5f)
            stickTrackStrokePaint.color = withAlpha(bevelLightPaint.color, 0.52f)
            canvas.drawCircle(floatingOriginX, floatingOriginY, maxR, stickTrackPaint)
            canvas.drawCircle(floatingOriginX, floatingOriginY, maxR, stickTrackStrokePaint)
            drawVolumetricStickKnob(
                canvas = canvas,
                cx = clampedX,
                cy = clampedY,
                knobR = armLength * 0.46f,
                press = (dist / maxR).coerceIn(0f, 1f),
                topCol = bodyPaint.color,
                botCol = centerDishPaint.color,
                rimCol = bevelLightPaint.color,
                accentCol = trackAccent,
                density = density,
            )
            return
        }

        val isStickMode = dpadMode == 1

        if (isStickMode) {
            val trackR = armLength * 1.05f
            val rightGlowStick = rightIn?.let { directionGlows[it] } ?: 0f
            val leftGlowStick = leftIn?.let { directionGlows[it] } ?: 0f
            val downGlowStick = downIn?.let { directionGlows[it] } ?: 0f
            val upGlowStick = upIn?.let { directionGlows[it] } ?: 0f
            val stickPress = maxOf(upGlowStick, downGlowStick, leftGlowStick, rightGlowStick).coerceIn(0f, 1f)
            val stickAccent = (ButtonThemeManager.paletteFor(style).accentGlow and 0x00FFFFFF) or 0xFF000000.toInt()

            // Recessed circular gate well + subtle rim + cardinal tick marks
            stickTrackPaint.color = withAlpha(lerpColor(centerDishPaint.color, Color.BLACK, 0.55f), 0.78f)
            stickTrackStrokePaint.strokeWidth = (1.6f * density).coerceAtLeast(1.5f)
            stickTrackStrokePaint.color = lerpColor(
                withAlpha(bevelLightPaint.color, 0.50f),
                withAlpha(stickAccent, 0.75f),
                stickPress * 0.45f,
            )
            canvas.drawCircle(cx, cy, trackR, stickTrackPaint)
            canvas.drawCircle(cx, cy, trackR, stickTrackStrokePaint)

            val tickLen = armLength * 0.12f
            canvas.drawLine(cx, cy - trackR, cx, cy - trackR + tickLen, stickTrackStrokePaint)
            canvas.drawLine(cx, cy + trackR, cx, cy + trackR - tickLen, stickTrackStrokePaint)
            canvas.drawLine(cx - trackR, cy, cx - trackR + tickLen, cy, stickTrackStrokePaint)
            canvas.drawLine(cx + trackR, cy, cx + trackR - tickLen, cy, stickTrackStrokePaint)

            val offsetX = (rightGlowStick - leftGlowStick) * (armLength * 0.38f)
            val offsetY = (downGlowStick - upGlowStick) * (armLength * 0.38f)
            drawVolumetricStickKnob(
                canvas = canvas,
                cx = cx + offsetX,
                cy = cy + offsetY,
                knobR = armLength * 0.58f,
                press = stickPress,
                topCol = bodyPaint.color,
                botCol = centerDishPaint.color,
                rimCol = bevelLightPaint.color,
                accentCol = stickAccent,
                density = density,
            )
            return
        }

        val hw = armWidth / 2f
        val upGlow = upIn?.let { directionGlows[it] } ?: 0f
        val downGlow = downIn?.let { directionGlows[it] } ?: 0f
        val leftGlow = leftIn?.let { directionGlows[it] } ?: 0f
        val rightGlow = rightIn?.let { directionGlows[it] } ?: 0f
        val smoothTiltX = (rightGlow - leftGlow).let { if (kotlin.math.abs(it) > 0.01f) it else tiltX }
        val smoothTiltY = (downGlow - upGlow).let { if (kotlin.math.abs(it) > 0.01f) it else tiltY }
        val press = maxOf(upGlow, downGlow, leftGlow, rightGlow).coerceIn(0f, 1f)

        val skirtDepthPx = (5.5f * density).coerceAtMost(size * 0.042f)
        val crossArmLen = (armLength * 2f).coerceAtMost(size * 0.84f)
        val outerCornerR = (armWidth * 0.21f).coerceAtLeast(cornerRadius)
        val innerFilletR = (armWidth * 0.16f).coerceAtLeast(2f)

        fun resolveArmGlowColor(input: Input?): Int = when (style) {
            ButtonColorStyle.CLASSIC_WHITE -> Color.parseColor("#6638BDF8")
            ButtonColorStyle.CLASSIC_GREY -> Color.parseColor("#6694A3B8")
            ButtonColorStyle.CRIMSON_RUBY -> Color.parseColor("#66FF1744")
            ButtonColorStyle.MIDNIGHT_PURPLE -> Color.parseColor("#66C084FC")
            ButtonColorStyle.GOLD_LUXURY -> Color.parseColor("#66FFD700")
            ButtonColorStyle.EMERALD_MATRIX -> Color.parseColor("#6600E676")
            ButtonColorStyle.WII_CRYSTAL -> Color.parseColor("#6600D2FF")
            ButtonColorStyle.WII_U_DARK -> Color.parseColor("#6638BDF8")
            ButtonColorStyle.SWITCH_NEON -> when (input) {
                rightIn, downIn -> Color.parseColor("#66FF3E3E")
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
                rightIn -> Color.parseColor("#66EF4444")
                downIn -> Color.parseColor("#66FACC15")
                upIn -> Color.parseColor("#663B82F6")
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

        val dominantInput = dpadInputs.maxByOrNull { directionGlows[it] ?: 0f }
        val accentCol = (resolveArmGlowColor(dominantInput) and 0x00FFFFFF) or 0xFF000000.toInt()
        val topCol = bodyPaint.color
        val botCol = centerDishPaint.color
        val rimCol = bevelLightPaint.color

        // 1. Recessed rounded-cross dark socket housing + subtle rim border (zero circular disc)
        val socketPad = (armWidth * 0.14f).coerceIn(4f, (size - crossArmLen) * 0.38f)
        val socketPath = buildUnifiedCrossPath(
            cx = cx,
            cy = cy + 1.5f,
            armWidth = armWidth + socketPad * 2f,
            armLen = crossArmLen + socketPad * 2f,
            outerCornerRadius = outerCornerR + socketPad * 0.35f,
            innerFilletRadius = (innerFilletR - socketPad * 0.15f).coerceAtLeast(1.5f),
        )
        canvas.drawPath(socketPath, socketFillPaint)
        socketShadowStrokePaint.strokeWidth = (2.4f * density).coerceAtLeast(2f)
        canvas.drawPath(socketPath, socketShadowStrokePaint)
        socketRimPaint.strokeWidth = (1.5f * density).coerceAtLeast(1.5f)
        socketRimPaint.color = lerpColor(
            withAlpha(rimCol, 0.38f),
            withAlpha(accentCol, 0.70f),
            press * 0.50f,
        )
        canvas.drawPath(socketPath, socketRimPaint)

        // 2. 5-step extruded 3D dark skirt underneath dynamically shifting opposite tilt and compressing on press
        val capOffsetX = smoothTiltX * skirtDepthPx * 0.14f
        val capOffsetY = press * skirtDepthPx * 0.36f + smoothTiltY * skirtDepthPx * 0.22f
        val capAnchorX = cx + capOffsetX
        val capAnchorY = cy + capOffsetY
        val skirtBaseX = cx - smoothTiltX * skirtDepthPx * 0.24f
        val skirtBaseY = cy + skirtDepthPx * (1f - 0.30f * downGlow + 0.22f * upGlow)
        val skirtDark = lerpColor(botCol, Color.BLACK, 0.62f)
        val skirtMid = lerpColor(botCol, Color.BLACK, 0.38f)

        val baseShadowPath = buildUnifiedCrossPath(
            cx = skirtBaseX,
            cy = skirtBaseY + 3f,
            armWidth = armWidth,
            armLen = crossArmLen,
            outerCornerRadius = outerCornerR,
            innerFilletRadius = innerFilletR,
        )
        skirtPaint.color = Color.argb(143, 0, 0, 0)
        canvas.drawPath(baseShadowPath, skirtPaint)

        for (step in 5 downTo 1) {
            val t = step / 5f
            val lx = skirtBaseX + (capAnchorX - skirtBaseX) * (1f - t)
            val ly = skirtBaseY + (capAnchorY - skirtBaseY) * (1f - t)
            val stepPath = buildUnifiedCrossPath(
                cx = lx,
                cy = ly,
                armWidth = armWidth,
                armLen = crossArmLen,
                outerCornerRadius = outerCornerR,
                innerFilletRadius = innerFilletR,
            )
            skirtPaint.color = lerpColor(skirtMid, skirtDark, t)
            canvas.drawPath(stepPath, skirtPaint)
        }

        // 3. Visible physical 3D perspective tilt + directional translation + slight press sink
        val crossPath = buildUnifiedCrossPath(
            cx = cx,
            cy = cy,
            armWidth = armWidth,
            armLen = crossArmLen,
            outerCornerRadius = outerCornerR,
            innerFilletRadius = innerFilletR,
        )
        val bevelInsetPx = (2.8f * density).coerceAtMost(armWidth * 0.14f)
        val innerCrossPath = buildUnifiedCrossPath(
            cx = cx,
            cy = cy,
            armWidth = (armWidth - bevelInsetPx * 2f).coerceAtLeast(8f),
            armLen = (crossArmLen - bevelInsetPx * 2f).coerceAtLeast(16f),
            outerCornerRadius = (outerCornerR - bevelInsetPx * 0.4f).coerceAtLeast(1f),
            innerFilletRadius = (innerFilletR + bevelInsetPx * 0.3f).coerceAtLeast(1f),
        )

        val capScale = 1f - 0.015f * press
        dpadCamera.save()
        dpadCamera.setLocation(0f, 0f, -28f)
        dpadCamera.rotateX(-smoothTiltY * 8.5f)
        dpadCamera.rotateY(smoothTiltX * 8.5f)
        dpadCamera.getMatrix(dpadMatrix)
        dpadCamera.restore()
        dpadMatrix.preScale(capScale, capScale)
        dpadMatrix.preTranslate(-cx, -cy)
        dpadMatrix.postTranslate(cx + capOffsetX, cy + capOffsetY)

        canvas.save()
        canvas.concat(dpadMatrix)

        // Sculpted beveled outer top cap
        val halfArmL = crossArmLen * 0.5f
        val lightTop = lerpColor(topCol, Color.WHITE, 0.14f)
        val darkBot = lerpColor(botCol, Color.BLACK, 0.20f)
        val lx = (-smoothTiltX).coerceIn(-1f, 1f)
        val ly = (-1f - smoothTiltY * 0.6f).coerceIn(-1.4f, 0.6f)

        canvas.save()
        canvas.clipPath(crossPath)
        bodyPaint.shader = LinearGradient(
            cx + lx * halfArmL,
            cy + ly * halfArmL,
            cx - lx * halfArmL,
            cy - ly * halfArmL,
            intArrayOf(lightTop, topCol, darkBot),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(crossPath, bodyPaint)
        bodyPaint.shader = null

        if (press > 0.01f) {
            val glowCenterX = cx + smoothTiltX * halfArmL * 0.62f
            val glowCenterY = cy + smoothTiltY * halfArmL * 0.62f
            activeGlowPaint.shader = RadialGradient(
                glowCenterX,
                glowCenterY,
                crossArmLen * 0.50f,
                withAlpha(accentCol, 0.50f * press),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(glowCenterX, glowCenterY, crossArmLen * 0.50f, activeGlowPaint)
            activeGlowPaint.shader = null
        }

        val hl = halfArmL
        dpadInputs.forEach { input ->
            val glow = directionGlows[input] ?: 0f
            if (glow > 0.01f) {
                val armGlowCol = resolveArmGlowColor(input)
                activeGlowPaint.color = withAlpha(armGlowCol, glow * 0.45f)
                val armRect = when (input) {
                    upIn -> RectF(cx - hw, cy - hl, cx + hw, cy - hw)
                    downIn -> RectF(cx - hw, cy + hw, cx + hw, cy + hl)
                    leftIn -> RectF(cx - hl, cy - hw, cx - hw, cy + hw)
                    rightIn -> RectF(cx + hw, cy - hw, cx + hl, cy + hw)
                    else -> null
                }
                if (armRect != null) {
                    canvas.drawRoundRect(armRect, outerCornerR, outerCornerR, activeGlowPaint)
                }
            }
        }
        canvas.restore()

        // Inner bevel cross
        val satinTop = lerpColor(topCol, botCol, 0.25f)
        val satinBot = lerpColor(botCol, Color.BLACK, 0.12f)
        canvas.save()
        canvas.clipPath(innerCrossPath)
        innerBevelPaint.shader = LinearGradient(
            cx - smoothTiltX * halfArmL * 0.4f,
            cy - halfArmL * 0.85f - smoothTiltY * 14f,
            cx + smoothTiltX * halfArmL * 0.4f,
            cy + halfArmL * 0.85f + smoothTiltY * 14f,
            satinTop,
            satinBot,
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(innerCrossPath, innerBevelPaint)
        innerBevelPaint.shader = null
        canvas.restore()

        innerBevelStrokePaint.strokeWidth = (1.2f * density).coerceAtLeast(1.2f)
        innerBevelStrokePaint.color = Color.argb(26, 255, 255, 255)
        canvas.drawPath(innerCrossPath, innerBevelStrokePaint)

        // Crisp outer rim stroke
        val normalStrokePx = (1.4f * density).coerceAtLeast(1.4f)
        val pressedStrokePx = (2.3f * density).coerceAtLeast(2.3f)
        activeStrokePaint.strokeWidth = normalStrokePx + (pressedStrokePx - normalStrokePx) * press
        activeStrokePaint.strokeJoin = Paint.Join.ROUND
        activeStrokePaint.color = lerpColor(withAlpha(rimCol, 0.68f), accentCol, press)
        canvas.drawPath(crossPath, activeStrokePaint)

        // Directional arrows brightening/glowing when pressed
        val arrowDist = crossArmLen * 0.33f
        val arrowSize = armWidth * 0.19f
        val idleArrowCol = when (style) {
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
        drawArrow(canvas, cx, cy - arrowDist, arrowSize, 0f, upGlow, idleArrowCol, (resolveArmGlowColor(upIn) and 0x00FFFFFF) or 0xFF000000.toInt())
        drawArrow(canvas, cx + arrowDist, cy, arrowSize, 90f, rightGlow, idleArrowCol, (resolveArmGlowColor(rightIn) and 0x00FFFFFF) or 0xFF000000.toInt())
        drawArrow(canvas, cx, cy + arrowDist, arrowSize, 180f, downGlow, idleArrowCol, (resolveArmGlowColor(downIn) and 0x00FFFFFF) or 0xFF000000.toInt())
        drawArrow(canvas, cx - arrowDist, cy, arrowSize, 270f, leftGlow, idleArrowCol, (resolveArmGlowColor(leftIn) and 0x00FFFFFF) or 0xFF000000.toInt())

        // Recessed center thumb dish
        val dishRadius = armWidth * 0.35f
        val focusX = cx - smoothTiltX * dishRadius * 0.24f
        val focusY = cy + 1.4f - smoothTiltY * dishRadius * 0.24f
        centerDishPaint.shader = RadialGradient(
            focusX,
            focusY,
            dishRadius,
            Color.argb(138, 0, 0, 0),
            withAlpha(botCol, 0.82f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, dishRadius, centerDishPaint)
        centerDishPaint.shader = null

        val crescentAngle = if (kotlin.math.hypot(smoothTiltX.toDouble(), smoothTiltY.toDouble()) > 0.05) {
            Math.toDegrees(kotlin.math.atan2((-smoothTiltY).toDouble(), (-smoothTiltX).toDouble())).toFloat() - 55f
        } else {
            205f
        }
        cradleCrescentPaint.strokeWidth = (1.5f * density).coerceAtLeast(1.5f)
        cradleCrescentPaint.color = lerpColor(Color.argb(46, 255, 255, 255), withAlpha(accentCol, 0.45f), press * 0.5f)
        cradleBounds.set(cx - dishRadius, cy - dishRadius, cx + dishRadius, cy + dishRadius)
        canvas.drawArc(cradleBounds, crescentAngle, 110f, false, cradleCrescentPaint)

        if (!centerMark.isNullOrEmpty()) {
            centerMarkPaint.textSize = (dishRadius * 1.15f).coerceAtLeast(10f)
            centerMarkPaint.color = idleArrowCol
            val fm = centerMarkPaint.fontMetrics
            val textY = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(centerMark, cx, textY, centerMarkPaint)
        }

        canvas.restore()
    }

    private fun drawVolumetricStickKnob(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        knobR: Float,
        press: Float,
        topCol: Int,
        botCol: Int,
        rimCol: Int,
        accentCol: Int,
        density: Float,
    ) {
        val skirtDepth = (4.8f * density).coerceAtMost(knobR * 0.20f)
        val capY = cy + skirtDepth * 0.35f * press
        val capR = knobR * (1f - 0.03f * press)

        // 1. Contact shadow & 3-step extruded 3D dark skirt
        val baseSkirtY = cy + skirtDepth * (1f - 0.16f * press)
        val skirtDark = lerpColor(botCol, Color.BLACK, 0.62f)
        val skirtMid = lerpColor(botCol, Color.BLACK, 0.36f)
        skirtPaint.color = Color.argb(148, 0, 0, 0)
        canvas.drawCircle(cx, baseSkirtY + 2f * density, capR * 1.02f, skirtPaint)
        for (step in 3 downTo 1) {
            val t = step / 3f
            skirtPaint.color = lerpColor(skirtMid, skirtDark, t)
            canvas.drawCircle(cx, capY + (baseSkirtY - capY) * t, capR, skirtPaint)
        }

        // 2. Active press glow halo
        if (press > 0.01f) {
            val glowR = knobR * (1.18f + 0.12f * press)
            activeGlowPaint.shader = RadialGradient(
                cx,
                capY,
                glowR,
                withAlpha(accentCol, 0.45f * press),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, capY, glowR, activeGlowPaint)
            activeGlowPaint.shader = null
        }

        // 3. Sculpted radial cap body (high-contrast highlight so dark slate themes stay volumetric)
        val capTop = lerpColor(topCol, Color.WHITE, 0.28f)
        val capMid = lerpColor(topCol, Color.WHITE, 0.08f)
        val capBot = lerpColor(botCol, Color.BLACK, 0.26f)
        bodyPaint.shader = RadialGradient(
            cx - capR * 0.28f,
            capY - capR * 0.30f,
            capR * 1.45f,
            intArrayOf(capTop, capMid, capBot),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, capY, capR, bodyPaint)
        bodyPaint.shader = null

        // 4. Machined concentric grip rings
        innerBevelStrokePaint.strokeWidth = (1.1f * density).coerceAtLeast(1.1f)
        innerBevelStrokePaint.color = Color.argb(56, 255, 255, 255)
        canvas.drawCircle(cx, capY, capR * 0.80f, innerBevelStrokePaint)
        innerBevelStrokePaint.color = Color.argb(80, 0, 0, 0)
        canvas.drawCircle(cx, capY, capR * 0.58f, innerBevelStrokePaint)

        // 5. Recessed concave thumb dish
        val dishR = capR * 0.46f
        centerDishPaint.shader = RadialGradient(
            cx,
            capY + 1.2f * density,
            dishR,
            lerpColor(botCol, Color.BLACK, 0.45f),
            withAlpha(lerpColor(topCol, Color.WHITE, 0.10f), 0.88f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, capY, dishR, centerDishPaint)
        centerDishPaint.shader = null

        // 6. Specular highlight crescent arc & crisp outer bevel rim
        val specInset = (2.2f * density).coerceAtMost(capR * 0.14f)
        cradleCrescentPaint.strokeWidth = (1.8f * density).coerceAtLeast(1.5f)
        cradleCrescentPaint.color = lerpColor(Color.argb(96, 255, 255, 255), withAlpha(accentCol, 0.72f), press * 0.6f)
        cradleBounds.set(cx - capR + specInset, capY - capR + specInset, cx + capR - specInset, capY + capR - specInset)
        canvas.drawArc(cradleBounds, 205f, 130f, false, cradleCrescentPaint)

        val normalStrokePx = (1.4f * density).coerceAtLeast(1.4f)
        val pressedStrokePx = (2.3f * density).coerceAtLeast(2.3f)
        activeStrokePaint.strokeWidth = normalStrokePx + (pressedStrokePx - normalStrokePx) * press
        activeStrokePaint.color = lerpColor(withAlpha(rimCol, 0.78f), accentCol, press)
        canvas.drawCircle(cx, capY, (capR - 0.7f).coerceAtLeast(1f), activeStrokePaint)
    }

    private fun buildUnifiedCrossPath(
        cx: Float,
        cy: Float,
        armWidth: Float,
        armLen: Float,
        outerCornerRadius: Float,
        innerFilletRadius: Float,
    ): Path {
        val hw = armWidth * 0.5f
        val hl = armLen * 0.5f
        val maxCorner = (hl - hw) * 0.45f
        val rOut = outerCornerRadius.coerceIn(1f, minOf(hw * 0.85f, maxCorner))
        val rIn = innerFilletRadius.coerceIn(1f, (hl - hw - rOut).coerceAtLeast(1f))

        val x0 = cx - hl
        val x1 = cx - hw
        val x2 = cx + hw
        val x3 = cx + hl
        val y0 = cy - hl
        val y1 = cy - hw
        val y2 = cy + hw
        val y3 = cy + hl

        return Path().apply {
            moveTo(x1 + rOut, y0)
            lineTo(x2 - rOut, y0)
            quadTo(x2, y0, x2, y0 + rOut)
            lineTo(x2, y1 - rIn)
            quadTo(x2, y1, x2 + rIn, y1)
            lineTo(x3 - rOut, y1)
            quadTo(x3, y1, x3, y1 + rOut)
            lineTo(x3, y2 - rOut)
            quadTo(x3, y2, x3 - rOut, y2)
            lineTo(x2 + rIn, y2)
            quadTo(x2, y2, x2, y2 + rIn)
            lineTo(x2, y3 - rOut)
            quadTo(x2, y3, x2 - rOut, y3)
            lineTo(x1 + rOut, y3)
            quadTo(x1, y3, x1, y3 - rOut)
            lineTo(x1, y2 + rIn)
            quadTo(x1, y2, x1 - rIn, y2)
            lineTo(x0 + rOut, y2)
            quadTo(x0, y2, x0, y2 - rOut)
            lineTo(x0, y1 + rOut)
            quadTo(x0, y1, x0 + rOut, y1)
            lineTo(x1 - rIn, y1)
            quadTo(x1, y1, x1, y1 - rIn)
            lineTo(x1, y0 + rOut)
            quadTo(x1, y0, x1 + rOut, y0)
            close()
        }
    }

    private fun withAlpha(color: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    private fun lerpColor(startColor: Int, endColor: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val a = (Color.alpha(startColor) + (Color.alpha(endColor) - Color.alpha(startColor)) * f).toInt().coerceIn(0, 255)
        val r = (Color.red(startColor) + (Color.red(endColor) - Color.red(startColor)) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(startColor) + (Color.green(endColor) - Color.green(startColor)) * f).toInt().coerceIn(0, 255)
        val b = (Color.blue(startColor) + (Color.blue(endColor) - Color.blue(startColor)) * f).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    private fun drawArrow(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        angle: Float,
        glow: Float,
        idleColor: Int,
        glowColor: Int,
    ) {
        canvas.save()
        canvas.rotate(angle, x, y)

        if (cachedArrowSize != size || cachedArrowX != x || cachedArrowY != y) {
            arrowPathCache.reset()
            arrowPathCache.moveTo(x, y - size * 1.05f)
            arrowPathCache.lineTo(x + size * 0.88f, y + size * 0.65f)
            arrowPathCache.lineTo(x - size * 0.88f, y + size * 0.65f)
            arrowPathCache.close()
            cachedArrowSize = size
            cachedArrowX = x
            cachedArrowY = y
        }

        canvas.save()
        canvas.translate(0f, 1.2f)
        canvas.drawPath(arrowPathCache, arrowShadowPaint)
        canvas.restore()

        arrowPaint.color = lerpColor(idleColor, glowColor, glow)
        canvas.drawPath(arrowPathCache, arrowPaint)
        if (glow > 0.01f) {
            arrowActiveStrokePaint.strokeWidth = 1.6f
            arrowActiveStrokePaint.color = withAlpha(glowColor, 0.85f * glow)
            canvas.drawPath(arrowPathCache, arrowActiveStrokePaint)
        }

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
