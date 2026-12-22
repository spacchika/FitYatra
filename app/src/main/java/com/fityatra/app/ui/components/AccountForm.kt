package com.fityatra.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.fityatra.app.ai.AccountExistsException
import com.fityatra.app.ai.AiException
import com.fityatra.app.ai.FitMonkAccount
import com.fityatra.app.ai.FitMonkUser
import kotlinx.coroutines.launch

/**
 * Create a FitMonk account or log in to an existing one. On success the API token is already
 * stored on the phone and [onSignedIn] runs. When sign-up finds the email taken, the form
 * switches to log in and keeps the email.
 */
@Composable
fun FitMonkAccountForm(
    account: FitMonkAccount,
    defaultName: String,
    submitLabel: String? = null,
    onSignedIn: (FitMonkUser) -> Unit
) {
    var loggingIn by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable(defaultName) { mutableStateOf(defaultName) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val emailOk = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email.trim())
    val canSubmit = !busy && emailOk && password.length >= (if (loggingIn) 1 else 8) && (loggingIn || name.isNotBlank())

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!loggingIn, { loggingIn = false; error = null; notice = null }, { Text("Create account") })
            FilterChip(loggingIn, { loggingIn = true; error = null; notice = null }, { Text("I have an account") })
        }
        if (!loggingIn) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
            supportingText = if (!loggingIn) ({ Text("At least 8 characters") }) else null,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth())
        notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Button(
            enabled = canSubmit,
            onClick = {
                busy = true; error = null
                scope.launch {
                    try {
                        val user = if (loggingIn) account.signIn(email, password) else account.signUp(name, email, password)
                        password = ""
                        onSignedIn(user)
                    } catch (e: AccountExistsException) {
                        loggingIn = true; password = ""; notice = e.message
                    } catch (e: AiException) {
                        error = e.message
                    } finally { busy = false }
                }
            }
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(submitLabel ?: if (loggingIn) "Log in" else "Create account")
        }
    }
}
