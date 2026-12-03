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
    // Do not write passwords to saved-instance state.
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun submit() {
        if (busy || email.isBlank() || password.isEmpty()) return
        busy = true
        error = ""
        focus.clearFocus()
        scope.launch {
            try {
                Cloud.signInWithEmail(activity, email, password)
                password = ""
                onConnected()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Could not sign in."
            } finally {
                busy = false
            }
        }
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
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Hide" else "Show") } },
        modifier = Modifier.fillMaxWidth(),
    )
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    Button(
        onClick = { submit() }, enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) { Text(if (busy) "Signing in…" else "Sign in with email") }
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
