package com.owly.mobile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Represents a single tool invocation observed during a chat turn.
 *
 * @property name Tool name reported by the gateway.
 * @property output Completed tool output text, or `null` while the tool is still running.
 */
internal data class ToolActivity(val name: String, val output: String? = null)

/**
 * Immutable accumulator for a single assistant chat turn across WebSocket or HTTP events.
 *
 * @property text Accumulated assistant response text.
 * @property tools Ordered list of tool invocations observed during the turn.
 * @property complete `true` once a terminal completion event has been accepted.
 */
internal data class ChatTurn(
    val text: String = "",
    val tools: List<ToolActivity> = emptyList(),
    val complete: Boolean = false,
) {
    /**
     * Applies an inbound [SocketEvent] and returns the updated [ChatTurn].
     *
     * @param event Decoded WebSocket frame from `/ws/chat`.
     * @return Updated [ChatTurn] reflecting [event].
     * @throws InterruptedTurn if required fields are missing or a `tool_result` has no matching pending call.
     * @throws ChatRejected if the gateway emits a terminal `"error"` event.
     */
    fun accept(event: SocketEvent): ChatTurn = when (event.type) {
        "chunk" -> copy(text = text + (event.content ?: throw InterruptedTurn()))
        "tool_call" -> copy(tools = tools + ToolActivity(event.name ?: throw InterruptedTurn()))
        "tool_result" -> {
            val index = tools.indexOfFirst { it.name == event.name && it.output == null }
            if (index < 0) throw InterruptedTurn()
            copy(tools = tools.mapIndexed { i, tool ->
                if (i == index) tool.copy(output = event.output ?: throw InterruptedTurn()) else tool
            })
        }
        "done" -> copy(text = event.fullResponse ?: text, complete = true)
        "error" -> throw ChatRejected()
        else -> this
    }
}

private class ChatRejected : IOException()

/**
 * Single rendered message bubble in the chat timeline.
 *
 * @property role Message author role (`"user"` or `"assistant"`).
 * @property text Rendered message body.
 * @property tools Tool activities attached to an assistant turn.
 */
internal data class ChatEntry(val role: String, val text: String, val tools: List<ToolActivity> = emptyList())

/**
 * Single immutable UI state snapshot exposed by [OwlyViewModel].
 *
 * @property origin Last paired or currently active gateway origin URL.
 * @property starting `true` during initial cold-start session restoration.
 * @property connectionBusy `true` while pairing, validating, or signing out.
 * @property profile Advertised OpenAPI capability profile for the active gateway.
 * @property sessionActive `true` once the saved or newly paired session is validated.
 * @property connectionError User-facing error message for connection/auth operations.
 * @property entries Messages currently displayed in the active chat view.
 * @property threadId Active durable thread ID on shared gateways, or `null` for new/local turns.
 * @property chatBusy `true` while waiting for an assistant reply.
 * @property chatError User-facing error message for the active chat turn.
 * @property history Loaded employee-scoped conversation summaries.
 * @property historyBusy `true` while loading thread history or opening a saved thread.
 * @property historyError User-facing error message for history operations.
 */
internal data class OwlyState(
    val origin: String = "",
    val starting: Boolean = true,
    val connectionBusy: Boolean = false,
    val profile: GatewayProfile? = null,
    val sessionActive: Boolean = false,
    val connectionError: String? = null,
    val entries: List<ChatEntry> = emptyList(),
    val threadId: String? = null,
    val chatBusy: Boolean = false,
    val chatError: String? = null,
    val history: List<HistoryItem> = emptyList(),
    val historyBusy: Boolean = false,
    val historyError: String? = null,
)

/**
 * Lifecycle-aware state holder coordinating pairing, session restoration, chat transport
 * selection (local `/ws/chat` vs shared HTTP `/api/chat`), history loading, and
 * capability-gated settings access.
 *
 * @param application Android application used to instantiate [KeystoreSessionStore].
 */
internal class OwlyViewModel(application: Application) : AndroidViewModel(application) {
    private val store: SessionStore = KeystoreSessionStore(application)
    private val mutable = MutableStateFlow(OwlyState())
    /** Observable [OwlyState] stream collected by Compose UI screens. */
    val state = mutable.asStateFlow()
    private var session: SavedSession? = null
    private var connection: Job? = null
    private var turn: Job? = null
    private var historyJob: Job? = null
    private var initialized = false

    /**
     * Re-validates the saved session when the activity enters the foreground,
     * unless a connection job is already in flight.
     */
    fun foreground() {
        if (connection?.isActive == true) return
        refresh()
    }

    /**
     * Loads any persisted session on first run, checks OpenAPI compatibility,
     * and validates the bearer token against `GET /api/auth/session`.
     *
     * Leaves saved credentials intact on transient network or contract-mismatch errors,
     * and clears them only on expiry or confirmed `401` revocation.
     */
    fun refresh() = connectJob {
        if (!initialized) {
            initialized = true
            session = try {
                withContext(Dispatchers.IO) { store.read() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message("The saved session is unavailable. Pair again to replace it.")
                null
            }
        }
        val saved = session ?: return@connectJob
        mutable.update { it.copy(origin = saved.origin) }
        if (saved.expired()) {
            if (forget()) message("Your session expired. Pair again.")
            return@connectJob
        }
        val gateway = gateway(saved.origin)
        val profile = gateway.profile()
        val valid = try {
            gateway.validate(saved.token)
        } catch (e: GatewayFailure) {
            if (e.code != 401) throw e
            false
        }
        if (!valid) {
            invalidate(saved)
            return@connectJob
        }
        if (session === saved) {
            mutable.update { it.copy(profile = profile, sessionActive = true, connectionError = null) }
        }
    }

    /**
     * Pairs the app against [origin] using a one-time pairing or invitation [code]
     * and stores the returned 30-day session in [KeystoreSessionStore].
     *
     * @param origin User-supplied HTTPS (or debug loopback) gateway origin URL.
     * @param code Six-digit local pairing code or shared gateway invitation code.
     */
    fun pair(origin: String, code: String) = connectJob {
        val url = gatewayOrigin(origin, BuildConfig.DEBUG)
        val gateway = Gateway(url)
        val profile = gateway.profile()
        val cleanedCode = code.trim()
        if (cleanedCode.isEmpty() || (profile.local && !Regex("[0-9]{6}").matches(cleanedCode))) {
            message(if (profile.local) "Enter the six-digit gateway pairing code." else "Enter the gateway invitation.")
            return@connectJob
        }
        if (profile.has("get", "/health")) gateway.health()
        val replacement = gateway.login(cleanedCode)
        withContext(Dispatchers.IO) { store.save(replacement) }
        session = replacement
        mutable.value = OwlyState(
            origin = replacement.origin, starting = false, profile = profile, sessionActive = true,
        )
    }

    /**
     * Attempts best-effort remote session revocation via `POST /api/auth/logout`,
     * cancels in-flight chat/history work, and wipes the locally persisted session.
     */
    fun signOut() = connectJob {
        val saved = session ?: return@connectJob
        turn?.cancel()
        historyJob?.cancel()
        var revoked = false
        try {
            withTimeout(4_000) { gateway(saved.origin).raw("POST", "/api/auth/logout", saved.token) }
            revoked = true
        } catch (e: GatewayFailure) {
            revoked = e.code == 401
        } catch (_: TimeoutCancellationException) {
            // Completing local sign-out does not depend on the gateway being reachable.
        } catch (_: IOException) {
        }
        if (forget() && !revoked) message("Signed out here. The gateway could not confirm revocation.")
    }

    /**
     * Clears the active chat transcript and detaches any selected shared thread ID.
     *
     * Ignored while a turn is actively running.
     */
    fun newChat() {
        if (state.value.chatBusy) return
        historyJob?.cancel()
        mutable.update { it.copy(entries = emptyList(), threadId = null, chatError = null, historyBusy = false) }
    }

    /**
     * Sends [prompt] over the active gateway's chat transport.
     *
     * Uses `/ws/chat` for unsaved turns on local gateways (falling back to HTTP on
     * [SocketUnavailable]) and `POST /api/chat` on shared gateways or resumed threads.
     * Enforces a 32 KB UTF-8 limit and never silently replays after an ambiguous disconnect.
     *
     * @param prompt Raw prompt text entered by the user.
     */
    fun send(prompt: String) {
        val content = prompt.trim()
        val snapshot = state.value
        val saved = session ?: return
        val profile = snapshot.profile ?: return
        if (content.isBlank() || snapshot.chatBusy || !snapshot.sessionActive) return
        if (content.encodeToByteArray().size > 32_768) {
            mutable.update { it.copy(chatError = "The message exceeds 32 KB.") }
            return
        }
        mutable.update {
            it.copy(entries = it.entries + ChatEntry("user", content), chatBusy = true, chatError = null)
        }
        turn = viewModelScope.launch {
            val gateway = gateway(saved.origin)
            var response = ChatTurn()
            try {
                if (profile.local && snapshot.threadId == null) {
                    try {
                        withTimeout(310_000) {
                            gateway.socketTurn(saved.token, content).collect { event ->
                                response = response.accept(event)
                                if (session === saved) showReply(response)
                            }
                        }
                        if (!response.complete) throw InterruptedTurn()
                    } catch (_: SocketUnavailable) {
                        sendHttp(gateway, saved, content, snapshot.threadId)
                    }
                } else {
                    sendHttp(gateway, saved, content, snapshot.threadId)
                }
            } catch (_: TimeoutCancellationException) {
                interrupted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: GatewayFailure) {
                if (e.code == 401) invalidate(saved)
                else mutable.update { it.copy(chatError = errorText(e)) }
            } catch (_: ChatRejected) {
                mutable.update { it.copy(chatError = "The gateway could not answer this message.") }
            } catch (_: Exception) {
                interrupted()
            } finally {
                mutable.update { it.copy(chatBusy = false) }
            }
        }
    }

    /**
     * Fetches employee-scoped saved conversation summaries via `GET /api/history`
     * when advertised by the active [GatewayProfile].
     */
    fun loadHistory() {
        val snapshot = state.value
        if (snapshot.profile?.has("get", "/api/history") != true) return
        historyRequest { gateway, saved ->
            val result = gateway.decode<HistoryResponse>("GET", "/api/history", saved.token)
            if (session !== saved) return@historyRequest
            mutable.update { it.copy(history = result.history) }
        }
    }

    /**
     * Loads a saved conversation thread by [id] via `GET /api/session/{thread_id}`,
     * populates chat entries, and invokes [onOpened] on success.
     *
     * @param id Thread identifier from [HistoryItem.id].
     * @param onOpened Navigation callback invoked after the thread is loaded into state.
     */
    fun openThread(id: String, onOpened: () -> Unit) {
        val snapshot = state.value
        if (snapshot.chatBusy || snapshot.profile?.has("get", "/api/session/{thread_id}") != true) return
        historyRequest { gateway, saved ->
            val result = gateway.decode<ThreadResponse>("GET", "/api/session/${pathSegment(id)}", saved.token)
            if (session !== saved) return@historyRequest
            mutable.update {
                it.copy(threadId = result.threadId, entries = result.messages.map { message ->
                    ChatEntry(message.role, message.content)
                }, chatError = null)
            }
            onOpened()
        }
    }

    /**
     * Creates a scoped [GatewayAccess] handle for settings sub-screens if a validated
     * session and [GatewayProfile] are active.
     *
     * @return Active [GatewayAccess] handle, or `null` when signed out.
     */
    fun access(): GatewayAccess? {
        val saved = session ?: return null
        val profile = state.value.profile ?: return null
        if (!state.value.sessionActive) return null
        return GatewayAccess(gateway(saved.origin), saved.token, profile) { invalidate(saved) }
    }

    private suspend fun sendHttp(gateway: Gateway, saved: SavedSession, content: String, threadId: String?) {
        val reply = gateway.chat(saved.token, content, threadId)
        if (session === saved) {
            showReply(ChatTurn(reply.response, complete = true))
            mutable.update { it.copy(threadId = reply.threadId) }
        }
    }

    private fun showReply(response: ChatTurn) {
        val entry = ChatEntry("assistant", response.text, response.tools)
        mutable.update {
            val entries = if (it.entries.lastOrNull()?.role == "assistant") it.entries.dropLast(1)
                else it.entries
            it.copy(entries = entries + entry)
        }
    }

    private fun interrupted() {
        mutable.update {
            it.copy(chatError = "The reply was interrupted. Check history before sending again.")
        }
    }

    private fun historyRequest(block: suspend (Gateway, SavedSession) -> Unit) {
        val saved = session ?: return
        if (!state.value.sessionActive) return
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            mutable.update { it.copy(historyBusy = true, historyError = null) }
            try {
                block(gateway(saved.origin), saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is GatewayFailure && e.code == 401) invalidate(saved)
                else mutable.update { it.copy(historyError = errorText(e)) }
            } finally {
                mutable.update { it.copy(historyBusy = false) }
            }
        }
    }

    private fun connectJob(action: suspend () -> Unit) {
        if (connection?.isActive == true) return
        connection = viewModelScope.launch {
            mutable.update { it.copy(connectionBusy = true, connectionError = null) }
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: CompatibilityFailure) {
                mutable.update { it.copy(sessionActive = false, profile = null) }
                message(errorText(e))
            } catch (e: GatewayFailure) {
                mutable.update { it.copy(sessionActive = false) }
                message(errorText(e))
            } catch (_: IllegalArgumentException) {
                message("Enter an HTTPS gateway address without a path.")
            } catch (e: Exception) {
                mutable.update { it.copy(sessionActive = false) }
                message(errorText(e))
            } finally {
                mutable.update { it.copy(starting = false, connectionBusy = false) }
            }
        }
    }

    private suspend fun invalidate(saved: SavedSession) {
        if (session !== saved) return
        if (forget()) message("Your session ended. Pair again.")
    }

    private suspend fun forget(): Boolean {
        session = null
        val origin = state.value.origin
        mutable.value = OwlyState(origin = origin, starting = false, connectionBusy = state.value.connectionBusy)
        try {
            withContext(Dispatchers.IO) { store.clear() }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message("Could not finish removing the saved session. Clear Owly’s app data before reconnecting.")
            return false
        }
    }

    private fun message(text: String) = mutable.update { it.copy(connectionError = text) }

    private fun gateway(origin: String) = Gateway(gatewayOrigin(origin, BuildConfig.DEBUG))
}

/**
 * Authenticated gateway handle passed to capability-gated Settings screens.
 *
 * Automatically invalidates the employee session via [unauthorized] when a request
 * returns HTTP 401.
 *
 * @property gateway Underlying [Gateway] transport client.
 * @property token Active employee bearer token.
 * @property profile Advertised OpenAPI capability profile.
 * @param unauthorized Suspend callback triggered on HTTP 401 responses.
 */
internal class GatewayAccess(
    val gateway: Gateway,
    val token: String,
    val profile: GatewayProfile,
    private val unauthorized: suspend () -> Unit,
) {
    /**
     * Executes an authenticated gateway HTTP call and triggers session invalidation on HTTP 401.
     *
     * @param method HTTP verb.
     * @param path Pre-encoded route path.
     * @param body Optional JSON request body.
     * @return Raw response body on HTTP 2xx.
     * @throws GatewayFailure on non-2xx HTTP responses.
     * @throws IOException on transport or TLS errors.
     */
    suspend fun raw(method: String, path: String, body: String? = null): String {
        try {
            return gateway.raw(method, path, token, body)
        } catch (e: GatewayFailure) {
            if (e.code == 401) unauthorized()
            throw e
        }
    }

    /**
     * Executes an authenticated HTTP `GET` request and decodes the JSON response into [T].
     *
     * @param path Pre-encoded route path.
     * @return Decoded response of type [T].
     * @throws GatewayFailure on non-2xx HTTP responses.
     * @throws IOException on transport or TLS errors.
     */
    suspend inline fun <reified T> get(path: String): T = wire.decodeFromString(raw("GET", path))
}

/**
 * Maps transport, TLS, compatibility, and HTTP exceptions to concise, redacted
 * user-facing error messages that never expose credentials or raw URLs.
 *
 * @param error Caught exception from a gateway operation.
 * @return Sanitized human-readable message suitable for UI display.
 */
internal fun errorText(error: Throwable): String = when (error) {
    is CompatibilityFailure -> "This app requires Owly gateway API 0.6.x. Check the gateway version and try again."
    is GatewayFailure -> when (error.code) {
        401, 403 -> "The gateway denied this request. Check the code or your access."
        404 -> "This item or operation is unavailable on the gateway."
        409 -> "This conversation is busy or its configuration changed. Refresh and try again."
        429 -> error.retryAfterSeconds?.let { "Too many requests. Try again in $it seconds." }
            ?: "Too many requests. Try again later."
        400, 422 -> "The gateway rejected the request. Check your input."
        in 500..599 -> "The gateway could not complete this request."
        else -> "The gateway returned an unexpected response."
    }
    is javax.net.ssl.SSLException -> "The gateway certificate could not be verified."
    is IOException -> "Could not reach the gateway. Check your connection and try again."
    else -> "The gateway returned an unexpected response."
}
