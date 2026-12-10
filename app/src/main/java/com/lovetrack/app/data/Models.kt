package com.lovetrack.app.data

import org.json.JSONObject
import java.time.OffsetDateTime

/** Parses a Postgres/Supabase timestamp such as 2026-12-10T19:06:00.123+00:00 into epoch millis. */
fun isoToMillis(value: String): Long = OffsetDateTime.parse(value).toInstant().toEpochMilli()

/** Reads a nullable string. A JSON null becomes null, not the text "null" that optString would give. */
fun JSONObject.optStr(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }

fun JSONObject.optDoubleOrNull(key: String): Double? = if (isNull(key)) null else getDouble(key)

/** Daily good-morning and good-night messages. Times are minutes after midnight. */
data class CheckinSettings(
    val morningOn: Boolean,
    val morningMinutes: Int,
    val nightOn: Boolean,
    val nightMinutes: Int,
)

/** One person's mood for a day. */
data class MoodEntry(val userId: String, val mood: String)

data class PartnerLocation(
    val lat: Double,
    val lng: Double,
    val accuracy: Float,
    val battery: Int,
    /** Epoch millis of the partner's last update. */
    val updatedAt: Long,
    /** "walking", "driving", "late", or null. */
    val status: String? = null,
    /** Epoch millis when the status was set, 0 if none. */
    val statusAt: Long = 0L,
)

data class MyLocation(val lat: Double, val lng: Double)

data class PartnerState(
    val memberCount: Int,
    val partner: PartnerLocation?,
    /** My own last uploaded position, used for the distance readout. */
    val me: MyLocation?,
    val myNickname: String?,
    val partnerNickname: String?,
)

data class ChatMessage(
    val id: Long,
    val senderId: String,
    /** Message text, or the caption/label for a media message. */
    val body: String,
    val createdAt: Long,
    /** "text", "image", "video" or "audio". */
    val kind: String = "text",
    /** Path in the private chat-media bucket, for media messages. */
    val mediaPath: String? = null,
    val durationMs: Int? = null,
)

data class Place(
    val id: Long,
    val createdBy: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val radiusM: Int,
    val hideLocation: Boolean,
    val isHome: Boolean = false,
)

data class PlaceEvent(
    val id: Long,
    val userId: String,
    val placeName: String,
    /** "arrive" or "leave". */
    val kind: String,
    val createdAt: Long,
)

data class TrackPoint(val userId: String, val lat: Double, val lng: Double, val recordedAt: Long)

data class Ping(val id: Long, val senderId: String, val createdAt: Long)

/** Shared relationship dates, as "YYYY-MM-DD" strings. */
data class PairDates(val togetherSince: String?, val anniversary: String?)

data class SosAlert(
    val id: Long,
    val senderId: String,
    val lat: Double?,
    val lng: Double?,
    val createdAt: Long,
)

data class Moment(
    val id: Long,
    val userId: String,
    val storagePath: String,
    val caption: String?,
    val lat: Double?,
    val lng: Double?,
    val createdAt: Long,
)

/** A shared meeting point with a time. */
data class Meetup(
    val id: Long,
    val createdBy: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val meetAt: Long,
)

/** One person's arrival at a meet-up. */
data class MeetupArrival(val meetupId: Long, val userId: String, val arrivedAt: Long)

/** Weekly recap numbers for the pair. */
data class Recap(
    val distanceM: Double,
    val hearts: Int,
    val messages: Int,
    val placeVisits: Int,
    val moments: Int,
)
