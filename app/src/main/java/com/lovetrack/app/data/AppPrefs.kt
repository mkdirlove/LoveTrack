package com.lovetrack.app.data

import android.content.Context
import java.time.LocalTime

/** Local store: the Supabase session, this phone's pair, settings, and "seen up to" markers. */
class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("lovetrack", Context.MODE_PRIVATE)

    // ---- session
    var accessToken: String?
        get() = sp.getString(K_ACCESS, null)
        set(value) { sp.edit().putString(K_ACCESS, value).apply() }

    var refreshToken: String?
        get() = sp.getString(K_REFRESH, null)
        set(value) { sp.edit().putString(K_REFRESH, value).apply() }

    /** Epoch millis when the access token expires. */
    var accessExpiresAt: Long
        get() = sp.getLong(K_EXPIRES, 0L)
        set(value) { sp.edit().putLong(K_EXPIRES, value).apply() }

    var userId: String?
        get() = sp.getString(K_USER, null)
        set(value) { sp.edit().putString(K_USER, value).apply() }

    // ---- daily check-ins (minutes after midnight, local time)
    var morningOn: Boolean
        get() = sp.getBoolean(K_MORNING_ON, false)
        set(value) { sp.edit().putBoolean(K_MORNING_ON, value).apply() }

    var morningMinutes: Int
        get() = sp.getInt(K_MORNING_AT, 480)
        set(value) { sp.edit().putInt(K_MORNING_AT, value).apply() }

    var nightOn: Boolean
        get() = sp.getBoolean(K_NIGHT_ON, false)
        set(value) { sp.edit().putBoolean(K_NIGHT_ON, value).apply() }

    var nightMinutes: Int
        get() = sp.getInt(K_NIGHT_AT, 1320)
        set(value) { sp.edit().putInt(K_NIGHT_AT, value).apply() }

    /** Local date (yyyy-MM-dd) when the last check-in was sent, so each goes out once a day. */
    var lastMorningDay: String?
        get() = sp.getString(K_MORNING_DAY, null)
        set(value) { sp.edit().putString(K_MORNING_DAY, value).apply() }

    var lastNightDay: String?
        get() = sp.getString(K_NIGHT_DAY, null)
        set(value) { sp.edit().putString(K_NIGHT_DAY, value).apply() }

    /** Epoch millis of the last "haven't heard from them" nudge. */
    var lastNudgeAt: Long
        get() = sp.getLong(K_NUDGE_AT, 0L)
        set(value) { sp.edit().putLong(K_NUDGE_AT, value).apply() }

    /** True when the service set "driving" on its own, so it may clear it when the drive ends. */
    var autoDriving: Boolean
        get() = sp.getBoolean(K_AUTO_DRIVING, false)
        set(value) { sp.edit().putBoolean(K_AUTO_DRIVING, value).apply() }

    /** True only after the server confirmed a real (non-guest) session. Gates the whole app. */
    var signedIn: Boolean
        get() = sp.getBoolean(K_SIGNED_IN, false)
        set(value) { sp.edit().putBoolean(K_SIGNED_IN, value).apply() }

    /** Email of a registered account. Null for a guest. */
    var accountEmail: String?
        get() = sp.getString(K_EMAIL, null)
        set(value) { sp.edit().putString(K_EMAIL, value).apply() }

    /** Forget this phone's account and pair. The server data is untouched. */
    fun clearAccount() {
        sp.edit()
            .remove(K_ACCESS).remove(K_REFRESH).remove(K_EXPIRES).remove(K_USER)
            .remove(K_PAIR).remove(K_EMAIL).remove(K_SIGNED_IN)
            .apply()
    }

    // ---- pairing and sharing
    var pairCode: String?
        get() = sp.getString(K_PAIR, null)
        set(value) { sp.edit().putString(K_PAIR, value).apply() }

    var sharing: Boolean
        get() = sp.getBoolean(K_SHARING, true)
        set(value) { sp.edit().putBoolean(K_SHARING, value).apply() }

    /** Quiet hours as local start/end hours (0-23). -1 means off. */
    var quietStartHour: Int
        get() = sp.getInt(K_QUIET_START, -1)
        set(value) { sp.edit().putInt(K_QUIET_START, value).apply() }

    var quietEndHour: Int
        get() = sp.getInt(K_QUIET_END, -1)
        set(value) { sp.edit().putInt(K_QUIET_END, value).apply() }

    /** Ids of the places I'm currently inside, to detect arrivals and departures. */
    var insidePlaceIds: Set<String>
        get() = sp.getStringSet(K_INSIDE, emptySet())?.toSet() ?: emptySet()
        set(value) { sp.edit().putStringSet(K_INSIDE, value.toSet()).apply() }

    // ---- "seen up to" markers (server timestamps in epoch millis, 0 = not initialised)
    var lastPingSeen: Long
        get() = sp.getLong(K_PING_SEEN, 0L)
        set(value) { sp.edit().putLong(K_PING_SEEN, value).apply() }

    var lastMessageSeen: Long
        get() = sp.getLong(K_MSG_SEEN, 0L)
        set(value) { sp.edit().putLong(K_MSG_SEEN, value).apply() }

    var lastPlaceEventSeen: Long
        get() = sp.getLong(K_PLACE_SEEN, 0L)
        set(value) { sp.edit().putLong(K_PLACE_SEEN, value).apply() }

    // ---- bookkeeping
    var lastTrackUpload: Long
        get() = sp.getLong(K_TRACK_AT, 0L)
        set(value) { sp.edit().putLong(K_TRACK_AT, value).apply() }

    var lastPrune: Long
        get() = sp.getLong(K_PRUNE_AT, 0L)
        set(value) { sp.edit().putLong(K_PRUNE_AT, value).apply() }

    /** Meet-ups where I've already been marked as arrived. */
    var arrivedMeetupIds: Set<String>
        get() = sp.getStringSet(K_ARRIVED, emptySet())?.toSet() ?: emptySet()
        set(value) { sp.edit().putStringSet(K_ARRIVED, value.toSet()).apply() }

    var lastArrivalSeen: Long
        get() = sp.getLong(K_ARRIVAL_SEEN, 0L)
        set(value) { sp.edit().putLong(K_ARRIVAL_SEEN, value).apply() }

    /** Distance walked today (metres) and the day it belongs to, for the weekly recap. */
    var distanceDay: String?
        get() = sp.getString(K_DIST_DAY, null)
        set(value) { sp.edit().putString(K_DIST_DAY, value).apply() }

    var distanceToday: Float
        get() = sp.getFloat(K_DIST_TODAY, 0f)
        set(value) { sp.edit().putFloat(K_DIST_TODAY, value).apply() }

    var lastDistanceUpload: Long
        get() = sp.getLong(K_DIST_AT, 0L)
        set(value) { sp.edit().putLong(K_DIST_AT, value).apply() }

    /** True after a low-battery alert for my partner, until their battery recovers. */
    var lowBatteryAlerted: Boolean
        get() = sp.getBoolean(K_LOW_BAT, false)
        set(value) { sp.edit().putBoolean(K_LOW_BAT, value).apply() }

    var lastSosSeen: Long
        get() = sp.getLong(K_SOS_SEEN, 0L)
        set(value) { sp.edit().putLong(K_SOS_SEEN, value).apply() }

    /** True when the current local time falls inside quiet hours. Overnight ranges wrap past midnight. */
    fun inQuietHours(): Boolean {
        val start = quietStartHour
        val end = quietEndHour
        if (start < 0 || end < 0 || start == end) return false
        val hour = LocalTime.now().hour
        return if (start < end) hour in start until end else (hour >= start || hour < end)
    }

    private companion object {
        const val K_ACCESS = "accessToken"
        const val K_REFRESH = "refreshToken"
        const val K_EXPIRES = "accessExpiresAt"
        const val K_USER = "userId"
        const val K_PAIR = "pairCode"
        const val K_SHARING = "sharing"
        const val K_QUIET_START = "quietStartHour"
        const val K_QUIET_END = "quietEndHour"
        const val K_INSIDE = "insidePlaceIds"
        const val K_PING_SEEN = "lastPingSeen"
        const val K_MSG_SEEN = "lastMessageSeen"
        const val K_PLACE_SEEN = "lastPlaceEventSeen"
        const val K_TRACK_AT = "lastTrackUpload"
        const val K_PRUNE_AT = "lastPrune"
        const val K_LOW_BAT = "lowBatteryAlerted"
        const val K_SOS_SEEN = "lastSosSeen"
        const val K_ARRIVED = "arrivedMeetupIds"
        const val K_ARRIVAL_SEEN = "lastArrivalSeen"
        const val K_DIST_DAY = "distanceDay"
        const val K_DIST_TODAY = "distanceToday"
        const val K_DIST_AT = "lastDistanceUpload"
        const val K_EMAIL = "accountEmail"
        const val K_SIGNED_IN = "signedIn"
        const val K_AUTO_DRIVING = "autoDriving"
        const val K_MORNING_ON = "morningOn"
        const val K_MORNING_AT = "morningMinutes"
        const val K_NIGHT_ON = "nightOn"
        const val K_NIGHT_AT = "nightMinutes"
        const val K_MORNING_DAY = "lastMorningDay"
        const val K_NIGHT_DAY = "lastNightDay"
        const val K_NUDGE_AT = "lastNudgeAt"
    }
}
