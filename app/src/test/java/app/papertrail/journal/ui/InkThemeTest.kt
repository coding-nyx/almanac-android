package app.papertrail.journal.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.view.MotionEvent
import app.papertrail.journal.data.InkPoint
import app.papertrail.journal.data.InkStroke
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class InkThemeTest {
    private fun view() = InkView(RuntimeEnvironment.getApplication()).apply { layout(0, 0, 500, 700) }

    private fun event(view: InkView, action: Int, x: Float) {
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val coordinates = MotionEvent.PointerCoords().apply { this.x = x; y = 100f; pressure = 0.7f; size = 1f }
        val event = MotionEvent.obtain(1, 2, action, 1, arrayOf(properties), arrayOf(coordinates), 0, 0, 1f, 1f, 0, 0, 0, 0)
        try { assertTrue(view.onTouchEvent(event)) } finally { event.recycle() }
    }

    @Test fun darkRenderingMeetsContrastForOpaqueAndTranslucentColors() {
        val colors = listOf(0xff293539.toInt(), 0xff000000.toInt(), 0xffae4333.toInt(),
            0xff183766.toInt(), 0xff31834a.toInt(), 0xff202825.toInt(), 0x10203040, 0)
        colors.forEach { color ->
            assertTrue("Insufficient contrast for $color", InkTheme.contrast(InkTheme.darkInk(color)) >= 4.5)
        }
        assertEquals(0xffffffff.toInt(), InkTheme.darkInk(0xffffffff.toInt()))
        assertEquals(0xffffdd88.toInt(), InkTheme.darkInk(0xffffdd88.toInt()))
    }

    @Test fun themeToggleAndRenderingPreserveLoadedDataAndCallbacks() {
        val view = view()
        val source = listOf(InkStroke(listOf(InkPoint(100f, 100f, 0.3f), InkPoint(200f, 200f, 0.9f)), 0xff293539.toInt(), 3.4f))
        val original = source.map { it.copy(points = it.points.toList()) }
        var latest = emptyList<InkStroke>()
        var changes = 0
        view.onStrokesChanged = { latest = it; changes++ }
        view.setStrokes(source)
        view.darkPaper = true
        assertEquals(InkTheme.DARK_PAPER, (view.background as ColorDrawable).color)
        val bitmap = Bitmap.createBitmap(500, 700, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        view.darkPaper = false
        view.draw(Canvas(bitmap))
        bitmap.recycle()
        assertEquals(InkTheme.LIGHT_PAPER, (view.background as ColorDrawable).color)
        assertEquals(0, changes)
        assertEquals(original, source)
        assertFalse(view.canUndo)
        view.clear()
        view.darkPaper = true
        view.undo()
        assertEquals(original, latest)
        assertEquals(2, changes)
    }

    @Test fun toggleDuringGesturePreservesLogicalColorPressureAndUndoRedo() {
        val view = view()
        val color = 0xff123456.toInt()
        view.inkColor = color
        var latest = emptyList<InkStroke>()
        var changes = 0
        view.onStrokesChanged = { latest = it; changes++ }
        event(view, MotionEvent.ACTION_DOWN, 50f)
        view.darkPaper = true
        event(view, MotionEvent.ACTION_MOVE, 100f)
        view.darkPaper = false
        event(view, MotionEvent.ACTION_UP, 150f)
        assertEquals(1, changes)
        val original = latest
        assertEquals(color, latest.single().color)
        assertEquals(color, view.inkColor)
        assertEquals(3, latest.single().points.size)
        latest.single().points.forEach { assertEquals(0.7f, it.pressure, 0f) }
        view.darkPaper = true
        assertTrue(view.canUndo)
        view.undo()
        assertTrue(latest.isEmpty())
        view.darkPaper = false
        assertTrue(view.canRedo)
        view.redo()
        assertEquals(original, latest)
        // Strokes created wholly in dark mode retain the selected logical ink color.
        view.darkPaper = true
        event(view, MotionEvent.ACTION_DOWN, 200f)
        event(view, MotionEvent.ACTION_UP, 220f)
        assertEquals(color, latest.last().color)
        assertEquals(color, view.inkColor)
    }
}
