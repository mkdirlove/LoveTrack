package com.lovetrack.app.ui

import androidx.compose.foundation.clickable
import android.content.Context
import android.view.MotionEvent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.lovetrack.app.data.Meetup
import com.lovetrack.app.data.Moment
import com.lovetrack.app.data.PairDates
import com.lovetrack.app.data.PartnerLocation
import com.lovetrack.app.data.TrackPoint
import com.lovetrack.app.data.daysTogether
import com.lovetrack.app.data.daysUntilAnniversary
import com.lovetrack.app.data.parseDate
import kotlinx.coroutines.delay
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.max

private val ROUTE_COLOR = 0xFFE91E63.toInt()

// Philippines start view: centre of the archipelago, zoomed to show the whole country.
private const val PH_CENTER_LAT = 12.8797
private const val PH_CENTER_LNG = 121.7740
private const val PH_START_ZOOM = 6.0

/** A status older than this is treated as over. */
private const val STATUS_TTL_MS = 2 * 3_600_000L
private const val WALK_M_PER_MIN = 80.0
private const val DRIVE_M_PER_MIN = 400.0

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MapScreen(
    pairCode: String,
    partner: PartnerLocation?,
    partnerName: String,
    partnerNickname: String?,
    myMood: String?,
    partnerMood: String?,
    onPickMood: (String) -> Unit,
    heartTick: Int,
    distanceText: String?,
    distanceM: Double?,
    memberCount: Int,
    sharing: Boolean,
    offline: Boolean,
    routeOn: Boolean,
    route: List<TrackPoint>,
    pairDates: PairDates,
    moments: List<Moment>,
    onToggleSharing: (Boolean) -> Unit,
    onPing: () -> Unit,
    onToggleRoute: (Boolean) -> Unit,
    onSetStatus: (String?) -> Unit,
    onSos: () -> Unit,
    meetups: List<Meetup>,
    partnerArrivedIds: Set<Long>,
    myId: String?,
    onCreateMeetup: (name: String, minutesFromNow: Int) -> Unit,
    onDeleteMeetup: (Long) -> Unit,
) {
    val context = LocalContext.current

    // OpenStreetMap map with my own position dot. No API key needed.
    val mapView = remember { createMapView(context) }
    val partnerMarker = remember {
        Marker(mapView).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }
    }
    val routeLine = remember {
        Polyline(mapView).apply {
            outlinePaint.color = ROUTE_COLOR
            outlinePaint.strokeWidth = 8f
        }
    }
    val momentMarkers = remember { mutableListOf<Marker>() }

    // Forward Activity lifecycle to the map so tiles pause and resume correctly.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    // Follow mode: off at startup, so the map stays on the Philippines until Center is tapped.
    // Once on, it keeps centred on the partner until the user drags the map.
    var follow by remember { mutableStateOf(false) }
    DisposableEffect(mapView) {
        mapView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_MOVE) follow = false
            false // let the map handle the gesture as normal
        }
        onDispose { mapView.setOnTouchListener(null) }
    }

    // Ticks every 15 s so "last seen" and the status ETA stay current.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(15_000)
        }
    }

    var showStatus by remember { mutableStateOf(false) }
    var showSosConfirm by remember { mutableStateOf(false) }
    var showMeet by remember { mutableStateOf(false) }
    var meetName by remember { mutableStateOf("") }
    var meetMinutes by remember { mutableStateOf(30) }
    val meetMarkers = remember { mutableListOf<Marker>() }

    // Move the partner's marker whenever their location or name changes.
    LaunchedEffect(partner, partnerName, partnerNickname, distanceText) {
        val p = partner ?: return@LaunchedEffect
        partnerMarker.position = GeoPoint(p.lat, p.lng)
        partnerMarker.title = partnerName
        // Label under the icon: the nickname (when set) and the distance from me.
        val label = listOfNotNull(partnerNickname?.takeIf { it.isNotBlank() }, distanceText)
            .joinToString(" · ")
        partnerMarker.setTextIcon(label.ifEmpty { null })
        if (partnerMarker !in mapView.overlays) mapView.overlays.add(partnerMarker)
        mapView.invalidate()
    }

    // Recentre on the partner whenever they move, while following. Also runs when follow turns on.
    LaunchedEffect(partner, follow) {
        val p = partner ?: return@LaunchedEffect
        if (follow) mapView.controller.animateTo(GeoPoint(p.lat, p.lng))
    }

    // Partner's route for the last 12 hours, drawn under the marker.
    LaunchedEffect(route, routeOn) {
        routeLine.setPoints(route.map { GeoPoint(it.lat, it.lng) })
        val shown = routeOn && route.size > 1
        if (shown && routeLine !in mapView.overlays) mapView.overlays.add(0, routeLine)
        if (!shown) mapView.overlays.remove(routeLine)
        mapView.invalidate()
    }

    // Shared moments are pinned where their photo was taken.
    LaunchedEffect(moments) {
        momentMarkers.forEach { mapView.overlays.remove(it) }
        momentMarkers.clear()
        moments.forEach { m ->
            val lat = m.lat ?: return@forEach
            val lng = m.lng ?: return@forEach
            val marker = Marker(mapView).apply {
                position = GeoPoint(lat, lng)
                title = m.caption?.takeIf { it.isNotBlank() } ?: "Shared photo 📷"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            momentMarkers += marker
            mapView.overlays.add(marker)
        }
        mapView.invalidate()
    }

    // Meet-up points appear as pins on the map.
    LaunchedEffect(meetups) {
        meetMarkers.forEach { mapView.overlays.remove(it) }
        meetMarkers.clear()
        meetups.forEach { m ->
            val marker = Marker(mapView).apply {
                position = GeoPoint(m.lat, m.lng)
                title = "📌 ${m.name}"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            meetMarkers += marker
            mapView.overlays.add(marker)
        }
        mapView.invalidate()
    }

    val today = LocalDate.now()
    val statusText = statusLine(partner, distanceM, now)
    val togetherLine = parseDate(pairDates.togetherSince)?.let { "💞 Together ${daysTogether(it, today)} days" }
    val annivLine = parseDate(pairDates.anniversary)?.let { anniv ->
        val days = daysUntilAnniversary(anniv, today)
        if (days == 0L) "🎉 Happy anniversary today!" else "🎂 Anniversary in $days days"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        // Floating partner card at the top.
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                if (memberCount < 2 || partner == null) {
                    Text(
                        if (memberCount < 2) "Waiting for your partner to join" else "Waiting for their location…",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (memberCount < 2) {
                        Spacer(Modifier.height(8.dp))
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                "Code  $pairCode",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                partnerName.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(partnerName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Last seen ${timeAgo(partner.updatedAt, now)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (partner.battery >= 0) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                                Text(
                                    "🔋 ${partner.battery}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    statusText?.let {
                        Spacer(Modifier.height(8.dp))
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    meetups.firstOrNull()?.let { m ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            meetLine(m, now, partnerArrivedIds.contains(m.id), partnerName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    distanceText?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(8.dp))
                    MoodRow(partnerName, myMood, partnerMood, onPickMood)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (follow) "Following $partnerName" else "Tap Center to follow $partnerName.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (togetherLine != null || annivLine != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        listOfNotNull(togetherLine, annivLine).joinToString("   "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (offline) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "No connection. Showing the last known location.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        // Heart pop-up over the controls, for my pings and my partner's.
        HeartBurst(
            tick = heartTick,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 130.dp),
        )

        // Bottom controls.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                GradientButton(
                    text = "Thinking of you ♥",
                    onClick = onPing,
                    modifier = Modifier.weight(1f),
                )
                // SOS needs a long press, so it can't go off by accident.
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .height(56.dp)
                        .combinedClickable(
                            onClick = {
                                Toast.makeText(context, "Hold SOS for a moment to send an alert", Toast.LENGTH_SHORT).show()
                            },
                            onLongClick = { showSosConfirm = true },
                        ),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 18.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Text("🆘 SOS", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onError)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = { follow = true },
                    enabled = partner != null,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("📍 Center") }
                FilledTonalButton(
                    onClick = { onToggleRoute(!routeOn) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text(if (routeOn) "🛤 Hide" else "🛤 Trail") }
                FilledTonalButton(
                    onClick = { showStatus = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("🚶 Status") }
                FilledTonalButton(
                    onClick = { showMeet = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("📌 Meet") }
                FilledTonalButton(
                    onClick = { onToggleSharing(!sharing) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text(if (sharing) "⏸ Pause" else "▶ Share") }
            }
        }
    }

    if (showMeet) {
        AlertDialog(
            onDismissRequest = { showMeet = false },
            title = { Text("Set a meet-up here") },
            text = {
                Column {
                    OutlinedTextField(
                        value = meetName,
                        onValueChange = { meetName = it.take(40) },
                        label = { Text("What's the plan?") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("When?", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30, 60, 120).forEach { mins ->
                            FilledTonalButton(onClick = { meetMinutes = mins }) {
                                Text(if (mins < 60) "in $mins min" else "in ${mins / 60} h")
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Uses your current spot. You're both marked arrived within 100 m of it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    meetups.filter { it.createdBy == myId }.forEach { m ->
                        TextButton(onClick = { onDeleteMeetup(m.id) }) {
                            Text("Delete \"${m.name}\"", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = meetName.isNotBlank(),
                    onClick = {
                        onCreateMeetup(meetName.trim(), meetMinutes)
                        meetName = ""
                        showMeet = false
                    },
                ) { Text("Set meet-up") }
            },
            dismissButton = { TextButton(onClick = { showMeet = false }) { Text("Close") } },
        )
    }

    if (showStatus) {
        AlertDialog(
            onDismissRequest = { showStatus = false },
            title = { Text("Let $partnerName know") },
            text = {
                Column {
                    listOf(
                        "walking" to "🚶 Walking to you",
                        "driving" to "🚗 Driving to you",
                        "late" to "⏰ Running late",
                    ).forEach { (value, label) ->
                        TextButton(
                            onClick = {
                                onSetStatus(value)
                                showStatus = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(label) }
                    }
                    TextButton(
                        onClick = {
                            onSetStatus(null)
                            showStatus = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Clear my status") }
                }
            },
            confirmButton = { TextButton(onClick = { showStatus = false }) { Text("Close") } },
        )
    }

    if (showSosConfirm) {
        AlertDialog(
            onDismissRequest = { showSosConfirm = false },
            title = { Text("Send SOS?") },
            text = {
                Text(
                    "$partnerName gets a loud alert with your location. " +
                        "It stays on their screen until one of you marks it safe.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSos()
                    showSosConfirm = false
                }) {
                    Text("Send SOS", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showSosConfirm = false }) { Text("Cancel") } },
        )
    }
}

/** My partner's status as a line for the card, with a rough ETA when they're on their way to me. */
private fun statusLine(partner: PartnerLocation?, distanceM: Double?, now: Long): String? {
    val p = partner ?: return null
    val status = p.status ?: return null
    if (p.statusAt == 0L || now - p.statusAt > STATUS_TTL_MS) return null
    return when (status) {
        "late" -> "⏰ Running late"
        "walking" -> "🚶 Walking to you" + etaText(distanceM, WALK_M_PER_MIN)
        "driving" -> "🚗 Driving to you" + etaText(distanceM, DRIVE_M_PER_MIN)
        else -> null
    }
}

/** Straight-line estimate, so it's a rough guide only. */
/** The first upcoming meet-up, with a countdown and whether my partner has arrived. */
private fun meetLine(m: Meetup, now: Long, partnerArrived: Boolean, partnerName: String): String {
    val minutes = ((m.meetAt - now) / 60_000).toInt()
    val when_ = if (minutes > 0) "in $minutes min" else "now"
    val arrived = if (partnerArrived) " · ✅ $partnerName is there" else ""
    return "📌 ${m.name} · $when_$arrived"
}

private fun etaText(distanceM: Double?, metresPerMinute: Double): String {
    if (distanceM == null) return ""
    val minutes = max(1, ceil(distanceM / metresPerMinute).toInt())
    return " · about $minutes min"
}

private fun createMapView(context: Context): MapView =
    MapView(context).apply {
        setTileSource(TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)
        // Start on the Philippines (centre of the archipelago) at a zoom that shows the whole country.
        controller.setZoom(PH_START_ZOOM)
        controller.setCenter(GeoPoint(PH_CENTER_LAT, PH_CENTER_LNG))
        // Blue dot for my own position. Permission is already granted by the time this shows.
        overlays.add(MyLocationNewOverlay(GpsMyLocationProvider(context), this).apply { enableMyLocation() })
    }

private fun timeAgo(updatedAt: Long, now: Long): String {
    if (updatedAt == 0L) return "unknown"
    val mins = (now - updatedAt) / 60_000
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "$mins min ago"
        else -> "${mins / 60} h ago"
    }
}

private val MOODS = listOf("happy" to "😊", "loved" to "🥰", "tired" to "😴", "stressed" to "😣", "missing" to "🥺")

private fun moodEmoji(key: String?): String = MOODS.firstOrNull { it.first == key }?.second ?: "–"

/** Today's mood for both of you, plus five buttons to set yours. */
@Composable
private fun MoodRow(partnerName: String, myMood: String?, partnerMood: String?, onPick: (String) -> Unit) {
    Text(
        "Today: you ${moodEmoji(myMood)}   $partnerName ${moodEmoji(partnerMood)}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MOODS.forEach { (key, emoji) ->
            Surface(
                shape = CircleShape,
                color = if (key == myMood) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable { onPick(key) },
            ) {
                Text(emoji, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
    }
}
