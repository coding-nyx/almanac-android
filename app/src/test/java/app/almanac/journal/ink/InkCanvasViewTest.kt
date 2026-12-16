package app.almanac.journal.ink

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View.MeasureSpec
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.ui.ink.InkCanvasView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InkCanvasViewTest {
    private fun stylusEvent(
        action: Int,
        downTime: Long,
        eventTime: Long,
        x: Float,
        y: Float,
        pressure: Float,
        toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
    ): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; this.toolType = toolType })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; this.pressure = pressure })
        return MotionEvent.obtain(downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
    }

    private fun newSizedCanvas(): InkCanvasView = InkCanvasView(ApplicationProvider.getApplicationContext()).apply {
        measure(MeasureSpec.makeMeasureSpec(1000, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1400, MeasureSpec.EXACTLY))
        layout(0, 0, 1000, 1400)
    }

    @Test
    fun stylusGestureCapturesHistoricalPointsAndMonotonicDtMs() {
        val view = newSizedCanvas()
        var committed: List<InkStroke> = emptyList()
        view.onStrokesChanged = { committed = it }
        view.colorToken = InkColorToken.TEAL
        view.darkPaper = true

        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, 1000L, 1000L, 100f, 200f, 0.4f)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_MOVE, 1000L, 1016L, 150f, 240f, 0.8f)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 1000L, 1032L, 200f, 280f, 0.6f)))

        assertEquals(1, committed.size)
        assertEquals(InkColorToken.TEAL, committed[0].colorToken)
        assertEquals(listOf(0, 16, 32), committed[0].points.map { it.dtMs })
    }

    @Test
    fun ignoresExtraPointerPalmAndErasesWithHardwareEraser() {
        val view = newSizedCanvas()
        var committed: List<InkStroke> = emptyList()
        view.onStrokesChanged = { committed = it }

        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, 2000L, 2000L, 100f, 500f, 0.5f)))
        val twoProps = arrayOf(
            MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS },
            MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER },
        )
        val twoCoords = arrayOf(
            MotionEvent.PointerCoords().apply { x = 300f; y = 500f; pressure = 0.6f },
            MotionEvent.PointerCoords().apply { x = 800f; y = 900f; pressure = 0.9f },
        )
        val palmDown = MotionEvent.obtain(
            2000L,
            2010L,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            2,
            twoProps,
            twoCoords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_STYLUS,
            0,
        )
        view.onTouchEvent(palmDown)
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 2000L, 2020L, 400f, 500f, 0.5f)))
        assertEquals(1, committed.size)
        assertTrue(committed[0].points.all { it.y < 520f })

        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, 3000L, 3000L, 250f, 470f, 0.5f, MotionEvent.TOOL_TYPE_ERASER)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_MOVE, 3000L, 3010L, 250f, 530f, 0.5f, MotionEvent.TOOL_TYPE_ERASER)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 3000L, 3020L, 250f, 530f, 0.5f, MotionEvent.TOOL_TYPE_ERASER)))
        assertTrue(committed.isEmpty())
    }

    @Test
    fun undoHistoryCapsAt60Commits() {
        val view = newSizedCanvas()
        var committed: List<InkStroke> = emptyList()
        view.onStrokesChanged = { committed = it }

        repeat(65) { i ->
            val t = (i + 1) * 100L
            val x = 50f + i * 5f
            view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, t, t, x, 100f, 0.5f))
            view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, t, t + 10L, x + 10f, 110f, 0.5f))
        }
        assertEquals(65, committed.size)

        var undoCount = 0
        while (view.canUndo) {
            view.undo()
            undoCount++
        }
        assertEquals(60, undoCount)
        assertEquals(5, committed.size)
    }

    @Test
    fun adaptiveSimplificationShrinksDenseCollinearStrokesAndPreservesEndpoints() {
        val dense = (0..100).map { i ->
            InkPoint(x = 50f + i * 2f, y = 100f, pressure = 0.5f, dtMs = i * 4)
        }
        val simplified = InkCanvasView.simplifyStrokePoints(dense)
        assertEquals(2, simplified.size)
        assertEquals(dense.first(), simplified.first())
        assertEquals(dense.last(), simplified.last())
    }
}
