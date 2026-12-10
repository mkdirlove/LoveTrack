package com.lovetrack.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lovetrack.app.data.SosAlert
import com.lovetrack.app.service.LocationService
import com.lovetrack.app.ui.AuthScreen
import com.lovetrack.app.ui.ChatScreen
import com.lovetrack.app.ui.LoveTopBar
import com.lovetrack.app.ui.LoveTrackTheme
import com.lovetrack.app.ui.loveBrush
import com.lovetrack.app.ui.MapScreen
import com.lovetrack.app.ui.MomentsScreen
import com.lovetrack.app.ui.PairingScreen
import com.lovetrack.app.ui.PermissionScreen
import com.lovetrack.app.ui.PlacesScreen
import com.lovetrack.app.ui.SettingsScreen
import com.lovetrack.app.ui.displayName
import com.lovetrack.app.ui.INTRO_MS
import com.lovetrack.app.ui.IntroSplash
import com.lovetrack.app.ui.hasFineLocation
import kotlinx.coroutines.delay
import org.osmdroid.config.Configuration

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // osmdroid requires an app identity in its user agent when fetching OpenStreetMap tiles.
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
        }
        setContent {
            LoveTrackTheme {
                var intro by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    delay(INTRO_MS)
                    intro = false
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    AppRoot()
                    AnimatedVisibility(visible = intro, exit = fadeOut(animationSpec = tween(450))) {
                        IntroSplash()
                    }
                }
            }
        }
    }
}

enum class Tab(val label: String, val icon: String) {
    MAP("Map", "🗺️"),
    CHAT("Chat", "💬"),
    MOMENTS("Moments", "📷"),
    PLACES("Places", "📍"),
    SETTINGS("Settings", "⚙️"),
}

/** Shows the sign-in screen until the user is signed in; only then the app itself. */
@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val signedIn by vm.signedIn.collectAsState()
    if (signedIn) SignedInRoot(vm) else SignedOutRoot(vm)
}

@Composable
private fun SignedOutRoot(vm: MainViewModel) {
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()
    val authMessage by vm.authMessage.collectAsState()
    AuthScreen(
        busy = busy,
        error = error,
        message = authMessage,
        onSignIn = vm::signIn,
        onCreate = vm::register,
        onDismissMessage = vm::clearAuthMessage,
    )
}

@Composable
private fun SignedInRoot(vm: MainViewModel) {
    val ctx = LocalContext.current
    val pairCode by vm.pairCode.collectAsState()
    val partner by vm.partner.collectAsState()
    val distance by vm.distance.collectAsState()
    val distanceM by vm.partnerDistanceM.collectAsState()
    val memberCount by vm.memberCount.collectAsState()
    val sharing by vm.sharing.collectAsState()
    val offline by vm.offline.collectAsState()
    val routeOn by vm.routeOn.collectAsState()
    val route by vm.route.collectAsState()
    val messages by vm.messages.collectAsState()
    val places by vm.places.collectAsState()
    val moments by vm.moments.collectAsState()
    val pairDates by vm.pairDates.collectAsState()
    val sosAlerts by vm.sosAlerts.collectAsState()
    val meetups by vm.meetups.collectAsState()
    val partnerArrivedIds by vm.partnerArrivedIds.collectAsState()
    val recap by vm.recap.collectAsState()
    val checkins by vm.checkins.collectAsState()
    val myMood by vm.myMood.collectAsState()
    val partnerMood by vm.partnerMood.collectAsState()
    var confirmSignOut by remember { mutableStateOf(false) }
    val account by vm.account.collectAsState()
    LaunchedEffect(Unit) { vm.refreshAccount() }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out of LoveTrack?") },
            text = { Text("You'll need to sign in again to see your partner. Your account and pair stay saved.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    vm.signOut()
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
    val authMessage by vm.authMessage.collectAsState()
    val quietStart by vm.quietStart.collectAsState()
    val quietEnd by vm.quietEnd.collectAsState()
    val myNickname by vm.myNickname.collectAsState()
    val partnerNickname by vm.partnerNickname.collectAsState()
    val heartTick by vm.heartTick.collectAsState()
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()

    val partnerName = displayName(partnerNickname, "Partner")
    val myName = displayName(myNickname, "You")

    var permissionsDone by remember { mutableStateOf(hasFineLocation(ctx)) }
    var tab by remember { mutableStateOf(Tab.MAP) }

    val currentPair = pairCode
    when {
        !permissionsDone -> PermissionScreen(onDone = { permissionsDone = true })

        currentPair == null -> PairingScreen(
            busy = busy,
            error = error,
            onCreate = vm::createPair,
            onJoin = vm::joinPair,
        )

        else -> {
            // The service runs for as long as we're paired; it handles sharing and alerts.
            LaunchedEffect(currentPair) { LocationService.start(ctx) }
            // Chat polls only while its tab is open.
            LaunchedEffect(tab) { vm.setChatVisible(tab == Tab.CHAT) }

            // An unresolved SOS from my partner sits on top of whatever screen is open.
            sosAlerts.firstOrNull()?.let { alert ->
                SosDialog(alert, partnerName) { vm.resolveSos(alert.id) }
            }

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = { LoveTopBar(partnerName, offline, onSignOut = { confirmSignOut = true }) },
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        Tab.values().forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { tab = t },
                                icon = { Text(t.icon) },
                                label = { Text(t.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                        }
                    }
                },
            ) { padding ->
                Box(
                    modifier = Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .background(loveBrush(MaterialTheme.colorScheme)),
                ) {
                    when (tab) {
                        Tab.MAP -> MapScreen(
                            pairCode = currentPair,
                            partner = partner,
                            partnerName = partnerName,
                            partnerNickname = partnerNickname,
                            myMood = myMood,
                            partnerMood = partnerMood,
                            onPickMood = vm::setMood,
                            heartTick = heartTick,
                            distanceText = distance,
                            distanceM = distanceM,
                            memberCount = memberCount,
                            sharing = sharing,
                            offline = offline,
                            routeOn = routeOn,
                            route = route,
                            pairDates = pairDates,
                            moments = moments,
                            onToggleSharing = vm::setSharing,
                            onPing = vm::sendPing,
                            onToggleRoute = vm::setRouteOn,
                            onSetStatus = vm::setStatus,
                            onSos = vm::sendSos,
                            meetups = meetups,
                            partnerArrivedIds = partnerArrivedIds,
                            myId = vm.myId,
                            onCreateMeetup = vm::createMeetup,
                            onDeleteMeetup = vm::deleteMeetup,
                        )

                        Tab.CHAT -> ChatScreen(
                            messages = messages,
                            myId = vm.myId,
                            myName = myName,
                            partnerName = partnerName,
                            onSend = vm::sendMessage,
                            onSendMedia = vm::sendMedia,
                            mediaFile = { path -> vm.chatMediaFile(path) },
                        )

                        Tab.MOMENTS -> MomentsScreen(
                            moments = moments,
                            myId = vm.myId,
                            myName = myName,
                            partnerName = partnerName,
                            busy = busy,
                            error = error,
                            loadImage = { path -> vm.momentBytes(path) },
                            onUpload = vm::addMoment,
                            onDelete = vm::deleteMoment,
                        )

                        Tab.PLACES -> PlacesScreen(
                            places = places,
                            myId = vm.myId,
                            busy = busy,
                            error = error,
                            onAddPlace = vm::addPlace,
                            onDeletePlace = vm::deletePlace,
                        )

                        Tab.SETTINGS -> SettingsScreen(
                            myNickname = myNickname,
                            partnerName = partnerName,
                            sharing = sharing,
                            quietStart = quietStart,
                            quietEnd = quietEnd,
                            checkins = checkins,
                            onSaveCheckins = vm::setCheckins,
                            busy = busy,
                            error = error,
                            onSaveNickname = vm::setNickname,
                            onToggleSharing = vm::setSharing,
                            onSaveQuietHours = vm::setQuietHours,
                            pairDates = pairDates,
                            onSaveDates = vm::setPairDates,
                            recap = recap,
                            onLoadRecap = vm::loadRecap,
                            account = account,
                            authMessage = authMessage,
                            onSignOut = vm::signOut,
                            onDeleteAccount = vm::deleteAccount,
                            onDismissAuthMessage = vm::clearAuthMessage,
                        )
                    }
                }
            }
        }
    }
}

/** Shown until the recipient marks the SOS safe. Plays the chime once when it appears. */
@Composable
private fun SosDialog(alert: SosAlert, partnerName: String, onSafe: () -> Unit) {
    LaunchedEffect(alert.id) { Chime.play() }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("🆘 $partnerName needs help") },
        text = {
            Text(
                if (alert.lat != null && alert.lng != null) {
                    "They sent an SOS with their location. Call or message them now."
                } else {
                    "They sent an SOS. Call or message them now."
                },
            )
        },
        confirmButton = { Button(onClick = onSafe) { Text("Mark as safe") } },
    )
}
