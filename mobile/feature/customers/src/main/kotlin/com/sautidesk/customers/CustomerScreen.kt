package com.sautidesk.customers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.Avatar
import com.sautidesk.designsystem.BackHeader
import com.sautidesk.designsystem.Badge
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.Fact
import com.sautidesk.designsystem.LinkButton
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SecondaryButton
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.bookingColor
import com.sautidesk.designsystem.bookingStatus
import com.sautidesk.designsystem.callStatus
import com.sautidesk.designsystem.dayAndTime
import com.sautidesk.designsystem.dayName
import com.sautidesk.designsystem.languageName
import com.sautidesk.network.ApiException
import com.sautidesk.network.Appointment
import com.sautidesk.network.Call
import com.sautidesk.network.Customer
import com.sautidesk.network.Item
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.Page
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.firstPages
import com.sautidesk.network.plus
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val HISTORY_SIZE = 5

/** Everything the screen shows, loaded together. */
data class Profile(val customer: Customer, val zone: ZoneId, val appointments: Page<Appointment>, val calls: Page<Call>)

data class CustomerState(val profile: Profile? = null, val refreshing: Boolean = true, val error: String? = null)

class CustomerViewModel(private val api: SautiDeskApi, private val id: String) : ViewModel() {
    private val _state = MutableStateFlow(CustomerState())
    val state: StateFlow<CustomerState> = _state.asStateFlow()
    private var job: Job? = null

    /** [quiet] is for updates the user did not ask for, so no spinner appears. */
    fun load(quiet: Boolean = false) = run(quiet) { shown ->
        coroutineScope {
            val customer = async { api.customer(id) }
            val zone = async { shown?.zone ?: ZoneId.of(api.business().timezone) }
            val appointments = async { firstPages(shown?.appointments?.page ?: 1, ::appointments) }
            val calls = async { firstPages(shown?.calls?.page ?: 1, ::calls) }
            Profile(customer.await(), zone.await(), appointments.await(), calls.await())
        }
    }

    fun moreAppointments() = run { shown ->
        shown?.run { copy(appointments = appointments + appointments(appointments.page + 1)) }
    }

    fun moreCalls() = run { shown -> shown?.run { copy(calls = calls + calls(calls.page + 1)) } }

    private suspend fun appointments(page: Int) =
        api.appointments(page, latestFirst = true, customerId = id, pageSize = HISTORY_SIZE)

    private suspend fun calls(page: Int) = api.calls(page, customerId = id, pageSize = HISTORY_SIZE)

    private fun run(quiet: Boolean = false, work: suspend (shown: Profile?) -> Profile?) {
        job?.cancel() // The newest request wins.
        _state.update { it.copy(refreshing = !quiet || it.profile == null, error = null) }
        job = viewModelScope.launch {
            try {
                val profile = work(_state.value.profile)
                _state.update { it.copy(profile = profile, refreshing = false) }
            } catch (error: ApiException) {
                _state.update { it.copy(refreshing = false, error = error.message) }
            }
        }
    }
}

@Composable
fun CustomerScreen(
    api: SautiDeskApi,
    id: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onBook: () -> Unit,
    onOpenBooking: (id: String) -> Unit,
    onOpenCall: (id: String) -> Unit,
) {
    val model = viewModel { CustomerViewModel(api, id) }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events) { if (it !is LiveEvent.Message) model.load(quiet = true) }
    ScreenList(state.refreshing, { model.load() }) {
        item { BackHeader("Customer", onBack) }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        val (customer, zone, appointments, calls) = state.profile ?: return@ScreenList
        item { Details(customer, zone) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton("Book", onBook, Modifier.weight(1f))
                SecondaryButton("Edit", onEdit, Modifier.weight(1f))
            }
        }
        history("Appointments", "No appointments yet.", appointments, model::moreAppointments) {
            HistoryCard(it.service.name, bookingStatus(it.status), bookingColor(it.status), null, dayAndTime(it.startsAt, zone)) {
                onOpenBooking(it.id)
            }
        }
        history("Calls", "No calls yet.", calls, model::moreCalls) {
            val booked = it.outcome == "booked"
            HistoryCard(
                dayAndTime(it.startedAt, zone),
                if (booked) "Booked" else callStatus(it.status),
                when {
                    it.isLive -> SautiColors.Lime
                    booked -> SautiColors.Teal
                    else -> SautiColors.Muted
                },
                it.summary, null,
            ) { onOpenCall(it.id) }
        }
    }
}

private fun <T : Item> LazyListScope.history(
    title: String,
    empty: String,
    page: Page<T>,
    onMore: () -> Unit,
    row: @Composable (T) -> Unit,
) {
    item { SectionTitle(title) }
    if (page.items.isEmpty()) item { MutedText(empty) }
    items(page.items, { "$title-${it.id}" }) { row(it) }
    if (page.hasMore) item { TextButton(onMore, Modifier.fillMaxWidth()) { Text("Show more") } }
}

@Composable
private fun Details(customer: Customer, zone: ZoneId) = SautiCard(Modifier.fillMaxWidth()) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(customer.name)
        Text(customer.displayName, style = MaterialTheme.typography.headlineSmall)
    }
    Fact("Phone", customer.phone)
    Fact("Email", customer.email ?: "Not given")
    Fact("Language", languageName(customer.language))
    Fact("Calls", "${customer.totalCalls}")
    Fact("Last call", customer.lastCallAt?.let { dayAndTime(it, zone) } ?: "Never")
    customer.createdAt?.let { Fact("Since", dayName(it.atZone(zone).toLocalDate(), LocalDate.now(zone))) }
    if (customer.notes.isNotBlank()) Fact("Notes", customer.notes)
    LinkButton("Call the customer", "tel:${customer.phone}")
    customer.email?.let { LinkButton("Send an email", "mailto:$it") }
}

@Composable
private fun HistoryCard(title: String, status: String, color: Color, text: String?, footer: String?, onOpen: () -> Unit) =
    SautiCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Badge(status, color)
        }
        text?.let {
            Text(
                it, color = SautiColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        footer?.let { MutedText(it) }
    }
