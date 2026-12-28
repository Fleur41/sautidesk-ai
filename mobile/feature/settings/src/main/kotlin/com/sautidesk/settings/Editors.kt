package com.sautidesk.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sautidesk.designsystem.Chips
import com.sautidesk.designsystem.ConfirmDialog
import com.sautidesk.designsystem.ErrorText
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiTextField
import com.sautidesk.designsystem.SecondaryButton
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.SwitchRow
import com.sautidesk.network.Agent
import com.sautidesk.network.AgentChange
import com.sautidesk.network.Business
import com.sautidesk.network.BusinessChange
import com.sautidesk.network.Faq
import com.sautidesk.network.OpeningHours
import com.sautidesk.network.Service
import com.sautidesk.network.ServiceDetails
import com.sautidesk.network.problem
import com.sautidesk.network.weekdayName
import java.time.LocalTime

private val sentences = KeyboardOptions(KeyboardCapitalization.Sentences)

@Composable
private fun Stack(content: @Composable ColumnScope.() -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content)

@Composable
private fun SaveButton(state: SettingsState, valid: Boolean = true, onSave: () -> Unit) {
    state.saveError?.let { ErrorText(it) }
    PrimaryButton("Save changes", onSave, loading = state.saving, enabled = valid && state.settings?.canEdit == true)
}

@Composable
internal fun LanguageEditor(agent: Agent, state: SettingsState, model: SettingsViewModel, onDone: () -> Unit) = Stack {
    var kiswahili by rememberSaveable { mutableStateOf(agent.kiswahili) }
    var first by rememberSaveable { mutableStateOf(agent.firstLanguage) }
    var voice by rememberSaveable { mutableStateOf(agent.voice) }
    SautiCard(Modifier.fillMaxWidth()) {
        SwitchRow("Offer Kiswahili", "Callers can switch language during the call.", kiswahili, {
            kiswahili = it
            if (!it) first = "en"
        }, state.editable)
        if (kiswahili) {
            SectionTitle("Calls start in")
            Chips {
                listOf("en" to "English", "sw" to "Kiswahili").forEach { (code, name) ->
                    FilterChip(first == code, { first = code }, { Text(name) }, enabled = state.editable)
                }
            }
        }
    }
    SautiCard(Modifier.fillMaxWidth()) {
        SectionTitle("English voice")
        Chips {
            listOf("default" to "Standard", "aoede" to "Aoede (Google)", "joanna" to "Joanna (Amazon)").forEach { (code, name) ->
                FilterChip(voice == code, { voice = code }, { Text(name) }, enabled = state.editable)
            }
        }
        MutedText("You hear the voice on a real call. A preview is not possible here.")
    }
    SaveButton(state) {
        model.save(onDone) { changeAgent(AgentChange(kiswahili = kiswahili, firstLanguage = first, voice = voice)) }
    }
}

@Composable
internal fun GreetingEditor(
    agent: Agent,
    business: Business,
    state: SettingsState,
    model: SettingsViewModel,
    onDone: () -> Unit,
) = Stack {
    var name by rememberSaveable { mutableStateOf(agent.name) }
    var english by rememberSaveable { mutableStateOf(agent.greeting) }
    var kiswahili by rememberSaveable { mutableStateOf(agent.greetingSw) }
    SautiCard(Modifier.fillMaxWidth()) {
        SautiTextField(name, { name = it }, "Agent's name", maxLength = 60)
        MutedText("Callers hear this name.")
    }
    SautiCard(Modifier.fillMaxWidth()) {
        SautiTextField(english, { english = it }, "Greeting in English", keyboard = sentences, singleLine = false, maxLength = 400)
        SautiTextField(kiswahili, { kiswahili = it }, "Greeting in Kiswahili", keyboard = sentences, singleLine = false, maxLength = 400)
        MutedText(
            "Leave one empty for the standard greeting: \"Hello, thank you for calling ${business.name}. " +
                "I'm ${name.trim()}, the AI assistant. How can I help you?\"",
        )
        MutedText("In your own greeting, say that the caller is talking to an AI assistant.")
    }
    SaveButton(state, name.isNotBlank()) {
        model.save(onDone) {
            changeAgent(AgentChange(name = name.trim(), greeting = english.trim(), greetingSw = kiswahili.trim()))
        }
    }
}

@Composable
internal fun TeamEditor(agent: Agent, state: SettingsState, model: SettingsViewModel, onDone: () -> Unit) = Stack {
    var phone by rememberSaveable { mutableStateOf(agent.teamPhone.orEmpty()) }
    SautiCard(Modifier.fillMaxWidth()) {
        SautiTextField(
            phone, { phone = it }, "Your team's phone number",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone), maxLength = 30,
        )
        MutedText("Callers who need a person are connected here. A number from another country needs its + code.")
    }
    val digits = phone.count(Char::isDigit)
    if (digits in 1..6) MutedText("That number is too short.")
    SaveButton(state, phone.isBlank() || digits >= 7) { model.save(onDone) { setTeamPhone(phone.trim().ifEmpty { null }) } }
}

/** These save as soon as they are switched. */
@Composable
internal fun AlertsEditor(business: Business, state: SettingsState, model: SettingsViewModel) = SautiCard(Modifier.fillMaxWidth()) {
    SwitchRow("Missed calls", "Tell the team when a call was not answered.", business.notifyCalls, { on ->
        model.save { changeBusiness(BusinessChange(notifyCalls = on)) }
    }, state.editable)
    SwitchRow("Bookings", "New, moved and cancelled appointments.", business.notifyBookings, { on ->
        model.save { changeBusiness(BusinessChange(notifyBookings = on)) }
    }, state.editable)
    MutedText("Callers who ask for a person always cause an alert.")
    state.saveError?.let { ErrorText(it) }
}

private data class Picking(val index: Int, val closing: Boolean)

@Composable
internal fun HoursEditor(saved: List<OpeningHours>, state: SettingsState, model: SettingsViewModel, onDone: () -> Unit) = Stack {
    var hours by remember { mutableStateOf(saved) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    fun change(index: Int, new: OpeningHours) { hours = hours.mapIndexed { i, old -> if (i == index) new else old } }

    MutedText("The agent only books inside these hours. Bookings you already have are not changed.")
    SautiCard(Modifier.fillMaxWidth()) {
        (0..6).forEach { weekday ->
            val day = hours.withIndex().filter { it.value.weekday == weekday }
            SwitchRow(weekdayName(weekday), if (day.isEmpty()) "Closed" else "Open", day.isNotEmpty(), { open ->
                hours = if (open) {
                    hours + OpeningHours(weekday, LocalTime.of(9, 0), LocalTime.of(17, 0))
                } else {
                    hours.filter { it.weekday != weekday }
                }
            }, state.editable)
            day.forEach { (index, open) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("${open.opens}", { picking = Picking(index, closing = false) }, enabled = state.editable)
                    Text("to")
                    SecondaryButton("${open.closes}", { picking = Picking(index, closing = true) }, enabled = state.editable)
                    if (day.size > 1) {
                        TextButton({ hours = hours.filterIndexed { i, _ -> i != index } }, enabled = state.editable) { Text("Remove") }
                    }
                }
            }
            val last = day.maxOfOrNull { it.value.closes }
            if (last != null && day.size < 4 && last < LocalTime.of(21, 0)) {
                TextButton({ hours = hours + OpeningHours(weekday, last.plusHours(1), last.plusHours(2)) }, enabled = state.editable) {
                    Text("Add another time")
                }
            }
        }
    }
    val problem = hours.problem()
    problem?.let { ErrorText(it) }
    SaveButton(state, problem == null) { model.save(onDone) { setOpeningHours(hours) } }

    picking?.let { (index, closing) ->
        val open = hours[index]
        TimeDialog("${weekdayName(open.weekday)} ${if (closing) "closes" else "opens"}", if (closing) open.closes else open.opens, { picking = null }) {
            change(index, if (closing) open.copy(closes = it) else open.copy(opens = it))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, time: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
    AlertDialog(
        onDismiss,
        confirmButton = {
            TextButton({ onPick(LocalTime.of(picker.hour, picker.minute)); onDismiss() }) { Text("Choose") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Keep") } },
        title = { Text(title) },
        text = { TimePicker(picker) },
    )
}

/** An open dialog. Without an [item], it adds a new one. */
private data class Editing<T>(val item: T?)

@Composable
internal fun KnowledgeEditor(settings: Settings, state: SettingsState, model: SettingsViewModel) = Stack {
    var knowledge by rememberSaveable { mutableStateOf(settings.agent.knowledge) }
    var service by remember { mutableStateOf<Editing<Service>?>(null) }
    var faq by remember { mutableStateOf<Editing<Faq>?>(null) }
    var deleting by remember { mutableStateOf<Faq?>(null) }
    val dialogOpen = service != null || faq != null
    val currency = settings.business.currency

    SautiCard(Modifier.fillMaxWidth()) {
        SautiTextField(knowledge, { knowledge = it }, "What the agent should know", keyboard = sentences, singleLine = false, maxLength = 20_000)
        MutedText("Parking, directions, what to bring. The agent can tell callers anything here, so leave out private details.")
        if (!dialogOpen) state.saveError?.let { ErrorText(it) }
        PrimaryButton(
            if (knowledge == settings.agent.knowledge) "Saved" else "Save changes",
            { model.save { changeAgent(AgentChange(knowledge = knowledge)) } },
            loading = state.saving && !dialogOpen,
            enabled = settings.canEdit && knowledge != settings.agent.knowledge,
        )
    }

    SectionTitle("Services and prices")
    settings.services.forEach { item ->
        SautiCard(Modifier.fillMaxWidth()) {
            Text(item.name, style = MaterialTheme.typography.titleMedium)
            MutedText(
                listOfNotNull(
                    "${item.durationMinutes} min",
                    item.price?.let { "$currency ${it.removeSuffix(".00")}" },
                    "Not offered".takeIf { !item.active },
                ).joinToString(" · "),
            )
            if (settings.canEdit) Row {
                TextButton({ model.clearSaveError(); service = Editing(item) }, enabled = state.editable) { Text("Edit") }
                TextButton({ model.save { offerService(item.id, !item.active) } }, enabled = state.editable) {
                    Text(if (item.active) "Stop offering" else "Offer again")
                }
            }
        }
    }
    if (settings.canEdit) {
        SecondaryButton("Add a service", { model.clearSaveError(); service = Editing(null) }, Modifier.fillMaxWidth(), state.editable)
    }

    SectionTitle("Frequently asked questions")
    if (settings.faqs.isEmpty()) MutedText("Add the questions your team answers every day.")
    settings.faqs.forEach { item ->
        SautiCard(Modifier.fillMaxWidth()) {
            Text(item.question, style = MaterialTheme.typography.titleMedium)
            MutedText(item.answer)
            if (settings.canEdit) Row {
                TextButton({ model.clearSaveError(); faq = Editing(item) }, enabled = state.editable) { Text("Edit") }
                TextButton({ deleting = item }, enabled = state.editable) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (settings.canEdit) {
        SecondaryButton("Add a question", { model.clearSaveError(); faq = Editing(null) }, Modifier.fillMaxWidth(), state.editable)
    }

    service?.let { (item) -> ServiceDialog(item, currency, state, model) { service = null } }
    faq?.let { (item) -> FaqDialog(item, state, model) { faq = null } }
    deleting?.let { item ->
        ConfirmDialog(
            "Delete this question?", "The agent stops using this answer from the next call.", "Delete question",
            { model.save { deleteFaq(item.id) } }, { deleting = null },
        )
    }
}

@Composable
private fun EditDialog(
    title: String,
    state: SettingsState,
    valid: Boolean,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = AlertDialog(
    onDismiss,
    confirmButton = { TextButton(onSave, enabled = valid && state.editable) { Text("Save") } },
    dismissButton = { TextButton(onDismiss) { Text("Close") } },
    title = { Text(title) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
            state.saveError?.let { ErrorText(it) }
        }
    },
)

@Composable
private fun ServiceDialog(service: Service?, currency: String, state: SettingsState, model: SettingsViewModel, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(service?.name.orEmpty()) }
    var minutes by rememberSaveable { mutableStateOf("${service?.durationMinutes ?: 30}") }
    var price by rememberSaveable { mutableStateOf(service?.price.orEmpty()) }
    val length = minutes.toIntOrNull()?.takeIf { it in 5..720 }
    EditDialog(
        if (service == null) "Add a service" else "Edit service",
        state,
        name.isNotBlank() && length != null && (price.isBlank() || price.toBigDecimalOrNull() != null),
        { model.save(onDismiss) { saveService(service?.id, ServiceDetails(name.trim(), length!!, price.trim().ifEmpty { null })) } },
        onDismiss,
    ) {
        SautiTextField(name, { name = it }, "Name", keyboard = sentences)
        SautiTextField(minutes, { minutes = it }, "Length in minutes (5 to 720)", keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), maxLength = 3)
        SautiTextField(price, { price = it }, "Price in $currency (optional)", keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal), maxLength = 13)
    }
}

@Composable
private fun FaqDialog(faq: Faq?, state: SettingsState, model: SettingsViewModel, onDismiss: () -> Unit) {
    var question by rememberSaveable { mutableStateOf(faq?.question.orEmpty()) }
    var answer by rememberSaveable { mutableStateOf(faq?.answer.orEmpty()) }
    EditDialog(
        if (faq == null) "Add a question" else "Edit question",
        state,
        question.isNotBlank() && answer.isNotBlank(),
        { model.save(onDismiss) { saveFaq(faq?.id, question.trim(), answer.trim()) } },
        onDismiss,
    ) {
        SautiTextField(question, { question = it }, "Question", keyboard = sentences, singleLine = false, maxLength = 300)
        SautiTextField(answer, { answer = it }, "Answer", keyboard = sentences, singleLine = false, maxLength = 2_000)
        MutedText("Short answers sound best on the phone.")
    }
}
