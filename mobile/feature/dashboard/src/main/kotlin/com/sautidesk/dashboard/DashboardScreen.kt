package com.sautidesk.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.ScreenHeader
import com.sautidesk.designsystem.StatusPill
import com.sautidesk.network.ApiException
import com.sautidesk.network.Call
import com.sautidesk.network.Dashboard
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

    fun load() {
        if (job?.isActive == true) return
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val user = api.me()
                val data = api.dashboard()
                _state.value = DashboardState(user, data, loading = false)
            } catch (error: ApiException) {
                _state.update { it.copy(loading = false, error = error.message) } // Keep the old numbers.
            }
        }
    }

    fun signOut() {
        job?.cancel()
        viewModelScope.launch {
            api.logout()
            _state.value = DashboardState() // The next account must not see these numbers.
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(api: SautiDeskApi) {
    val model = viewModel { DashboardViewModel(api) }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.load()
        onPauseOrDispose {}
    }
    PullToRefreshBox(state.loading, model::load, Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 640.dp).fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    val name = state.user?.fullName?.substringBefore(' ')
                    ScreenHeader(
                        listOfNotNull(greeting(LocalTime.now().hour), name).joinToString(", "),
                        "Here's what's happening with your business today.",
                    )
                }
                state.error?.let { message ->
                    item {
                        SautiCard(Modifier.fillMaxWidth()) {
                            Text(message, color = MaterialTheme.colorScheme.error)
                            PrimaryButton("Try again", model::load)
                        }
                    }
                }
                state.data?.let { dashboard(it) }
                item {
                    TextButton(model::signOut, Modifier.fillMaxWidth()) { Text("Sign out on all devices") }
                }
            }
        }
    }
}

private fun LazyListScope.dashboard(data: Dashboard) {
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
        item { SectionTitle("Live now") }
        items(data.liveCalls, { "live-${it.id}" }) { CallCard(it, live = true) }
    }
    item { SectionTitle("Recent calls") }
    if (data.recentCalls.isEmpty()) {
        item { Text("Calls will appear here after your first one.", color = SautiColors.Muted) }
    }
    items(data.recentCalls, { it.id }) { CallCard(it, live = false) }
}

@Composable
private fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(top = 10.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun MetricCard(label: String, metric: Metric, modifier: Modifier) = SautiCard(modifier) {
    Text(label, color = SautiColors.Muted, style = MaterialTheme.typography.bodySmall)
    Text("${metric.today}", style = MaterialTheme.typography.headlineLarge)
    Text("${metric.yesterday} yesterday", color = SautiColors.Teal, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun CallCard(call: Call, live: Boolean) = SautiCard(Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            call.customer?.name?.ifBlank { null } ?: call.fromNumber,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
        )
        StatusPill(if (live) "LIVE" else label(call.outcome ?: call.status), active = live)
    }
    call.summary?.let {
        Text(
            it,
            color = SautiColors.Muted,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** "question_answered" becomes "Question answered". */
private fun label(code: String) = code.replace('_', ' ').replaceFirstChar(Char::uppercase)

private fun greeting(hour: Int) = when (hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}
