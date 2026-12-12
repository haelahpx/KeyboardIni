package com.keyboardini.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.keyboardini.app.R
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

class GamepadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class LayoutStyle { PS, XBOX }

    interface Listener {
        fun onButton(name: String, pressed: Boolean)
        fun onStick(stick: String, x: Int, y: Int)
        fun onRequestSavedPositions(landscape: Boolean): Map<String, Pair<Float, Float>>
        fun onSavePositions(landscape: Boolean, positions: Map<String, Pair<Float, Float>>)
        fun onRequestSavedScales(landscape: Boolean): Map<String, Float>
        fun onSaveScales(landscape: Boolean, scales: Map<String, Float>)
        fun onEditSelectionChanged(selectedId: String?)
    }

    var listener: Listener? = null
    var hapticsEnabled: Boolean = true
    var layoutStyle: LayoutStyle = LayoutStyle.PS
        set(value) {
            if (field != value) {
                field = value
                rebuildControls(width, height)
                invalidate()
            }
        }

    var editMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value) releaseAll()
                dragTargetKey = null
                selectedKey = null
                listener?.onEditSelectionChanged(null)
                invalidate()
            }
        }

    var isFullscreen: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var selectedKey: String? = null
        private set

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private data class PadButton(
        val id: String,
        val label: String,
        val rect: RectF,
        val isCircle: Boolean,
        val accentColor: Int
    )

    private data class AnalogStick(
        val id: String,
        val groupKey: String,
        var cx: Float = 0f,
        var cy: Float = 0f,
        var baseRadius: Float = 0f,
        var knobRadius: Float = 0f,
        var knobX: Float = 0f,
        var knobY: Float = 0f,
        var lastSentX: Int = 0,
        var lastSentY: Int = 0,
        var activePointerId: Int = -1
    )

    private val buttons = mutableListOf<PadButton>()
    private val leftStick = AnalogStick("L", "L_STICK")
    private val rightStick = AnalogStick("R", "R_STICK")

    private val customPositions = mutableMapOf<String, Pair<Float, Float>>()
    private val customScales = mutableMapOf<String, Float>()

    private var dragTargetKey: String? = null
    private var dragLastX = 0f
    private var dragLastY = 0f

    private val pointerButtons = mutableMapOf<Int, String>()
    private val pressedButtons = mutableSetOf<String>()

    private val bgRect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.touchpad_bg)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = ContextCompat.getColor(context, R.color.touchpad_border)
    }
    private val btnShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#33000000")
    }
    private val btnFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val btnStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.8f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val stickOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#24242C")
    }
    private val stickInnerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
        color = Color.parseColor("#3D3D4A")
    }
    private val stickKnobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#5148C4")
    }
    private val stickKnobCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#8C85ED")
    }
    private val editOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = Color.parseColor("#888C85ED")
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
    }
    private val selectedOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
        color = Color.parseColor("#8C85ED")
    }

    fun isLandscapeOrientation(): Boolean = width > height

    fun reloadPreset() {
        if (width <= 0 || height <= 0) return
        customPositions.clear()
        customScales.clear()
        val land = width > height
        listener?.onRequestSavedPositions(land)?.let { customPositions.putAll(it) }
        listener?.onRequestSavedScales(land)?.let { customScales.putAll(it) }
        selectedKey = null
        listener?.onEditSelectionChanged(null)
        rebuildControls(width, height)
        invalidate()
    }

    fun scaleSelected(delta: Float) {
        val key = selectedKey ?: return
        val cur = customScales[key] ?: 1f
        val next = (cur + delta).coerceIn(0.65f, 1.55f)
        customScales[key] = next
        rebuildControls(width, height)
        listener?.onSaveScales(width > height, customScales.toMap())
        invalidate()
    }

    fun resetCustomLayout() {
        customPositions.clear()
        customScales.clear()
        selectedKey = null
        listener?.onEditSelectionChanged(null)
        rebuildControls(width, height)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bgRect.set(dp(1f), dp(1f), w - dp(1f), h - dp(1f))
        reloadPreset()
    }

    private fun posOrDefault(key: String, defX: Float, defY: Float, w: Int, h: Int): Pair<Float, Float> {
        val saved = customPositions[key] ?: return defX to defY
        return (saved.first.coerceIn(0.05f, 0.95f) * w) to (saved.second.coerceIn(0.05f, 0.95f) * h)
    }

    private fun scaleFor(key: String): Float = customScales[key] ?: 1f

    private fun rebuildControls(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        buttons.clear()

        val isPs = layoutStyle == LayoutStyle.PS
        val isLandscape = w > h
        val pad = dp(14f)

        val shH = if (isLandscape) dp(36f) else dp(38f)
        val shW = if (isLandscape) (w * 0.145f).coerceAtMost(dp(104f)) else (w - pad * 5) / 4f
        val shY = pad + shH / 2f
        val shColor = Color.parseColor("#8C85ED")

        fun addRectButton(id: String, label: String, defCx: Float, defCy: Float, bw: Float, bh: Float, color: Int) {
            val (cx, cy) = posOrDefault(id, defCx, defCy, w, h)
            val s = scaleFor(id)
            val sw = bw * s
            val sh = bh * s
            buttons.add(
                PadButton(id, label, RectF(cx - sw / 2f, cy - sh / 2f, cx + sw / 2f, cy + sh / 2f), false, color)
            )
        }

        if (isLandscape) {
            addRectButton("L2", if (isPs) "L2" else "LT", pad + shW / 2f, shY, shW, shH, shColor)
            addRectButton("L1", if (isPs) "L1" else "LB", pad + shW * 1.5f + dp(8f), shY, shW, shH, shColor)
            addRectButton("R1", if (isPs) "R1" else "RB", w - pad - shW * 1.5f - dp(8f), shY, shW, shH, shColor)
            addRectButton("R2", if (isPs) "R2" else "RT", w - pad - shW / 2f, shY, shW, shH, shColor)

            val menuW = dp(64f)
            val menuH = dp(28f)
            addRectButton("SELECT", if (isPs) "SHARE" else "VIEW", w / 2f - menuW / 2f - dp(6f), shY, menuW, menuH, Color.parseColor("#A19E95"))
            addRectButton("START", if (isPs) "OPT" else "MENU", w / 2f + menuW / 2f + dp(6f), shY, menuW, menuH, Color.parseColor("#A19E95"))

            val stickR = min(w * 0.095f, h * 0.21f).coerceIn(dp(42f), dp(66f))
            val (lsx, lsy) = posOrDefault("L_STICK", pad + stickR + dp(12f), h * 0.62f, w, h)
            setStickBounds(leftStick, lsx, lsy, stickR * scaleFor("L_STICK"))

            val (rsx, rsy) = posOrDefault("R_STICK", w * 0.65f, h * 0.72f, w, h)
            setStickBounds(rightStick, rsx, rsy, stickR * 0.88f * scaleFor("R_STICK"))

            addDpad(w * 0.35f, h * 0.72f, min(w, h) * 0.11f, w, h)
            addFaceButtons(w - pad - stickR - dp(16f), h * 0.54f, min(w * 0.085f, h * 0.17f), isPs, w, h)
        } else {
            val gap = dp(8f)
            addRectButton("L2", if (isPs) "L2" else "LT", pad + shW / 2f, shY, shW, shH, shColor)
            addRectButton("L1", if (isPs) "L1" else "LB", pad + shW * 1.5f + gap, shY, shW, shH, shColor)
            addRectButton("R1", if (isPs) "R1" else "RB", pad + shW * 2.5f + gap * 2, shY, shW, shH, shColor)
            addRectButton("R2", if (isPs) "R2" else "RT", w - pad - shW / 2f, shY, shW, shH, shColor)

            val midY = pad + shH + (h - shH) * 0.27f
            addDpad(w * 0.25f, midY, min(w * 0.11f, dp(42f)), w, h)
            addFaceButtons(w * 0.75f, midY, min(w * 0.135f, dp(52f)), isPs, w, h)

            val menuW = dp(72f)
            val menuH = dp(28f)
            val menuY = pad + shH + (h - shH) * 0.52f
            addRectButton("SELECT", if (isPs) "SHARE" else "VIEW", w / 2f - menuW / 2f - dp(8f), menuY, menuW, menuH, Color.parseColor("#A19E95"))
            addRectButton("START", if (isPs) "OPTIONS" else "MENU", w / 2f + menuW / 2f + dp(8f), menuY, menuW, menuH, Color.parseColor("#A19E95"))

            val stickR = min(w * 0.17f, h * 0.135f).coerceIn(dp(46f), dp(68f))
            val stickY = h - pad - stickR - dp(12f)
            val (lsx, lsy) = posOrDefault("L_STICK", w * 0.26f, stickY, w, h)
            setStickBounds(leftStick, lsx, lsy, stickR * scaleFor("L_STICK"))

            val (rsx, rsy) = posOrDefault("R_STICK", w * 0.74f, stickY, w, h)
            setStickBounds(rightStick, rsx, rsy, stickR * scaleFor("R_STICK"))
        }
    }

    private fun setStickBounds(s: AnalogStick, cx: Float, cy: Float, radius: Float) {
        s.cx = cx
        s.cy = cy
        s.baseRadius = radius
        s.knobRadius = radius * 0.44f
        s.knobX = cx
        s.knobY = cy
    }

    private fun addDpad(cx: Float, cy: Float, arm: Float, w: Int, h: Int) {
        val c = Color.parseColor("#E4E1F8")
        val baseSize = arm * 0.96f
        val offset = arm * 0.95f

        fun addDir(id: String, label: String, defX: Float, defY: Float) {
            val (bx, by) = posOrDefault(id, defX, defY, w, h)
            val half = (baseSize * scaleFor(id)) / 2f
            buttons.add(PadButton(id, label, RectF(bx - half, by - half, bx + half, by + half), false, c))
        }

        addDir("DPAD_UP", "▲", cx, cy - offset)
        addDir("DPAD_DOWN", "▼", cx, cy + offset)
        addDir("DPAD_LEFT", "◀", cx - offset, cy)
        addDir("DPAD_RIGHT", "▶", cx + offset, cy)
    }

    private fun addFaceButtons(cx: Float, cy: Float, spread: Float, isPs: Boolean, w: Int, h: Int) {
        val baseR = (spread * 0.46f).coerceIn(dp(20f), dp(28f))
        val topLabel = if (isPs) "△" else "Y"
        val rightLabel = if (isPs) "○" else "B"
        val bottomLabel = if (isPs) "✕" else "A"
        val leftLabel = if (isPs) "□" else "X"

        val topColor = if (isPs) Color.parseColor("#34D399") else Color.parseColor("#FBBF24")
        val rightColor = if (isPs) Color.parseColor("#F87171") else Color.parseColor("#EF4444")
        val bottomColor = if (isPs) Color.parseColor("#60A5FA") else Color.parseColor("#22C55E")
        val leftColor = if (isPs) Color.parseColor("#F472B6") else Color.parseColor("#3B82F6")

        fun addFace(id: String, label: String, defX: Float, defY: Float, color: Int) {
            val (bx, by) = posOrDefault(id, defX, defY, w, h)
            val r = baseR * scaleFor(id)
            buttons.add(PadButton(id, label, RectF(bx - r, by - r, bx + r, by + r), true, color))
        }

        addFace("Y", topLabel, cx, cy - spread, topColor)
        addFace("B", rightLabel, cx + spread, cy, rightColor)
        addFace("A", bottomLabel, cx, cy + spread, bottomColor)
        addFace("X", leftLabel, cx - spread, cy, leftColor)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (isFullscreen) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        } else {
            val corner = dp(22f)
            canvas.drawRoundRect(bgRect, corner, corner, bgPaint)
            canvas.drawRoundRect(bgRect, corner, corner, borderPaint)
        }

        drawStick(canvas, leftStick, "L")
        drawStick(canvas, rightStick, "R")

        val shadowOff = dp(2.5f)
        for (b in buttons) {
            val isPressed = pressedButtons.contains(b.id)
            btnFillPaint.color = if (isPressed) b.accentColor else Color.parseColor("#25252D")
            btnStrokePaint.color = if (isPressed) b.accentColor else (b.accentColor and 0x77FFFFFF)

            if (b.isCircle) {
                val r = b.rect.width() / 2f
                if (!isPressed) {
                    canvas.drawCircle(b.rect.centerX(), b.rect.centerY() + shadowOff, r, btnShadowPaint)
                }
                canvas.drawCircle(b.rect.centerX(), b.rect.centerY(), r, btnFillPaint)
                canvas.drawCircle(b.rect.centerX(), b.rect.centerY(), r, btnStrokePaint)
            } else {
                val rad = dp(11f)
                if (!isPressed) {
                    canvas.drawRoundRect(
                        b.rect.left, b.rect.top + shadowOff,
                        b.rect.right, b.rect.bottom + shadowOff,
                        rad, rad, btnShadowPaint
                    )
                }
                canvas.drawRoundRect(b.rect, rad, rad, btnFillPaint)
                canvas.drawRoundRect(b.rect, rad, rad, btnStrokePaint)
            }

            textPaint.color = if (isPressed) Color.parseColor("#18181C") else b.accentColor
            val scale = scaleFor(b.id)
            textPaint.textSize = (if (b.isCircle) dp(18f) else if (b.label.length > 2) dp(10.5f) else dp(13f)) * scale.coerceIn(0.8f, 1.3f)
            val fm = textPaint.fontMetrics
            val ty = b.rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(b.label, b.rect.centerX(), ty, textPaint)
        }

        if (editMode) {
            drawEditOverlays(canvas)
        }
    }

    private fun drawEditOverlays(canvas: Canvas) {
        val pad = dp(5f)
        canvas.drawCircle(
            leftStick.cx, leftStick.cy, leftStick.baseRadius + pad,
            if (selectedKey == "L_STICK") selectedOutlinePaint else editOutlinePaint
        )
        canvas.drawCircle(
            rightStick.cx, rightStick.cy, rightStick.baseRadius + pad,
            if (selectedKey == "R_STICK") selectedOutlinePaint else editOutlinePaint
        )
        for (b in buttons) {
            val p = if (selectedKey == b.id) selectedOutlinePaint else editOutlinePaint
            if (b.isCircle) {
                canvas.drawCircle(b.rect.centerX(), b.rect.centerY(), b.rect.width() / 2f + pad, p)
            } else {
                canvas.drawRoundRect(
                    b.rect.left - pad, b.rect.top - pad,
                    b.rect.right + pad, b.rect.bottom + pad,
                    dp(12f), dp(12f), p
                )
            }
        }
    }

    private fun drawStick(canvas: Canvas, s: AnalogStick, label: String) {
        val active = s.activePointerId != -1
        canvas.drawCircle(s.cx, s.cy + dp(2f), s.baseRadius, btnShadowPaint)
        canvas.drawCircle(s.cx, s.cy, s.baseRadius, stickOuterPaint)
        stickInnerRingPaint.color = if (active) Color.parseColor("#8C85ED") else Color.parseColor("#3D3D4A")
        canvas.drawCircle(s.cx, s.cy, s.baseRadius, stickInnerRingPaint)
        canvas.drawCircle(s.cx, s.cy, s.baseRadius * 0.65f, stickInnerRingPaint)

        stickKnobPaint.color = if (active) Color.parseColor("#8C85ED") else Color.parseColor("#5148C4")
        canvas.drawCircle(s.knobX, s.knobY, s.knobRadius, stickKnobPaint)
        canvas.drawCircle(s.knobX, s.knobY, s.knobRadius * 0.72f, stickKnobCorePaint)

        textPaint.color = Color.parseColor("#18181C")
        textPaint.textSize = dp(11.5f)
        val fm = textPaint.fontMetrics
        val ty = s.knobY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, s.knobX, ty, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editMode) return handleEditTouch(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                handlePointerDown(pid, event.getX(idx), event.getY(idx))
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (leftStick.activePointerId == pid) updateStick(leftStick, x, y)
                    else if (rightStick.activePointerId == pid) updateStick(rightStick, x, y)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                handlePointerUp(event.getPointerId(event.actionIndex))
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                releaseAll()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleEditTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val hit = hitTestControl(event.x, event.y)
                dragTargetKey = hit
                selectedKey = hit
                listener?.onEditSelectionChanged(hit)
                dragLastX = event.x
                dragLastY = event.y
                if (hit != null) vibrateLight()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val key = dragTargetKey ?: return true
                val dx = event.x - dragLastX
                val dy = event.y - dragLastY
                dragLastX = event.x
                dragLastY = event.y
                moveControlBy(key, dx, dy)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragTargetKey != null) {
                    listener?.onSavePositions(width > height, customPositions.toMap())
                }
                dragTargetKey = null
                invalidate()
                return true
            }
        }
        return true
    }

    private fun hitTestControl(x: Float, y: Float): String? {
        val hit = buttons.lastOrNull {
            val pad = dp(8f)
            x >= it.rect.left - pad && x <= it.rect.right + pad && y >= it.rect.top - pad && y <= it.rect.bottom + pad
        }
        if (hit != null) return hit.id
        if (isInsideStick(leftStick, x, y)) return "L_STICK"
        if (isInsideStick(rightStick, x, y)) return "R_STICK"
        return null
    }

    private fun moveControlBy(key: String, dx: Float, dy: Float) {
        if (width <= 0 || height <= 0) return
        val margin = dp(20f)
        when (key) {
            "L_STICK" -> {
                val nx = (leftStick.cx + dx).coerceIn(leftStick.baseRadius + dp(6f), width - leftStick.baseRadius - dp(6f))
                val ny = (leftStick.cy + dy).coerceIn(leftStick.baseRadius + dp(6f), height - leftStick.baseRadius - dp(6f))
                setStickBounds(leftStick, nx, ny, leftStick.baseRadius)
                customPositions[key] = (nx / width) to (ny / height)
            }
            "R_STICK" -> {
                val nx = (rightStick.cx + dx).coerceIn(rightStick.baseRadius + dp(6f), width - rightStick.baseRadius - dp(6f))
                val ny = (rightStick.cy + dy).coerceIn(rightStick.baseRadius + dp(6f), height - rightStick.baseRadius - dp(6f))
                setStickBounds(rightStick, nx, ny, rightStick.baseRadius)
                customPositions[key] = (nx / width) to (ny / height)
            }
            else -> {
                val b = buttons.firstOrNull { it.id == key } ?: return
                val nx = (b.rect.centerX() + dx).coerceIn(margin, width - margin)
                val ny = (b.rect.centerY() + dy).coerceIn(margin, height - margin)
                b.rect.offset(nx - b.rect.centerX(), ny - b.rect.centerY())
                customPositions[key] = (nx / width) to (ny / height)
            }
        }
    }

    private fun handlePointerDown(pid: Int, x: Float, y: Float) {
        if (leftStick.activePointerId == -1 && isInsideStick(leftStick, x, y)) {
            leftStick.activePointerId = pid
            updateStick(leftStick, x, y)
            vibrateLight()
            return
        }
        if (rightStick.activePointerId == -1 && isInsideStick(rightStick, x, y)) {
            rightStick.activePointerId = pid
            updateStick(rightStick, x, y)
            vibrateLight()
            return
        }
        val hit = buttons.firstOrNull { it.rect.contains(x, y) }
        if (hit != null) {
            pointerButtons[pid] = hit.id
            if (pressedButtons.add(hit.id)) {
                vibrateLight()
                listener?.onButton(hit.id, true)
            }
        }
    }

    private fun handlePointerUp(pid: Int) {
        if (leftStick.activePointerId == pid) resetStick(leftStick)
        if (rightStick.activePointerId == pid) resetStick(rightStick)
        val btnId = pointerButtons.remove(pid)
        if (btnId != null && !pointerButtons.values.contains(btnId)) {
            if (pressedButtons.remove(btnId)) {
                listener?.onButton(btnId, false)
            }
        }
    }

    private fun releaseAll() {
        if (leftStick.activePointerId != -1) resetStick(leftStick)
        if (rightStick.activePointerId != -1) resetStick(rightStick)
        pointerButtons.clear()
        val copy = pressedButtons.toList()
        pressedButtons.clear()
        for (id in copy) {
            listener?.onButton(id, false)
        }
    }

    private fun isInsideStick(s: AnalogStick, x: Float, y: Float): Boolean {
        return hypot((x - s.cx).toDouble(), (y - s.cy).toDouble()) <= s.baseRadius * 1.25f
    }

    private fun updateStick(s: AnalogStick, x: Float, y: Float) {
        val dx = x - s.cx
        val dy = y - s.cy
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val maxDist = s.baseRadius - s.knobRadius * 0.35f
        if (dist > maxDist && dist > 0f) {
            s.knobX = s.cx + (dx / dist) * maxDist
            s.knobY = s.cy + (dy / dist) * maxDist
        } else {
            s.knobX = x
            s.knobY = y
        }
        val nx = (((s.knobX - s.cx) / maxDist) * 100f).roundToInt().coerceIn(-100, 100)
        val ny = (((s.knobY - s.cy) / maxDist) * 100f).roundToInt().coerceIn(-100, 100)
        if (nx != s.lastSentX || ny != s.lastSentY) {
            s.lastSentX = nx
            s.lastSentY = ny
            listener?.onStick(s.id, nx, ny)
        }
    }

    private fun resetStick(s: AnalogStick) {
        s.activePointerId = -1
        s.knobX = s.cx
        s.knobY = s.cy
        if (s.lastSentX != 0 || s.lastSentY != 0) {
            s.lastSentX = 0
            s.lastSentY = 0
            listener?.onStick(s.id, 0, 0)
        }
    }

    private fun vibrateLight() {
        if (hapticsEnabled) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
}
