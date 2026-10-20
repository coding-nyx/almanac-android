package app.papertrail.journal.ui

import android.view.MotionEvent
import app.papertrail.journal.data.InkStroke
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** Framework-backed JVM tests; these are not device/stylus hardware tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class InkRuntimeTest {
    private lateinit var view: InkView
    private var latest = emptyList<InkStroke>()
    private var changes = 0

    @Before fun setup() {
        view = InkView(RuntimeEnvironment.getApplication())
        view.layout(0, 0, 500, 700)
        view.onStrokesChanged = { latest = it; changes++ }
    }

    private fun event(action: Int, x: Float, y: Float, tool: Int = MotionEvent.TOOL_TYPE_STYLUS): Boolean {
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = tool }
        val coordinates = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.7f; size = 1f }
        val event = MotionEvent.obtain(1, 2, action, 1, arrayOf(properties), arrayOf(coordinates), 0, 0, 1f, 1f, 0, 0, 0, 0)
        return try { view.onTouchEvent(event) } finally { event.recycle() }
    }

    private fun stroke() {
        assertTrue(event(MotionEvent.ACTION_DOWN, 50f, 100f))
        assertTrue(event(MotionEvent.ACTION_MOVE, 100f, 100f))
        assertTrue(event(MotionEvent.ACTION_UP, 150f, 100f))
    }

    @Test fun completedStylusStrokeUsesPageCoordinatesAndUndoRedo() {
        stroke()
        assertEquals(1, changes)
        val original = latest
        assertEquals(1, original.size)
        assertEquals(100f, original.single().points.first().x, 0.01f)
        assertEquals(200f, original.single().points.first().y, 0.01f)
        assertEquals(0.7f, original.single().points.first().pressure, 0.01f)
        assertTrue(view.canUndo)
        view.undo()
        assertTrue(latest.isEmpty())
        assertTrue(view.canRedo)
        view.redo()
        assertEquals(original, latest)
    }

    @Test fun cancelledStrokeNeverCommits() {
        event(MotionEvent.ACTION_DOWN, 50f, 100f)
        event(MotionEvent.ACTION_MOVE, 100f, 100f)
        assertTrue(event(MotionEvent.ACTION_CANCEL, 100f, 100f))
        assertEquals(0, changes)
        assertFalse(view.canUndo)
    }

    @Test fun fingerIsRejectedUntilExplicitlyEnabled() {
        assertFalse(event(MotionEvent.ACTION_DOWN, 50f, 100f, MotionEvent.TOOL_TYPE_FINGER))
        assertEquals(0, changes)
        view.stylusOnly = false
        assertTrue(event(MotionEvent.ACTION_DOWN, 50f, 100f, MotionEvent.TOOL_TYPE_FINGER))
        assertTrue(event(MotionEvent.ACTION_UP, 100f, 100f, MotionEvent.TOOL_TYPE_FINGER))
        assertEquals(1, latest.size)
    }

    @Test fun erasingIsUndoableAndCancelledErasingKeepsContent() {
        stroke()
        val original = latest
        view.eraser = true
        event(MotionEvent.ACTION_DOWN, 100f, 100f)
        event(MotionEvent.ACTION_CANCEL, 100f, 100f)
        assertEquals(original, latest)
        event(MotionEvent.ACTION_DOWN, 100f, 100f)
        event(MotionEvent.ACTION_UP, 100f, 100f)
        assertTrue(latest.isEmpty())
        view.undo()
        assertEquals(original, latest)
    }

    @Test fun newStrokeAfterUndoDiscardsRedoAndLoadingResetsHistory() {
        stroke()
        view.undo()
        stroke()
        assertFalse(view.canRedo)
        view.setStrokes(latest)
        assertFalse(view.canUndo)
        assertFalse(view.canRedo)
    }
}
