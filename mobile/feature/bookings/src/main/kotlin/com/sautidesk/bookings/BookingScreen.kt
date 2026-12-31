package com.sautidesk.bookings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.sautidesk.designsystem.LinkButton
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SecondaryButton
import com.sautidesk.designsystem.bookingColor
import com.sautidesk.designsystem.bookingStatus
import com.sautidesk.designsystem.clockTime
import com.sautidesk.designsystem.dayName
import com.sautidesk.network.ApiException
import com.sautidesk.network.Appointment
import com.sautidesk.network.AppointmentChange
import com.sautidesk.network.Business
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.SautiDeskApi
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

data class BookingState(
    val appointment: Appointment? = null,
    val business: Business? = null,
    val refreshing: Boolean = true,
    val error: String? = null,
    val saving: Boolean = false,
    val saveError: String? = null,
)

class BookingViewModel(private val api: SautiDeskApi, private val id: String) : ViewModel() {
    private val _state = MutableStateFlow(BookingState())
    val state: StateFlow<BookingState> = _state.asStateFlow()
    private var job: Job? = null

    fun load(quiet: Boolean = false) {
        job?.cancel()
        _state.update { it.copy(refreshing = !quiet || it.appointment == null, error = null) }
        job = viewModelScope.launch {
            try {
                val (business, appointment) = coroutineScope {
                    val business = async { _state.value.business ?: api.business() }
                    val appointment = api.appointment(id)
                    business.await() to appointment
                }
                _state.update { it.copy(appointment = appointment, business = business, refreshing = false) }
            } catch (error: ApiException) {
                _state.update { it.copy(refreshing = false, error = error.message) }
            }
        }
    }

    fun setStatus(status: String) {
        val current = _state.value.appointment ?: return
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, saveError = null) }
        viewModelScope.launch {
            try {
                val saved = api.changeAppointment(id, AppointmentChange(current.updatedAt, status = status))
                _state.update { it.copy(appointment = saved, saving = false) }
            } catch (error: ApiException) {
                _state.update { it.copy(saving = false, saveError = error.message) }
                load(quiet = true) // Someone else may have changed it: show how it is now.
            }
        }
    }
}

@Composable
fun BookingScreen(
    api: SautiDeskApi,
    id: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenCall: (id: String) -> Unit,
    onOpenCustomer: (id: String) -> Unit,
) {
    val model = viewModel { BookingViewModel(api, id) }
    val state by model.state.collectAsStateWithLifecycle()
    var cancelling by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events) {
        if (it == LiveEvent.AppointmentChanged || it == LiveEvent.Connected) model.load(quiet = true)
    }
    val appointment = state.appointment
    ScreenList(state.refreshing, { model.load() }) {
        item { BackHeader("Appointment", onBack) }
        state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
        val business = state.business
        if (appointment == null || business == null) return@ScreenList
        item { Details(appointment, business, onOpenCall, onOpenCustomer) }
        state.saveError?.let { item { ErrorText(it) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val idle = !state.saving
                val wide = Modifier.fillMaxWidth()
                if (appointment.status == "pending") {
                    PrimaryButton("Confirm", { model.setStatus("confirmed") }, loading = state.saving)
                }
                if (appointment.status == "confirmed" && appointment.startsAt <= Instant.now()) {
                    PrimaryButton("Mark as completed", { model.setStatus("completed") }, loading = state.saving)
                    SecondaryButton("Did not come", { model.setStatus("no_show") }, wide, idle)
                }
                SecondaryButton(if (appointment.isActive) "Change" else "Edit notes", onEdit, wide, idle)
                if (appointment.isActive) {
                    SecondaryButton("Cancel appointment", { cancelling = true }, wide, idle, danger = true)
                }
            }
        }
    }
    if (cancelling) {
        ConfirmDialog(
            "Cancel this appointment?",
            "The time becomes free again. The customer is not told automatically.",
            "Cancel appointment",
            { model.setStatus("cancelled") },
            { cancelling = false },
        )
    }
}

@Composable
private fun Details(
    appointment: Appointment,
    business: Business,
    onOpenCall: (String) -> Unit,
    onOpenCustomer: (String) -> Unit,
) {
    val zone = ZoneId.of(business.timezone)
    SautiCard(Modifier.fillMaxWidth()) {
        Badge(bookingStatus(appointment.status), bookingColor(appointment.status))
        Text(appointment.customer.displayName, style = MaterialTheme.typography.headlineSmall)
        Fact("Day", dayName(appointment.startsAt.atZone(zone).toLocalDate(), LocalDate.now(zone)))
        Fact("Time", "${clockTime(appointment.startsAt, zone)} – ${clockTime(appointment.endsAt, zone)} (${zone.id})")
        Fact("Service", appointment.service.name)
        appointment.service.price?.let { Fact("Price", "${business.currency} ${it.removeSuffix(".00")}") }
        Fact("Phone", appointment.customer.phone)
        Fact("Booked by", if (appointment.source == "agent") "The AI agent" else "Your team")
        if (appointment.notes.isNotBlank()) Fact("Notes", appointment.notes)
        LinkButton("Call the customer", "tel:${appointment.customer.phone}")
        TextButton({ onOpenCustomer(appointment.customer.id) }) { Text("See the customer") }
        appointment.callId?.let { TextButton({ onOpenCall(it) }) { Text("See the call it was booked on") } }
    }
}
