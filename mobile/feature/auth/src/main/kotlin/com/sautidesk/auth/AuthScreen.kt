package com.sautidesk.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.ScreenHeader
import com.sautidesk.network.ApiException
import com.sautidesk.network.SautiDeskApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthState(val loading: Boolean = false, val error: String? = null)

class AuthViewModel(private val api: SautiDeskApi) : ViewModel() {
    private val _state = MutableStateFlow(AuthState())
    val state: StateFlow<AuthState> = _state.asStateFlow()

    fun login(email: String, password: String) {
        val problem = if (email.isBlank() || password.isEmpty()) "Enter your email and password." else null
        submit(problem) { api.login(email.trim(), password) }
    }

    fun register(email: String, password: String, name: String, business: String) {
        val problem = when {
            name.isBlank() || business.isBlank() -> "Enter your name and your business's name."
            email.isBlank() -> "Enter your email."
            password.length < 8 -> "Use at least 8 characters for the password."
            else -> null
        }
        submit(problem) { api.register(email.trim(), password, name.trim(), business.trim()) }
    }

    fun clearError() { _state.value = AuthState() }

    private fun submit(problem: String?, action: suspend () -> Unit) {
        if (_state.value.loading) return
        if (problem != null) {
            _state.value = AuthState(error = problem)
            return
        }
        _state.value = AuthState(loading = true)
        viewModelScope.launch {
            _state.value = try {
                action()
                AuthState()
            } catch (error: ApiException) {
                AuthState(error = error.message)
            }
        }
    }
}

@Composable
fun AuthScreen(api: SautiDeskApi) {
    val model = viewModel { AuthViewModel(api) }
    val state by model.state.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var business by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // Never written to saved state.
    var visible by remember { mutableStateOf(false) }
    val submit = {
        if (creating) model.register(email, password, name, business) else model.login(email, password)
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ScreenHeader(
                if (creating) "Create your account" else "Welcome back",
                "Your front desk, always switched on.",
                Modifier.padding(top = 32.dp, bottom = 18.dp),
            )
            if (creating) {
                Field(name, { name = it }, "Your name", ContentType.PersonFullName, capitals = true)
                Field(business, { business = it }, "Business name", null, capitals = true)
            }
            Field(email, { email = it }, "Email", ContentType.EmailAddress, KeyboardType.Email)
            Field(
                password, { password = it }, "Password",
                if (creating) ContentType.NewPassword else ContentType.Password,
                KeyboardType.Password,
                hidden = !visible,
                onDone = submit,
                trailing = {
                    TextButton({ visible = !visible }) { Text(if (visible) "Hide" else "Show") }
                },
            )
            state.error?.let {
                Text(
                    it,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                )
            }
            PrimaryButton(if (creating) "Create account" else "Sign in", submit, loading = state.loading)
            TextButton(
                { creating = !creating; model.clearError() },
                Modifier.fillMaxWidth(),
                enabled = !state.loading,
            ) {
                Text(if (creating) "I already have an account" else "Create a business account")
            }
        }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    autofill: ContentType?,
    keyboard: KeyboardType = KeyboardType.Text,
    capitals: Boolean = false,
    hidden: Boolean = false,
    onDone: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value,
        onChange,
        Modifier.fillMaxWidth().semantics { if (autofill != null) contentType = autofill },
        label = { Text(label) },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        trailingIcon = trailing,
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = if (capitals) KeyboardCapitalization.Words else KeyboardCapitalization.None,
            keyboardType = keyboard,
            imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
    )
}
