package com.sautidesk.auth

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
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
import com.sautidesk.designsystem.Brand
import com.sautidesk.designsystem.MutedText
import com.sautidesk.designsystem.PrimaryButton
import com.sautidesk.designsystem.R
import com.sautidesk.designsystem.Waveform
import com.sautidesk.network.ApiException
import com.sautidesk.network.SautiDeskApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthState(val loading: Boolean = false, val error: String? = null, val linkSent: Boolean = false)

private enum class Mode(val title: String, val button: String) {
    SignIn("Welcome back", "Sign in"),
    Create("Create your account", "Create account"),
    Forgot("Forgot your password?", "Send the link"),
}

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

    fun sendResetLink(email: String) =
        submit(if (email.isBlank()) "Enter your email." else null, AuthState(linkSent = true)) {
            api.forgotPassword(email.trim())
        }

    fun clear() { _state.value = AuthState() }

    private fun submit(problem: String?, done: AuthState = AuthState(), action: suspend () -> Unit) {
        if (_state.value.loading) return
        if (problem != null) {
            _state.value = AuthState(error = problem)
            return
        }
        _state.value = AuthState(loading = true)
        viewModelScope.launch {
            _state.value = try {
                action()
                done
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
    var mode by rememberSaveable { mutableStateOf(Mode.SignIn) }
    val creating = mode == Mode.Create
    var name by rememberSaveable { mutableStateOf("") }
    var business by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // Never written to saved state.
    var visible by remember { mutableStateOf(false) }
    val submit = {
        when (mode) {
            Mode.SignIn -> model.login(email, password)
            Mode.Create -> model.register(email, password, name, business)
            Mode.Forgot -> model.sendResetLink(email)
        }
    }
    val show = { next: Mode ->
        mode = next
        model.clear()
    }
    BackHandler(mode != Mode.SignIn) { show(Mode.SignIn) }

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Brand(Modifier.padding(top = 24.dp))
            if (mode == Mode.SignIn) {
                Text(
                    "More than answering calls. Getting things done.",
                    Modifier.padding(top = 18.dp),
                    style = MaterialTheme.typography.displaySmall,
                )
                Waveform()
            }
            Column(Modifier.padding(top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp)) {
                Text(mode.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                MutedText(if (mode == Mode.Forgot) "We will email you a link to choose a new one." else "Your front desk, always switched on.")
            }
            if (creating) {
                Field(name, { name = it }, "Your name", ContentType.PersonFullName, capitals = true)
                Field(business, { business = it }, "Business name", null, capitals = true)
            }
            Field(
                email, { email = it }, "Email", ContentType.EmailAddress, KeyboardType.Email,
                onDone = submit.takeIf { mode == Mode.Forgot },
            )
            if (mode != Mode.Forgot) Field(
                password, { password = it }, "Password",
                if (creating) ContentType.NewPassword else ContentType.Password,
                KeyboardType.Password,
                hidden = !visible,
                onDone = submit,
                trailing = {
                    IconButton({ visible = !visible }) {
                        Icon(
                            painterResource(if (visible) R.drawable.ic_eye_open else R.drawable.ic_eye_closed),
                            if (visible) "Hide password" else "Show password",
                        )
                    }
                },
            )
            state.error?.let {
                Text(
                    it,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.linkSent) {
                Text(
                    "If that email has an account, a link is on its way. It works for 30 minutes. Check your spam folder too.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            PrimaryButton(mode.button, submit, loading = state.loading)
            if (mode == Mode.SignIn) {
                TextButton({ show(Mode.Forgot) }, Modifier.fillMaxWidth(), enabled = !state.loading) {
                    Text("Forgot your password?")
                }
            }
            TextButton(
                { show(if (mode == Mode.SignIn) Mode.Create else Mode.SignIn) },
                Modifier.fillMaxWidth(),
                enabled = !state.loading,
            ) {
                Text(
                    when (mode) {
                        Mode.SignIn -> "Create a business account"
                        Mode.Create -> "I already have an account"
                        Mode.Forgot -> "Back to sign in"
                    },
                )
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
