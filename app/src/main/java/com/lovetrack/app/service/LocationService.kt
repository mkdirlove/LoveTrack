package com.lovetrack.app.service

import java.time.LocalTime
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.lovetrack.app.data.AppPrefs
import com.lovetrack.app.data.Meetup
import com.lovetrack.app.data.Place
import com.lovetrack.app.data.PartnerLocation
import com.lovetrack.app.data.SupabaseClient
import com.lovetrack.app.data.distanceMeters
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Background service that runs while the couple is paired.
 *
 * - While sharing is on and it isn't quiet hours, GPS updates are uploaded, route points
 *   are recorded, and place arrivals and departures are reported.
 * - Always, it polls Supabase for pings, chat messages and place events, and shows
 *   notifications for things the partner did.
 *
 * The persistent notification is required by Android while location is in use.
 */
class LocationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fused: FusedLocationProviderClient
    private lateinit var prefs: AppPrefs
    private lateinit var backend: SupabaseClient

    private var updating = false

    /** Last fix that counted toward today's distance. */
    private var lastLat: Double? = null
    private var lastLng: Double? = null

    /** Active meet-ups as of the last poll. */
    @Volatile
    private var meetups: List<Meetup> = emptyList()
    private var pollJob: Job? = null

    /** Places as of the last poll. Read on every fix, so it's kept in memory. */
    @Volatile
    private var places: List<Place> = emptyList()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val code = prefs.pairCode ?: return
            if (!prefs.sharing || prefs.inQuietHours()) return
            val battery = batteryPercent()
            val speed = if (loc.hasSpeed()) loc.speed else 0f
            scope.launch { handleFix(code, loc.latitude, loc.longitude, loc.accuracy, speed, battery) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        backend = SupabaseClient(prefs)
        fused = LocationServices.getFusedLocationProviderClient(this)
        Notifications.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (prefs.pairCode == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        ServiceCompat.startForeground(
            this,
            Notifications.ID_SERVICE,
            buildOngoingNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )

        if (pollJob == null) {
            pollJob = scope.launch {
                while (isActive) {
                    runCatching { pollOnce() }
                    syncLocationUpdates()
                    updateOngoingNotification()
                    delay(POLL_INTERVAL_MS)
                }
            }
        }
        syncLocationUpdates()
        return START_STICKY
    }

    override fun onDestroy() {
        if (updating) fused.removeLocationUpdates(callback)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ----------------------------------------------------------- location

    /** Starts or stops GPS so it runs only when sharing is on and it isn't quiet hours. */
    private fun syncLocationUpdates() {
        val wanted = prefs.pairCode != null && prefs.sharing && !prefs.inQuietHours()
        if (wanted == updating) return
        if (wanted) {
            val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, UPDATE_INTERVAL_MS)
                .setMinUpdateIntervalMillis(MIN_INTERVAL_MS)
                .build()
            try {
                fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
                updating = true
            } catch (e: SecurityException) {
                // Location permission was revoked; try again on the next sync.
            }
        } else {
            fused.removeLocationUpdates(callback)
            updating = false
        }
    }

    // Driving detection state. In memory only: a restart just re-learns it from the next fixes.
    private var fastFixes = 0
    private var slowSince = 0L
    private var lastDrivingSent = 0L
    // Walking-together and nudge state. In memory only.
    private var lastSpeed = 0f
    private var walkStart = 0L
    private var walkNotified = false

    /**
     * Sets "Driving" after a few fast fixes in a row, and clears it after a few minutes stopped.
     * Only clears a status this service set, never one the user chose.
     */
    private suspend fun updateDrivingStatus(speed: Float) {
        val now = System.currentTimeMillis()
        if (speed >= DRIVING_SPEED_MS) {
            fastFixes++
            slowSince = 0L
            if (fastFixes >= DRIVING_FIXES_NEEDED &&
                (!prefs.autoDriving || now - lastDrivingSent >= DRIVING_REFRESH_MS)
            ) {
                runCatching { backend.setStatus("driving") }
                prefs.autoDriving = true
                lastDrivingSent = now
            }
        } else {
            fastFixes = 0
            if (prefs.autoDriving) {
                if (slowSince == 0L) slowSince = now
                if (now - slowSince >= STOPPED_CLEAR_MS) {
                    runCatching { backend.setStatus(null) }
                    prefs.autoDriving = false
                    slowSince = 0L
                }
            }
        }
    }

    private suspend fun handleFix(code: String, lat: Double, lng: Double, accuracy: Float, speed: Float, battery: Int) {
        val current = places
        val inside = current.filter { distanceMeters(lat, lng, it.lat, it.lng) <= it.radiusM }
        val insideIds = inside.map { it.id.toString() }.toSet()
        val previous = prefs.insidePlaceIds
        prefs.insidePlaceIds = insideIds

        // Inside a hidden place: send nothing and report no events.
        if (inside.any { it.hideLocation }) return

        current.filter { !it.hideLocation }.forEach { place ->
            val id = place.id.toString()
            val wasInside = id in previous
            val isInside = id in insideIds
            if (wasInside != isInside) {
                runCatching {
                    backend.sendPlaceEvent(code, place.id, if (isInside) "arrive" else "leave")
                }
                // Arriving at a place marked as home tells the chat I'm safe.
                if (isInside && place.isHome) {
                    runCatching { backend.sendMessage(code, "🏠 Home safe") }
                }
            }
        }

        trackDistance(code, lat, lng)
        lastSpeed = speed
        updateDrivingStatus(speed)
        checkMeetups(code, lat, lng)
        runCatching { backend.sendLocation(lat, lng, accuracy, battery) }

        val now = System.currentTimeMillis()
        if (now - prefs.lastTrackUpload >= TRACK_INTERVAL_MS) {
            prefs.lastTrackUpload = now
            runCatching { backend.uploadTrackPoint(code, lat, lng) }
        }
    }

    // ------------------------------------------------------------ polling

    private suspend fun pollOnce() {
        val code = prefs.pairCode ?: return
        val me = backend.userId()
        val now = System.currentTimeMillis()
        val state = runCatching { backend.fetchPartner(code) }.getOrNull()
        val name = state?.partnerNickname?.takeIf { it.isNotBlank() } ?: "Your partner"

        // First run after pairing: start from now, so old history doesn't flood notifications.
        if (prefs.lastPingSeen == 0L) {
            prefs.lastPingSeen = now
            prefs.lastMessageSeen = now
            prefs.lastPlaceEventSeen = now
            prefs.lastSosSeen = now
            prefs.lastArrivalSeen = now
        }

        runCatching { places = backend.fetchPlaces(code) }

        runCatching {
            val pings = backend.fetchPings(code, prefs.lastPingSeen)
            pings.maxOfOrNull { it.createdAt }?.let { prefs.lastPingSeen = it }
            if (pings.any { it.senderId != me }) {
                Notifications.show(this, Notifications.ID_PINGS, "Thinking of you", "$name sent you a heart ♥")
            }
        }

        // Low battery: one alert when the partner reaches 15% or below, re-armed once they're above 25%.
        state?.partner?.battery?.takeIf { it >= 0 }?.let { level ->
            if (level <= LOW_BATTERY && !prefs.lowBatteryAlerted) {
                prefs.lowBatteryAlerted = true
                Notifications.show(this, Notifications.ID_BATTERY, "Low battery", "$name's phone is at $level%")
            } else if (level > RECOVERED_BATTERY) {
                prefs.lowBatteryAlerted = false
            }
        }

        // SOS: each new distress alert from my partner rings loudly.
        runCatching {
            val alerts = backend.fetchOpenSos(code).filter { it.senderId != me && it.createdAt > prefs.lastSosSeen }
            alerts.maxOfOrNull { it.createdAt }?.let { prefs.lastSosSeen = it }
            if (alerts.isNotEmpty()) {
                Notifications.show(
                    this,
                    Notifications.ID_SOS,
                    "🆘 SOS from $name",
                    "Open LoveTrack now to check on them.",
                    channel = Notifications.CHANNEL_SOS,
                    urgent = true,
                )
            }
        }

        runCatching {
            meetups = backend.fetchMeetups(code, now)
            val arrivals = backend.fetchArrivals(code, prefs.lastArrivalSeen)
            arrivals.maxOfOrNull { it.arrivedAt }?.let { prefs.lastArrivalSeen = it }
            arrivals.filter { it.userId != me }.forEach { a ->
                val title = meetups.firstOrNull { it.id == a.meetupId }?.name ?: "your meet-up"
                Notifications.show(
                    this,
                    Notifications.ID_MEETUP_BASE + (a.meetupId % 100).toInt(),
                    "Meet-up",
                    "$name arrived at $title",
                )
            }
        }

        runCatching {
            val messages = backend.fetchMessages(code, prefs.lastMessageSeen)
            messages.maxOfOrNull { it.createdAt }?.let { prefs.lastMessageSeen = it }
            val fromPartner = messages.filter { it.senderId != me }
            if (fromPartner.isNotEmpty()) {
                val last = fromPartner.last().body
                val text = if (fromPartner.size == 1) last else "${fromPartner.size} new messages: $last"
                Notifications.show(this, Notifications.ID_MESSAGES, name, text)
            }
        }

        runCatching {
            val events = backend.fetchPlaceEvents(code, prefs.lastPlaceEventSeen)
            events.maxOfOrNull { it.createdAt }?.let { prefs.lastPlaceEventSeen = it }
            events.filter { it.userId != me }.forEachIndexed { index, event ->
                val verb = if (event.kind == "arrive") "arrived at" else "left"
                Notifications.show(
                    this,
                    Notifications.ID_PLACES_BASE + index,
                    "Place update",
                    "$name $verb ${event.placeName}",
                )
            }
        }

        // Daily good-morning / good-night messages, sent into the chat once a day.
        runCatching { sendDailyCheckins(code, now) }

        state?.partner?.let { partner ->
            checkTogether(partner, name, now)
            checkNudge(partner, name, now)
        }

        // Route history: keep 24 hours of my own points, pruned about hourly.
        if (now - prefs.lastPrune > HOUR_MS) {
            runCatching { backend.pruneTrack(now - 24 * HOUR_MS) }
            prefs.lastPrune = now
        }
    }

    /** Sends the morning and night messages once each per day, within two hours of the chosen time. */
    private suspend fun sendDailyCheckins(code: String, now: Long) {
        val clock = LocalTime.now()
        val today = LocalDate.now().toString()
        val minute = clock.hour * 60 + clock.minute
        if (prefs.morningOn && prefs.lastMorningDay != today &&
            minute >= prefs.morningMinutes && minute < prefs.morningMinutes + 120
        ) {
            prefs.lastMorningDay = today
            runCatching { backend.sendMessage(code, "☀️ Good morning! Hope your day goes well.") }
        }
        if (prefs.nightOn && prefs.lastNightDay != today &&
            minute >= prefs.nightMinutes && minute < prefs.nightMinutes + 120
        ) {
            prefs.lastNightDay = today
            runCatching { backend.sendMessage(code, "🌙 Good night, sleep well. 💕") }
        }
    }

    /**
     * Local notice when we're within 200 m of each other and I'm walking pace for about a minute.
     * It only uses my own speed, so it can't tell whether the partner is walking too.
     */
    private fun checkTogether(partner: PartnerLocation, name: String, now: Long) {
        val myLat = lastLat ?: return
        val myLng = lastLng ?: return
        val close = distanceMeters(myLat, myLng, partner.lat, partner.lng) <= TOGETHER_M
        val walking = lastSpeed in WALK_MIN_MS..WALK_MAX_MS
        val fresh = now - partner.updatedAt <= 2 * 60_000L
        if (!(close && walking && fresh)) {
            walkStart = 0L
            walkNotified = false
            return
        }
        if (walkStart == 0L) walkStart = now
        if (!walkNotified && now - walkStart >= TOGETHER_MS) {
            walkNotified = true
            Notifications.show(this, Notifications.ID_WALK, "Walking together", "You and $name are out together 🚶")
        }
    }

    /** One gentle nudge when the partner's phone has been silent for an hour, between 9:00 and 20:00. */
    private fun checkNudge(partner: PartnerLocation, name: String, now: Long) {
        val hour = LocalTime.now().hour
        if (hour !in 9..19 || prefs.inQuietHours()) return
        if (now - partner.updatedAt < NUDGE_SILENCE_MS) return
        if (now - prefs.lastNudgeAt < NUDGE_COOLDOWN_MS) return
        prefs.lastNudgeAt = now
        Notifications.show(
            this,
            Notifications.ID_NUDGE,
            "Haven't heard from $name",
            "Their location hasn't updated in over an hour. Send a ping?",
        )
    }

    /** Adds the distance moved since the last fix to today's total (ignoring GPS jumps), uploaded about every 5 minutes. */
    private suspend fun trackDistance(code: String, lat: Double, lng: Double) {
        val today = LocalDate.now().toString()
        if (prefs.distanceDay != today) {
            prefs.distanceDay = today
            prefs.distanceToday = 0f
        }
        val prevLat = lastLat
        val prevLng = lastLng
        if (prevLat != null && prevLng != null) {
            val step = distanceMeters(prevLat, prevLng, lat, lng)
            if (step in 2.0..500.0) prefs.distanceToday += step.toFloat()
        }
        lastLat = lat
        lastLng = lng
        val now = System.currentTimeMillis()
        if (now - prefs.lastDistanceUpload >= DISTANCE_UPLOAD_MS) {
            prefs.lastDistanceUpload = now
            runCatching { backend.saveDailyDistance(code, today, prefs.distanceToday.toDouble()) }
        }
    }

    /** Marks me as arrived at each meet-up I'm within 100 m of. Once per meet-up. */
    private suspend fun checkMeetups(code: String, lat: Double, lng: Double) {
        for (m in meetups) {
            val key = m.id.toString()
            if (key in prefs.arrivedMeetupIds) continue
            if (distanceMeters(lat, lng, m.lat, m.lng) > MEETUP_ARRIVE_M) continue
            runCatching { backend.markArrival(code, m.id) }.onSuccess {
                prefs.arrivedMeetupIds = prefs.arrivedMeetupIds + key
            }
        }
    }

    // -------------------------------------------------------- notification

    private fun updateOngoingNotification() {
        getSystemService(NotificationManager::class.java)
            .notify(Notifications.ID_SERVICE, buildOngoingNotification())
    }

    private fun buildOngoingNotification(): Notification {
        val status = when {
            !prefs.sharing -> "Location sharing is off"
            prefs.inQuietHours() -> "Quiet hours: not sharing right now"
            else -> "Sharing your location with your partner"
        }
        return NotificationCompat.Builder(this, Notifications.CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("LoveTrack")
            .setContentText(status)
            .setContentIntent(Notifications.openAppIntent(this))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun batteryPercent(): Int =
        getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1

    companion object {
        private const val UPDATE_INTERVAL_MS = 15_000L
        private const val MIN_INTERVAL_MS = 10_000L
        private const val TRACK_INTERVAL_MS = 15_000L
        private const val POLL_INTERVAL_MS = 30_000L
        private const val HOUR_MS = 3_600_000L
        private const val DISTANCE_UPLOAD_MS = 5 * 60_000L
        private const val MEETUP_ARRIVE_M = 100.0
        /** About 22 km/h: faster than walking or running, so the phone is in a vehicle. */
        private const val DRIVING_SPEED_MS = 6f
        private const val DRIVING_FIXES_NEEDED = 3
        private const val DRIVING_REFRESH_MS = 30 * 60_000L
        private const val STOPPED_CLEAR_MS = 5 * 60_000L
        private const val TOGETHER_M = 200.0
        private const val TOGETHER_MS = 60_000L
        private const val WALK_MIN_MS = 0.5f
        private const val WALK_MAX_MS = 2.5f
        private const val NUDGE_SILENCE_MS = 60 * 60_000L
        private const val NUDGE_COOLDOWN_MS = 6 * HOUR_MS
        private const val LOW_BATTERY = 15
        private const val RECOVERED_BATTERY = 25

        /** Starts the service if needed and re-syncs location with the current settings. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LocationService::class.java))
        }

        /** Stops sharing and alerts, used on sign-out or account deletion. */
        fun stop(context: Context) {
            context.stopService(Intent(context, LocationService::class.java))
        }
    }
}
