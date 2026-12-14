package app.almanac.journal.ui.ink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.compose.ui.graphics.toArgb
import app.almanac.journal.ink.InkColorToken
import app.almanac.journal.ink.InkPoint
import app.almanac.journal.ink.InkStroke
import app.almanac.journal.ink.InkValidator
import app.almanac.journal.ui.theme.AlmanacColors
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class InkCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var onStrokesChanged: ((List<InkStroke>) -> Unit)? = null
    var onZoomChanged: ((Float) -> Unit)? = null
    var onHistoryChanged: ((canUndo: Boolean, canRedo: Boolean) -> Unit)? = null

    var colorToken: InkColorToken = InkColorToken.INK
    var strokeWidth: Float = 3.5f

    var eraser: Boolean = false
        set(value) {
            if (field != value) cancelGesture()
            field = value
        }

    var stylusOnly: Boolean = true
        set(value) {
            if (field != value) cancelGesture()
            field = value
        }

    var darkPaper: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            layerDirty = true
            setBackgroundColor(paperArgb())
            invalidate()
        }

    var oledPaper: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            layerDirty = true
            setBackgroundColor(paperArgb())
            invalidate()
        }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    var zoomScale: Float = 1f
        private set

    private var panX: Float = 0f
    private var panY: Float = 0f
    private var lastPanX: Float = 0f
    private var lastPanY: Float = 0f
    private var isTwoFingerPanning: Boolean = false

    private var strokes: List<InkStroke> = emptyList()
    private val undoStack = ArrayDeque<List<InkStroke>>()
    private val redoStack = ArrayDeque<List<InkStroke>>()

    private var activePointer: Int = -1
    private var activePoints = ArrayList<InkPoint>()
    private var activeColorToken: InkColorToken = InkColorToken.INK
    private var activeWidth: Float = 3.5f
    private var strokeStartTimeMs: Long = 0L
    private var lastPointDtMs: Int = 0

    private var erasingGesture: Boolean = false
    private var erasedPreview: List<InkStroke>? = null
    private var previousErasePoint: InkPoint? = null

    private var cachedLayer: Bitmap? = null
    private var cachedCanvas: Canvas? = null
    private var layerDirty: Boolean = true

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    private val contentWidth: Int get() = (width - paddingLeft - paddingRight).coerceAtLeast(1)
    private val contentHeight: Int get() = (height - paddingTop - paddingBottom).coerceAtLeast(1)
    private val pageScale: Float get() = contentWidth / PAGE_WIDTH

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (activePointer != -1) return false
                val oldScale = zoomScale
                val newScale = (oldScale * detector.scaleFactor).coerceIn(1f, 3f)
                if (newScale != oldScale) {
                    val focusX = detector.focusX - paddingLeft
                    val focusY = detector.focusY - paddingTop
                    val ratio = newScale / oldScale
                    panX = focusX - (focusX - panX) * ratio
                    panY = focusY - (focusY - panY) * ratio
                    zoomScale = newScale
                    clampPan()
                    onZoomChanged?.invoke(zoomScale)
                    invalidate()
                }
                return true
            }
        },
    )

    init {
        setBackgroundColor(paperArgb())
        isClickable = true
        isFocusable = true
        contentDescription = "Almanac handwriting page. Use a stylus to write or enable finger drawing."
    }

    fun setStrokes(value: List<InkStroke>) {
        if (value == strokes) return
        cancelGesture()
        strokes = copyStrokes(value)
        undoStack.clear()
        redoStack.clear()
        layerDirty = true
        onHistoryChanged?.invoke(canUndo, canRedo)
        invalidate()
    }

    fun undo() {
        cancelGesture()
        if (undoStack.isEmpty()) return
        redoStack.addLast(strokes)
        strokes = undoStack.removeLast()
        layerDirty = true
        notifyChange()
    }

    fun redo() {
        cancelGesture()
        if (redoStack.isEmpty()) return
        undoStack.addLast(strokes)
        strokes = redoStack.removeLast()
        layerDirty = true
        notifyChange()
    }

    fun clear() {
        cancelGesture()
        if (strokes.isNotEmpty()) {
            commit(emptyList())
        }
    }

    fun resetZoom() {
        zoomScale = 1f
        panX = 0f
        panY = 0f
        onZoomChanged?.invoke(zoomScale)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = (360 * resources.displayMetrics.density).toInt() + paddingLeft + paddingRight
        val measuredWidth = resolveSize(desiredWidth, widthMeasureSpec)
        val innerWidth = (measuredWidth - paddingLeft - paddingRight).coerceAtLeast(1)
        val desiredHeight = (innerWidth * PAGE_HEIGHT / PAGE_WIDTH).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(measuredWidth, resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedLayer?.recycle()
        cachedLayer = null
        cachedCanvas = null
        layerDirty = true
        clampPan()
    }

    override fun onDetachedFromWindow() {
        cachedLayer?.recycle()
        cachedLayer = null
        cachedCanvas = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        canvas.clipRect(0f, 0f, contentWidth.toFloat(), contentHeight.toFloat())
        canvas.translate(panX, panY)
        canvas.scale(zoomScale, zoomScale)

        if (erasingGesture) {
            drawPageBackgroundAndStrokes(canvas, erasedPreview ?: strokes)
        } else {
            val layer = ensureCachedLayer()
            if (layer != null) {
                canvas.drawBitmap(layer, 0f, 0f, null)
            } else {
                drawPageBackgroundAndStrokes(canvas, strokes)
            }
            if (activePoints.isNotEmpty()) {
                val activeSave = canvas.save()
                canvas.scale(pageScale, pageScale)
                drawStroke(canvas, activePoints, activeColorToken, activeWidth)
                canvas.restoreToCount(activeSave)
            }
        }
        canvas.restoreToCount(save)
    }

    private fun ensureCachedLayer(): Bitmap? {
        val w = contentWidth
        val h = contentHeight
        if (w <= 0 || h <= 0) return null
        var layer = cachedLayer
        if (layer == null || layer.width != w || layer.height != h) {
            layer?.recycle()
            layer = runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
            cachedLayer = layer
            cachedCanvas = Canvas(layer)
            layerDirty = true
        }
        if (layerDirty) {
            val c = cachedCanvas ?: return null
            c.drawColor(paperArgb())
            drawPageBackgroundAndStrokes(c, strokes)
            layerDirty = false
        }
        return layer
    }

    private fun drawPageBackgroundAndStrokes(canvas: Canvas, strokeList: List<InkStroke>) {
        val save = canvas.save()
        canvas.scale(pageScale, pageScale)
        canvas.clipRect(0f, 0f, PAGE_WIDTH, PAGE_HEIGHT)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.color = ruleArgb()
        var y = 110f
        while (y < PAGE_HEIGHT) {
            canvas.drawLine(42f, y, PAGE_WIDTH - 42f, y, paint)
            y += 46f
        }
        paint.color = marginRuleArgb()
        canvas.drawLine(104f, 64f, 104f, PAGE_HEIGHT - 42f, paint)

        for (stroke in strokeList) {
            drawStroke(canvas, stroke.points, stroke.colorToken, stroke.width)
        }
        canvas.restoreToCount(save)
    }

    private fun drawStroke(canvas: Canvas, points: List<InkPoint>, token: InkColorToken, width: Float) {
        if (points.isEmpty()) return
        paint.color = AlmanacColors.inkArgb(token, dark = darkPaper)
        val first = points.first()
        if (points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(first.x, first.y, pressureWidth(width, first.pressure) / 2f, paint)
            return
        }
        paint.style = Paint.Style.STROKE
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
        if (!isEnabled) return false

        // Two-finger zoom & pan when no stylus writing gesture is in progress.
        if (activePointer == -1 && event.pointerCount >= 2 &&
            event.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS &&
            event.getToolType(0) != MotionEvent.TOOL_TYPE_ERASER
        ) {
            parent?.requestDisallowInterceptTouchEvent(true)
            scaleDetector.onTouchEvent(event)
            handleTwoFingerPan(event)
            return true
        }
        if (isTwoFingerPanning) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                isTwoFingerPanning = false
            }
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!acceptTool(event.getToolType(0))) return false
                cancelGesture()
                activePointer = event.getPointerId(0)
                activeColorToken = colorToken
                activeWidth = strokeWidth.takeIf { it.isFinite() }?.coerceIn(0.5f, 40f) ?: 3.5f
                strokeStartTimeMs = event.eventTime
                lastPointDtMs = 0
                erasingGesture = eraser ||
                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                    (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                if (erasingGesture) {
                    erasedPreview = strokes
                }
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

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Ignore extra palm/finger pointers while a stylus gesture is active.
                return activePointer != -1
            }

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
                } else {
                    cancelGesture()
                }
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

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleTwoFingerPan(event: MotionEvent) {
        if (event.pointerCount < 2) {
            isTwoFingerPanning = false
            return
        }
        val midX = (event.getX(0) + event.getX(1)) / 2f
        val midY = (event.getY(0) + event.getY(1)) / 2f
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                isTwoFingerPanning = true
                lastPanX = midX
                lastPanY = midY
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isTwoFingerPanning) {
                    isTwoFingerPanning = true
                    lastPanX = midX
                    lastPanY = midY
                } else if (!scaleDetector.isInProgress) {
                    panX += midX - lastPanX
                    panY += midY - lastPanY
                    lastPanX = midX
                    lastPanY = midY
                    clampPan()
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                isTwoFingerPanning = false
            }
        }
    }

    private fun clampPan() {
        val maxPanX = 0f
        val minPanX = -(contentWidth * (zoomScale - 1f)).coerceAtLeast(0f)
        val maxPanY = 0f
        val minPanY = -(contentHeight * (zoomScale - 1f)).coerceAtLeast(0f)
        panX = panX.coerceIn(minPanX, maxPanX)
        panY = panY.coerceIn(minPanY, maxPanY)
    }

    private fun acceptTool(tool: Int): Boolean =
        tool == MotionEvent.TOOL_TYPE_STYLUS ||
            tool == MotionEvent.TOOL_TYPE_ERASER ||
            (!stylusOnly && (tool == MotionEvent.TOOL_TYPE_FINGER || tool == MotionEvent.TOOL_TYPE_MOUSE || tool == MotionEvent.TOOL_TYPE_UNKNOWN))

    private fun collectPoints(event: MotionEvent, index: Int) {
        for (history in 0 until event.historySize) {
            addPoint(
                screenX = event.getHistoricalX(index, history),
                screenY = event.getHistoricalY(index, history),
                pressure = event.getHistoricalPressure(index, history),
                eventTimeMs = event.getHistoricalEventTime(history),
            )
        }
        addPoint(
            screenX = event.getX(index),
            screenY = event.getY(index),
            pressure = event.getPressure(index),
            eventTimeMs = event.eventTime,
        )
        invalidate()
    }

    private fun addPoint(screenX: Float, screenY: Float, pressure: Float, eventTimeMs: Long) {
        if (!screenX.isFinite() || !screenY.isFinite()) return
        val totalScale = pageScale * zoomScale
        val rawDt = (eventTimeMs - strokeStartTimeMs).coerceIn(0L, InkValidator.MAX_DT_MS.toLong()).toInt()
        val monotonicDt = max(lastPointDtMs, rawDt)
        val point = InkPoint(
            x = ((screenX - paddingLeft - panX) / totalScale).coerceIn(0f, PAGE_WIDTH),
            y = ((screenY - paddingTop - panY) / totalScale).coerceIn(0f, PAGE_HEIGHT),
            pressure = if (pressure.isFinite()) pressure.coerceIn(0f, 1f) else 0.5f,
            dtMs = monotonicDt,
        )

        if (erasingGesture) {
            val from = previousErasePoint ?: point
            erasedPreview = (erasedPreview ?: strokes).filterNot { intersectsStroke(from, point, it) }
            previousErasePoint = point
        } else {
            val previous = activePoints.lastOrNull()
            if (previous == null || abs(previous.x - point.x) + abs(previous.y - point.y) >= 0.15f) {
                activePoints.add(point)
                lastPointDtMs = monotonicDt
            }
        }
    }

    private fun finishGesture() {
        val replacement = when {
            erasingGesture -> erasedPreview ?: strokes
            activePoints.isNotEmpty() -> strokes + InkStroke(
                id = UUID.randomUUID().toString(),
                colorToken = activeColorToken,
                width = activeWidth,
                points = activePoints.toList(),
            )
            else -> strokes
        }
        cancelGesture()
        if (replacement != strokes) {
            commit(replacement)
        }
    }

    private fun commit(replacement: List<InkStroke>) {
        if (undoStack.size >= MAX_HISTORY) {
            undoStack.removeFirst()
        }
        undoStack.addLast(strokes)
        redoStack.clear()
        strokes = replacement
        layerDirty = true
        notifyChange()
    }

    private fun notifyChange() {
        onHistoryChanged?.invoke(canUndo, canRedo)
        invalidate()
        onStrokesChanged?.invoke(copyStrokes(strokes))
    }

    private fun cancelGesture() {
        activePointer = -1
        activePoints.clear()
        erasingGesture = false
        erasedPreview = null
        previousErasePoint = null
        invalidate()
    }

    private fun paperArgb(): Int = when {
        oledPaper -> AlmanacColors.OledCanvas.toArgb()
        darkPaper -> AlmanacColors.DarkCanvas.toArgb()
        else -> AlmanacColors.LightCanvas.toArgb()
    }

    private fun ruleArgb(): Int = when {
        oledPaper -> AlmanacColors.OledCanvasRule.toArgb()
        darkPaper -> AlmanacColors.DarkCanvasRule.toArgb()
        else -> AlmanacColors.LightCanvasRule.toArgb()
    }

    private fun marginRuleArgb(): Int =
        if (darkPaper) 0x55F0808A else 0x559E2A35

    companion object {
        const val PAGE_WIDTH = 1000f
        const val PAGE_HEIGHT = 1400f
        const val MAX_HISTORY = 60

        fun pressureWidth(baseWidth: Float, pressure: Float): Float =
            baseWidth.coerceIn(0.5f, 40f) * (0.45f + pressure.coerceIn(0f, 1f) * 0.85f)

        private fun copyStrokes(list: List<InkStroke>): List<InkStroke> =
            list.map { it.copy(points = it.points.toList()) }

        private fun intersectsStroke(a: InkPoint, b: InkPoint, stroke: InkStroke): Boolean {
            val radius = 22f + stroke.width
            val pts = stroke.points
            if (pts.isEmpty()) return false
            if (pts.size == 1) {
                return pointToSegmentDistance(pts[0].x, pts[0].y, a.x, a.y, b.x, b.y) <= radius
            }
            for (i in 1 until pts.size) {
                if (segmentToSegmentDistance(a.x, a.y, b.x, b.y, pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y) <= radius) {
                    return true
                }
            }
            return false
        }

        private fun segmentToSegmentDistance(
            ax: Float, ay: Float, bx: Float, by: Float,
            cx: Float, cy: Float, dx: Float, dy: Float,
        ): Float {
            if (segmentsIntersect(ax, ay, bx, by, cx, cy, dx, dy)) return 0f
            return min(
                min(
                    pointToSegmentDistance(ax, ay, cx, cy, dx, dy),
                    pointToSegmentDistance(bx, by, cx, cy, dx, dy),
                ),
                min(
                    pointToSegmentDistance(cx, cy, ax, ay, bx, by),
                    pointToSegmentDistance(dx, dy, ax, ay, bx, by),
                ),
            )
        }

        private fun pointToSegmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val vx = bx - ax
            val vy = by - ay
            val lenSq = vx * vx + vy * vy
            if (lenSq <= 1e-6f) return hypot(px - ax, py - ay)
            val t = (((px - ax) * vx + (py - ay) * vy) / lenSq).coerceIn(0f, 1f)
            return hypot(px - (ax + t * vx), py - (ay + t * vy))
        }

        private fun hypot(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)

        private fun segmentsIntersect(
            ax: Float, ay: Float, bx: Float, by: Float,
            cx: Float, cy: Float, dx: Float, dy: Float,
        ): Boolean {
            val d1 = orient(cx, cy, dx, dy, ax, ay)
            val d2 = orient(cx, cy, dx, dy, bx, by)
            val d3 = orient(ax, ay, bx, by, cx, cy)
            val d4 = orient(ax, ay, bx, by, dx, dy)
            if (((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
                ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
            ) {
                return true
            }
            return (d1 == 0f && onSegment(cx, cy, dx, dy, ax, ay)) ||
                (d2 == 0f && onSegment(cx, cy, dx, dy, bx, by)) ||
                (d3 == 0f && onSegment(ax, ay, bx, by, cx, cy)) ||
                (d4 == 0f && onSegment(ax, ay, bx, by, dx, dy))
        }

        private fun orient(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Float =
            (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

        private fun onSegment(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Boolean =
            px in min(ax, bx)..max(ax, bx) && py in min(ay, by)..max(ay, by)
    }
}
