package app.almanac.journal.ink

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKit
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface InkTranscriber : Closeable {
    suspend fun isModelDownloaded(lang: String): Boolean
    suspend fun downloadModel(lang: String)
    suspend fun recognize(strokes: List<InkStroke>, lang: String): String
    suspend fun recognize(
        strokes: List<InkStroke>,
        lang: String,
        onProgress: ((doneLines: Int, totalLines: Int) -> Unit)?,
    ): String = recognize(strokes, lang)
}

class MlKitInkTranscriber(context: Context) : InkTranscriber {
    private val appContext = context.applicationContext
    private val remoteModelManager: RemoteModelManager
    private var recognizer: DigitalInkRecognizer? = null
    private var recognizerLang: String? = null

    init {
        runCatching { MlKit.initialize(appContext) }
        remoteModelManager = RemoteModelManager.getInstance()
    }

    private fun modelFor(lang: String): DigitalInkRecognitionModel {
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(lang)
            ?: throw IllegalArgumentException("Unsupported handwriting language tag: $lang")
        return DigitalInkRecognitionModel.builder(id).build()
    }

    private fun recognizerFor(lang: String): DigitalInkRecognizer {
        val current = recognizer
        if (current != null && recognizerLang == lang) return current
        current?.close()
        val created = DigitalInkRecognition.getClient(
            DigitalInkRecognizerOptions.builder(modelFor(lang)).build(),
        )
        recognizer = created
        recognizerLang = lang
        return created
    }

    override suspend fun isModelDownloaded(lang: String): Boolean =
        remoteModelManager.isModelDownloaded(modelFor(lang)).await()

    override suspend fun downloadModel(lang: String) {
        remoteModelManager.download(modelFor(lang), DownloadConditions.Builder().build()).await()
    }

    override suspend fun recognize(strokes: List<InkStroke>, lang: String): String =
        recognize(strokes, lang, onProgress = null)

    override suspend fun recognize(
        strokes: List<InkStroke>,
        lang: String,
        onProgress: ((doneLines: Int, totalLines: Int) -> Unit)?,
    ): String {
        if (strokes.isEmpty()) return ""
        val lines = InkLineSegmenter.segment(strokes)
        if (lines.isEmpty()) return ""

        val client = recognizerFor(lang)
        val out = StringBuilder()
        var previousContext = ""

        lines.forEachIndexed { idx, line ->
            val inkBuilder = Ink.builder()
            var baseMs = 1_000L
            for (stroke in line.strokes) {
                if (stroke.points.isEmpty()) continue
                val strokeBuilder = Ink.Stroke.builder()
                var lastDt = 0L
                for (p in stroke.points) {
                    val dt = p.dtMs.toLong().coerceAtLeast(lastDt)
                    strokeBuilder.addPoint(Ink.Point.create(p.x, p.y, baseMs + dt))
                    lastDt = dt
                }
                inkBuilder.addStroke(strokeBuilder.build())
                baseMs += lastDt + 120L
            }
            val context = RecognitionContext.builder()
                .setWritingArea(WritingArea(line.writingWidth, line.writingHeight))
                .setPreContext(previousContext)
                .build()
            val result = client.recognize(inkBuilder.build(), context).await()
            val text = result.candidates.firstOrNull()?.text?.trim().orEmpty()
            if (text.isNotEmpty()) {
                if (out.isNotEmpty()) {
                    out.append(if (line.startsNewParagraph) "\n\n" else "\n")
                }
                out.append(text)
                previousContext = text.takeLast(20)
            }
            onProgress?.invoke(idx + 1, lines.size)
        }
        return out.toString().trim()
    }

    override fun close() {
        recognizer?.close()
        recognizer = null
        recognizerLang = null
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { value ->
            if (cont.isActive) cont.resume(value)
        }
        addOnFailureListener { err ->
            if (cont.isActive) cont.resumeWithException(err)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}
