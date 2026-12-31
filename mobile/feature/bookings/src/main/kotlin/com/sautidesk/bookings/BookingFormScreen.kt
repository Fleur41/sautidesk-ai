package com.sautidesk.bookings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.BackHeader
import com.sautidesk.designsystem.Chips
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.ErrorText
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiTextField
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SecondaryButton
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.clockTime
import com.sautidesk.designsystem.dayName
import com.sautidesk.network.ApiException
import com.sautidesk.network.Appointment
import com.sautidesk.network.AppointmentChange
import com.sautidesk.network.Customer
import com.sautidesk.network.CustomerDetails
import com.sautidesk.network.NewAppointment
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.Service
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FormState(
    val ready: Boolean = false,
    val loadError: String? = null,
    val zone: ZoneId = ZoneId.systemDefault(),
    val services: List<Service> = emptyList(),
    /** The booking being changed, as it was when the form opened. */
    val original: Appointment? = null,
    val customer: Customer? = null,
    val search: String = "",
    val matches: List<Customer> = emptyList(),
    val addingCustomer: Boolean = false,
    val name: String = "",
    val phone: String = "",
    val service: Service? = null,
    val day: LocalDate = LocalDate.now(),
    /** Null while they load. */
    val times: List<Instant>? = null,
    val time: Instant? = null,
    val pending: Boolean = false,
    val notes: String = "",
    val saving: Boolean = false,
    val error: String? = null,
    /** The ID of the saved booking, once it is saved. */
    val saved: String? = null,
) {
    /** A finished booking keeps its time, and only its notes can change. */
    val canMove get() = original?.isActive != false
    val canSave
        get() = (customer != null || addingCustomer && name.isNotBlank() && phone.length >= 5) &&
            (!canMove || service != null && time != null)

    /** The next thing to fill in, so that a locked button explains itself. */
    val nextStep: String?
        get() = when {
            customer == null && !addingCustomer -> "Choose a customer, or add a new one."
            customer == null && name.isBlank() -> "Enter the customer's name."
            customer == null && phone.length < 5 -> "Enter the customer's phone number."
            !canMove || time != null -> null
            service == null -> "Choose a service to see the free times."
            times == null || error != null -> null
            times.isEmpty() -> "Choose another day. This one has no free times."
            else -> "Choose a time."
        }
}

/** Changes the booking with this [id], or makes a new one, for [customerId] if that is known. */
class BookingFormViewModel(
    private val api: SautiDeskApi,
    private val id: String?,
    private val customerId: String?,
) : ViewModel() {
    private val _state = MutableStateFlow(FormState())
    val state: StateFlow<FormState> = _state.asStateFlow()
    private var searching: Job? = null
    private var finding: Job? = null

    init { load() }

    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            try {
                coroutineScope {
                    val business = async { api.business() }
                    val services = async { api.services() }
                    val known = async { customerId?.let { api.customer(it) } }
                    val original = id?.let { api.appointment(it) }
                    val zone = ZoneId.of(business.await().timezone)
                    val offered = services.await()
                    val customer = original?.customer ?: known.await()
                    _state.update {
                        it.copy(
                            ready = true,
                            zone = zone,
                            // A service that is no longer offered stays possible for its own booking.
                            services = (listOfNotNull(original?.service) + offered).distinctBy(Service::id),
                            original = original,
                            customer = customer,
                            service = original?.service,
                            day = original?.startsAt?.atZone(zone)?.toLocalDate() ?: LocalDate.now(zone),
                            time = original?.startsAt,
                            notes = original?.notes.orEmpty(),
                        )
                    }
                    if (original == null) search("") else findTimes()
                }
            } catch (error: ApiException) {
                _state.update { it.copy(loadError = error.message) }
            }
        }
    }

    fun search(text: String) {
        _state.update { it.copy(search = text) }
        searching?.cancel()
        searching = viewModelScope.launch {
            if (text.isNotEmpty()) delay(300)
            try {
                val found = api.customers(query = text, newestFirst = text.isBlank(), pageSize = 6).items
                _state.update { it.copy(matches = found) }
            } catch (error: ApiException) {
                _state.update { it.copy(error = error.message) }
            }
        }
    }

    fun choose(customer: Customer?) = _state.update { it.copy(customer = customer, addingCustomer = false) }
    fun addCustomer(adding: Boolean) = _state.update { it.copy(addingCustomer = adding) }
    fun setName(name: String) = _state.update { it.copy(name = name) }
    fun setPhone(phone: String) = _state.update { it.copy(phone = phone) }
    fun setTime(time: Instant) = _state.update { it.copy(time = time) }
    fun setPending(pending: Boolean) = _state.update { it.copy(pending = pending) }
    fun setNotes(notes: String) = _state.update { it.copy(notes = notes) }

    fun setService(service: Service) {
        _state.update { it.copy(service = service) }
        findTimes()
    }

    fun setDay(day: LocalDate) {
        _state.update { it.copy(day = day) }
        findTimes()
    }

    fun findTimes() {
        val (service, day) = _state.value.run { (service ?: return) to day }
        if (!_state.value.canMove) return
        finding?.cancel()
        _state.update { it.copy(times = null, error = null) }
        finding = viewModelScope.launch {
            try {
                val free = api.freeTimes(service.id, day, id)
                _state.update { form ->
                    // The time it has now can always be kept, even when it is past.
                    val current = form.original?.takeIf {
                        it.service.id == service.id && it.startsAt.atZone(form.zone).toLocalDate() == day
                    }?.startsAt
                    val times = (free + listOfNotNull(current)).distinct().sorted()
                    form.copy(times = times, time = form.time.takeIf { it in times })
                }
            } catch (error: ApiException) {
                _state.update { it.copy(times = emptyList(), time = null, error = error.message) }
            }
        }
    }

    fun save() {
        val form = _state.value
        if (form.saving || !form.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val saved = if (form.original != null) {
                    api.changeAppointment(
                        form.original.id,
                        AppointmentChange(
                            form.original.updatedAt,
                            form.service?.id.takeIf { form.canMove },
                            form.time.takeIf { form.canMove },
                            notes = form.notes.trim(),
                        ),
                    )
                } else {
                    // Kept once created: if the booking fails, trying again must not add them twice.
                    val customer = form.customer
                        ?: api.saveCustomer(
                            null, CustomerDetails(form.name.trim(), form.phone.trim(), email = null, language = "en", notes = ""),
                        ).also(::choose)
                    api.book(
                        NewAppointment(
                            customer.id, form.service!!.id, form.time!!,
                            if (form.pending) "pending" else "confirmed", form.notes.trim(),
                        ),
                    )
                }
                _state.update { it.copy(saved = saved.id) }
            } catch (error: ApiException) {
                if (error.code == "slot_unavailable") findTimes()
                val message = if (error.code == "stale_record") {
                    "Someone else changed this appointment. Go back and open it again to see the change."
                } else {
                    error.message
                }
                _state.update { it.copy(saving = false, error = message) }
            }
        }
    }
}

@Composable
fun BookingFormScreen(
    api: SautiDeskApi,
    id: String?,
    onBack: () -> Unit,
    customerId: String? = null,
    onSaved: (id: String) -> Unit,
) {
    val model = viewModel { BookingFormViewModel(api, id, customerId) }
    val state by model.state.collectAsStateWithLifecycle()
    var pickingDay by remember { mutableStateOf(false) }
    LaunchedEffect(state.saved) { state.saved?.let(onSaved) }
    val today = LocalDate.now(state.zone)

    ScreenList(!state.ready && state.loadError == null, model::findTimes) {
        item { BackHeader(if (id == null) "New appointment" else "Change appointment", onBack) }
        state.loadError?.let { message -> item { ErrorCard(message, model::load) } }
        if (!state.ready) return@ScreenList
        item { CustomerPart(state, model) }
        if (state.canMove) {
            item {
                SautiCard(Modifier.fillMaxWidth()) {
                    SectionTitle("Service")
                    if (state.services.isEmpty()) MutedText("Add a service in the web dashboard first.")
                    Chips {
                        state.services.forEach { service ->
                            FilterChip(
                                state.service?.id == service.id,
                                { model.setService(service) },
                                { Text("${service.name} · ${service.durationMinutes} min") },
                            )
                        }
                    }
                }
            }
            item {
                SautiCard(Modifier.fillMaxWidth()) {
                    SectionTitle("Day and time")
                    SecondaryButton(dayName(state.day, today), { pickingDay = true }, Modifier.fillMaxWidth())
                    val times = state.times
                    when {
                        state.service == null -> MutedText("Choose a service to see the free times.")
                        times == null -> MutedText("Finding free times…")
                        times.isEmpty() -> MutedText("No free times on this day. Try another one.")
                        else -> Chips {
                            times.forEach { time ->
                                FilterChip(state.time == time, { model.setTime(time) }, { Text(clockTime(time, state.zone)) })
                            }
                        }
                    }
                    MutedText("Times are in ${state.zone.id}.")
                }
            }
        }
        item {
            SautiCard(Modifier.fillMaxWidth()) {
                if (id == null) Chips {
                    FilterChip(!state.pending, { model.setPending(false) }, { Text("Confirmed") })
                    FilterChip(state.pending, { model.setPending(true) }, { Text("Pending") })
                }
                SautiTextField(
                    state.notes, model::setNotes, "Notes (optional)",
                    keyboard = KeyboardOptions(KeyboardCapitalization.Sentences),
                    singleLine = false,
                    maxLength = 5_000,
                )
            }
        }
        state.error?.let { item { ErrorText(it) } }
        state.nextStep?.let { item { MutedText(it) } }
        item {
            PrimaryButton(
                if (id == null) "Book appointment" else "Save changes",
                model::save, loading = state.saving, enabled = state.canSave,
            )
        }
    }
    if (pickingDay) DayPicker(state.day, today, { model.setDay(it) }) { pickingDay = false }
}

@Composable
private fun CustomerPart(state: FormState, model: BookingFormViewModel) = SautiCard(Modifier.fillMaxWidth()) {
    SectionTitle("Customer")
    val customer = state.customer
    if (customer != null) {
        Text(customer.displayName, style = MaterialTheme.typography.titleLarge)
        if (customer.name.isNotBlank()) MutedText(customer.phone)
        if (state.original == null) TextButton({ model.choose(null) }) { Text("Choose someone else") }
    } else if (state.addingCustomer) {
        SautiTextField(
            state.name, model::setName, "Customer's name", keyboard = KeyboardOptions(KeyboardCapitalization.Words),
        )
        SautiTextField(
            state.phone, model::setPhone, "Phone number",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone), maxLength = 30,
        )
        MutedText("A number from another country needs its + code.")
        TextButton({ model.addCustomer(false) }) { Text("Choose an existing customer") }
    } else {
        SautiTextField(state.search, model::search, "Search by name or phone", maxLength = 100)
        state.matches.forEach { match ->
            TextButton({ model.choose(match) }, Modifier.fillMaxWidth()) {
                Text(match.displayName, Modifier.weight(1f))
                if (match.name.isNotBlank()) MutedText(match.phone)
            }
        }
        if (state.matches.isEmpty()) MutedText("No customers found.")
        SecondaryButton("Add a new customer", { model.addCustomer(true) }, Modifier.fillMaxWidth())
    }
}

/** The backend takes bookings up to 180 days ahead. */
private const val DAYS_AHEAD = 180L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(day: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    // The picker counts in UTC, so its days are plain dates without a timezone.
    fun millis(date: LocalDate) = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    val range = millis(today)..millis(today.plusDays(DAYS_AHEAD))
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = millis(maxOf(day, today)),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in range
            override fun isSelectableYear(year: Int) = year in today.year..today.plusDays(DAYS_AHEAD).year
        },
    )
    DatePickerDialog(
        onDismiss,
        confirmButton = {
            TextButton({
                picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("Choose") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Keep") } },
    ) { DatePicker(picker) }
}
