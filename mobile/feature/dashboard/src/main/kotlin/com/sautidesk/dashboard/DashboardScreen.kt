package com.sautidesk.dashboard

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.RowCard
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.ScreenHeader
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.StatusPill
import com.sautidesk.designsystem.label
import com.sautidesk.network.ApiException
import com.sautidesk.network.Call
import com.sautidesk.network.Dashboard
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.Metric
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.User
import java.time.LocalTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardState(
    val user: User? = null,
    val data: Dashboard? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

class DashboardViewModel(private val api: SautiDeskApi) : ViewModel() {
    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state.asStateFlow()
    private var job: Job? = null

    /** [quiet] is for updates the user did not ask for, so no spinner appears. */
    fun load(quiet: Boolean = false) {
        job?.cancel()
        _state.update { it.copy(loading = !quiet || it.data == null, error = null) }
        job = viewModelScope.launch {
            try {
                val user = api.me()
                val data = api.dashboard()
                val live = api.withConversations(data.liveCalls)
                _state.update { state ->
                    val shown = state.data?.liveCalls.orEmpty()
                    val fresh = live.map { call -> call.withNewerLinesOf(shown.find { it.id == call.id }) }
                    DashboardState(user, data.copy(liveCalls = fresh), loading = false)
                }
            } catch (error: ApiException) {
                _state.update { it.copy(loading = false, error = error.message) } // Keep the old numbers.
            }
        }
    }

    fun onEvent(event: LiveEvent) {
        if (event !is LiveEvent.Message) return load(quiet = true)
        _state.update { state ->
            state.copy(
                data = state.data?.run {
                    copy(liveCalls = liveCalls.map { if (it.id == event.callId) it.withMessage(event.message) else it })
                },
            )
        }
    }
}

@Composable
fun DashboardScreen(
    api: SautiDeskApi,
    onOpenCall: (id: String) -> Unit,
    onAddBooking: () -> Unit,
    onViewCalls: () -> Unit,
    onAgentSetup: () -> Unit,
) {
    val model = viewModel { DashboardViewModel(api) }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events, model::onEvent)
    ScreenList(state.loading, { model.load() }) {
        item {
            val name = state.user?.fullName?.substringBefore(' ')
            ScreenHeader(
                listOfNotNull(greeting(LocalTime.now().hour), name).joinToString(", "),
                "Here's what's happening with your business today.",
            )
        }
        state.error?.let { message -> item { ErrorCard(message, { model.load() }) } }
        val data = state.data ?: return@ScreenList
        overview(data, onOpenCall)
        item { SectionTitle("Quick actions") }
        item {
            Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
                val each = Modifier.weight(1f).fillMaxHeight()
                QuickAction("Add booking", R.drawable.ic_add, onAddBooking, each)
                QuickAction("View calls", R.drawable.ic_calls, onViewCalls, each)
                QuickAction("Agent setup", R.drawable.ic_settings, onAgentSetup, each)
            }
        }
        item { SectionTitle("Recent calls") }
        if (data.recentCalls.isEmpty()) {
            item { Text("Calls will appear here after your first one.", color = SautiColors.Muted) }
        }
        items(data.recentCalls, { it.id }) { CallCard(it, onOpenCall) }
    }
}

private fun LazyListScope.overview(data: Dashboard, onOpenCall: (String) -> Unit) {
    item {
        SautiCard(Modifier.fillMaxWidth(), SautiColors.TealDeep) {
            Text("AI RECEPTIONIST", style = MaterialTheme.typography.labelMedium)
            Text(
                if (data.agentOnline) "${data.agentName} is answering your calls." else "${data.agentName} is not answering calls.",
                style = MaterialTheme.typography.titleLarge,
            )
            StatusPill(if (data.agentOnline) "Agent online" else "Agent offline", data.agentOnline)
        }
    }
    item { SectionTitle("Today at a glance") }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard("Calls answered", data.answeredCalls, Modifier.weight(1f))
            MetricCard("Bookings made", data.bookingsMade, Modifier.weight(1f))
        }
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard("Calls missed", data.missedCalls, Modifier.weight(1f))
            SautiCard(Modifier.weight(1f)) {
                Text("Still to come", color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall)
                Text("${data.upcomingThisWeek}", style = MaterialTheme.typography.headlineLarge)
                Text("bookings this week", color = SautiColors.Lime, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (data.liveCalls.isNotEmpty()) {
        item { SectionTitle("Live activity") }
        items(data.liveCalls, { "live-${it.id}" }) { LiveCard(it, onOpenCall) }
    }
}

@Composable
private fun QuickAction(text: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier) =
    SautiCard(modifier, SautiColors.CardRaised, onClick) {
        Icon(painterResource(icon), null, tint = SautiColors.Teal)
        Text(text, style = MaterialTheme.typography.labelMedium)
    }

@Composable
private fun MetricCard(label: String, metric: Metric, modifier: Modifier) = SautiCard(modifier) {
    Text(label, color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall)
    Text("${metric.today}", style = MaterialTheme.typography.headlineLarge)
    Text("${metric.yesterday} yesterday", color = SautiColors.Teal, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun LiveCard(call: Call, onOpen: (String) -> Unit) = SautiCard(Modifier.fillMaxWidth(), onClick = { onOpen(call.id) }) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.small, color = SautiColors.TealDeep, contentColor = SautiColors.Teal) {
            Icon(painterResource(R.drawable.ic_calls), null, Modifier.padding(10.dp).size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                call.customer?.name?.ifBlank { null } ?: "Incoming call",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            MutedText(call.fromNumber)
        }
        StatusPill("LIVE", active = true)
    }
    call.messages.lastOrNull()?.let {
        Text(
            "“${it.text}”",
            color = SautiColors.Muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun CallCard(call: Call, onOpen: (String) -> Unit) = RowCard(
    call.callerName,
    label(call.outcome ?: call.status),
    active = false,
    text = call.summary,
    footer = null,
) { onOpen(call.id) }

private fun greeting(hour: Int) = when (hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}
