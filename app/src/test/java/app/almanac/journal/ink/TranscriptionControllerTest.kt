package app.almanac.journal.ink

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptionControllerTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun neverInitializesSdkWithoutConsentAndPassesTimedStrokes() = runTest(testDispatcher) {
        var created = 0
        val fake = FakeTranscriber(downloaded = false, output = "Morning reflection")
        val controller = TranscriptionController(
            InMemoryConsentStore(),
            factory = { created++; fake },
            workerDispatcher = testDispatcher,
        )
        assertFalse(controller.hasConsent())
        assertEquals(0, created)

        controller.grantConsent()
        var saved: InkTranscript? = null
        val strokes = listOf(InkStroke("s1", InkColorToken.INK, 3f, listOf(InkPoint(1f, 2f, 0.5f, 0), InkPoint(5f, 6f, 0.7f, 24))))
        controller.start("e-1", strokes) { saved = it }
        advanceUntilIdle()

        assertEquals(1, created)
        assertEquals(1, fake.downloadCalls)
        assertEquals(listOf(0, 24), fake.lastStrokes.single().points.map { it.dtMs })
        assertEquals("Morning reflection", saved?.text)
        assertEquals(InkFingerprint.compute(strokes), saved?.inkFingerprint)
    }

    @Test
    fun cancelInFlightDiscardsLateResult() = runTest(testDispatcher) {
        val gate = CompletableDeferred<String>()
        val fake = FakeTranscriber(downloaded = true, deferred = gate)
        val controller = TranscriptionController(
            InMemoryConsentStore(initial = true),
            factory = { fake },
            workerDispatcher = testDispatcher,
        )
        var invoked = false
        controller.start("e-1", sampleStrokes()) { invoked = true }
        runCurrent()
        controller.cancelInFlight()
        gate.complete("Late stale text")
        advanceUntilIdle()
        assertFalse(invoked)
    }

    private fun sampleStrokes(): List<InkStroke> = listOf(
        InkStroke("s1", InkColorToken.INK, 3f, listOf(InkPoint(10f, 20f, 0.5f, 0), InkPoint(30f, 25f, 0.6f, 16))),
    )

    private class FakeTranscriber(
        private var downloaded: Boolean,
        private val output: String = "",
        private val deferred: CompletableDeferred<String>? = null,
    ) : InkTranscriber {
        var downloadCalls = 0
        var lastStrokes: List<InkStroke> = emptyList()

        override suspend fun isModelDownloaded(lang: String): Boolean = downloaded

        override suspend fun downloadModel(lang: String) {
            downloadCalls++
            downloaded = true
        }

        override suspend fun recognize(strokes: List<InkStroke>, lang: String): String {
            lastStrokes = strokes
            return deferred?.await() ?: output
        }

        override fun close() {}
    }
}
