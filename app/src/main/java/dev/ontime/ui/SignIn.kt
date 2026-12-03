package dev.ontime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.ontime.cloud.Cloud
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SignInForm(activity: FragmentActivity, onConnected: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var createAccount by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf("") }
    // Do not write passwords to saved-instance state.
    var password by remember { mutableStateOf("") }
    var repeatPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun submit() {
        if (busy || email.isBlank() || password.isEmpty()) return
        if (createAccount && password != repeatPassword) {
            error = "The passwords don’t match."
            return
        }
        busy = true
        error = ""
        notice = ""
        focus.clearFocus()
        scope.launch {
            try {
                val connected = if (createAccount) {
                    Cloud.createEmailAccount(activity, email, password)
                } else {
                    Cloud.signInWithEmail(activity, email, password)
                    true
                }
                password = ""
                repeatPassword = ""
                showPassword = false
                if (connected) onConnected()
                else {
                    createAccount = false
                    notice = "If you receive a confirmation email, open its link, then return to ON TIME and sign in. Check spam if the email doesn’t arrive."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.localizedMessage ?: if (createAccount) "Could not create an account." else "Could not sign in."
            } finally {
                busy = false
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false to "Sign in", true to "Create account").forEach { (creating, title) ->
            FilterChip(
                selected = createAccount == creating,
                onClick = {
                    if (createAccount != creating) {
                        createAccount = creating
                        error = ""
                        notice = ""
                        password = ""
                        repeatPassword = ""
                        showPassword = false
                    }
                },
                label = { Text(title) },
                enabled = !busy,
            )
        }
    }
    if (notice.isNotEmpty()) Surface(color = PaleBlue, shape = MaterialTheme.shapes.medium) {
        Text(notice, modifier = Modifier.padding(12.dp), color = Ink)
    }
    if (createAccount) {
        Text("Create an ON TIME account with your email. Choose a unique password with at least 8 characters.",
            style = MaterialTheme.typography.bodySmall, color = Muted)
    }
    OutlinedTextField(
        value = email, onValueChange = { email = it; error = "" },
        label = { Text("Email address") }, singleLine = true, enabled = !busy,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password, onValueChange = { password = it; error = "" },
        label = { Text("Password") }, singleLine = true, enabled = !busy,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = if (createAccount) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onNext = { focus.moveFocus(FocusDirection.Down) },
            onDone = { submit() },
        ),
        trailingIcon = { TextButton(onClick = { showPassword = !showPassword }, enabled = !busy) { Text(if (showPassword) "Hide" else "Show") } },
        modifier = Modifier.fillMaxWidth(),
    )
    if (createAccount) OutlinedTextField(
        value = repeatPassword, onValueChange = { repeatPassword = it; error = "" },
        label = { Text("Confirm password") }, singleLine = true, enabled = !busy,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        modifier = Modifier.fillMaxWidth(),
    )
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    Button(
        onClick = { submit() },
        enabled = !busy && email.isNotBlank() && password.isNotEmpty() &&
            (!createAccount || repeatPassword.isNotEmpty()),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
        Text(when {
            createAccount && busy -> "Creating account…"
            createAccount -> "Create email account"
            busy -> "Signing in…"
            else -> "Sign in with email"
        })
    }
    OutlinedButton(
        onClick = {
            try {
                Cloud.signIn(activity)
                onConnected()
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Could not open GitHub."
            }
        },
        enabled = !busy, modifier = Modifier.fillMaxWidth(),
    ) { Text("Continue with GitHub") }
}
