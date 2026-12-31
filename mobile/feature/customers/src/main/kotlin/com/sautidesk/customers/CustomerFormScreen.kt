package com.sautidesk.customers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.sautidesk.designsystem.SectionTitle
import com.sautidesk.designsystem.languageName
import com.sautidesk.network.ApiException
import com.sautidesk.network.CustomerDetails
import com.sautidesk.network.SautiDeskApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CustomerFormState(
    val ready: Boolean = false,
    val loadError: String? = null,
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val language: String = "en",
    val notes: String = "",
    val saving: Boolean = false,
    val error: String? = null,
    /** The ID of the customer, once they are saved. */
    val saved: String? = null,
) {
    val canSave get() = name.isNotBlank() && phone.trim().length >= 5
}

class CustomerFormViewModel(private val api: SautiDeskApi, private val id: String?) : ViewModel() {
    private val _state = MutableStateFlow(CustomerFormState(ready = id == null))
    val state: StateFlow<CustomerFormState> = _state.asStateFlow()

    init { load() }

    fun load() {
        if (id == null || _state.value.ready) return // What was typed must stay.
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            try {
                val customer = api.customer(id)
                _state.update {
                    it.copy(
                        ready = true,
                        name = customer.name,
                        phone = customer.phone,
                        email = customer.email.orEmpty(),
                        language = customer.language,
                        notes = customer.notes,
                    )
                }
            } catch (error: ApiException) {
                _state.update { it.copy(loadError = error.message) }
            }
        }
    }

    fun edit(change: CustomerFormState.() -> CustomerFormState) = _state.update(change)

    fun save() {
        val form = _state.value
        if (form.saving || !form.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val details = CustomerDetails(
                    form.name.trim(), form.phone.trim(), form.email.trim().ifEmpty { null }, form.language, form.notes.trim(),
                )
                val saved = api.saveCustomer(id, details)
                _state.update { it.copy(saved = saved.id) }
            } catch (error: ApiException) {
                _state.update { it.copy(saving = false, error = error.message) }
            }
        }
    }
}

/** Changes the customer with this [id], or adds one when it is null. */
@Composable
fun CustomerFormScreen(api: SautiDeskApi, id: String?, onBack: () -> Unit, onSaved: (id: String) -> Unit) {
    val model = viewModel { CustomerFormViewModel(api, id) }
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) { state.saved?.let(onSaved) }
    ScreenList(!state.ready && state.loadError == null, model::load) {
        item { BackHeader(if (id == null) "Add customer" else "Edit customer", onBack) }
        state.loadError?.let { message -> item { ErrorCard(message, model::load) } }
        if (!state.ready) return@ScreenList
        item {
            SautiCard(Modifier.fillMaxWidth()) {
                SautiTextField(
                    state.name, { model.edit { copy(name = it) } }, "Name", keyboard = KeyboardOptions(KeyboardCapitalization.Words),
                )
                SautiTextField(
                    state.phone, { model.edit { copy(phone = it) } }, "Phone number",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone), maxLength = 30,
                )
                MutedText("A number from another country needs its + code.")
                SautiTextField(
                    state.email, { model.edit { copy(email = it) } }, "Email (optional)",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email), maxLength = 254,
                )
            }
        }
        item {
            SautiCard(Modifier.fillMaxWidth()) {
                SectionTitle("Language")
                Chips {
                    listOf("en", "sw").forEach { code ->
                        FilterChip(state.language == code, { model.edit { copy(language = code) } }, { Text(languageName(code)) })
                    }
                }
                SautiTextField(
                    state.notes, { model.edit { copy(notes = it) } }, "Notes (optional)",
                    keyboard = KeyboardOptions(KeyboardCapitalization.Sentences), singleLine = false, maxLength = 5_000,
                )
            }
        }
        state.error?.let { item { ErrorText(it) } }
        item {
            PrimaryButton(
                if (id == null) "Add customer" else "Save changes", model::save, loading = state.saving, enabled = state.canSave,
            )
        }
    }
}
