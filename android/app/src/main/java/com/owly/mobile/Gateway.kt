package com.owly.mobile

import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Shared Kotlinx JSON serializer configured to ignore unknown gateway fields for forward compatibility. */
internal val wire = Json { ignoreUnknownKeys = true }

/**
 * Persisted employee pairing session stored in encrypted local storage.
 *
 * @property origin Normalized gateway origin URL.
 * @property token Bearer access token issued by `/api/auth/login`.
 * @property expiresAt ISO-8601 UTC expiration timestamp reported by the gateway.
 */
@Serializable
internal class SavedSession(val origin: String, val token: String, val expiresAt: String) {
    /**
     * Checks whether this session has expired at or before [now].
     *
     * Unparseable timestamps are conservatively treated as expired.
     *
     * @param now Reference instant used for comparison.
     * @return `true` if the session is expired or [expiresAt] cannot be parsed.
     */
    fun expired(now: Instant = Instant.now()): Boolean =
        runCatching { !Instant.parse(expiresAt).isAfter(now) }.getOrDefault(true)
}

/**
 * Request payload for `POST /api/auth/login`.
 *
 * @property client Client identifier sent to the gateway (e.g., `"mobile-android"`).
 * @property ttlSeconds Requested session lifetime in seconds.
 */
@Serializable
internal data class LoginRequest(val client: String, @SerialName("ttl_secs") val ttlSeconds: Int)

/**
 * Response payload returned by `POST /api/auth/login`.
 *
 * @property paired Indicates whether pairing succeeded.
 * @property token Newly minted bearer access token.
 * @property expiresAt ISO-8601 UTC timestamp when [token] expires.
 */
@Serializable
internal class LoginResponse(
    val paired: Boolean,
    val token: String,
    @SerialName("expires_at") val expiresAt: String,
)

/**
 * Response payload returned by `GET /api/auth/session`.
 *
 * @property authenticated Whether the presented bearer token is currently valid.
 */
@Serializable
internal data class SessionResponse(val authenticated: Boolean)

/**
 * Request payload for `POST /api/chat`.
 *
 * @property message User prompt text to send to the gateway.
 * @property sessionId Optional existing thread ID to continue on shared gateways.
 */
@Serializable
internal data class ChatRequest(val message: String, @SerialName("session_id") val sessionId: String? = null)

/**
 * Response payload returned by `POST /api/chat`.
 *
 * @property response Completed assistant reply text.
 * @property model Identifier of the model that generated [response].
 * @property threadId Durable thread identifier associated with the turn.
 */
@Serializable
internal data class ChatResponse(
    val response: String,
    val model: String,
    @SerialName("thread_id") val threadId: String,
)

/**
 * Response wrapper returned by `GET /api/history`.
 *
 * @property history Employee-scoped conversation summaries returned by the gateway.
 */
@Serializable
internal data class HistoryResponse(val history: List<HistoryItem>)

/**
 * Summary metadata for a saved conversation thread.
 *
 * @property id Unique thread identifier.
 * @property title Display title derived by the gateway.
 * @property updatedAt ISO-8601 timestamp of the most recent message.
 * @property createdAt ISO-8601 timestamp when the thread was created.
 * @property messageCount Total number of messages recorded in the thread.
 */
@Serializable
internal data class HistoryItem(
    val id: String,
    val title: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("message_count") val messageCount: Int,
)

/**
 * Full message history returned by `GET /api/session/{thread_id}`.
 *
 * @property threadId Identifier of the loaded conversation thread.
 * @property messages Ordered list of persisted user and assistant messages.
 */
@Serializable
internal data class ThreadResponse(@SerialName("thread_id") val threadId: String, val messages: List<Message>)

/**
 * Single persisted chat message inside a [ThreadResponse].
 *
 * @property role Message author role (typically `"user"` or `"assistant"`).
 * @property content Plain or Markdown-formatted message text.
 */
@Serializable
internal data class Message(val role: String, val content: String)

/**
 * Outbound frame sent over the `/ws/chat` WebSocket connection.
 *
 * @property type Frame discriminant (currently `"message"`).
 * @property content User prompt payload.
 */
@Serializable
internal data class SocketMessage(val type: String, val content: String)

/**
 * Inbound event frame decoded from `/ws/chat`.
 *
 * Supports terminal `done` and `error` frames emitted by v0.6.x local gateways
 * as well as future incremental `chunk`, `tool_call`, and `tool_result` frames.
 *
 * @property type Event discriminant (`"chunk"`, `"tool_call"`, `"tool_result"`, `"done"`, or `"error"`).
 * @property content Incremental text delta for `"chunk"` events.
 * @property name Tool name for `"tool_call"` and `"tool_result"` events.
 * @property args Structured tool invocation arguments, if provided.
 * @property output Tool execution output for `"tool_result"` events.
 * @property fullResponse Complete assistant text for `"done"` events.
 * @property message Diagnostic error description for `"error"` events.
 */
@Serializable
internal data class SocketEvent(
    val type: String,
    val content: String? = null,
    val name: String? = null,
    val args: JsonObject? = null,
    val output: String? = null,
    @SerialName("full_response") val fullResponse: String? = null,
    val message: String? = null,
)

/**
 * Exception raised when the gateway responds with a non-2xx HTTP status code.
 *
 * @property code HTTP status code returned by the gateway.
 * @property retryAfterSeconds Optional retry delay parsed from `Retry-After` or the JSON error body.
 */
internal class GatewayFailure(val code: Int, val retryAfterSeconds: Long? = null) : IOException()

/** Exception raised when a gateway's OpenAPI document does not satisfy the required `3.1.x` / `0.6.x` contract. */
internal class CompatibilityFailure : IOException()

/** Exception raised when a WebSocket chat turn terminates before a clean terminal frame is processed. */
internal class InterruptedTurn : IOException()

/** Exception raised when `/ws/chat` is not offered by the gateway (HTTP 404, 405, or 426). */
internal class SocketUnavailable : IOException()

/**
 * Parsed OpenAPI capability profile advertised by an Owly gateway.
 *
 * @property local `true` when the gateway advertises `GET /ws/chat` (local daemon profile).
 * @property operations Set of `(lowercaseMethod, path)` pairs supported by the gateway.
 */
internal data class GatewayProfile(val local: Boolean, val operations: Set<Pair<String, String>>) {
    /**
     * Checks whether the gateway advertises [method] on [path].
     *
     * @param method HTTP method name (case-insensitive).
     * @param path OpenAPI route template (e.g., `"/api/history"`).
     * @return `true` if the operation is present in [operations].
     */
    fun has(method: String, path: String) = (method.lowercase() to path) in operations

    companion object {
        /**
         * Parses and validates a raw `/api/openapi.json` document into a [GatewayProfile].
         *
         * Enforces OpenAPI `3.1.x`, gateway API minor line `0.6.x`, and the presence of
         * core authentication and chat routes.
         *
         * @param body Raw JSON string returned by `GET /api/openapi.json`.
         * @return Validated [GatewayProfile] describing available operations.
         * @throws CompatibilityFailure if the JSON is malformed, outside `3.1.x`/`0.6.x`, or missing core routes.
         */
        fun parse(body: String): GatewayProfile {
            try {
                val document = wire.parseToJsonElement(body).jsonObject
                val format = document.getValue("openapi").jsonPrimitive.content
                val version = document.getValue("info").jsonObject.getValue("version").jsonPrimitive.content
                if (!Regex("""3\.1\.[0-9]+""").matches(format) ||
                    !Regex("""0\.6\.[0-9]+""").matches(version)
                ) throw CompatibilityFailure()
                val paths = document.getValue("paths").jsonObject
                val operations = paths.flatMap { (path, entry) ->
                    entry.jsonObject.filter { (key, value) ->
                        key in setOf("get", "post", "put", "delete", "patch") && value is JsonObject
                    }.keys.map { it to path }
                }.toSet()
                val profile = GatewayProfile(("get" to "/ws/chat") in operations, operations)
                if (!profile.has("post", "/api/auth/login") ||
                    !profile.has("get", "/api/auth/session") ||
                    !profile.has("post", "/api/auth/logout") ||
                    !profile.has("post", "/api/chat")
                ) throw CompatibilityFailure()
                return profile
            } catch (_: IllegalArgumentException) {
                throw CompatibilityFailure()
            } catch (_: NoSuchElementException) {
                throw CompatibilityFailure()
            }
        }
    }
}

/**
 * Parses and validates a user-supplied gateway origin URL.
 *
 * Rejects embedded credentials, non-root paths, query strings, and fragments.
 * Cleartext HTTP is permitted only when [debug] is `true` and the host is
 * loopback (`127.0.0.1`) or the Android emulator host alias (`10.0.2.2`).
 *
 * @param input Raw origin string entered by the user or loaded from storage.
 * @param debug Whether debug loopback cleartext origins are allowed.
 * @return Validated OkHttp [HttpUrl] origin.
 * @throws IllegalArgumentException if [input] is malformed or violates transport policy.
 */
internal fun gatewayOrigin(input: String, debug: Boolean): HttpUrl {
    val url = input.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException()
    require(url.username.isEmpty() && url.password.isEmpty() &&
        url.encodedPath == "/" && url.query == null && url.fragment == null)
    require(url.isHttps || debug && url.host in setOf("127.0.0.1", "10.0.2.2"))
    return url
}

/**
 * HTTP and WebSocket transport client for a single Owly gateway origin.
 *
 * Disables redirects and automatic connection retries so authenticated requests
 * and chat turns are never silently replayed across origins or after disconnects.
 *
 * @param origin Validated gateway base origin URL.
 * @param client Underlying [OkHttpClient] instance used for network calls.
 */
internal class Gateway(private val origin: HttpUrl, private val client: OkHttpClient = gatewayClient) {
    /** Whether this gateway origin uses HTTPS/WSS transport. */
    val isSecure get() = origin.isHttps

    private fun request(path: String, method: String, token: String?, body: String?): Request.Builder {
        val url = origin.newBuilder()
        path.trimStart('/').split('/').forEach { url.addEncodedPathSegment(it) }
        val requestBody = body?.toRequestBody("application/json".toMediaType())
            ?: if (method in setOf("POST", "PUT")) ByteArray(0).toRequestBody(null) else null
        return Request.Builder().url(url.build()).method(method, requestBody?.let(::OneShotBody))
            .apply { if (token != null) header("Authorization", "Bearer $token") }
    }

    /**
     * Executes an HTTP request against [path] and returns the raw response body.
     *
     * @param method HTTP verb (`"GET"`, `"POST"`, `"PUT"`, `"DELETE"`, etc.).
     * @param path Pre-encoded path relative to the gateway origin.
     * @param token Optional bearer token sent in the `Authorization` header.
     * @param body Optional JSON request payload.
     * @return Response body string on HTTP 2xx.
     * @throws GatewayFailure on non-2xx HTTP responses.
     * @throws IOException on transport or TLS errors.
     */
    suspend fun raw(method: String, path: String, token: String? = null, body: String? = null): String =
        call(request(path, method, token, body).build())

    /**
     * Executes an HTTP request against [path] and decodes the JSON response into [T].
     *
     * @param method HTTP verb.
     * @param path Pre-encoded path relative to the gateway origin.
     * @param token Optional bearer token.
     * @param body Optional JSON request payload.
     * @return Deserialized response of type [T].
     * @throws GatewayFailure on non-2xx HTTP responses.
     * @throws IOException on transport or TLS errors.
     */
    suspend inline fun <reified T> decode(
        method: String, path: String, token: String? = null, body: String? = null,
    ): T = wire.decodeFromString(raw(method, path, token, body))

    /**
     * Fetches and validates the gateway's `/api/openapi.json` capability profile.
     *
     * @return Parsed [GatewayProfile] compatible with `3.1.x` / `0.6.x`.
     * @throws CompatibilityFailure if the gateway contract is incompatible.
     * @throws GatewayFailure on non-2xx HTTP responses.
     * @throws IOException on transport or TLS errors.
     */
    suspend fun profile() = GatewayProfile.parse(raw("GET", "/api/openapi.json"))

    /**
     * Performs an unauthenticated `GET /health` probe against the gateway.
     *
     * @throws GatewayFailure on non-2xx HTTP responses.
     * @throws IOException on transport or TLS errors.
     */
    suspend fun health() {
        raw("GET", "/health")
    }

    /**
     * Pairs this device using a one-time pairing or invitation [code] for a 30-day session.
     *
     * @param code Gateway pairing code or employee invitation code sent via `X-Pairing-Code`.
     * @return Validated [SavedSession] ready for encrypted local storage.
     * @throws GatewayFailure if the gateway rejects the pairing code.
     * @throws IOException if the response is incomplete, already expired, or fails transport.
     */
    suspend fun login(code: String): SavedSession {
        val input = wire.encodeToString(LoginRequest("mobile-android", 2_592_000))
        val response = wire.decodeFromString<LoginResponse>(
            call(request("/api/auth/login", "POST", null, input).header("X-Pairing-Code", code).build()),
        )
        val saved = SavedSession(origin.toString(), response.token, response.expiresAt)
        if (!response.paired || saved.token.isBlank() || saved.expired()) throw IOException()
        return saved
    }

    /**
     * Validates an existing employee bearer [token] via `GET /api/auth/session`.
     *
     * @param token Saved bearer access token.
     * @return `true` when the gateway confirms the session is authenticated.
     * @throws GatewayFailure on non-2xx HTTP responses (including HTTP 401).
     * @throws IOException on transport or TLS errors.
     */
    suspend fun validate(token: String) = decode<SessionResponse>("GET", "/api/auth/session", token).authenticated

    /**
     * Sends a single complete chat turn over HTTP `POST /api/chat`.
     *
     * @param token Employee bearer token.
     * @param content User message text.
     * @param thread Optional existing thread identifier to continue.
     * @return Completed [ChatResponse] containing the assistant reply and thread ID.
     * @throws GatewayFailure on non-2xx HTTP responses.
     * @throws IOException on transport or TLS errors.
     */
    suspend fun chat(token: String, content: String, thread: String?) = decode<ChatResponse>(
        "POST", "/api/chat", token, wire.encodeToString(ChatRequest(content, thread)),
    )

    /**
     * Opens a `/ws/chat` WebSocket turn, sends [content], and emits decoded [SocketEvent] frames.
     *
     * Closes normally after a `"done"` or `"error"` event, or fails with [SocketUnavailable],
     * [GatewayFailure], or [InterruptedTurn] if the socket cannot complete cleanly.
     *
     * @param token Employee bearer token sent in the WebSocket upgrade `Authorization` header.
     * @param content User prompt text to transmit once connected.
     * @return Cold [Flow] of inbound [SocketEvent] frames for this turn.
     */
    fun socketTurn(token: String, content: String): Flow<SocketEvent> = callbackFlow {
        val request = request("/ws/chat", "GET", token, null).build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!webSocket.send(wire.encodeToString(SocketMessage("message", content)))) {
                    close(InterruptedTurn())
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = try {
                    wire.decodeFromString<SocketEvent>(text)
                } catch (_: IllegalArgumentException) {
                    close(InterruptedTurn())
                    return
                }
                if (trySendBlocking(event).isFailure) {
                    close(InterruptedTurn())
                    return
                }
                if (event.type == "done" || event.type == "error") close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                close(InterruptedTurn())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val error = when (response?.code) {
                    404, 405, 426 -> SocketUnavailable()
                    null -> InterruptedTurn()
                    else -> GatewayFailure(response.code)
                }
                close(error)
                response?.body?.close()
            }
        })
        awaitClose {
            if (!socket.close(1000, null)) socket.cancel()
        }
    }

    private suspend fun call(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val body = it.body?.string().orEmpty()
                        if (!it.isSuccessful) {
                            val retryAfter = it.header("Retry-After")?.toLongOrNull()
                                ?: runCatching {
                                    wire.parseToJsonElement(body).jsonObject["retry_after"]?.jsonPrimitive?.content
                                        ?.toLongOrNull()
                                }.getOrNull()
                            throw GatewayFailure(it.code, retryAfter)
                        }
                        continuation.resume(body)
                    }
                } catch (e: IOException) {
                    continuation.resumeWithException(e)
                }
            }
        })
    }
}

/**
 * Percent-encodes a single dynamic URL path segment while rejecting traversal tokens.
 *
 * @param value Raw identifier (such as a thread ID, memory key, schedule ID, or OAuth flow ID).
 * @return Encoded single path segment safe to interpolate into a gateway route.
 * @throws IllegalArgumentException if [value] is empty, `"."`, or `".."`.
 */
internal fun pathSegment(value: String): String {
    require(value.isNotEmpty() && value != "." && value != "..")
    return HttpUrl.Builder().scheme("https").host("invalid.example")
        .addPathSegment(value).build().encodedPath.removePrefix("/")
}

private class OneShotBody(private val body: RequestBody) : RequestBody() {
    override fun contentType() = body.contentType()
    override fun contentLength() = body.contentLength()
    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
    override fun isOneShot() = true
}

private val gatewayClient = OkHttpClient.Builder()
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(310, TimeUnit.SECONDS)
    .callTimeout(320, TimeUnit.SECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()
