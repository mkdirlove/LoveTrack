package com.lovetrack.app

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationServices
import com.lovetrack.app.Chime
import com.lovetrack.app.data.AppPrefs
import com.lovetrack.app.data.ChatMessage
import com.lovetrack.app.data.MyLocation
import com.lovetrack.app.data.Meetup
import com.lovetrack.app.data.Moment
import com.lovetrack.app.data.Recap
import com.lovetrack.app.data.PairDates
import com.lovetrack.app.data.Place
import com.lovetrack.app.data.SosAlert
import com.lovetrack.app.data.optStr
import com.lovetrack.app.data.PartnerLocation
import com.lovetrack.app.data.CheckinSettings
import com.lovetrack.app.data.RealtimeClient
import com.lovetrack.app.data.SupabaseClient
import com.lovetrack.app.data.TrackPoint
import com.lovetrack.app.data.distanceMeters
import com.lovetrack.app.data.formatDistance
import com.lovetrack.app.data.isoToMillis
import com.lovetrack.app.data.AccountInfo
import com.lovetrack.app.service.LocationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    private val backend = SupabaseClient(prefs)
    private val fused = LocationServices.getFusedLocationProviderClient(app)

    /** Background work (network, realtime socket). UI state is updated on the main thread. */
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var realtime: RealtimeClient? = null

    private var pollJob: Job? = null
    private var chatJob: Job? = null
    private var lastMessageTs = 0L
    private val pullMutex = Mutex()

    /** My Supabase user id, used to tell my messages and pings from my partner's. */
    val myId: String? get() = prefs.userId

    /** My latest position, kept so the distance can update as the partner moves. */
    private var myLocation: MyLocation? = null

    private val _pairCode = MutableStateFlow(prefs.pairCode)
    /** True only for a signed-in account. Guests and new phones see the sign-in screen. */
    private val _signedIn = MutableStateFlow(prefs.signedIn)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()
    val pairCode: StateFlow<String?> = _pairCode.asStateFlow()

    private val _partner = MutableStateFlow<PartnerLocation?>(null)
    val partner: StateFlow<PartnerLocation?> = _partner.asStateFlow()

    private val _myNickname = MutableStateFlow<String?>(null)
    val myNickname: StateFlow<String?> = _myNickname.asStateFlow()

    private val _partnerNickname = MutableStateFlow<String?>(null)
    val partnerNickname: StateFlow<String?> = _partnerNickname.asStateFlow()

    private val _distance = MutableStateFlow<String?>(null)
    val distance: StateFlow<String?> = _distance.asStateFlow()

    private val _memberCount = MutableStateFlow(0)
    val memberCount: StateFlow<Int> = _memberCount.asStateFlow()

    private val _sharing = MutableStateFlow(prefs.sharing)
    val sharing: StateFlow<Boolean> = _sharing.asStateFlow()

    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    private val _routeOn = MutableStateFlow(true)
    val routeOn: StateFlow<Boolean> = _routeOn.asStateFlow()

    private val _route = MutableStateFlow<List<TrackPoint>>(emptyList())
    val route: StateFlow<List<TrackPoint>> = _route.asStateFlow()

    private val _places = MutableStateFlow<List<Place>>(emptyList())
    val places: StateFlow<List<Place>> = _places.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _quietStart = MutableStateFlow(prefs.quietStartHour)
    val quietStart: StateFlow<Int> = _quietStart.asStateFlow()

    private val _quietEnd = MutableStateFlow(prefs.quietEndHour)
    val quietEnd: StateFlow<Int> = _quietEnd.asStateFlow()

    /** Goes up by one each time a heart should pop up, from my ping or my partner's. */
    private val _heartTick = MutableStateFlow(0)
    val heartTick: StateFlow<Int> = _heartTick.asStateFlow()

    private val _checkins = MutableStateFlow(
        CheckinSettings(prefs.morningOn, prefs.morningMinutes, prefs.nightOn, prefs.nightMinutes),
    )
    val checkins: StateFlow<CheckinSettings> = _checkins.asStateFlow()

    private val _myMood = MutableStateFlow<String?>(null)
    val myMood: StateFlow<String?> = _myMood.asStateFlow()
    private val _partnerMood = MutableStateFlow<String?>(null)
    val partnerMood: StateFlow<String?> = _partnerMood.asStateFlow()

    private val _pairDates = MutableStateFlow(PairDates(null, null))
    val pairDates: StateFlow<PairDates> = _pairDates.asStateFlow()

    /** Open SOS alerts from my partner that aren't resolved yet. */
    private val _sosAlerts = MutableStateFlow<List<SosAlert>>(emptyList())
    val sosAlerts: StateFlow<List<SosAlert>> = _sosAlerts.asStateFlow()

    private val _moments = MutableStateFlow<List<Moment>>(emptyList())
    val moments: StateFlow<List<Moment>> = _moments.asStateFlow()

    /** Straight-line distance to my partner in metres, used for the on-my-way ETA. */
    private val _partnerDistanceM = MutableStateFlow<Double?>(null)
    val partnerDistanceM: StateFlow<Double?> = _partnerDistanceM.asStateFlow()

    private val _meetups = MutableStateFlow<List<Meetup>>(emptyList())
    val meetups: StateFlow<List<Meetup>> = _meetups.asStateFlow()

    /** Meet-up ids my partner has already reached. */
    private val _partnerArrivedIds = MutableStateFlow<Set<Long>>(emptySet())
    val partnerArrivedIds: StateFlow<Set<Long>> = _partnerArrivedIds.asStateFlow()

    private val _recap = MutableStateFlow<Recap?>(null)
    val recap: StateFlow<Recap?> = _recap.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        if (!prefs.signedIn) {
            // Not signed in: no background sharing or polling until the user logs in.
            LocationService.stop(getApplication())
        } else if (prefs.pairCode != null) {
            startPolling()
        }
    }

    override fun onCleared() {
        realtime?.stop()
        ioScope.cancel()
        super.onCleared()
    }

    // ------------------------------------------------------------ accounts

    private val _account = MutableStateFlow<AccountInfo?>(null)
    val account: StateFlow<AccountInfo?> = _account.asStateFlow()

    private val _authMessage = MutableStateFlow<String?>(null)
    val authMessage: StateFlow<String?> = _authMessage.asStateFlow()

    fun refreshAccount() = runAction {
        if (!_signedIn.value) return@runAction
        _account.value = backend.account()
    }

    fun register(email: String, password: String) = runAction {
        val needsConfirmation = backend.register(email, password)
        if (needsConfirmation) {
            _authMessage.value = "Account created. Check $email for a confirmation link, then sign in."
            return@runAction
        }
        _signedIn.value = true
        _account.value = backend.account()
        _pairCode.value = prefs.pairCode
        _authMessage.value = null
        if (prefs.pairCode != null) {
            startPolling()
            LocationService.start(getApplication())
        }
    }

    fun signIn(email: String, password: String) = runAction {
        val code = backend.signIn(email, password)
        _pairCode.value = code
        _signedIn.value = true
        _account.value = backend.account()
        _authMessage.value = null
        if (code != null) {
            startPolling()
            LocationService.start(getApplication())
        }
    }

    fun signOut() = runAction {
        stopSessionJobs()
        backend.signOut()
        resetToSignedOut()
        _authMessage.value = "Signed out."
    }

    fun deleteAccount() = runAction {
        stopSessionJobs()
        backend.deleteAccount()
        resetToSignedOut()
        _authMessage.value = "Your account and its data were deleted."
    }

    fun clearAuthMessage() {
        _authMessage.value = null
    }

    private fun resetToSignedOut() {
        _pairCode.value = null
        _account.value = null
        _signedIn.value = false
    }

    /** Stops the background polling and the location service before the session changes. */
    private fun stopSessionJobs() {
        pollJob?.cancel()
        chatJob?.cancel()
        realtime?.stop()
        realtime = null
        LocationService.stop(getApplication())
    }

    // ------------------------------------------------------------ pairing

    fun createPair() = runAction {
        _pairCode.value = backend.createPair()
        startPolling()
        LocationService.start(getApplication())
    }

    fun joinPair(code: String) = runAction {
        _pairCode.value = backend.joinPair(code)
        startPolling()
        LocationService.start(getApplication())
    }

    // ------------------------------------------------------------ settings

    fun setSharing(on: Boolean) {
        prefs.sharing = on
        _sharing.value = on
        LocationService.start(getApplication())
    }

    fun setQuietHours(start: Int, end: Int) {
        prefs.quietStartHour = start
        prefs.quietEndHour = end
        _quietStart.value = start
        _quietEnd.value = end
        LocationService.start(getApplication())
    }

    fun setNickname(name: String) = runAction {
        val clean = name.trim().take(MAX_NICKNAME)
        backend.setNickname(clean)
        _myNickname.value = clean.ifEmpty { null }
    }

    fun setRouteOn(on: Boolean) {
        _routeOn.value = on
        if (!on) _route.value = emptyList()
    }

    // ------------------------------------------------------------ actions

    fun sendPing() = runAction {
        backend.sendPing(requireCode())
        celebrate(sound = true)
    }

    fun sendMessage(text: String) = runAction {
        val code = requireCode()
        backend.sendMessage(code, text)
        pullMessages(code)
    }

    fun addPlace(name: String, hideLocation: Boolean, isHome: Boolean) = runAction {
        val code = requireCode()
        val spot = currentSpot()
        backend.addPlace(code, name, spot.latitude, spot.longitude, PLACE_RADIUS_M, hideLocation, isHome)
        _places.value = backend.fetchPlaces(code)
    }

    fun deletePlace(id: Long) = runAction {
        val code = requireCode()
        backend.deletePlace(id)
        _places.value = backend.fetchPlaces(code)
    }

    /** The chat screen polls only while it's visible, and marks messages as seen. */
    fun setChatVisible(visible: Boolean) {
        if (visible) {
            if (chatJob != null) return
            chatJob = viewModelScope.launch {
                while (isActive) {
                    runCatching { pullMessages(requireCode()) }
                    delay(CHAT_POLL_MS)
                }
            }
        } else {
            chatJob?.cancel()
            chatJob = null
        }
    }

    // ------------------------------------------------- polling and realtime

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                val code = prefs.pairCode
                if (code != null) {
                    try {
                        refreshOnce(code)
                        _offline.value = false
                    } catch (e: Exception) {
                        // Keep the last known state on screen and flag the connection.
                        _offline.value = true
                    }
                }
                delay(POLL_MS)
            }
        }
        startRealtime()
    }

    /** Pushes partner location and route points as they're written. Polling covers any gaps. */
    private fun startRealtime() {
        val code = prefs.pairCode ?: return
        realtime?.stop()
        realtime = RealtimeClient(
            scope = ioScope,
            projectUrl = backend.projectUrl,
            anonKey = backend.publicKey,
            pairCode = code,
            tokenProvider = { backend.accessToken() },
            onMemberChange = { record -> viewModelScope.launch { applyMemberChange(record) } },
            onTrackInsert = { record -> viewModelScope.launch { applyTrackInsert(record) } },
            onPingInsert = { record -> viewModelScope.launch { applyPingInsert(record) } },
        ).also { it.start() }
    }

    /** Polling fallback: partner, my position, places, and any route points missed by realtime. */
    private suspend fun refreshOnce(code: String) {
        val state = backend.fetchPartner(code)
        _memberCount.value = state.memberCount
        _partner.value = state.partner
        myLocation = state.me
        _myNickname.value = state.myNickname
        _partnerNickname.value = state.partnerNickname
        updateDistance()

        _places.value = backend.fetchPlaces(code)
        _pairDates.value = backend.fetchPairDates(code)
        val me = prefs.userId
        runCatching {
            val todays = backend.fetchMoods(code, java.time.LocalDate.now().toString())
            _myMood.value = todays.firstOrNull { it.userId == me }?.mood
            _partnerMood.value = todays.firstOrNull { it.userId != me }?.mood
        }
        _sosAlerts.value = backend.fetchOpenSos(code).filter { it.senderId != me }
        _moments.value = backend.fetchMoments(code)
        val nowMs = System.currentTimeMillis()
        _meetups.value = backend.fetchMeetups(code, nowMs)
        _partnerArrivedIds.value = backend.fetchArrivals(code, nowMs - 2 * 3_600_000L)
            .filter { it.userId != me }
            .map { it.meetupId }
            .toSet()

        if (_routeOn.value) {
            val now = System.currentTimeMillis()
            val since = _route.value.maxOfOrNull { it.recordedAt } ?: (now - ROUTE_WINDOW_MS)
            appendTrail(backend.fetchTrack(code, since))
        }
    }

    private fun applyMemberChange(record: JSONObject) {
        val nickname = record.optStr("nickname")
        if (record.optString("user_id") == prefs.userId) {
            _myNickname.value = nickname
        } else {
            _partnerNickname.value = nickname
        }
        if (record.isNull("lat") || record.isNull("lng")) return
        val lat = record.getDouble("lat")
        val lng = record.getDouble("lng")
        if (record.optString("user_id") == prefs.userId) {
            myLocation = MyLocation(lat, lng)
        } else {
            _partner.value = PartnerLocation(
                lat = lat,
                lng = lng,
                accuracy = record.optDouble("accuracy", 0.0).toFloat(),
                battery = if (record.isNull("battery")) -1 else record.getInt("battery"),
                updatedAt = if (record.isNull("updated_at")) System.currentTimeMillis()
                else isoToMillis(record.getString("updated_at")),
                status = record.optStr("status"),
                statusAt = if (record.isNull("status_at")) 0L else isoToMillis(record.getString("status_at")),
            )
        }
        updateDistance()
    }

    private fun applyTrackInsert(record: JSONObject) {
        if (!_routeOn.value || record.optString("user_id") == prefs.userId) return
        appendTrail(
            listOf(
                TrackPoint(
                    userId = record.getString("user_id"),
                    lat = record.getDouble("lat"),
                    lng = record.getDouble("lng"),
                    recordedAt = isoToMillis(record.getString("recorded_at")),
                ),
            ),
        )
    }

    /** Partner sent a heart while the app is open: show the pop-up and chime. */
    private fun applyPingInsert(record: JSONObject) {
        if (record.optString("sender_id") == prefs.userId) return
        celebrate(sound = true)
    }

    private fun celebrate(sound: Boolean) {
        _heartTick.value = _heartTick.value + 1
        if (sound) Chime.play()
    }

    /** Adds points, drops anything older than the trail window, and keeps the list in time order. */
    private fun appendTrail(points: List<TrackPoint>) {
        if (points.isEmpty()) return
        val cutoff = System.currentTimeMillis() - ROUTE_WINDOW_MS
        _route.value = (_route.value + points)
            .filter { it.recordedAt >= cutoff }
            .distinctBy { "${it.userId}:${it.recordedAt}" }
            .sortedBy { it.recordedAt }
    }

    private fun updateDistance() {
        val me = myLocation
        val theirs = _partner.value
        val meters = if (me != null && theirs != null) {
            distanceMeters(me.lat, me.lng, theirs.lat, theirs.lng)
        } else {
            null
        }
        _partnerDistanceM.value = meters
        _distance.value = meters?.let { formatDistance(it) }
    }

    /** Loads new messages and records the newest as seen, so notifications stay quiet. */
    private suspend fun pullMessages(code: String) {
        // The mutex stops the chat poll and a send from both appending the same message.
        pullMutex.withLock {
            val since = if (lastMessageTs == 0L) null else lastMessageTs
            val fresh = backend.fetchMessages(code, since)
            if (fresh.isEmpty()) return
            _messages.value = if (since == null) {
                fresh
            } else {
                (_messages.value + fresh).distinctBy { it.id }.takeLast(MAX_MESSAGES)
            }
            lastMessageTs = fresh.maxOf { it.createdAt }
            prefs.lastMessageSeen = lastMessageTs
        }
    }

    // ------------------------------------------------- status, SOS, moments, dates

    /** "walking", "driving", "late", or null to clear my status. */
    fun setStatus(status: String?) = runAction {
        // A status chosen by hand overrides automatic driving detection.
        prefs.autoDriving = false
        backend.setStatus(status)
    }

    fun setCheckins(morningOn: Boolean, morningHour: Int, nightOn: Boolean, nightHour: Int) {
        prefs.morningOn = morningOn
        prefs.morningMinutes = morningHour * 60
        prefs.nightOn = nightOn
        prefs.nightMinutes = nightHour * 60
        _checkins.value = CheckinSettings(morningOn, morningHour * 60, nightOn, nightHour * 60)
        LocationService.start(getApplication())
    }

    fun setMood(mood: String) = runAction {
        val code = requireCode()
        val today = java.time.LocalDate.now().toString()
        backend.setMood(code, today, mood)
        _myMood.value = mood
    }

    fun setPairDates(togetherSince: String?, anniversary: String?) = runAction {
        val code = requireCode()
        backend.setPairDates(code, togetherSince, anniversary)
        _pairDates.value = backend.fetchPairDates(code)
    }

    /** Sends an SOS with my position when I have a fix. The partner gets it on their next poll. */
    fun sendSos() = runAction {
        val code = requireCode()
        val spot = runCatching { currentSpot() }.getOrNull()
        backend.sendSos(code, spot?.latitude, spot?.longitude)
    }

    fun resolveSos(id: Long) = runAction {
        backend.resolveSos(id)
        _sosAlerts.value = _sosAlerts.value.filter { it.id != id }
    }

    fun addMoment(jpeg: ByteArray, caption: String?) = runAction {
        val code = requireCode()
        val spot = runCatching { currentSpot() }.getOrNull()
        backend.uploadMoment(code, jpeg, caption, spot?.latitude, spot?.longitude)
        _moments.value = backend.fetchMoments(code)
    }

    /** Deletes one of my own moments and drops it from the list straight away. */
    fun deleteMoment(moment: Moment) = runAction {
        backend.deleteMoment(moment)
        _moments.value = _moments.value.filter { it.id != moment.id }
    }

    /** Photo bytes for display. The caller decodes them. */
    suspend fun momentBytes(storagePath: String): ByteArray = backend.downloadMoment(storagePath)

    // ------------------------------------------------------ chat media

    /** Sends a photo, video or voice note that the UI has already written to a file. */
    fun sendMedia(file: File, kind: String, contentType: String, ext: String, caption: String?, durationMs: Int?) =
        runAction {
            val code = requireCode()
            backend.sendMediaMessage(code, kind, file, contentType, ext, caption, durationMs)
            pullMessages(code)
            file.delete()
        }

    /** A chat photo, video or voice note on disk. Downloaded once, then reused from the cache. */
    suspend fun chatMediaFile(path: String): File = withContext(Dispatchers.IO) {
        val dir = File(getApplication<Application>().cacheDir, "chat-media").apply { mkdirs() }
        val target = File(dir, path.replace('/', '_'))
        if (!target.exists()) target.writeBytes(backend.downloadObject("chat-media", path))
        target
    }

    // ------------------------------------------------------- meet-ups and recap

    /** A meet-up at my current spot, [minutesFromNow] minutes from now. */
    fun createMeetup(name: String, minutesFromNow: Int) = runAction {
        val code = requireCode()
        val spot = currentSpot()
        val now = System.currentTimeMillis()
        backend.createMeetup(code, name, spot.latitude, spot.longitude, now + minutesFromNow * 60_000L)
        _meetups.value = backend.fetchMeetups(code, now)
    }

    fun deleteMeetup(id: Long) = runAction {
        val code = requireCode()
        backend.deleteMeetup(id)
        _meetups.value = backend.fetchMeetups(code, System.currentTimeMillis())
    }

    /** Totals for the last seven days. */
    fun loadRecap() = runAction {
        val code = requireCode()
        val weekAgo = System.currentTimeMillis() - 7 * 86_400_000L
        _recap.value = Recap(
            distanceM = backend.fetchDistanceSince(code, LocalDate.now().minusDays(6).toString()),
            hearts = backend.countSince("pings", code, null, weekAgo),
            messages = backend.countSince("messages", code, null, weekAgo),
            placeVisits = backend.countSince("place_events", code, "kind=eq.arrive", weekAgo),
            moments = backend.countSince("moments", code, null, weekAgo),
        )
    }

    // ------------------------------------------------------------ helpers

    private fun requireCode(): String =
        prefs.pairCode ?: throw IllegalStateException("Not paired yet")

    /** My most recent GPS fix, used as the position for a new place. */
    private suspend fun currentSpot(): Location = suspendCancellableCoroutine { cont ->
        fused.lastLocation
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    cont.resume(loc)
                } else {
                    cont.resumeWithException(
                        IllegalStateException("No GPS fix yet. Turn on sharing, wait a moment, then try again.")
                    )
                }
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            try {
                block()
            } catch (e: Exception) {
                _error.value = e.message ?: "Something went wrong"
            } finally {
                _busy.value = false
            }
        }
    }

    private companion object {
        const val POLL_MS = 10_000L
        const val CHAT_POLL_MS = 4_000L
        const val ROUTE_WINDOW_MS = 12 * 3_600_000L
        const val PLACE_RADIUS_M = 150
        const val MAX_MESSAGES = 200
        const val MAX_NICKNAME = 24
    }
}
