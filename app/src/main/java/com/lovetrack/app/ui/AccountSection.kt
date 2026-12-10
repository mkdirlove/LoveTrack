package com.lovetrack.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lovetrack.app.data.AccountInfo

/** Settings card for the signed-in account: shows the email, sign out, and delete. */
@Composable
fun AccountSection(
    account: AccountInfo?,
    busy: Boolean,
    message: String?,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onDismissMessage: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }

    LoveCard {
        Text("Account", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (account == null) {
            CircularProgressIndicator()
        } else {
            Text("Signed in as ${account.email.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onSignOut, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
            TextButton(onClick = { confirmDelete = true }, enabled = !busy) {
                Text("Delete account", color = MaterialTheme.colorScheme.error)
            }
        }
        message?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = onDismissMessage) { Text("OK") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete your account?") },
            text = {
                Text("This removes your account, your pair link, and your messages, places and other data from the database. It can't be undone.")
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
