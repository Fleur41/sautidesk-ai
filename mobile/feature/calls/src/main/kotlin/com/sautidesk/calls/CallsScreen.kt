package com.sautidesk.calls

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.NextPage
import com.sautidesk.designsystem.RowCard
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiTextField
import com.sautidesk.designsystem.ScreenHeader
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.Waveform
import com.sautidesk.designsystem.dayAndTime
import com.sautidesk.designsystem.duration
import com.sautidesk.designsystem.label
import com.sautidesk.network.ApiException
import com.sautidesk.network.Call
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.Page
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.firstPages
import com.sautidesk.network.plus
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val FINISHED = mapOf(
    "completed" to "Completed",
    "missed" to "Missed",
    "escalated" to "Needs a person",
    "failed" to "Dropped",
)

internal fun statusName(status: String) = FINISHED[status] ?: label(status)

data class CallsState(
    val query: String = "",
    val status: String? = null,
    val live: List<Call> = emptyList(),
    val history: Page<Call>? = null,
    val zone: ZoneId? = null,
    val refreshing: Boolean = true,
    val error: String? = null,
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
        _state.update { it.copy(status = status) }
        load(pages = 1)
    }

    /** [quiet] is for updates the user did not ask for, so no spinner appears. */
    fun load(pages: Int = _state.value.history?.page ?: 1, quiet: Boolean = false, wait: Long = 0) {
        run {
            _state.update { it.copy(refreshing = !quiet || it.history == null, error = null) }
            delay(wait)
            val zone = _state.value.zone ?: ZoneId.of(api.business().timezone)
            val live = api.calls(statuses = listOf("in_progress")).items
            val history = firstPages(pages, ::fetch)
            _state.update { it.copy(live = live, history = history, zone = zone) }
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
        api.calls(page, query, status?.let(::listOf) ?: FINISHED.keys.toList())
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
fun CallsScreen(api: SautiDeskApi, onOpen: (id: String) -> Unit) {
    val model = viewModel { CallsViewModel(api) }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events) {
        if (it is LiveEvent.CallChanged || it is LiveEvent.CallDeleted || it == LiveEvent.Connected) model.load(quiet = true)
    }
    ScreenList(state.refreshing, { model.load() }) {
        item {
            if (state.live.isEmpty()) {
                ScreenHeader("Calls", "Follow live calls and read past ones.")
            } else {
                ScreenHeader("Live conversations", "Monitor calls and let your AI handle the details.")
            }
        }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        items(state.live, { "live-${it.id}" }) { LiveCard(it) { onOpen(it.id) } }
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
                (mapOf<String?, String>(null to "All") + FINISHED).forEach { (status, name) ->
                    FilterChip(state.status == status, { model.filter(status) }, { Text(name) })
                }
            }
        }
        val history = state.history ?: return@ScreenList
        val zone = state.zone ?: return@ScreenList
        if (history.items.isEmpty()) item {
            MutedText(if (state.query.isBlank() && state.status == null) "No finished calls yet." else "No calls match.")
        }
        items(history.items, { it.id }) { call ->
            RowCard(
                call.callerName,
                if (call.outcome == "booked") "Booked" else statusName(call.status),
                active = call.outcome == "booked",
                text = call.summary,
                footer = listOfNotNull(dayAndTime(call.startedAt, zone), call.durationSeconds?.let { duration(it.toLong()) })
                    .joinToString(" · "),
            ) { onOpen(call.id) }
        }
        if (history.hasMore && state.error == null) item { NextPage(history.page, model::loadMore) }
    }
}

@Composable
private fun LiveCard(call: Call, onOpen: () -> Unit) = SautiCard(Modifier.fillMaxWidth(), onClick = onOpen) {
    LiveBar(call)
    Text(call.callerName, style = MaterialTheme.typography.titleLarge)
    Waveform()
    MutedText("Tap to follow the conversation")
}
