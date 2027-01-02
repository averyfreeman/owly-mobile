package com.owly.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Response wrapper returned by `GET /api/memory`.
 *
 * @property entries List of stored gateway memory key-value entries.
 */
@Serializable
internal data class MemoryResponse(val entries: List<MemoryEntry>)

/**
 * Single memory record stored on the gateway.
 *
 * @property key Unique memory key.
 * @property content Stored memory value.
 */
@Serializable
internal data class MemoryEntry(val key: String, val content: String)

/**
 * Request payload for `POST /api/memory`.
 *
 * @property key Key to create or overwrite.
 * @property content Content to persist under [key].
 */
@Serializable
internal data class MemoryInput(val key: String, val content: String)

/**
 * Response wrapper returned by `GET /api/cron`.
 *
 * @property jobs Scheduled host jobs currently registered on the gateway.
 */
@Serializable
internal data class ScheduleResponse(val jobs: List<ScheduleEntry>)

/**
 * Metadata for a scheduled gateway cron job.
 *
 * @property id Unique job identifier.
 * @property name Optional human-readable job name.
 * @property expression Optional cron schedule expression.
 * @property command Host command executed by the schedule.
 * @property enabled Whether the job is currently enabled.
 */
@Serializable
internal data class ScheduleEntry(
    val id: String,
    val name: String? = null,
    val expression: String? = null,
    val command: String,
    val enabled: Boolean,
)

/**
 * Request payload for `POST /api/cron`.
 *
 * @property name Optional human-readable schedule name.
 * @property schedule Cron expression describing the run cadence.
 * @property command Host command to run on schedule.
 * @property tz Optional IANA time zone identifier.
 */
@Serializable
internal data class ScheduleInput(val name: String? = null, val schedule: String, val command: String, val tz: String? = null)

/**
 * Read-only sanitized gateway configuration returned by `GET /api/config`.
 *
 * @property format Serialization format reported by the gateway (e.g., `"toml"`).
 * @property content Sanitized configuration text with secrets redacted by the host.
 */
@Serializable
internal data class ConfigResponse(val format: String, val content: String)

/**
 * Response wrapper returned by `GET /api/cost`.
 *
 * @property cost Aggregated USD spend and token usage metrics.
 */
@Serializable
internal data class CostResponse(val cost: CostSummary)

/**
 * Gateway token and USD cost totals across session, daily, and monthly windows.
 *
 * @property session Cumulative cost in USD for the current session.
 * @property daily Cumulative cost in USD for the current day.
 * @property monthly Cumulative cost in USD for the current month.
 * @property tokens Total tokens consumed.
 * @property requests Total model requests served.
 */
@Serializable
internal data class CostSummary(
    @SerialName("session_cost_usd") val session: Double,
    @SerialName("daily_cost_usd") val daily: Double,
    @SerialName("monthly_cost_usd") val monthly: Double,
    @SerialName("total_tokens") val tokens: Long,
    @SerialName("request_count") val requests: Long,
)

/**
 * Response wrapper returned by `GET /api/cost/timeline`.
 *
 * @property timeline Chronological usage data points.
 */
@Serializable
internal data class TimelineResponse(val timeline: List<TimelinePoint>)

/**
 * Single point in the gateway usage timeline.
 *
 * @property timestamp Epoch timestamp in milliseconds (UTC).
 * @property tokens Total tokens recorded for this bucket.
 */
@Serializable
internal data class TimelinePoint(@SerialName("ts_ms") val timestamp: Long, val tokens: Long)

/**
 * Displays gateway status metadata along with capability-gated USD cost summaries
 * and daily token usage history (Milestone M4).
 *
 * @param access Authenticated [GatewayAccess] handle for loading operational routes.
 */
@Composable
internal fun StatusScreen(access: GatewayAccess) {
    DataScreen("Status and cost", {
        val status = access.get<JsonObject>("/api/status")
        val cost = if (access.profile.has("get", "/api/cost")) access.get<CostResponse>("/api/cost").cost else null
        val timeline = if (access.profile.has("get", "/api/cost/timeline")) {
            access.get<TimelineResponse>("/api/cost/timeline").timeline
        } else null
        Triple(status, cost, timeline)
    }) { (status, cost, timeline), _ ->
        Text("Gateway status", style = MaterialTheme.typography.titleMedium)
        val labels = mapOf(
            "provider" to "Provider", "model" to "Model", "uptime_seconds" to "Uptime (seconds)",
            "authenticated" to "Authenticated", "version" to "Gateway version",
        )
        labels.forEach { (key, label) ->
            (status[key] as? JsonPrimitive)?.let { Text("$label · ${it.content}") }
        }
        if (cost == null) Text("Cost data is unavailable on this gateway.") else {
            SpaceDivider()
            Text("USD costs", style = MaterialTheme.typography.titleMedium)
            Text("Session ${cost.session} · Today ${cost.daily} · Month ${cost.monthly}")
            Text("${cost.tokens} tokens across ${cost.requests} requests")
        }
        timeline?.let { points ->
            Text("Daily usage", style = MaterialTheme.typography.titleMedium)
            if (points.isEmpty()) Text("No usage yet.")
            points.takeLast(30).asReversed().forEach { point ->
                val date = Instant.ofEpochMilli(point.timestamp).atOffset(ZoneOffset.UTC).toLocalDate()
                Text("$date · ${point.tokens} tokens")
            }
        }
    }
}

/**
 * Displays gateway memory entries and provides capability-gated creation and
 * confirmed deletion controls (Milestone M4).
 *
 * @param access Authenticated [GatewayAccess] handle for `/api/memory` routes.
 */
@Composable
internal fun MemoryScreen(access: GatewayAccess) {
    var key by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<String?>(null) }
    DataScreen("Memory", { access.get<MemoryResponse>("/api/memory") }) { data, operate ->
        if (access.profile.has("post", "/api/memory")) {
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Key") }, singleLine = true)
            OutlinedTextField(content, { content = it }, Modifier.fillMaxWidth(), label = { Text("Content") })
            Button(enabled = key.isNotBlank() && content.isNotBlank(), onClick = {
                val input = MemoryInput(key.trim(), content)
                operate {
                    access.raw("POST", "/api/memory", wire.encodeToString(input))
                    key = ""
                    content = ""
                }
            }) { Text("Save memory") }
        }
        if (data.entries.isEmpty()) Text("No memory entries.")
        data.entries.forEach { entry ->
            SpaceDivider()
            Text(entry.key, style = MaterialTheme.typography.titleMedium)
            Text(entry.content)
            if (access.profile.has("delete", "/api/memory/{key}")) {
                TextButton(onClick = { remove = entry.key }) { Text("Delete") }
            }
        }
        remove?.let { value ->
            ConfirmDeletion("Delete memory", value, { remove = null }) {
                remove = null
                operate { access.raw("DELETE", "/api/memory/${pathSegment(value)}") }
            }
        }
    }
}

/**
 * Lists scheduled gateway cron jobs and provides confirmation-gated creation and
 * deletion controls where advertised by the gateway profile (Milestone M5).
 *
 * @param access Authenticated [GatewayAccess] handle for `/api/cron` routes.
 */
@Composable
internal fun ScheduleScreen(access: GatewayAccess) {
    var name by remember { mutableStateOf("") }
    var expression by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var timezone by remember { mutableStateOf("") }
    var confirmAdd by remember { mutableStateOf<ScheduleInput?>(null) }
    var remove by remember { mutableStateOf<ScheduleEntry?>(null) }
    DataScreen("Schedules", { access.get<ScheduleResponse>("/api/cron") }) { data, operate ->
        if (access.profile.has("post", "/api/cron")) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name (optional)") })
            OutlinedTextField(
                expression, { expression = it }, Modifier.fillMaxWidth(),
                label = { Text("Cron expression") }, placeholder = { Text("0 9 * * 1-5") }, singleLine = true,
            )
            OutlinedTextField(timezone, { timezone = it }, Modifier.fillMaxWidth(), label = { Text("Time zone (optional)") })
            OutlinedTextField(command, { command = it }, Modifier.fillMaxWidth(), label = { Text("Host command") })
            Button(
                onClick = {
                    confirmAdd = ScheduleInput(name.trim().ifEmpty { null }, expression.trim(), command,
                        timezone.trim().ifEmpty { null })
                },
                enabled = expression.isNotBlank() && command.isNotBlank(),
            ) { Text("Add schedule") }
        }
        if (data.jobs.isEmpty()) Text("No schedules.")
        data.jobs.forEach { entry ->
            SpaceDivider()
            Text(entry.name ?: entry.id, style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(entry.expression, if (entry.enabled) "Enabled" else "Disabled").joinToString(" · "))
            Text(entry.command)
            if (access.profile.has("delete", "/api/cron/{id}")) {
                TextButton(onClick = { remove = entry }) { Text("Delete") }
            }
        }
        confirmAdd?.let { input ->
            AlertDialog(
                onDismissRequest = { confirmAdd = null },
                title = { Text("Schedule a host command?") },
                text = { Text("The gateway host will run this command on the schedule you entered.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmAdd = null
                        operate {
                            access.raw("POST", "/api/cron", wire.encodeToString(input))
                            name = ""
                            expression = ""
                            command = ""
                            timezone = ""
                        }
                    }) { Text("Add schedule") }
                },
                dismissButton = { TextButton(onClick = { confirmAdd = null }) { Text("Cancel") } },
            )
        }
        remove?.let { entry ->
            ConfirmDeletion("Delete schedule", entry.name ?: entry.id, { remove = null }) {
                remove = null
                operate { access.raw("DELETE", "/api/cron/${pathSegment(entry.id)}") }
            }
        }
    }
}

/**
 * Renders the gateway's sanitized runtime configuration as read-only text (Milestone M5).
 *
 * @param access Authenticated [GatewayAccess] handle for `GET /api/config`.
 */
@Composable
internal fun ConfigScreen(access: GatewayAccess) {
    DataScreen("Configuration", { access.get<ConfigResponse>("/api/config") }) { value, _ ->
        Text("Read-only gateway configuration")
        Text(value.content)
    }
}

/**
 * Reusable confirmation dialog guarding destructive delete actions across settings screens.
 *
 * @param title Dialog heading describing the destructive operation.
 * @param label Human-readable identifier of the item being deleted.
 * @param dismiss Callback invoked when the user cancels or dismisses the dialog.
 * @param delete Callback invoked when the user confirms deletion.
 */
@Composable
internal fun ConfirmDeletion(title: String, label: String, dismiss: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(label) },
        confirmButton = { TextButton(onClick = delete) { Text("Delete") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SpaceDivider() = HorizontalDivider(Modifier.padding(vertical = 4.dp))

@Composable
private fun <T : Any> DataScreen(
    title: String,
    load: suspend () -> T,
    content: @Composable ColumnScope.(T, (suspend () -> Unit) -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<T?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun operate(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
                data = load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = errorText(e)
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { operate {} }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Heading(title)
            TextButton(onClick = { operate {} }, enabled = !busy) { Text("Refresh") }
        }
        error?.let { Feedback(it) }
        if (busy) CircularProgressIndicator()
        data?.let { content(it, ::operate) }
    }
}
