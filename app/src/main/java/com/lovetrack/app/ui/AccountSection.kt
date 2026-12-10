package com.lovetrack.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lovetrack.app.data.AccountInfo

private enum class AuthMode { REGISTER, SIGN_IN }

/** Account card for Settings: guests can create or sign into an account; signed-in users can sign out or delete it. */
@Composable
fun AccountSection(
    account: AccountInfo?,
    busy: Boolean,
    message: String?,
    onRegister: (email: String, password: String) -> Unit,
    onSignIn: (email: String, password: String) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onDismissMessage: () -> Unit,
) {
    var authMode by remember { mutableStateOf<AuthMode?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LoveCard {
        Text("Account", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        when {
            account == null -> CircularProgressIndicator()
            account.isGuest -> {
                Text(
                    "You're a guest. This account lives on this phone only. Create an account to keep your pair if you switch phones or reinstall.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { authMode = AuthMode.REGISTER }, modifier = Modifier.weight(1f)) { Text("Create account") }
                    OutlinedButton(onClick = { authMode = AuthMode.SIGN_IN }, modifier = Modifier.weight(1f)) { Text("Sign in") }
                }
            }
            else -> {
                Text("Signed in as ${account.email.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onSignOut, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
                TextButton(onClick = { confirmDelete = true }, enabled = !busy) {
                    Text("Delete account", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        message?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = onDismissMessage) { Text("OK") }
        }
    }

    authMode?.let { mode ->
        AuthDialog(
            mode = mode,
            busy = busy,
            onDismiss = { authMode = null },
            onSubmit = { email, password ->
                authMode = null
                if (mode == AuthMode.REGISTER) onRegister(email, password) else onSignIn(email, password)
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete your account?") },
            text = {
                Text("This removes your account, your pair link, and everything you've shared, from the server. It can't be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDeleteAccount()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AuthDialog(
    mode: AuthMode,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (email: String, password: String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val register = mode == AuthMode.REGISTER

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (register) "Create account" else "Sign in") },
        text = {
            Column {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim() },
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(if (register) "Password (8+ characters)" else "Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                problem?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    when {
                        !email.contains('@') || email.length < 5 -> problem = "Enter a valid email address"
                        register && password.length < 8 -> problem = "Use at least 8 characters for the password"
                        password.isEmpty() -> problem = "Enter your password"
                        else -> onSubmit(email, password)
                    }
                },
            ) { Text(if (register) "Create" else "Sign in") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
