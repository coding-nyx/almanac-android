package app.papertrail.journal.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import app.papertrail.journal.data.InkPoint
import app.papertrail.journal.data.InkStroke
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A single, resolution-independent page. Only completed gestures enter the journal. */
class InkView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    var onStrokesChanged: ((List<InkStroke>) -> Unit)? = null
    var eraser: Boolean = false
        set(value) { if (field != value) cancelGesture(); field = value }
    var stylusOnly: Boolean = true
        set(value) { if (field != value) cancelGesture(); field = value }
    var inkColor: Int = Color.rgb(41, 53, 57)
    /** Presentation only: never changes document colors, gesture state, or undo history. */
    var darkPaper: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            setBackgroundColor(if (value) InkTheme.DARK_PAPER else InkTheme.LIGHT_PAPER)
            invalidate()
        }
    private val darkInkColors = mutableMapOf<Int, Int>()
    /** Width in page coordinates, independent of screen density or rotation. */
    var strokeWidth: Float = 3.4f
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    private var strokes: List<InkStroke> = emptyList()
    private val undoStack = java.util.ArrayDeque<List<InkStroke>>()
    private val redoStack = java.util.ArrayDeque<List<InkStroke>>()
    private var activePointer = -1
    private var activePoints = ArrayList<InkPoint>()
    private var activeColor = inkColor
    private var activeWidth = strokeWidth
    private var erasingGesture = false
    private var erasedPreview: List<InkStroke>? = null
    private var previousErasePoint: InkPoint? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val pageScale: Float get() = (width - paddingLeft - paddingRight).coerceAtLeast(1) / PAGE_WIDTH

    init {
        setBackgroundColor(InkTheme.LIGHT_PAPER)
        isClickable = true
        isFocusable = true
        contentDescription = "Journal writing page. Use a stylus to write. Enable finger drawing to draw with touch."
    }

    fun setStrokes(value: List<InkStroke>) {
        cancelGesture()
        strokes = copyStrokes(value)
        undoStack.clear()
        redoStack.clear()
        invalidate()
    }

    fun undo() {
        cancelGesture()
        if (undoStack.isEmpty()) return
        redoStack.addLast(strokes)
        strokes = undoStack.removeLast()
        notifyChange()
    }

    fun redo() {
        cancelGesture()
        if (redoStack.isEmpty()) return
        undoStack.addLast(strokes)
        strokes = redoStack.removeLast()
        notifyChange()
    }

    fun clear() {
        cancelGesture()
        if (strokes.isNotEmpty()) commit(emptyList())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = (360 * resources.displayMetrics.density).toInt() + paddingLeft + paddingRight
        val measuredWidth = resolveSize(desiredWidth, widthMeasureSpec)
        val desiredHeight = (((measuredWidth - paddingLeft - paddingRight).coerceAtLeast(1)) * PAGE_HEIGHT / PAGE_WIDTH).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(measuredWidth, resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        canvas.scale(pageScale, pageScale)
        canvas.clipRect(0f, 0f, PAGE_WIDTH, PAGE_HEIGHT)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.color = if (darkPaper) Color.rgb(62, 74, 68) else Color.rgb(221, 220, 209)
        var y = 110f
        while (y < PAGE_HEIGHT) {
            canvas.drawLine(42f, y, PAGE_WIDTH - 42f, y, paint)
            y += 46f
        }
        paint.color = if (darkPaper) Color.argb(140, 181, 122, 107) else Color.argb(85, 189, 116, 99)
        canvas.drawLine(104f, 64f, 104f, PAGE_HEIGHT - 42f, paint)
        (erasedPreview ?: strokes).forEach { drawStroke(canvas, it.points, it.color, it.width) }
        if (!erasingGesture && activePoints.isNotEmpty()) {
            drawStroke(canvas, activePoints, activeColor, activeWidth)
        }
        canvas.restoreToCount(save)
    }

    private fun drawStroke(canvas: Canvas, points: List<InkPoint>, color: Int, width: Float) {
        if (points.isEmpty()) return
        paint.color = if (darkPaper) darkInkColors.getOrPut(color) { InkTheme.darkInk(color) } else color
        paint.style = Paint.Style.STROKE
        val first = points.first()
        if (points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(first.x, first.y, pressureWidth(width, first.pressure) / 2, paint)
            return
        }
        // Midpoint quadratics smooth the pen's sampled coordinates without delaying input.
        var startX = first.x
        var startY = first.y
        for (i in 1 until points.size) {
            val previous = points[i - 1]
            val current = points[i]
            val endX = (previous.x + current.x) / 2f
            val endY = (previous.y + current.y) / 2f
            paint.strokeWidth = pressureWidth(width, (previous.pressure + current.pressure) / 2f)
            path.reset()
            path.moveTo(startX, startY)
            path.quadTo(previous.x, previous.y, endX, endY)
            canvas.drawPath(path, paint)
            startX = endX
            startY = endY
        }
        val last = points.last()
        paint.strokeWidth = pressureWidth(width, last.pressure)
        canvas.drawLine(startX, startY, last.x, last.y, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isEnabled || !acceptTool(event.getToolType(0))) return false
                cancelGesture()
                activePointer = event.getPointerId(0)
                activeColor = inkColor
                activeWidth = strokeWidth.takeIf { it.isFinite() }?.coerceIn(0.5f, 40f) ?: 3.4f
                erasingGesture = eraser || event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                    event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
                if (erasingGesture) erasedPreview = strokes
                parent?.requestDisallowInterceptTouchEvent(true)
                collectPoints(event, 0)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activePointer == -1) return false
                val index = event.findPointerIndex(activePointer)
                if (index < 0) cancelGesture() else collectPoints(event, index)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> return activePointer != -1 // Ignore palms and extra fingers.
            MotionEvent.ACTION_POINTER_UP -> {
                if (activePointer == -1) return false
                if (event.getPointerId(event.actionIndex) == activePointer) {
                    collectPoints(event, event.actionIndex)
                    finishGesture()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (activePointer == -1) return false
                val index = event.findPointerIndex(activePointer)
                if (index >= 0) {
                    collectPoints(event, index)
                    finishGesture()
                    performClick()
                } else cancelGesture()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val hadGesture = activePointer != -1
                cancelGesture()
                return hadGesture
            }
        }
        return activePointer != -1
    }

    private fun acceptTool(tool: Int): Boolean =
        tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER ||
            (!stylusOnly && (tool == MotionEvent.TOOL_TYPE_FINGER || tool == MotionEvent.TOOL_TYPE_MOUSE || tool == MotionEvent.TOOL_TYPE_UNKNOWN))

    private fun collectPoints(event: MotionEvent, index: Int) {
        for (history in 0 until event.historySize) {
            addPoint(event.getHistoricalX(index, history), event.getHistoricalY(index, history), event.getHistoricalPressure(index, history))
        }
        addPoint(event.getX(index), event.getY(index), event.getPressure(index))
        invalidate()
    }

    private fun addPoint(screenX: Float, screenY: Float, pressure: Float) {
        if (!screenX.isFinite() || !screenY.isFinite()) return
        val point = InkPoint(
            ((screenX - paddingLeft) / pageScale).coerceIn(0f, PAGE_WIDTH),
            ((screenY - paddingTop) / pageScale).coerceIn(0f, PAGE_HEIGHT),
            if (pressure.isFinite()) pressure.coerceIn(0f, 1f) else 0.5f
        )
        if (erasingGesture) {
            val from = previousErasePoint ?: point
            erasedPreview = (erasedPreview ?: strokes).filterNot { intersectsStroke(from, point, it) }
            previousErasePoint = point
        } else {
            val previous = activePoints.lastOrNull()
            if (previous == null || abs(previous.x - point.x) + abs(previous.y - point.y) >= 0.15f) {
                activePoints.add(point)
            }
        }
    }

    private fun finishGesture() {
        val replacement = if (erasingGesture) erasedPreview ?: strokes
            else if (activePoints.isNotEmpty()) strokes + InkStroke(activePoints.toList(), activeColor, activeWidth)
            else strokes
        cancelGesture()
        if (replacement != strokes) commit(replacement)
    }

    private fun cancelGesture() {
        activePointer = -1
        activePoints.clear()
        erasedPreview = null
        previousErasePoint = null
        erasingGesture = false
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }

    private fun commit(replacement: List<InkStroke>) {
        undoStack.addLast(strokes)
        while (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
        strokes = replacement
        notifyChange()
    }

    private fun notifyChange() {
        invalidate()
        onStrokesChanged?.invoke(copyStrokes(strokes))
    }

    private fun copyStrokes(source: List<InkStroke>): List<InkStroke> = source.map {
        InkStroke(it.points.map { point -> InkPoint(point.x, point.y, point.pressure) }, it.color, it.width)
    }

    private fun pressureWidth(width: Float, pressure: Float): Float =
        width.coerceIn(0.5f, 40f) * (0.45f + pressure.coerceIn(0f, 1f) * 0.85f)

    private fun intersectsStroke(from: InkPoint, to: InkPoint, stroke: InkStroke): Boolean {
        val radius = 22f + stroke.width.coerceIn(0.5f, 40f)
        val points = stroke.points
        if (points.size == 1) return pointSegmentDistance(points[0], from, to) <= radius
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            if (segmentsCross(from, to, a, b) ||
                min(min(pointSegmentDistance(from, a, b), pointSegmentDistance(to, a, b)),
                    min(pointSegmentDistance(a, from, to), pointSegmentDistance(b, from, to))) <= radius) return true
        }
        return false
    }

    private fun pointSegmentDistance(p: InkPoint, a: InkPoint, b: InkPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSquared = dx * dx + dy * dy
        val t = if (lengthSquared <= 0.0001f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f)
        val x = p.x - (a.x + t * dx)
        val y = p.y - (a.y + t * dy)
        return sqrt(x * x + y * y)
    }

    private fun segmentsCross(a: InkPoint, b: InkPoint, c: InkPoint, d: InkPoint): Boolean {
        fun cross(p: InkPoint, q: InkPoint, r: InkPoint) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        // AABB check matters for disjoint collinear strokes.
        if (max(a.x, b.x) < min(c.x, d.x) || max(c.x, d.x) < min(a.x, b.x) ||
            max(a.y, b.y) < min(c.y, d.y) || max(c.y, d.y) < min(a.y, b.y)) return false
        return cross(a, b, c) * cross(a, b, d) <= 0f && cross(c, d, a) * cross(c, d, b) <= 0f
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDetachedFromWindow() {
        cancelGesture()
        super.onDetachedFromWindow()
    }

    companion object {
        const val PAGE_WIDTH = 1000f
        const val PAGE_HEIGHT = 1400f
    }
}

/** Pure rendering helpers. Adjusted colors must never be written back to an InkStroke. */
internal object InkTheme {
    const val LIGHT_PAPER: Int = -263952 // #FBF8F0
    const val DARK_PAPER: Int = -14669787 // #202825

    private fun component(color: Int, shift: Int): Int = (color ushr shift) and 255

    private fun luminance(color: Int): Double {
        fun linear(shift: Int): Double {
            val value = component(color, shift) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }

    /** Contrast of an ink color composited onto the opaque paper. */
    fun contrast(color: Int, paper: Int = DARK_PAPER): Double {
        val ink = luminance(composite(color, paper))
        val background = luminance(paper)
        return (max(ink, background) + 0.05) / (min(ink, background) + 0.05)
    }

    private fun composite(color: Int, paper: Int): Int {
        val alpha = component(color, 24) / 255.0
        fun channel(shift: Int) = (component(color, shift) * alpha + component(paper, shift) * (1 - alpha)).roundToInt()
        return (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    fun darkInk(color: Int): Int {
        if (contrast(color) >= 4.5) return color
        // Mix the visible color toward white. The rendered result is opaque so even
        // translucent imported ink can meet the contrast target without editing its data.
        val visible = composite(color, DARK_PAPER)
        for (step in 1..255) {
            fun channel(shift: Int): Int {
                val original = component(visible, shift)
                return original + ((255 - original) * step + 254) / 255
            }
            val candidate = (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
            if (contrast(candidate) >= 4.5) return candidate
        }
        return -1
    }
}
