package com.lovetrack.app.data

import com.lovetrack.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.io.File
import java.time.OffsetDateTime
import java.util.UUID

class ApiException(message: String) : Exception(message)

/** The account this phone is signed in as. */
data class AccountInfo(val email: String?, val isGuest: Boolean)

/**
 * Talks to Supabase over plain HTTPS (REST, RPC and Auth). No SDK needed.
 * Each phone signs in anonymously once and keeps its session in [AppPrefs].
 */
class SupabaseClient(private val prefs: AppPrefs) {

    private val base = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY
    private val sessionLock = Mutex()

    init {
        check(base.isNotEmpty() && anonKey.isNotEmpty()) {
            "SUPABASE_URL and SUPABASE_ANON_KEY must be set in local.properties"
        }
    }

    suspend fun userId(): String = ensureSession().userId

    /** Current access token, used to authorise the Realtime connection. */
    suspend fun accessToken(): String = ensureSession().accessToken

    val projectUrl: String get() = base
    val publicKey: String get() = anonKey

    // ------------------------------------------------------------ accounts

    /** Who this phone is signed in as. Guests have no email. */
    suspend fun account(): AccountInfo = withContext(Dispatchers.IO) {
        val json = JSONObject(request("GET", "/auth/v1/user", null, auth = true))
        AccountInfo(email = json.optStr("email"), isGuest = json.optBoolean("is_anonymous", false))
    }

    /**
     * Creates an email account. A guest on this phone is upgraded in place, so its pair stays.
     * Otherwise a new account is made. Returns true when the email must be confirmed first.
     */
    suspend fun register(email: String, password: String): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password)
        val isGuest = prefs.userId != null && prefs.accountEmail == null
        val needsConfirmation = if (isGuest) {
            val json = JSONObject(request("PUT", "/auth/v1/user", body.toString(), auth = true))
            json.optStr("email_confirmed_at") == null
        } else {
            val json = postJson("/auth/v1/signup", body, auth = false)
            if (json.optString("access_token").isNotEmpty()) {
                sessionLock.withLock { storeSession(json) }
                false
            } else {
                true
            }
        }
        if (!needsConfirmation) {
            prefs.accountEmail = email
            prefs.signedIn = true
        }
        needsConfirmation
    }

    /**
     * Replaces this phone's guest session with the account's. The account keeps its
     * user id, so its pair comes back too.
     */
    suspend fun signIn(email: String, password: String): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password)
        val json = postJson("/auth/v1/token?grant_type=password", body, auth = false)
        sessionLock.withLock { storeSession(json) }
        prefs.accountEmail = email
        prefs.signedIn = true
        val code = fetchMyPairCode()
        prefs.pairCode = code
        code
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        runCatching { request("POST", "/auth/v1/logout", "{}", auth = true) }
        prefs.clearAccount()
    }

    /** Deletes the account and all of its data on the server, then clears this phone. */
    suspend fun deleteAccount() = withContext(Dispatchers.IO) {
        rpc("delete_my_account", JSONObject())
        prefs.clearAccount()
    }

    private suspend fun fetchMyPairCode(): String? {
        val uid = userId()
        val rows = JSONArray(request("GET", "/rest/v1/members?user_id=eq.${enc(uid)}&select=pair_code", null, auth = true))
        return rows.optJSONObject(0)?.optStr("pair_code")
    }

    // ------------------------------------------------------------ pairing

    suspend fun createPair(): String = withContext(Dispatchers.IO) {
        val code = rpc("create_pair", JSONObject()).trim().removeSurrounding("\"")
        prefs.pairCode = code
        code
    }

    suspend fun joinPair(code: String): String = withContext(Dispatchers.IO) {
        val clean = code.trim().uppercase()
        val result = rpc("join_pair", JSONObject().put("p_code", clean)).trim().removeSurrounding("\"")
        prefs.pairCode = result
        result
    }

    // ----------------------------------------------------------- location

    suspend fun sendLocation(lat: Double, lng: Double, accuracy: Float, battery: Int) = withContext(Dispatchers.IO) {
        val uid = userId()
        val body = JSONObject()
            .put("lat", lat)
            .put("lng", lng)
            .put("accuracy", accuracy.toDouble())
            .put("battery", battery)
            .put("updated_at", OffsetDateTime.now().toString())
        request(
            method = "PATCH",
            path = "/rest/v1/members?user_id=eq.${enc(uid)}",
            body = body.toString(),
            auth = true,
            prefer = "return=minimal",
        )
        Unit
    }

    /** Partner's latest location plus my own, and how many people are in the pair. */
    suspend fun fetchPartner(pairCode: String): PartnerState = withContext(Dispatchers.IO) {
        val me = userId()
        val path = "/rest/v1/members?select=user_id,nickname,lat,lng,accuracy,battery,updated_at,status,status_at" +
            "&pair_code=eq.${enc(pairCode)}"
        val rows = JSONArray(request("GET", path, null, auth = true))

        var partner: PartnerLocation? = null
        var mine: MyLocation? = null
        var myNickname: String? = null
        var partnerNickname: String? = null
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val hasFix = !row.isNull("lat") && !row.isNull("lng")
            val nickname = row.optStr("nickname")
            if (row.getString("user_id") == me) {
                myNickname = nickname
                if (hasFix) mine = MyLocation(row.getDouble("lat"), row.getDouble("lng"))
            } else {
                partnerNickname = nickname
            }
            if (row.getString("user_id") != me && hasFix) {
                partner = PartnerLocation(
                    lat = row.getDouble("lat"),
                    lng = row.getDouble("lng"),
                    accuracy = row.optDouble("accuracy", 0.0).toFloat(),
                    battery = if (row.isNull("battery")) -1 else row.getInt("battery"),
                    updatedAt = if (row.isNull("updated_at")) 0L else parseTs(row.getString("updated_at")),
                    status = row.optStr("status"),
                    statusAt = if (row.isNull("status_at")) 0L else parseTs(row.getString("status_at")),
                )
            }
        }
        PartnerState(
            memberCount = rows.length(),
            partner = partner,
            me = mine,
            myNickname = myNickname,
            partnerNickname = partnerNickname,
        )
    }

    /** Sets my nickname (1-24 characters). Shown to my partner everywhere in the app. */
    suspend fun setNickname(name: String) = withContext(Dispatchers.IO) {
        val uid = userId()
        request(
            method = "PATCH",
            path = "/rest/v1/members?user_id=eq.${enc(uid)}",
            body = JSONObject().put("nickname", name).toString(),
            auth = true,
            prefer = "return=minimal",
        )
        Unit
    }

    /** One route point per minute while sharing. Only the partner's points are returned. */
    suspend fun uploadTrackPoint(pairCode: String, lat: Double, lng: Double) = withContext(Dispatchers.IO) {
        val uid = userId()
        insert(
            "track_points",
            JSONObject().put("pair_code", pairCode).put("user_id", uid).put("lat", lat).put("lng", lng),
        )
    }

    /**
     * My partner's route points since [sinceMs], oldest first. Pages through the results,
     * so long windows load in full.
     */
    suspend fun fetchTrack(pairCode: String, sinceMs: Long): List<TrackPoint> = withContext(Dispatchers.IO) {
        val me = userId()
        val pageSize = 1000
        val out = mutableListOf<TrackPoint>()
        var cursor = sinceMs
        while (true) {
            val path = "/rest/v1/track_points?select=user_id,lat,lng,recorded_at" +
                "&pair_code=eq.${enc(pairCode)}&user_id=neq.${enc(me)}" +
                "&recorded_at=gt.${ts(cursor)}&order=recorded_at.asc&limit=$pageSize"
            val rows = JSONArray(request("GET", path, null, auth = true))
            for (i in 0 until rows.length()) {
                val r = rows.getJSONObject(i)
                out += TrackPoint(
                    userId = r.getString("user_id"),
                    lat = r.getDouble("lat"),
                    lng = r.getDouble("lng"),
                    recordedAt = parseTs(r.getString("recorded_at")),
                )
            }
            if (rows.length() < pageSize || out.isEmpty()) break
            val next = out.last().recordedAt
            if (next <= cursor) break // guard against a page that doesn't advance
            cursor = next
        }
        out
    }

    /** Deletes my own route points older than [olderThanMs]. */
    suspend fun pruneTrack(olderThanMs: Long) = withContext(Dispatchers.IO) {
        val uid = userId()
        request(
            method = "DELETE",
            path = "/rest/v1/track_points?user_id=eq.${enc(uid)}&recorded_at=lt.${ts(olderThanMs)}",
            body = null,
            auth = true,
            prefer = "return=minimal",
        )
        Unit
    }

    // ------------------------------------------------------------- places

    suspend fun fetchPlaces(pairCode: String): List<Place> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/places?select=id,created_by,name,lat,lng,radius_m,hide_location,is_home" +
            "&pair_code=eq.${enc(pairCode)}&order=created_at.asc"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            Place(
                id = r.getLong("id"),
                createdBy = r.getString("created_by"),
                name = r.getString("name"),
                lat = r.getDouble("lat"),
                lng = r.getDouble("lng"),
                radiusM = r.getInt("radius_m"),
                hideLocation = r.getBoolean("hide_location"),
                isHome = r.optBoolean("is_home", false),
            )
        }
    }

    suspend fun addPlace(
        pairCode: String,
        name: String,
        lat: Double,
        lng: Double,
        radiusM: Int,
        hideLocation: Boolean,
        isHome: Boolean,
    ) = withContext(Dispatchers.IO) {
        val uid = userId()
        insert(
            "places",
            JSONObject()
                .put("pair_code", pairCode)
                .put("created_by", uid)
                .put("name", name)
                .put("lat", lat)
                .put("lng", lng)
                .put("radius_m", radiusM)
                .put("hide_location", hideLocation)
                .put("is_home", isHome),
        )
    }

    suspend fun deletePlace(id: Long) = withContext(Dispatchers.IO) {
        request("DELETE", "/rest/v1/places?id=eq.$id", null, auth = true, prefer = "return=minimal")
        Unit
    }

    suspend fun sendPlaceEvent(pairCode: String, placeId: Long, kind: String) = withContext(Dispatchers.IO) {
        val uid = userId()
        insert(
            "place_events",
            JSONObject()
                .put("pair_code", pairCode)
                .put("user_id", uid)
                .put("place_id", placeId)
                .put("kind", kind),
        )
    }

    suspend fun fetchPlaceEvents(pairCode: String, sinceMs: Long): List<PlaceEvent> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/place_events?select=id,user_id,kind,created_at,places(name)" +
            "&pair_code=eq.${enc(pairCode)}&created_at=gt.${ts(sinceMs)}&order=created_at.asc&limit=200"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            PlaceEvent(
                id = r.getLong("id"),
                userId = r.getString("user_id"),
                placeName = r.optJSONObject("places")?.optString("name", "a place") ?: "a place",
                kind = r.getString("kind"),
                createdAt = parseTs(r.getString("created_at")),
            )
        }
    }

    // ------------------------------------------------------- pings & chat

    suspend fun sendPing(pairCode: String) = withContext(Dispatchers.IO) {
        val uid = userId()
        insert("pings", JSONObject().put("pair_code", pairCode).put("sender_id", uid))
    }

    suspend fun fetchPings(pairCode: String, sinceMs: Long): List<Ping> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/pings?select=id,sender_id,created_at&pair_code=eq.${enc(pairCode)}" +
            "&created_at=gt.${ts(sinceMs)}&order=created_at.asc&limit=100"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            Ping(r.getLong("id"), r.getString("sender_id"), parseTs(r.getString("created_at")))
        }
    }

    suspend fun sendMessage(pairCode: String, body: String) = withContext(Dispatchers.IO) {
        val uid = userId()
        insert(
            "messages",
            JSONObject().put("pair_code", pairCode).put("sender_id", uid).put("body", body),
        )
    }

    /**
     * With [sinceMs] null, returns the latest 50 messages, oldest first.
     * Otherwise returns messages newer than [sinceMs], oldest first.
     */
    suspend fun fetchMessages(pairCode: String, sinceMs: Long?): List<ChatMessage> = withContext(Dispatchers.IO) {
        val head = "/rest/v1/messages?select=id,sender_id,body,created_at,kind,media_path,duration_ms&pair_code=eq.${enc(pairCode)}"
        val path = if (sinceMs == null) {
            "$head&order=created_at.desc&limit=50"
        } else {
            "$head&created_at=gt.${ts(sinceMs)}&order=created_at.asc&limit=200"
        }
        val rows = JSONArray(request("GET", path, null, auth = true))
        val list = List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            ChatMessage(
                id = r.getLong("id"),
                senderId = r.getString("sender_id"),
                body = r.getString("body"),
                createdAt = parseTs(r.getString("created_at")),
                kind = r.optString("kind", "text"),
                mediaPath = r.optStr("media_path"),
                durationMs = if (r.isNull("duration_ms")) null else r.getInt("duration_ms"),
            )
        }
        if (sinceMs == null) list.reversed() else list
    }

    // ------------------------------------------------- status and dates

    /** "walking", "driving", "late", or null to clear. Stamped with the time it was set. */
    suspend fun setStatus(status: String?) = withContext(Dispatchers.IO) {
        val uid = userId()
        val body = JSONObject()
            .put("status", status ?: JSONObject.NULL)
            .put("status_at", if (status == null) JSONObject.NULL else OffsetDateTime.now().toString())
        request(
            method = "PATCH",
            path = "/rest/v1/members?user_id=eq.${enc(uid)}",
            body = body.toString(),
            auth = true,
            prefer = "return=minimal",
        )
        Unit
    }

    suspend fun fetchPairDates(pairCode: String): PairDates = withContext(Dispatchers.IO) {
        val path = "/rest/v1/pairs?select=together_since,anniversary&code=eq.${enc(pairCode)}"
        val rows = JSONArray(request("GET", path, null, auth = true))
        if (rows.length() == 0) return@withContext PairDates(null, null)
        val r = rows.getJSONObject(0)
        PairDates(togetherSince = r.optStr("together_since"), anniversary = r.optStr("anniversary"))
    }

    suspend fun setPairDates(pairCode: String, togetherSince: String?, anniversary: String?) = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("together_since", togetherSince ?: JSONObject.NULL)
            .put("anniversary", anniversary ?: JSONObject.NULL)
        request(
            method = "PATCH",
            path = "/rest/v1/pairs?code=eq.${enc(pairCode)}",
            body = body.toString(),
            auth = true,
            prefer = "return=minimal",
        )
        Unit
    }

    // ------------------------------------------------------------------ SOS

    suspend fun sendSos(pairCode: String, lat: Double?, lng: Double?) = withContext(Dispatchers.IO) {
        val uid = userId()
        insert(
            "sos_alerts",
            JSONObject()
                .put("pair_code", pairCode)
                .put("sender_id", uid)
                .put("lat", lat ?: JSONObject.NULL)
                .put("lng", lng ?: JSONObject.NULL),
        )
    }

    /** Unresolved SOS alerts for this pair, newest first. */
    suspend fun fetchOpenSos(pairCode: String): List<SosAlert> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/sos_alerts?select=id,sender_id,lat,lng,created_at" +
            "&pair_code=eq.${enc(pairCode)}&resolved=eq.false&order=created_at.desc&limit=10"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            SosAlert(
                id = r.getLong("id"),
                senderId = r.getString("sender_id"),
                lat = r.optDoubleOrNull("lat"),
                lng = r.optDoubleOrNull("lng"),
                createdAt = parseTs(r.getString("created_at")),
            )
        }
    }

    suspend fun resolveSos(id: Long) = withContext(Dispatchers.IO) {
        request(
            method = "PATCH",
            path = "/rest/v1/sos_alerts?id=eq.$id",
            body = JSONObject().put("resolved", true).toString(),
            auth = true,
            prefer = "return=minimal",
        )
        Unit
    }

    // -------------------------------------------------------- shared moments

    /** Uploads a JPEG into the private bucket, then records it in the moments table. */
    suspend fun uploadMoment(pairCode: String, jpeg: ByteArray, caption: String?, lat: Double?, lng: Double?) =
        withContext(Dispatchers.IO) {
            val uid = userId()
            val path = "$pairCode/${UUID.randomUUID()}.jpg"
            val conn = (URL("$base/storage/v1/object/moments/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer ${ensureSession().accessToken}")
                setRequestProperty("Content-Type", "image/jpeg")
            }
            try {
                conn.outputStream.use { it.write(jpeg) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val text = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    throw ApiException(errorMessage(text, code))
                }
            } finally {
                conn.disconnect()
            }

            val cleanCaption: Any = caption?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL
            insert(
                "moments",
                JSONObject()
                    .put("pair_code", pairCode)
                    .put("user_id", uid)
                    .put("storage_path", path)
                    .put("caption", cleanCaption)
                    .put("lat", lat ?: JSONObject.NULL)
                    .put("lng", lng ?: JSONObject.NULL),
            )
        }

    suspend fun fetchMoments(pairCode: String): List<Moment> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/moments?select=id,user_id,storage_path,caption,lat,lng,created_at" +
            "&pair_code=eq.${enc(pairCode)}&order=created_at.desc&limit=100"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            Moment(
                id = r.getLong("id"),
                userId = r.getString("user_id"),
                storagePath = r.getString("storage_path"),
                caption = r.optStr("caption"),
                lat = r.optDoubleOrNull("lat"),
                lng = r.optDoubleOrNull("lng"),
                createdAt = parseTs(r.getString("created_at")),
            )
        }
    }

    /** Downloads one photo through a short-lived signed URL, so the bucket stays private. */
    suspend fun downloadMoment(storagePath: String): ByteArray = withContext(Dispatchers.IO) {
        val signed = postJson(
            "/storage/v1/object/sign/moments/$storagePath",
            JSONObject().put("expiresIn", 3600),
            auth = true,
        ).getString("signedURL")
        val conn = (URL(base + "/storage/v1" + signed).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("apikey", anonKey)
        }
        try {
            if (conn.responseCode !in 200..299) throw ApiException("Could not load that photo")
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Deletes my own moment: the row first (RLS only lets me delete my own), then the image file.
     * RLS silently matches zero rows for someone else's photo, so an empty result means refused.
     */
    suspend fun deleteMoment(moment: Moment) = withContext(Dispatchers.IO) {
        val deleted = JSONArray(
            request(
                method = "DELETE",
                path = "/rest/v1/moments?id=eq.${moment.id}",
                body = null,
                auth = true,
                prefer = "return=representation",
            ),
        )
        if (deleted.length() == 0) throw ApiException("You can only delete photos you shared")
        request(
            method = "DELETE",
            path = "/storage/v1/object/moments/${moment.storagePath}",
            body = null,
            auth = true,
        )
        Unit
    }

    // ------------------------------------------------------------- chat media

    /** Sends a photo, video or voice note: the file goes to the private bucket, then a message points at it. */
    suspend fun sendMediaMessage(
        pairCode: String,
        kind: String,
        file: File,
        contentType: String,
        ext: String,
        caption: String?,
        durationMs: Int?,
    ) = withContext(Dispatchers.IO) {
        val uid = userId()
        val path = "$pairCode/${UUID.randomUUID()}.$ext"
        uploadObject("chat-media", path, file, contentType)
        val label = caption?.trim()?.takeIf { it.isNotEmpty() } ?: when (kind) {
            "image" -> "📷 Photo"
            "video" -> "🎬 Video"
            else -> "🎤 Voice message"
        }
        insert(
            "messages",
            JSONObject()
                .put("pair_code", pairCode)
                .put("sender_id", uid)
                .put("body", label.take(1000))
                .put("kind", kind)
                .put("media_path", path)
                .put("duration_ms", durationMs ?: JSONObject.NULL),
        )
    }

    /** Streams a file to a Supabase Storage bucket as the signed-in user. */
    private suspend fun uploadObject(bucket: String, path: String, file: File, contentType: String) {
        if (file.length() > MAX_MEDIA_BYTES) throw ApiException("That file is larger than 50 MB")
        val token = ensureSession().accessToken
        val conn = (URL("$base/storage/v1/object/$bucket/$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 120_000
            doOutput = true
            setFixedLengthStreamingMode(file.length())
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", contentType)
        }
        try {
            file.inputStream().use { input -> conn.outputStream.use { input.copyTo(it) } }
            val code = conn.responseCode
            if (code !in 200..299) {
                val text = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw ApiException(errorMessage(text, code))
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads a private object through a short-lived signed URL. */
    suspend fun downloadObject(bucket: String, path: String): ByteArray = withContext(Dispatchers.IO) {
        val signed = postJson(
            "/storage/v1/object/sign/$bucket/$path",
            JSONObject().put("expiresIn", 3600),
            auth = true,
        ).getString("signedURL")
        val conn = (URL(base + "/storage/v1" + signed).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 60_000
            setRequestProperty("apikey", anonKey)
        }
        try {
            if (conn.responseCode !in 200..299) throw ApiException("Could not load that file")
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------- meet-ups

    suspend fun createMeetup(pairCode: String, name: String, lat: Double, lng: Double, meetAtMs: Long) =
        withContext(Dispatchers.IO) {
            val uid = userId()
            insert(
                "meetups",
                JSONObject()
                    .put("pair_code", pairCode)
                    .put("created_by", uid)
                    .put("name", name)
                    .put("lat", lat)
                    .put("lng", lng)
                    .put("meet_at", Instant.ofEpochMilli(meetAtMs).toString()),
            )
        }

    /** Meet-ups that haven't ended yet (up to two hours after their time), soonest first. */
    suspend fun fetchMeetups(pairCode: String, nowMs: Long): List<Meetup> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/meetups?select=id,created_by,name,lat,lng,meet_at" +
            "&pair_code=eq.${enc(pairCode)}&meet_at=gt.${ts(nowMs - 2 * 3_600_000L)}&order=meet_at.asc&limit=20"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            Meetup(
                id = r.getLong("id"),
                createdBy = r.getString("created_by"),
                name = r.getString("name"),
                lat = r.getDouble("lat"),
                lng = r.getDouble("lng"),
                meetAt = parseTs(r.getString("meet_at")),
            )
        }
    }

    suspend fun deleteMeetup(id: Long) = withContext(Dispatchers.IO) {
        request("DELETE", "/rest/v1/meetups?id=eq.$id", null, auth = true, prefer = "return=minimal")
        Unit
    }

    /** Records that I've reached a meet-up. Repeats are ignored. */
    suspend fun markArrival(pairCode: String, meetupId: Long) = withContext(Dispatchers.IO) {
        val uid = userId()
        request(
            method = "POST",
            path = "/rest/v1/meetup_arrivals",
            body = JSONObject().put("meetup_id", meetupId).put("pair_code", pairCode).put("user_id", uid).toString(),
            auth = true,
            prefer = "resolution=ignore-duplicates,return=minimal",
        )
        Unit
    }

    suspend fun fetchArrivals(pairCode: String, sinceMs: Long): List<MeetupArrival> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/meetup_arrivals?select=meetup_id,user_id,arrived_at" +
            "&pair_code=eq.${enc(pairCode)}&arrived_at=gt.${ts(sinceMs)}&order=arrived_at.asc&limit=100"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            MeetupArrival(r.getLong("meetup_id"), r.getString("user_id"), parseTs(r.getString("arrived_at")))
        }
    }

    // ----------------------------------------------------- weekly recap

    /** Adds today's total distance for me. Each phone writes only its own row. */
    /** Moods for the pair on one day, as (user, mood) pairs. */
    suspend fun fetchMoods(pairCode: String, day: String): List<MoodEntry> = withContext(Dispatchers.IO) {
        val path = "/rest/v1/moods?select=user_id,mood&pair_code=eq.${enc(pairCode)}&day=eq.${enc(day)}"
        val rows = JSONArray(request("GET", path, null, auth = true))
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            MoodEntry(userId = row.getString("user_id"), mood = row.getString("mood"))
        }
    }

    suspend fun setMood(pairCode: String, day: String, mood: String) = withContext(Dispatchers.IO) {
        val uid = userId()
        val row = JSONObject()
            .put("pair_code", pairCode)
            .put("user_id", uid)
            .put("day", day)
            .put("mood", mood)
        request(
            method = "POST",
            path = "/rest/v1/moods?on_conflict=pair_code,user_id,day",
            body = JSONArray().put(row).toString(),
            auth = true,
            prefer = "resolution=merge-duplicates,return=minimal",
        )
        Unit
    }

    suspend fun saveDailyDistance(pairCode: String, day: String, meters: Double) = withContext(Dispatchers.IO) {
        val uid = userId()
        val row = JSONObject()
            .put("pair_code", pairCode)
            .put("user_id", uid)
            .put("day", day)
            .put("meters", meters)
        request(
            method = "POST",
            path = "/rest/v1/daily_distance?on_conflict=pair_code,user_id,day",
            body = JSONArray().put(row).toString(),
            auth = true,
            prefer = "resolution=merge-duplicates,return=minimal",
        )
        Unit
    }

    /** Total metres both of you walked on or after [sinceDay] (YYYY-MM-DD). */
    suspend fun fetchDistanceSince(pairCode: String, sinceDay: String): Double = withContext(Dispatchers.IO) {
        val path = "/rest/v1/daily_distance?select=meters&pair_code=eq.${enc(pairCode)}&day=gte.$sinceDay"
        val rows = JSONArray(request("GET", path, null, auth = true))
        (0 until rows.length()).sumOf { rows.getJSONObject(it).getDouble("meters") }
    }

    /** How many rows of [table] for this pair were created since [sinceMs]. */
    suspend fun countSince(table: String, pairCode: String, extraFilter: String?, sinceMs: Long): Int =
        withContext(Dispatchers.IO) {
        val extra = if (extraFilter.isNullOrEmpty()) "" else "&$extraFilter"
        val path = "/rest/v1/$table?select=id&pair_code=eq.${enc(pairCode)}$extra&created_at=gte.${ts(sinceMs)}&limit=1000"
        JSONArray(request("GET", path, null, auth = true)).length()
    }

    // ------------------------------------------------------------ helpers

    private suspend fun insert(table: String, row: JSONObject) {
        request("POST", "/rest/v1/$table", row.toString(), auth = true, prefer = "return=minimal")
    }

    private suspend fun rpc(name: String, body: JSONObject): String =
        request("POST", "/rest/v1/rpc/$name", body.toString(), auth = true)

    private suspend fun postJson(path: String, body: JSONObject, auth: Boolean): JSONObject =
        JSONObject(request("POST", path, body.toString(), auth = auth))

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun ts(epochMs: Long): String = enc(Instant.ofEpochMilli(epochMs).toString())

    private fun parseTs(value: String): Long = OffsetDateTime.parse(value).toInstant().toEpochMilli()

    // ------------------------------------------------------------ sessions

    private class Session(val accessToken: String, val userId: String)

    /** Returns a valid session, refreshing or creating one as needed. */
    private suspend fun ensureSession(): Session = sessionLock.withLock {
        val token = prefs.accessToken
        val userId = prefs.userId
        if (token != null && userId != null &&
            System.currentTimeMillis() < prefs.accessExpiresAt - 60_000
        ) {
            return Session(token, userId)
        }

        val refresh = prefs.refreshToken
        if (refresh != null) {
            // An existing session that fails to refresh is an error, not a reason to create
            // a new anonymous user: that would orphan this phone from its pair.
            storeSession(
                postJson(
                    "/auth/v1/token?grant_type=refresh_token",
                    JSONObject().put("refresh_token", refresh),
                    auth = false,
                ),
            )
        } else {
            storeSession(postJson("/auth/v1/signup", JSONObject(), auth = false))
        }
    }

    private fun storeSession(json: JSONObject): Session {
        val token = json.optString("access_token").ifEmpty { throw ApiException("no access token from Supabase") }
        val user = json.optJSONObject("user")?.getString("id")
            ?: throw ApiException("no user id from Supabase")
        prefs.accessToken = token
        prefs.refreshToken = json.optString("refresh_token", prefs.refreshToken ?: "")
        prefs.accessExpiresAt = System.currentTimeMillis() + json.optLong("expires_in", 3600L) * 1000
        prefs.userId = user
        return Session(token, user)
    }

    // ---------------------------------------------------------------- HTTP

    /**
     * Sends one request and returns the response body. Non-2xx responses throw an
     * [ApiException] carrying Supabase's message.
     */
    private suspend fun request(
        method: String,
        path: String,
        body: String?,
        auth: Boolean,
        prefer: String? = null,
    ): String {
        val bearer = if (auth) ensureSession().accessToken else null
        val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer ${bearer ?: anonKey}")
            if (prefer != null) setRequestProperty("Prefer", prefer)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw ApiException(errorMessage(text, code))
            return text
        } finally {
            conn.disconnect()
        }
    }

    /** Supabase error bodies use different keys depending on the endpoint. */
    private fun errorMessage(text: String, code: Int): String {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return "Server error ($code)"
        return listOf("message", "msg", "error_description", "error")
            .map { json.optString(it) }
            .firstOrNull { it.isNotEmpty() }
            ?: "Server error ($code)"
    }
}
