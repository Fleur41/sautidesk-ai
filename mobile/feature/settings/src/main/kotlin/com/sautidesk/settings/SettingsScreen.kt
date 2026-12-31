package com.sautidesk.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.BackHeader
import com.sautidesk.designsystem.CollectWhileVisible
import com.sautidesk.designsystem.ErrorCard
import com.sautidesk.designsystem.ErrorText
import com.sautidesk.designsystem.HeroCard
import com.sautidesk.designsystem.IconTile
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.OpenArrow
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.SautiCard
import com.sautidesk.designsystem.SautiColors
import com.sautidesk.designsystem.ScreenHeader
import com.sautidesk.designsystem.ScreenList
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.SwitchRow
import com.sautidesk.network.Agent
import com.sautidesk.network.AgentChange
import com.sautidesk.network.ApiException
import com.sautidesk.network.Business
import com.sautidesk.network.Faq
import com.sautidesk.network.LiveEvent
import com.sautidesk.network.OpeningHours
import com.sautidesk.network.SautiDeskApi
import com.sautidesk.network.Service
import com.sautidesk.network.summary
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class Settings(
    val agent: Agent,
    val business: Business,
    val hours: List<OpeningHours>,
    val faqs: List<Faq>,
    val services: List<Service>,
    /** Only the owner may change settings. */
    val canEdit: Boolean,
)

data class SettingsState(
    val settings: Settings? = null,
    val refreshing: Boolean = true,
    val error: String? = null,
    val saving: Boolean = false,
    val saveError: String? = null,
) {
    val editable get() = settings?.canEdit == true && !saving
}

class SettingsViewModel(private val api: SautiDeskApi) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()
    private var job: Job? = null

    fun load(quiet: Boolean = false) {
        job?.cancel()
        _state.update { it.copy(refreshing = !quiet || it.settings == null, error = null) }
        job = viewModelScope.launch {
            try {
                val settings = fetch()
                _state.update { it.copy(settings = settings, refreshing = false) }
            } catch (error: ApiException) {
                _state.update { it.copy(refreshing = false, error = error.message) }
            }
        }
    }

    /** Runs [change], shows the result, and then calls [onSaved]. */
    fun save(onSaved: () -> Unit = {}, change: suspend SautiDeskApi.() -> Unit) {
        if (!_state.value.editable) return
        _state.update { it.copy(saving = true, saveError = null) }
        viewModelScope.launch {
            try {
                api.change()
            } catch (error: ApiException) {
                _state.update { it.copy(saving = false, saveError = error.message) }
                return@launch
            }
            onSaved()
            _state.update { it.copy(saving = false) }
            load(quiet = true)
        }
    }

    fun clearSaveError() = _state.update { it.copy(saveError = null) }

    fun signOut() {
        viewModelScope.launch { api.logout() }
    }

    private suspend fun fetch() = coroutineScope {
        val agent = async { api.agent() }
        val business = async { api.business() }
        val hours = async { api.openingHours() }
        val faqs = async { api.faqs() }
        val services = async { api.services(includeInactive = true) }
        val user = async { api.me() }
        Settings(
            agent.await(), business.await(), hours.await(), faqs.await(), services.await(),
            canEdit = user.await().role == "owner",
        )
    }
}

internal enum class Section(val title: String, @param:DrawableRes val icon: Int) {
    Language("Language", R.drawable.ic_language),
    Greeting("Greeting", R.drawable.ic_greeting),
    Hours("Business hours", R.drawable.ic_hours),
    Knowledge("Knowledge base", R.drawable.ic_knowledge),
    Alerts("Notifications", R.drawable.ic_alerts),
    Team("Reaching your team", R.drawable.ic_calls),
}

private fun languages(agent: Agent) = if (agent.kiswahili) "English + Kiswahili" else "English"

private fun describe(section: Section, settings: Settings): String = when (section) {
    Section.Language -> languages(settings.agent)
    Section.Greeting -> if (settings.agent.greeting.isBlank()) "Standard greeting" else settings.agent.greeting
    Section.Hours -> settings.hours.summary()
    Section.Knowledge -> "Services, pricing and FAQs"
    Section.Alerts -> settings.business.run {
        when {
            notifyCalls && notifyBookings -> "Call and booking alerts"
            notifyCalls -> "Call alerts only"
            notifyBookings -> "Booking alerts only"
            else -> "Only callers who need a person"
        }
    }
    Section.Team -> settings.agent.teamPhone ?: "No number yet"
}

@Composable
fun SettingsScreen(api: SautiDeskApi) {
    val model = viewModel { SettingsViewModel(api) }
    val state by model.state.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf<Section?>(null) }
    val close = {
        section = null
        model.clearSaveError()
    }
    LifecycleResumeEffect(model) {
        model.load(quiet = true)
        onPauseOrDispose {}
    }
    CollectWhileVisible(api.events) { if (it == LiveEvent.Connected) model.load(quiet = true) }
    BackHandler(section != null, close)

    val settings = state.settings
    val open = section
    if (settings == null || open == null) {
        ScreenList(state.refreshing, { model.load() }) {
            item { ScreenHeader("Your AI receptionist", "Shape the experience your customers hear.") }
            state.error?.let { message -> item { ErrorCard(message) { model.load() } } }
            if (settings != null) overview(settings, state, model) { section = it }
            item { TextButton(model::signOut, Modifier.fillMaxWidth()) { Text("Sign out on all devices") } }
        }
    } else {
        ScreenList(state.refreshing, { model.load() }) {
            item { BackHeader(open.title, close) }
            if (!settings.canEdit) item { MutedText("Only the owner can change these settings. You can read them.") }
            item {
                when (open) {
                    Section.Language -> LanguageEditor(settings.agent, state, model, close)
                    Section.Greeting -> GreetingEditor(settings.agent, settings.business, state, model, close)
                    Section.Hours -> HoursEditor(settings.hours, state, model, close)
                    Section.Knowledge -> KnowledgeEditor(settings, state, model)
                    Section.Alerts -> AlertsEditor(settings.business, state, model)
                    Section.Team -> TeamEditor(settings.agent, state, model, close)
                }
            }
        }
    }
}

private fun LazyListScope.overview(
    settings: Settings,
    state: SettingsState,
    model: SettingsViewModel,
    onOpen: (Section) -> Unit,
) {
    val agent = settings.agent
    item {
        HeroCard(
            "SAUTIDESK VOICE",
            if (agent.enabled) "Warm, helpful and ready to help." else "${agent.name} is switched off.",
            moving = false,
        ) {
            Text(
                when {
                    !agent.enabled && agent.teamPhone == null -> "Callers hear that nobody can take the call."
                    !agent.enabled -> "Calls go straight to your team."
                    settings.business.phoneNumber == null -> "●  Waiting for a phone number"
                    else -> "●  Active · ${languages(agent)}"
                },
                color = SautiColors.Lime,
                style = MaterialTheme.typography.labelMedium,
            )
            SwitchRow(
                "Answer calls", settings.business.phoneNumber ?: "No number is linked yet", agent.enabled,
                { on -> model.save { changeAgent(AgentChange(enabled = on)) } },
                state.editable,
            )
            state.saveError?.let { ErrorText(it) }
        }
    }
    item { SectionTitle("Agent preferences") }
    items(Section.entries) { section ->
        SautiCard(Modifier.fillMaxWidth(), onClick = { onOpen(section) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(section.icon)
                Column(Modifier.weight(1f)) {
                    Text(section.title, style = MaterialTheme.typography.titleMedium)
                    MutedText(describe(section, settings))
                }
                OpenArrow()
            }
        }
    }
}
