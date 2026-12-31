package com.sautidesk.calls

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.ErrorText
import com.sautidesk.designsystem.FINISHED_CALLS
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.NextPage
import com.sautidesk.designsystem.RowCard
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.SautiTextField
import com.sautidesk.designsystem.ScreenHeader
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SecondaryButton
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.Waveform
import com.sautidesk.designsystem.callStatus
import com.sautidesk.designsystem.dayAndTime
import com.sautidesk.designsystem.duration
import com.sautidesk.designsystem.languageName
import com.sautidesk.network.ApiException
import com.sautidesk.network.Call
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.Page
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.firstPages
import com.sautidesk.network.plus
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

/** What the numbers on Home count, so that they can open the calls behind them. */
enum class CallGroup(val statuses: Set<String>) {
    Answered(setOf("completed", "escalated")),
    Missed(setOf("missed", "failed")),
}

data class CallsState(
    val query: String = "",
    /** Empty shows them all. */
    val statuses: Set<String> = emptySet(),
    val live: List<Call> = emptyList(),
    val history: Page<Call>? = null,
    val zone: ZoneId? = null,
    val refreshing: Boolean = true,
    val error: String? = null,
    /** The live call that is being ended. */
    val ending: String? = null,
    val endError: String? = null,
)

class CallsViewModel(private val api: SautiDeskApi) : ViewModel() {
    private val _state = MutableStateFlow(CallsState())
    val state: StateFlow<CallsState> = _state.asStateFlow()
    private var job: Job? = null

    fun search(query: String) {
        _state.update { it.copy(query = query) }
        load(pages = 1, quiet = true, wait = 300)
    }

    fun filter(status: String?) {
        _state.update { it.copy(statuses = setOfNotNull(status)) }
        load(pages = 1)
    }

    fun show(group: CallGroup) {
        _state.update { it.copy(query = "", statuses = group.statuses, history = null) }
        load(pages = 1)
    }

    /** [quiet] is for updates the user did not ask for, so no spinner appears. */
    fun load(pages: Int = _state.value.history?.page ?: 1, quiet: Boolean = false, wait: Long = 0) {
        run {
            _state.update { it.copy(refreshing = !quiet || it.history == null, error = null) }
            delay(wait)
            val (zone, live, history) = coroutineScope {
                val zone = async { _state.value.zone ?: ZoneId.of(api.business().timezone) }
                val live = async { api.withConversations(api.calls(statuses = listOf("in_progress")).items) }
                val history = async { firstPages(pages, ::fetch) }
                Triple(zone.await(), live.await(), history.await())
            }
            _state.update { state ->
                val fresh = live.map { call -> call.withNewerLinesOf(state.live.find { it.id == call.id }) }
                state.copy(live = fresh, history = history, zone = zone)
            }
        }
    }

    fun onEvent(event: LiveEvent) {
        when (event) {
            is LiveEvent.Message -> _state.update { state ->
                state.copy(live = state.live.map { if (it.id == event.callId) it.withMessage(event.message) else it })
            }
            is LiveEvent.CallChanged, is LiveEvent.CallDeleted, LiveEvent.Connected -> load(quiet = true)
            LiveEvent.AppointmentChanged, LiveEvent.NotificationCreated -> Unit
        }
    }

    /** A live event reports the end. */
    fun end(id: String) {
        if (_state.value.ending != null) return
        _state.update { it.copy(ending = id, endError = null) }
        viewModelScope.launch {
            val problem = try {
                api.endCall(id)
                null
            } catch (error: ApiException) {
                error.message
            }
            _state.update { it.copy(ending = null, endError = problem) }
        }
    }

    fun loadMore() {
        val shown = _state.value.history
        if (job?.isActive == true || shown?.hasMore != true) return
        run {
            val next = shown + fetch(shown.page + 1)
            _state.update { it.copy(history = next) }
        }
    }

    private suspend fun fetch(page: Int) = with(_state.value) {
        api.calls(page, query, statuses.ifEmpty { FINISHED_CALLS.keys }.toList())
    }

    private fun run(work: suspend () -> Unit) {
        job?.cancel() // The newest request wins.
        job = viewModelScope.launch {
            try {
                work()
                _state.update { it.copy(refreshing = false) }
            } catch (error: ApiException) {
                _state.update { it.copy(refreshing = false, error = error.message) }
            }
        }
    }
}

@Composable
fun CallsScreen(api: SautiDeskApi, asked: CallGroup?, onAskedShown: () -> Unit, onOpen: (id: String) -> Unit) {
    val model = viewModel { CallsViewModel(api) }
    LaunchedEffect(asked) {
        if (asked != null) {
            model.show(asked)
            onAskedShown()
        }
    }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events, model::onEvent)
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    ScreenList(state.refreshing, { model.load() }) {
        item {
            if (state.live.isEmpty()) {
                ScreenHeader("Calls", "Follow live calls and read past ones.")
            } else {
                ScreenHeader("Live conversations", "Monitor calls and let your AI handle the details.")
            }
        }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        state.endError?.let { message -> item { ErrorText(message) } }
        items(state.live, { "live-${it.id}" }) { call ->
            LiveCall(call, state.ending == null, { onOpen(call.id) }, { asking = call.id })
        }
        if (state.history != null && state.live.isEmpty()) item {
            SautiCard(Modifier.fillMaxWidth()) {
                Text("No calls right now", style = MaterialTheme.typography.titleMedium)
                MutedText("When someone calls, it appears here by itself.")
            }
        }
        item { SectionTitle("Call history") }
        item { SautiTextField(state.query, model::search, "Search by name, number or summary", maxLength = 100) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                FilterChip(state.statuses.isEmpty(), { model.filter(null) }, { Text("All") })
                FINISHED_CALLS.forEach { (status, name) ->
                    FilterChip(status in state.statuses, { model.filter(status) }, { Text(name) })
                }
            }
        }
        val history = state.history ?: return@ScreenList
        val zone = state.zone ?: return@ScreenList
        if (history.items.isEmpty()) item {
            MutedText(if (state.query.isBlank() && state.statuses.isEmpty()) "No finished calls yet." else "No calls match.")
        }
        items(history.items, { it.id }) { call ->
            RowCard(
                call.callerName,
                if (call.outcome == "booked") "Booked" else callStatus(call.status),
                active = call.outcome == "booked",
                text = call.summary,
                footer = listOfNotNull(dayAndTime(call.startedAt, zone), call.durationSeconds?.let { duration(it.toLong()) })
                    .joinToString(" · "),
            ) { onOpen(call.id) }
        }
        if (history.hasMore && state.error == null) item { NextPage(history.page, model::loadMore) }
    }
    // Gone by itself when the call ends first.
    state.live.find { it.id == asking }?.let { call -> EndCallDialog({ model.end(call.id) }) { asking = null } }
}

private const val PREVIEW_LINES = 3

@Composable
private fun LiveCall(call: Call, canEnd: Boolean, onOpen: () -> Unit, onEnd: () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SautiCard(Modifier.fillMaxWidth()) {
            LiveBar(call)
            Text("Customer", Modifier.padding(top = 8.dp), color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall)
            Text(call.callerName, style = MaterialTheme.typography.headlineSmall)
            if (call.callerName != call.fromNumber) MutedText(call.fromNumber)
            Text(
                "AI receptionist · ${languageName(call.language)}",
                color = SautiColors.Teal,
                style = MaterialTheme.typography.bodyMedium,
            )
            Waveform()
        }
        SectionTitle("Conversation timeline")
        SautiCard(Modifier.fillMaxWidth()) {
            if (call.messages.isEmpty()) MutedText("The conversation appears here as it happens.")
            call.messages.takeLast(PREVIEW_LINES).forEach { message ->
                val (name, color) = speaker(message)
                Text(name, color = color, style = MaterialTheme.typography.labelMedium)
                Text(
                    message.text,
                    Modifier.padding(bottom = 6.dp),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Open transcript", onOpen, Modifier.weight(1f), accent = true)
            SecondaryButton("End call", onEnd, Modifier.weight(1f), canEnd, danger = true)
        }
    }
