package com.sautidesk.bookings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.Avatar
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.NextPage
import com.sautidesk.designsystem.OpenArrow
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.ScreenHeader
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.bookingColor
import com.sautidesk.designsystem.bookingStatus
import com.sautidesk.designsystem.clockTime
import com.sautidesk.designsystem.dayName
import com.sautidesk.network.ApiException
import com.sautidesk.network.Appointment
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.Page
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.firstPages
import com.sautidesk.network.plus
import java.time.Instant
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

enum class Shown(val empty: String) {
    Upcoming("Nothing booked yet."),
    Past("No past appointments."),
    Cancelled("No cancelled appointments."),
}

data class BookingsState(
    val shown: Shown = Shown.Upcoming,
    val list: Page<Appointment>? = null,
    val thisWeek: Int? = null,
    val zone: ZoneId? = null,
    val refreshing: Boolean = true,
    val error: String? = null,
)

class BookingsViewModel(private val api: SautiDeskApi) : ViewModel() {
    private val _state = MutableStateFlow(BookingsState())
    val state: StateFlow<BookingsState> = _state.asStateFlow()
    private var job: Job? = null

    fun show(shown: Shown) {
        _state.update { it.copy(shown = shown, list = null) }
        load()
    }

    /** [quiet] is for updates the user did not ask for, so no spinner appears. */
    fun load(quiet: Boolean = false) = run {
        val pages = _state.value.list?.page ?: 1
        _state.update { it.copy(refreshing = !quiet || it.list == null, error = null) }
        val (zone, thisWeek, list) = coroutineScope {
            val zone = async { _state.value.zone ?: ZoneId.of(api.business().timezone) }
            val thisWeek = async { api.dashboard().upcomingThisWeek }
            val list = async { firstPages(pages, ::fetch) }
            Triple(zone.await(), thisWeek.await(), list.await())
        }
        _state.update { it.copy(list = list, thisWeek = thisWeek, zone = zone) }
    }

    fun loadMore() {
        val list = _state.value.list
        if (job?.isActive == true || list?.hasMore != true) return
        run {
            val next = list + fetch(list.page + 1)
            _state.update { it.copy(list = next) }
        }
    }

    private suspend fun fetch(page: Int): Page<Appointment> {
        val now = Instant.now()
        return when (_state.value.shown) {
            Shown.Upcoming -> api.appointments(page, from = now, statuses = listOf("pending", "confirmed"))
            Shown.Past -> api.appointments(
                page, before = now, statuses = listOf("pending", "confirmed", "completed", "no_show"), latestFirst = true,
            )
            Shown.Cancelled -> api.appointments(page, statuses = listOf("cancelled"), latestFirst = true)
        }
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
fun BookingsScreen(
    api: SautiDeskApi,
    asked: Shown?,
    onAskedShown: () -> Unit,
    onOpen: (id: String) -> Unit,
    onCreate: () -> Unit,
) {
    val model = viewModel { BookingsViewModel(api) }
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
    CollectWhileVisible(api.events) {
        if (it == LiveEvent.AppointmentChanged || it == LiveEvent.Connected) model.load(quiet = true)
    }
    ScreenList(state.refreshing, { model.load() }) {
        item { ScreenHeader("Appointments", "Every booking, organised in one place.") }
        state.thisWeek?.let { count ->
            item {
                SautiCard(Modifier.fillMaxWidth()) {
                    Text("STILL TO COME THIS WEEK", color = SautiColors.Muted, style = MaterialTheme.typography.labelMedium)
                    Text(if (count == 1) "1 appointment" else "$count appointments", style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        item { PrimaryButton("Create appointment", onCreate, icon = R.drawable.ic_add) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Shown.entries.forEach { FilterChip(state.shown == it, { model.show(it) }, { Text(it.name) }) }
            }
        }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        val list = state.list ?: return@ScreenList
        val zone = state.zone ?: return@ScreenList
        if (list.items.isEmpty()) item { MutedText(state.shown.empty) }
        val today = LocalDate.now(zone)
        list.items.groupBy { it.startsAt.atZone(zone).toLocalDate() }.forEach { (day, appointments) ->
            item(day.toString()) { SectionTitle(dayName(day, today)) }
            items(appointments, { it.id }) { AppointmentCard(it, zone) { onOpen(it.id) } }
        }
        if (list.hasMore && state.error == null) item { NextPage(list.page, model::loadMore) }
    }
}

@Composable
private fun AppointmentCard(appointment: Appointment, zone: ZoneId, onOpen: () -> Unit) =
    SautiCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(appointment.customer.displayName)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(
                    "${clockTime(appointment.startsAt, zone)} – ${clockTime(appointment.endsAt, zone)}",
                    color = bookingColor(appointment.status),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(appointment.customer.displayName, style = MaterialTheme.typography.titleMedium)
                MutedText("${appointment.service.name} · ${bookingStatus(appointment.status)}")
            }
            OpenArrow()
        }
    }
