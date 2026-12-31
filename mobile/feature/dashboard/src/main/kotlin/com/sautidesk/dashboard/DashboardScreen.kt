package com.sautidesk.dashboard

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.Avatar
import com.sautidesk.designsystem.Badge as StatusBadge
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.HeroCard
import com.sautidesk.designsystem.IconTile
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.OpenArrow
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
                val (user, data, live) = coroutineScope {
                    val user = async { api.me() }
                    val data = api.dashboard()
                    Triple(user.await(), data, api.withConversations(data.liveCalls))
                }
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
    onAnswered: () -> Unit,
    onMissed: () -> Unit,
    onBookings: () -> Unit,
    onAgentSetup: () -> Unit,
    onCustomers: () -> Unit,
    onNotifications: () -> Unit,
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
            ) { Bell(state.data?.unreadNotifications ?: 0, onNotifications) }
        }
        state.error?.let { message -> item { ErrorCard(message, { model.load() }) } }
        val data = state.data ?: return@ScreenList
        overview(data, onOpenCall, onAnswered, onMissed, onBookings)
        item { SectionTitle("Quick actions") }
        item {
            Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
                val each = Modifier.weight(1f).fillMaxHeight()
                QuickAction("Add booking", R.drawable.ic_add, onAddBooking, each)
                QuickAction("View calls", R.drawable.ic_calls, onViewCalls, each)
                QuickAction("Agent setup", R.drawable.ic_settings, onAgentSetup, each)
            }
        }
        item {
            SautiCard(Modifier.fillMaxWidth(), onClick = onCustomers) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(R.drawable.ic_customers)
                    Column(Modifier.weight(1f)) {
                        Text("Customers", style = MaterialTheme.typography.titleMedium)
                        MutedText("Everyone who has called or booked.")
                    }
                    OpenArrow()
                }
            }
        }
        item { SectionTitle("Recent calls") }
        if (data.recentCalls.isEmpty()) {
            item { Text("Calls will appear here after your first one.", color = SautiColors.Muted) }
        }
        items(data.recentCalls, { it.id }) { CallCard(it, onOpenCall) }
    }
}

private fun LazyListScope.overview(
    data: Dashboard,
    onOpenCall: (String) -> Unit,
    onAnswered: () -> Unit,
    onMissed: () -> Unit,
    onBookings: () -> Unit,
) {
    item {
        HeroCard(
            "AI RECEPTIONIST",
            if (data.agentOnline) "Your front desk is always switched on." else "${data.agentName} is not answering calls.",
            moving = data.liveCalls.isNotEmpty(),
        ) {
            StatusPill(if (data.agentOnline) "●  Agent online" else "Agent offline", data.agentOnline)
        }
    }
    item { SectionTitle("Today at a glance") }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard("Calls answered", data.answeredCalls, onAnswered, Modifier.weight(1f))
            MetricCard("Bookings made", data.bookingsMade, onBookings, Modifier.weight(1f))
        }
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard("Calls missed", data.missedCalls, onMissed, Modifier.weight(1f))
            FigureCard(
                "Still to come", data.upcomingThisWeek, "bookings this week", SautiColors.Lime, onBookings, Modifier.weight(1f),
            )
        }
    }
    if (data.liveCalls.isNotEmpty()) {
        item { SectionTitle("Live activity") }
        items(data.liveCalls, { "live-${it.id}" }) { LiveCard(it, onOpenCall) }
    }
}

@Composable
private fun Bell(unread: Int, onClick: () -> Unit) = IconButton(onClick) {
    BadgedBox({
        if (unread > 0) Badge(containerColor = SautiColors.Lime, contentColor = SautiColors.Midnight) {
            Text(if (unread > 99) "99+" else "$unread", Modifier.clearAndSetSemantics {})
        }
    }) {
        Icon(painterResource(R.drawable.ic_alerts), if (unread > 0) "Notifications, $unread unread" else "Notifications")
    }
}

@Composable
private fun QuickAction(text: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier) =
    SautiCard(modifier, SautiColors.CardRaised, onClick) {
        Icon(painterResource(icon), null, tint = SautiColors.Teal)
        Text(text, style = MaterialTheme.typography.labelMedium)
    }

@Composable
private fun MetricCard(label: String, metric: Metric, onOpen: () -> Unit, modifier: Modifier) =
    FigureCard(label, metric.today, "${metric.yesterday} yesterday", SautiColors.Teal, onOpen, modifier)

/** A number that opens the list behind it. */
@Composable
private fun FigureCard(label: String, figure: Int, note: String, noteColor: Color, onOpen: () -> Unit, modifier: Modifier) =
    SautiCard(modifier, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall)
            Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(18.dp), tint = SautiColors.Muted)
        }
        Text("$figure", style = MaterialTheme.typography.headlineLarge)
        Text(note, color = noteColor, style = MaterialTheme.typography.bodySmall)
    }

@Composable
private fun LiveCard(call: Call, onOpen: (String) -> Unit) = SautiCard(Modifier.fillMaxWidth(), onClick = { onOpen(call.id) }) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(call.customer?.name.orEmpty())
        Column(Modifier.weight(1f)) {
            Text(
                call.customer?.name?.ifBlank { null } ?: "Incoming call",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            MutedText(call.fromNumber)
        }
        StatusBadge("LIVE", SautiColors.Lime)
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
    active = call.outcome == "booked",
    text = call.summary,
    footer = null,
) { onOpen(call.id) }

private fun greeting(hour: Int) = when (hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}
