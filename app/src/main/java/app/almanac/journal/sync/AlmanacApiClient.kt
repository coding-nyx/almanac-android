package app.almanac.journal.sync

import app.almanac.journal.BuildConfig
import app.almanac.journal.security.SecureConfigStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiHttpException(
    val statusCode: Int,
    val errorCode: String?,
    override val message: String,
) : IOException("HTTP $statusCode ($errorCode): $message")

class AlmanacApiClient(
    private val configStore: SecureConfigStore,
    private val allowTestCleartext: Boolean = false,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private fun baseUrl(): HttpUrl {
        val raw = configStore.config.value.hubBaseUrl
        require(raw.isNotBlank()) { "Hub URL is not configured" }
        val url = raw.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid hub URL: $raw")
        if (!url.isHttps) {
            val cleartextAllowed = (BuildConfig.DEBUG || allowTestCleartext) &&
                url.host in CLEARTEXT_DEBUG_HOSTS
            require(cleartextAllowed) {
                "HTTPS is required for hub connections (cleartext only allowed in debug for emulator/localhost)"
            }
        }
        return url
    }

    private fun requestBuilder(pathSuffix: String): Request.Builder {
        val base = baseUrl().toString().trimEnd('/')
        val full = "$base$pathSuffix"
        val builder = Request.Builder()
            .url(full)
            .header("X-Almanac-Request", "1")
            .header("X-Almanac-Device-Id", configStore.deviceId())
        val token = configStore.config.value.bearerToken
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        return builder
    }

    suspend fun health(): Result<HealthDto> = executeJson(
        requestBuilder("/api/v3/health").get().build(),
    ) { body -> SyncJson.decodeFromString<HealthDto>(body) }

    suspend fun status(): Result<StatusDto> = executeJson(
        requestBuilder("/api/v3/op/get_status").get().build(),
    ) { body -> SyncJson.decodeFromString<StatusDto>(body) }

    suspend fun headInk(fingerprint: String): Result<Boolean> = withContext(ioDispatcher) {
        runCatching {
            val req = requestBuilder("/api/v3/ink/$fingerprint").head().build()
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200, 204 -> true
                    404 -> false
                    else -> throw parseHttpError(resp.code, resp.body?.string().orEmpty())
                }
            }
        }
    }

    suspend fun putInk(fingerprint: String, jsonBytes: ByteArray): Result<PutInkResponseDto> =
        executeJson(
            requestBuilder("/api/v3/ink/$fingerprint")
                .put(jsonBytes.toRequestBody(JSON_MEDIA_TYPE))
                .build(),
        ) { body -> SyncJson.decodeFromString<PutInkResponseDto>(body) }

    suspend fun getInk(fingerprint: String): Result<ByteArray> = withContext(ioDispatcher) {
        runCatching {
            val req = requestBuilder("/api/v3/ink/$fingerprint").get().build()
            client.newCall(req).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (!resp.isSuccessful) {
                    throw parseHttpError(resp.code, bytes.toString(Charsets.UTF_8))
                }
                bytes
            }
        }
    }

    suspend fun push(request: SyncPushRequestDto): Result<SyncPushResponseDto> {
        val json = SyncJson.encodeToString(request)
        return executeJson(
            requestBuilder("/api/v3/sync/push")
                .post(json.toRequestBody(JSON_MEDIA_TYPE))
                .build(),
        ) { body -> SyncJson.decodeFromString<SyncPushResponseDto>(body) }
    }

    suspend fun pull(cursor: Long, limit: Int = 200): Result<SyncPullResponseDto> =
        executeJson(
            requestBuilder("/api/v3/sync/pull?cursor=$cursor&limit=$limit").get().build(),
        ) { body -> SyncJson.decodeFromString<SyncPullResponseDto>(body) }

    suspend fun resolveProposal(id: String, apply: Boolean): Result<Unit> {
        val action = if (apply) "apply" else "reject"
        return executeJson(
            requestBuilder("/api/v3/proposals/$id/$action")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build(),
        ) { Unit }
    }

    suspend fun putVaultBlob(sha256: String, cipherBytes: ByteArray): Result<PutVaultBlobResponseDto> =
        executeJson(
            requestBuilder("/api/v3/vault/blobs/$sha256")
                .put(cipherBytes.toRequestBody(OCTET_MEDIA_TYPE))
                .build(),
        ) { body -> SyncJson.decodeFromString<PutVaultBlobResponseDto>(body) }

    suspend fun getVaultBlob(sha256: String): Result<ByteArray> = withContext(ioDispatcher) {
        runCatching {
            val req = requestBuilder("/api/v3/vault/blobs/$sha256").get().build()
            client.newCall(req).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (!resp.isSuccessful) {
                    throw parseHttpError(resp.code, bytes.toString(Charsets.UTF_8))
                }
                bytes
            }
        }
    }

    suspend fun refreshConnectorSnapshot(app: String): Result<Unit> =
        executeJson(
            requestBuilder("/api/v3/op/refresh_connector_snapshot")
                .post("""{"app":"$app"}""".toRequestBody(JSON_MEDIA_TYPE))
                .build(),
        ) { Unit }

    private suspend fun <T> executeJson(
        request: Request,
        decode: (String) -> T,
    ): Result<T> = withContext(ioDispatcher) {
        runCatching {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw parseHttpError(resp.code, body)
                }
                decode(body)
            }
        }
    }

    private fun parseHttpError(code: Int, body: String): ApiHttpException {
        val envelope = runCatching { SyncJson.decodeFromString<ApiErrorEnvelopeDto>(body) }.getOrNull()
        val errorCode = envelope?.error?.code
        val msg = envelope?.error?.message?.takeIf { it.isNotBlank() }
            ?: body.takeIf { it.isNotBlank() }
            ?: "HTTP $code"
        return ApiHttpException(code, errorCode, msg)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OCTET_MEDIA_TYPE = "application/octet-stream".toMediaType()
        private val CLEARTEXT_DEBUG_HOSTS = setOf("10.0.2.2", "127.0.0.1", "localhost")
    }
}
