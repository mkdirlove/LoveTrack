package com.lovetrack.app.ui

import androidx.compose.material3.Switch
import com.lovetrack.app.data.CheckinSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lovetrack.app.data.PairDates
import com.lovetrack.app.data.AccountInfo
import com.lovetrack.app.data.Recap
import com.lovetrack.app.data.parseDate

@Composable
fun SettingsScreen(
    myNickname: String?,
    partnerName: String,
    sharing: Boolean,
    quietStart: Int,
    quietEnd: Int,
    busy: Boolean,
    error: String?,
    onSaveNickname: (String) -> Unit,
    onToggleSharing: (Boolean) -> Unit,
    onSaveQuietHours: (start: Int, end: Int) -> Unit,
    checkins: CheckinSettings,
    onSaveCheckins: (Boolean, Int, Boolean, Int) -> Unit,
    pairDates: PairDates,
    onSaveDates: (togetherSince: String?, anniversary: String?) -> Unit,
    recap: Recap?,
    onLoadRecap: () -> Unit,
    account: AccountInfo?,
    authMessage: String?,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onDismissAuthMessage: () -> Unit,
) {
    var nickname by remember(myNickname) { mutableStateOf(myNickname.orEmpty()) }
    var quietFrom by remember(quietStart) { mutableStateOf(if (quietStart < 0) "" else quietStart.toString()) }
    var quietTo by remember(quietEnd) { mutableStateOf(if (quietEnd < 0) "" else quietEnd.toString()) }
    var togetherText by remember(pairDates) { mutableStateOf(pairDates.togetherSince.orEmpty()) }
    var anniversaryText by remember(pairDates) { mutableStateOf(pairDates.anniversary.orEmpty()) }
    var dateError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader("Settings")
        }

        item {
            AccountSection(
                account = account,
                busy = busy,
                message = authMessage,
                onSignOut = onSignOut,
                onDeleteAccount = onDeleteAccount,
                onDismissMessage = onDismissAuthMessage,
            )
        }

        item {
            SettingsCard(title = "Your nickname") {
                Text(
                    "This is how your partner sees you on the map, in chat and in notifications. " +
                        "They currently see you as \"${myNickname ?: "You"}\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it.take(24) },
                    label = { Text("Nickname (up to 24 characters)") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onSaveNickname(nickname.trim()) },
                    enabled = !busy && nickname.trim() != myNickname.orEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save nickname")
                }
            }
        }

        item {
            SettingsCard(title = "Sharing") {
                Text(
                    if (sharing) "Sharing your location with $partnerName."
                    else "Your location is paused. $partnerName can't see where you are.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Button(onClick = { onToggleSharing(!sharing) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (sharing) "Pause sharing" else "Resume sharing")
                }
            }
        }

        item {
            SettingsCard(title = "Quiet hours") {
                Text(
                    "Location isn't shared between these hours (0-23, your local time). " +
                        "Leave both empty to turn it off.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = quietFrom,
                        onValueChange = { quietFrom = it.filter(Char::isDigit).take(2) },
                        label = { Text("From hour") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = quietTo,
                        onValueChange = { quietTo = it.filter(Char::isDigit).take(2) },
                        label = { Text("To hour") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val start = quietFrom.toIntOrNull()?.takeIf { it in 0..23 } ?: -1
                        val end = quietTo.toIntOrNull()?.takeIf { it in 0..23 } ?: -1
                        onSaveQuietHours(start, end)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save quiet hours")
                }
            }
        }

        item {
            SettingsCard(title = "Daily check-ins") {
                var morningOn by remember(checkins) { mutableStateOf(checkins.morningOn) }
                var morningText by remember(checkins) { mutableStateOf((checkins.morningMinutes / 60).toString()) }
                var nightOn by remember(checkins) { mutableStateOf(checkins.nightOn) }
                var nightText by remember(checkins) { mutableStateOf((checkins.nightMinutes / 60).toString()) }
                Text(
                    "Sent to the chat once a day, around this hour (0-23, your local time). " +
                        "Your partner gets them as a normal message.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = morningOn, onCheckedChange = { morningOn = it })
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = morningText,
                        onValueChange = { morningText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Good morning hour") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = nightOn, onCheckedChange = { nightOn = it })
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = nightText,
                        onValueChange = { nightText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Good night hour") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        onSaveCheckins(
                            morningOn,
                            morningText.toIntOrNull()?.takeIf { it in 0..23 } ?: 8,
                            nightOn,
                            nightText.toIntOrNull()?.takeIf { it in 0..23 } ?: 22,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save check-ins")
                }
            }
        }

        item {
            SettingsCard(title = "Our dates") {
                Text(
                    "Shown on the map as a counter. Use YYYY-MM-DD, for example 2023-02-14.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = togetherText,
                    onValueChange = { togetherText = it.take(10) },
                    label = { Text("Together since") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = anniversaryText,
                    onValueChange = { anniversaryText = it.take(10) },
                    label = { Text("Anniversary") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        val together = togetherText.trim()
                        val anniversary = anniversaryText.trim()
                        val valid = (together.isEmpty() || parseDate(together) != null) &&
                            (anniversary.isEmpty() || parseDate(anniversary) != null)
                        if (!valid) {
                            dateError = "Use the format 2023-02-14"
                            return@Button
                        }
                        dateError = null
                        onSaveDates(together.ifEmpty { null }, anniversary.ifEmpty { null })
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save dates")
                }
                dateError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }

        item {
            SettingsCard(title = "Weekly recap") {
                Text(
                    "What the two of you did in the last seven days.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(onClick = onLoadRecap, modifier = Modifier.fillMaxWidth()) { Text("Show this week") }
                recap?.let { r ->
                    Spacer(Modifier.height(10.dp))
                    Text("🚶 Walked together: %.1f km".format(r.distanceM / 1000), style = MaterialTheme.typography.bodyMedium)
                    Text("💗 Hearts sent: ${r.hearts}", style = MaterialTheme.typography.bodyMedium)
                    Text("💬 Messages: ${r.messages}", style = MaterialTheme.typography.bodyMedium)
                    Text("📍 Place visits: ${r.placeVisits}", style = MaterialTheme.typography.bodyMedium)
                    Text("📷 Moments shared: ${r.moments}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        item {
            if (busy) CircularProgressIndicator()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    LoveCard {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        content()
    }
}
