package com.keyboardini.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.keyboardini.app.R
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

class TouchpadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onMove(dx: Int, dy: Int)
        fun onScroll(dy: Int, dx: Int)
        fun onZoom(delta: Int)
        fun onThreeFingerSwipe(direction: String)
        fun onLeftClick()
        fun onRightClick()
        fun onDragStateChanged(dragging: Boolean)
    }

    var listener: Listener? = null
    var sensitivity: Float = 1.5f
    var scrollSpeed: Float = 1.0f
    var naturalScroll: Boolean = true
    var tapToClick: Boolean = true
    var hapticsEnabled: Boolean = true
    var leftHanded: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val cornerRadius = dp(22f)
    private val scrollStripWidth = dp(48f)
    private val tapSlop = dp(10f)
    private val tapMaxMs = 220L
    private val doubleTapWindowMs = 260L

    private val bgRect = RectF()
    private val clipPath = Path()
    private val mouseRect = RectF()
    private val wheelRect = RectF()
    private val chevronPath = Path()
    private var glowRadius = 0f
    private var cachedGlowShader: RadialGradient? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.touchpad_bg)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = ContextCompat.getColor(context, R.color.touchpad_border)
    }
    private val watermarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ContextCompat.getColor(context, R.color.touchpad_watermark)
    }
    private val scrollTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.touchpad_scroll_track)
    }
    private val scrollActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(4f)
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.touchpad_scroll_active)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowColor = ContextCompat.getColor(context, R.color.touchpad_touch_glow)

    // Gesture state
    private enum class Mode { IDLE, MOVE, EDGE_SCROLL, TWO_FINGER, THREE_FINGER }
    private var mode = Mode.IDLE

    private var downTime = 0L
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastPinchSpan = 0f
    private var remZoom = 0f
    private var threeStartX = 0f
    private var threeStartY = 0f
    private var threeFired = false
    private var maxPointers = 0
    private var movedBeyondSlop = false

    private var lastTapUpTime = 0L
    private var isDragLocked = false

    // Fractional accumulators for smooth precision movement & scrolling
    private var remX = 0f
    private var remY = 0f
    private var remScrollY = 0f
    private var remScrollX = 0f

    // Visual touch feedback (supports 1, 2, 3+ simultaneous finger circles)
    private data class TouchDot(val x: Float, val y: Float)
    private val activeDots = mutableListOf<TouchDot>()
    private var touchActive = false
    private var touchY = 0f

    private fun updateActiveDots(event: MotionEvent, excludeIndex: Int = -1) {
        activeDots.clear()
        for (i in 0 until event.pointerCount) {
            if (i == excludeIndex) continue
            activeDots.add(TouchDot(event.getX(i), event.getY(i)))
        }
        touchActive = activeDots.isNotEmpty()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val inset = dp(0.6f)
        bgRect.set(inset, inset, w - inset, h - inset)
        clipPath.reset()
        clipPath.addRoundRect(bgRect, cornerRadius, cornerRadius, Path.Direction.CW)
        glowRadius = dp(58f)
        cachedGlowShader = RadialGradient(
            0f, 0f, glowRadius,
            glowColor, 0x00000000,
            Shader.TileMode.CLAMP
        )
        glowPaint.shader = cachedGlowShader
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Main rounded touchpad surface
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, borderPaint)

        // Subtle touch glow circles under every active finger (zero allocations per frame)
        if (activeDots.isNotEmpty() && mode != Mode.EDGE_SCROLL && cachedGlowShader != null) {
            canvas.save()
            canvas.clipPath(clipPath)
            for (dot in activeDots) {
                canvas.save()
                canvas.translate(dot.x, dot.y)
                canvas.drawCircle(0f, 0f, glowRadius, glowPaint)
                canvas.restore()
            }
            canvas.restore()
        }

        // Centered mouse watermark (shifted slightly away from the scroll strip)
        val cx = if (leftHanded) {
            (width + scrollStripWidth * 0.45f) * 0.5f
        } else {
            (width - scrollStripWidth * 0.45f) * 0.5f
        }
        val cy = height * 0.5f
        val mw = dp(24f)
        val mh = dp(36f)
        mouseRect.set(cx - mw / 2f, cy - mh / 2f, cx + mw / 2f, cy + mh / 2f)
        canvas.drawRoundRect(mouseRect, mw / 2f, mw / 2f, watermarkPaint)
        // Divider line & wheel pill
        canvas.drawLine(cx - mw / 2f + dp(1f), cy - dp(4f), cx + mw / 2f - dp(1f), cy - dp(4f), watermarkPaint)
        canvas.drawLine(cx, cy - mh / 2f, cx, cy - dp(4f), watermarkPaint)
        wheelRect.set(cx - dp(2.2f), cy - dp(13f), cx + dp(2.2f), cy - dp(7f))
        canvas.drawRoundRect(wheelRect, dp(2f), dp(2f), watermarkPaint)

        // Edge scroll strip (right edge by default, left edge in Left-Handed mode): ^  |  v
        val sx = if (leftHanded) dp(24f) else width - dp(24f)
        val topChevY = dp(30f)
        val botChevY = height - dp(30f)
        val trackTop = dp(52f)
        val trackBot = height - dp(52f)
        val chev = dp(5.5f)

        val stripPaint = if (mode == Mode.EDGE_SCROLL) scrollActivePaint else scrollTrackPaint

        // Up chevron
        chevronPath.reset()
        chevronPath.moveTo(sx - chev, topChevY + chev * 0.6f)
        chevronPath.lineTo(sx, topChevY - chev * 0.5f)
        chevronPath.lineTo(sx + chev, topChevY + chev * 0.6f)
        canvas.drawPath(chevronPath, scrollTrackPaint)

        // Track line
        if (trackBot > trackTop) {
            canvas.drawLine(sx, trackTop, sx, trackBot, scrollTrackPaint)
        }

        // Active scroll thumb glow when edge-scrolling
        if (mode == Mode.EDGE_SCROLL && touchActive && trackBot > trackTop) {
            val thumbHalf = dp(22f)
            val clampedY = touchY.coerceIn(trackTop + thumbHalf, trackBot - thumbHalf)
            canvas.drawLine(sx, clampedY - thumbHalf, sx, clampedY + thumbHalf, stripPaint)
        }

        // Down chevron
        chevronPath.reset()
        chevronPath.moveTo(sx - chev, botChevY - chev * 0.6f)
        chevronPath.lineTo(sx, botChevY + chev * 0.5f)
        chevronPath.lineTo(sx + chev, botChevY - chev * 0.6f)
        canvas.drawPath(chevronPath, scrollTrackPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val now = System.currentTimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downTime = now
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                touchY = event.y
                updateActiveDots(event)
                maxPointers = 1
                movedBeyondSlop = false
                remX = 0f
                remY = 0f
                remScrollY = 0f
                remScrollX = 0f

                val inScrollStrip = if (leftHanded) {
                    event.x <= scrollStripWidth
                } else {
                    event.x >= width - scrollStripWidth
                }
                mode = if (inScrollStrip) {
                    Mode.EDGE_SCROLL
                } else {
                    // Double-tap-and-drag detection
                    if (tapToClick && (now - lastTapUpTime) <= doubleTapWindowMs) {
                        isDragLocked = true
                        listener?.onDragStateChanged(true)
                        vibrateLight()
                    }
                    Mode.MOVE
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                updateActiveDots(event)
                maxPointers = maxOf(maxPointers, event.pointerCount)
                if (event.pointerCount == 2) {
                    if (isDragLocked) {
                        isDragLocked = false
                        listener?.onDragStateChanged(false)
                    }
                    mode = Mode.TWO_FINGER
                    lastX = (event.getX(0) + event.getX(1)) * 0.5f
                    lastY = (event.getY(0) + event.getY(1)) * 0.5f
                    lastPinchSpan = hypot(
                        (event.getX(0) - event.getX(1)).toDouble(),
                        (event.getY(0) - event.getY(1)).toDouble()
                    ).toFloat()
                    remScrollY = 0f
                    remScrollX = 0f
                    remZoom = 0f
                } else if (event.pointerCount >= 3) {
                    mode = Mode.THREE_FINGER
                    threeStartX = (event.getX(0) + event.getX(1) + event.getX(2)) / 3f
                    threeStartY = (event.getY(0) + event.getY(1) + event.getY(2)) / 3f
                    threeFired = false
                    movedBeyondSlop = true
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                updateActiveDots(event)
                if (mode == Mode.THREE_FINGER && event.pointerCount >= 3) {
                    if (!threeFired) {
                        val cx3 = (event.getX(0) + event.getX(1) + event.getX(2)) / 3f
                        val cy3 = (event.getY(0) + event.getY(1) + event.getY(2)) / 3f
                        val dx3 = cx3 - threeStartX
                        val dy3 = cy3 - threeStartY
                        val thresh = dp(48f)
                        if (abs(dx3) > thresh || abs(dy3) > thresh) {
                            threeFired = true
                            vibrateLight()
                            val dir = if (abs(dx3) > abs(dy3)) {
                                if (dx3 > 0) "RIGHT" else "LEFT"
                            } else {
                                if (dy3 < 0) "UP" else "DOWN"
                            }
                            listener?.onThreeFingerSwipe(dir)
                        }
                    }
                } else if (mode == Mode.TWO_FINGER && event.pointerCount >= 2) {
                    val mx = (event.getX(0) + event.getX(1)) * 0.5f
                    val my = (event.getY(0) + event.getY(1)) * 0.5f
                    val dx = mx - lastX
                    val dy = my - lastY
                    val span = hypot(
                        (event.getX(0) - event.getX(1)).toDouble(),
                        (event.getY(0) - event.getY(1)).toDouble()
                    ).toFloat()
                    val dSpan = span - lastPinchSpan
                    lastX = mx
                    lastY = my
                    lastPinchSpan = span
                    touchY = my

                    val moveMag = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    if (moveMag > dp(2f) || abs(dSpan) > dp(4f)) {
                        movedBeyondSlop = true
                    }

                    // If fingers are spreading/pinching significantly more than translating -> Zoom
                    if (abs(dSpan) > moveMag * 1.4f && abs(dSpan) > dp(2.5f)) {
                        remZoom += dSpan / dp(26f)
                        val iz = if (abs(remZoom) >= 1f) remZoom.toInt() else 0
                        if (iz != 0) {
                            remZoom -= iz
                            listener?.onZoom(iz.coerceIn(-4, 4))
                        }
                    } else {
                        dispatchScroll(dy, dx)
                    }
                } else if (mode == Mode.EDGE_SCROLL) {
                    val dy = event.y - lastY
                    lastY = event.y
                    touchY = event.y
                    if (abs(event.y - downY) > tapSlop) {
                        movedBeyondSlop = true
                    }
                    dispatchScroll(dy, 0f)
                } else if (mode == Mode.MOVE && event.pointerCount == 1) {
                    val rawDx = event.x - lastX
                    val rawDy = event.y - lastY
                    lastX = event.x
                    lastY = event.y
                    touchY = event.y

                    if (!movedBeyondSlop && hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > tapSlop) {
                        movedBeyondSlop = true
                    }

                    // Gentle pointer acceleration for fast flicks
                    val dist = hypot(rawDx.toDouble(), rawDy.toDouble()).toFloat()
                    val accel = 1f + (dist / dp(18f)).coerceAtMost(2.2f).pow(1.25f) * 0.45f
                    val scale = sensitivity * accel * (160f / resources.displayMetrics.densityDpi) * 1.65f

                    remX += rawDx * scale
                    remY += rawDy * scale

                    val ix = remX.roundToInt()
                    val iy = remY.roundToInt()
                    if (ix != 0 || iy != 0) {
                        remX -= ix
                        remY -= iy
                        listener?.onMove(ix, iy)
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                updateActiveDots(event, excludeIndex = event.actionIndex)
                if (event.pointerCount <= 2 && mode == Mode.TWO_FINGER) {
                    val remainingIdx = if (event.actionIndex == 0) 1 else 0
                    if (remainingIdx < event.pointerCount) {
                        lastX = event.getX(remainingIdx)
                        lastY = event.getY(remainingIdx)
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val elapsed = now - downTime
                if (isDragLocked) {
                    isDragLocked = false
                    listener?.onDragStateChanged(false)
                } else if (event.actionMasked == MotionEvent.ACTION_UP && !movedBeyondSlop && elapsed <= tapMaxMs) {
                    if (maxPointers >= 2) {
                        vibrateLight()
                        listener?.onRightClick()
                    } else if (tapToClick && mode == Mode.MOVE) {
                        lastTapUpTime = now
                        vibrateLight()
                        listener?.onLeftClick()
                    }
                }
                mode = Mode.IDLE
                activeDots.clear()
                touchActive = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dispatchScroll(rawDy: Float, rawDx: Float) {
        // Default: dragging finger down scrolls page down (wheel = -1). Natural scroll flips it.
        val dir = if (naturalScroll) 1f else -1f
        val stepPx = dp(22f) / scrollSpeed.coerceIn(0.3f, 3.0f)

        remScrollY += (rawDy * dir) / stepPx
        remScrollX += (rawDx * dir) / (stepPx * 1.4f)

        val sy = if (abs(remScrollY) >= 1f) remScrollY.toInt() else 0
        val sx = if (abs(remScrollX) >= 1f) remScrollX.toInt() else 0

        if (sy != 0 || sx != 0) {
            remScrollY -= sy
            remScrollX -= sx
            // Keep scroll ticks crisp
            listener?.onScroll(sy.coerceIn(-6, 6), sx.coerceIn(-6, 6))
        }
    }

    private fun vibrateLight() {
        if (hapticsEnabled) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
}
