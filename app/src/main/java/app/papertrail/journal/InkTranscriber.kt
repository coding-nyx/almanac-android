package app.papertrail.journal

import android.content.Context
import app.papertrail.journal.data.InkStroke
import com.google.mlkit.common.MlKit
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.*

/** No SDK initialization or model request occurs until the caller obtains explicit opt-in. */
interface InkTranscriber : java.io.Closeable {
    fun available(callback: (Result<Boolean>) -> Unit)
    fun download(callback: (Result<Unit>) -> Unit)
    fun recognize(strokes: List<InkStroke>, callback: (Result<String>) -> Unit)
}
class LocalInkTranscriber(context: Context) : InkTranscriber {
    companion object { const val LANGUAGE = "en-US"; const val ENGINE = "Google ML Kit Digital Ink 19.0.0 (on-device)" }
    init { MlKit.initialize(context.applicationContext) }
    private val model = DigitalInkRecognitionModel.builder(requireNotNull(DigitalInkRecognitionModelIdentifier.fromLanguageTag(LANGUAGE))).build()
    private val manager = RemoteModelManager.getInstance()
    private val recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
    override fun available(callback: (Result<Boolean>) -> Unit) {
        manager.isModelDownloaded(model).addOnSuccessListener { callback(Result.success(it)) }.addOnFailureListener { callback(Result.failure(it)) }
    }
    override fun download(callback: (Result<Unit>) -> Unit) {
        manager.download(model, DownloadConditions.Builder().build()).addOnSuccessListener { callback(Result.success(Unit)) }.addOnFailureListener { callback(Result.failure(it)) }
    }
    override fun recognize(strokes: List<InkStroke>, callback: (Result<String>) -> Unit) {
        val ink = Ink.builder()
        for (stroke in strokes) {
            val builder = Ink.Stroke.builder()
            // Legacy ink did not store timing. ML Kit explicitly supports points without time.
            stroke.points.forEach { builder.addPoint(Ink.Point.create(it.x, it.y)) }
            ink.addStroke(builder.build())
        }
        recognizer.recognize(ink.build()).addOnSuccessListener { result ->
            val text = result.candidates.firstOrNull()?.text
            callback(if (text.isNullOrBlank()) Result.failure(IllegalStateException("No handwriting was recognized. Try clearer writing or edit the transcript manually.")) else Result.success(text))
        }.addOnFailureListener { callback(Result.failure(it)) }
    }
    override fun close() { recognizer.close() }
}
