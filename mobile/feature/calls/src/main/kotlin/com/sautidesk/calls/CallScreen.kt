package com.sautidesk.calls

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.BackHeader
import com.sautidesk.designsystem.Badge
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ConfirmDialog
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.ErrorText
import com.sautidesk.designsystem.Fact
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.SautiTextField
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SecondaryButton
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.Waveform
import com.sautidesk.designsystem.callStatus
import com.sautidesk.designsystem.clockTime
import com.sautidesk.designsystem.dayAndTime
import com.sautidesk.designsystem.duration
import com.sautidesk.designsystem.label
import com.sautidesk.designsystem.languageName
import com.sautidesk.network.ApiException
import com.sautidesk.network.Call
import com.sautidesk.network.CallMessage
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.SautiDeskApi
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CallState(
    val call: Call? = null,
    val zone: ZoneId = ZoneId.systemDefault(),
    val canDelete: Boolean = false,
    val refreshing: Boolean = true,
    val error: String? = null,
    val draft: String = "",
    val busy: Boolean = false,
    val actionError: String? = null,
    val deleted: Boolean = false,
)

class CallViewModel(private val api: SautiDeskApi, private val id: String) : ViewModel() {
    private val _state = MutableStateFlow(CallState())
    val state: StateFlow<CallState> = _state.asStateFlow()
    private var job: Job? = null

    fun load(quiet: Boolean = false) {
        job?.cancel()
        _state.update { it.copy(refreshing = !quiet || it.call == null, error = null) }
        job = viewModelScope.launch {
            try {
                val first = _state.value.call == null
                coroutineScope {
                    val zone = async { if (first) ZoneId.of(api.business().timezone) else _state.value.zone }
                    val owner = async { if (first) api.me().role == "owner" else _state.value.canDelete }
                    val call = api.call(id)
                    val (timezone, canDelete) = zone.await() to owner.await()
                    _state.update { it.copy(call = call, zone = timezone, canDelete = canDelete, refreshing = false) }
                }
            } catch (error: ApiException) {
                _state.update { it.copy(refreshing = false, error = error.message) }
            }
        }
    }

    fun onEvent(event: LiveEvent) {
        when (event) {
            LiveEvent.Connected -> load(quiet = true)
            is LiveEvent.CallChanged -> if (event.id == id) load(quiet = true)
            is LiveEvent.CallDeleted -> if (event.id == id) _state.update { it.copy(deleted = true) }
            is LiveEvent.Message -> if (event.callId == id) {
                _state.update { it.copy(call = it.call?.withMessage(event.message)) }
            }
            LiveEvent.AppointmentChanged, LiveEvent.NotificationCreated -> Unit
        }
    }

    fun write(text: String) = _state.update { it.copy(draft = text) }

    fun say() = act {
        api.say(id, _state.value.draft.trim())
        _state.update { it.copy(draft = "") }
    }

    fun end() = act { api.endCall(id) } // A live event reports the end.

    fun delete() = act {
        api.deleteCall(id)
        _state.update { it.copy(deleted = true) }
    }

    private fun act(work: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, actionError = null) }
        viewModelScope.launch {
            try {
                work()
                _state.update { it.copy(busy = false) }
            } catch (error: ApiException) {
                _state.update { it.copy(busy = false, actionError = error.message) }
            }
        }
    }
}

private const val SAY_LIMIT = 300

@Composable
fun CallScreen(api: SautiDeskApi, id: String, onBack: () -> Unit, onOpenCustomer: (id: String) -> Unit) {
    val model = viewModel { CallViewModel(api, id) }
    val state by model.state.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events, model::onEvent)
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

    val call = state.call
    ScreenList(state.refreshing, { model.load() }, list) {
        item { BackHeader(call?.callerName ?: "Call", onBack) }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        if (call == null) return@ScreenList
        if (call.isLive) {
            item {
                SautiCard(Modifier.fillMaxWidth()) {
                    LiveBar(call)
                    if (call.customer?.name?.isNotBlank() == true) MutedText(call.fromNumber)
                    Text("AI receptionist · ${languageName(call.language)}", color = SautiColors.Teal)
                    Waveform()
                }
            }
            item {
                SautiCard(Modifier.fillMaxWidth()) {
                    SautiTextField(
                        state.draft, model::write, "Say something to the caller",
                        keyboard = KeyboardOptions(KeyboardCapitalization.Sentences),
                        singleLine = false,
                        maxLength = SAY_LIMIT,
                    )
                    MutedText("The agent stops and speaks this line.")
                    state.actionError?.let { ErrorText(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PrimaryButton("Say it", model::say, Modifier.weight(1f), state.busy, state.draft.isNotBlank())
                        SecondaryButton("End call", { asking = true }, Modifier.weight(1f), !state.busy, danger = true)
                    }
                }
            }
        } else {
            item { Finished(call, state.zone) }
        }
        item { SectionTitle("Conversation") }
        if (call.messages.isEmpty()) item {
            MutedText(if (call.isLive) "The conversation appears here as it happens." else "This call has no transcript.")
        }
        // While live, the newest line is on top, next to the controls.
        items(if (call.isLive) call.messages.asReversed() else call.messages, { it.id }) { Line(it, state.zone) }
        call.customer?.let { item { TextButton({ onOpenCustomer(it.id) }) { Text("See the customer") } } }
        if (!call.isLive && state.canDelete) item {
            state.actionError?.let { ErrorText(it) }
            SecondaryButton("Delete call", { asking = true }, Modifier.fillMaxWidth(), !state.busy, danger = true)
        }
    }

    if (asking && call != null) {
        if (call.isLive) {
            EndCallDialog(model::end) { asking = false }
        } else {
            ConfirmDialog(
                "Delete this call?",
                "The transcript and summary are erased for good. Bookings made on the call are kept.",
                "Delete call", model::delete, { asking = false },
            )
        }
    }
}

@Composable
internal fun EndCallDialog(onEnd: () -> Unit, onDismiss: () -> Unit) = ConfirmDialog(
    "End this call?", "The caller is cut off straight away, without a goodbye.", "End call", onEnd, onDismiss,
)

/** Who said a line, and their colour. */
internal fun speaker(message: CallMessage) = when (message.role) {
    "caller" -> "CALLER" to SautiColors.Blue
    "staff" -> "YOUR TEAM" to SautiColors.Amber
    else -> "SAUTIDESK AI" to SautiColors.Teal
}

@Composable
internal fun LiveBar(call: Call) = Surface(
    Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = SautiColors.TealDeep, contentColor = SautiColors.Text,
) {
    val seconds by produceState(0L, call.startedAt) {
        while (true) {
            value = Duration.between(call.startedAt, Instant.now()).seconds
            delay(1_000)
        }
    }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("●  LIVE CALL", Modifier.weight(1f), color = SautiColors.Lime, style = MaterialTheme.typography.labelMedium)
        Text(duration(seconds), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Finished(call: Call, zone: ZoneId) = SautiCard(Modifier.fillMaxWidth()) {
    Badge(
        if (call.outcome == "booked") "Booked" else callStatus(call.status),
        if (call.outcome == "booked") SautiColors.Teal else SautiColors.Muted,
    )
    call.summary?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    call.escalationReason?.let { Text(it, color = SautiColors.Amber) }
    Fact("Number", call.fromNumber)
    Fact("Started", dayAndTime(call.startedAt, zone))
    call.durationSeconds?.let { Fact("Length", duration(it.toLong())) }
    Fact("Language", languageName(call.language))
    call.outcome?.let { Fact("Result", if (it == "no_action") "No action taken" else label(it)) }
    call.actions.forEach { Fact(label(it.tool), if (it.succeeded) "Done" else "Did not work") }
}

/** The caller on the left, our side on the right, as in a chat. */
@Composable
private fun Line(message: CallMessage, zone: ZoneId) {
    val (name, color) = speaker(message)
    val caller = message.role == "caller"
    Box(Modifier.fillMaxWidth(), if (caller) Alignment.CenterStart else Alignment.CenterEnd) {
        SautiCard(Modifier.fillMaxWidth(0.88f), if (caller) SautiColors.Card else SautiColors.TealDeep) {
            Row {
                Text(name, Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelMedium)
                Text(clockTime(message.createdAt, zone), color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall)
            }
            Text(message.text, style = MaterialTheme.typography.bodyLarge)
            if (message.interrupted) Text("Interrupted by the caller", color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
