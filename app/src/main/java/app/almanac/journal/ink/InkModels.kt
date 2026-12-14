package app.almanac.journal.ink

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

@Serializable
enum class InkColorToken(val wireName: String, val code: Int) {
    @SerialName("ink")
    INK("ink", 0),

    @SerialName("teal")
    TEAL("teal", 1),

    @SerialName("amber")
    AMBER("amber", 2),

    @SerialName("crimson")
    CRIMSON("crimson", 3),
}

@Serializable(with = InkPointSerializer::class)
data class InkPoint(
    val x: Float,
    val y: Float,
    val pressure: Float,
    val dtMs: Int,
)

object InkPointSerializer : KSerializer<InkPoint> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("InkPoint")

    override fun serialize(encoder: Encoder, value: InkPoint) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: error("InkPointSerializer requires JsonEncoder")
        val nx = if (value.x == 0f) 0f else value.x
        val ny = if (value.y == 0f) 0f else value.y
        val np = if (value.pressure == 0f) 0f else value.pressure
        val arr = JsonArray(
            listOf(
                JsonPrimitive(nx),
                JsonPrimitive(ny),
                JsonPrimitive(np),
                JsonPrimitive(value.dtMs),
            ),
        )
        jsonEncoder.encodeJsonElement(arr)
    }

    override fun deserialize(decoder: Decoder): InkPoint {
        val jsonDecoder = decoder as? JsonDecoder
            ?: error("InkPointSerializer requires JsonDecoder")
        val arr = jsonDecoder.decodeJsonElement().jsonArray
        require(arr.size == 4) { "InkPoint tuple must have 4 elements, got ${arr.size}" }
        return InkPoint(
            x = arr[0].jsonPrimitive.float,
            y = arr[1].jsonPrimitive.float,
            pressure = arr[2].jsonPrimitive.float,
            dtMs = arr[3].jsonPrimitive.int,
        )
    }
}

@Serializable
data class InkStroke(
    val id: String,
    val colorToken: InkColorToken,
    val width: Float,
    val points: List<InkPoint>,
)

@Serializable
data class InkDocument(
    val version: Int = 2,
    val pageWidth: Int = 1000,
    val pageHeight: Int = 1400,
    val strokes: List<InkStroke>,
)

data class InkTranscript(
    val text: String,
    val engine: String,
    val language: String,
    val editedByUser: Boolean,
    val inkFingerprint: String,
    val updatedAt: Long,
)

val InkJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
