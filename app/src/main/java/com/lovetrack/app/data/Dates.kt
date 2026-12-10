package com.lovetrack.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Parses "YYYY-MM-DD", or returns null when the text is empty or not a date. */
fun parseDate(value: String?): LocalDate? =
    value?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }

/** Whole days from [since] to [today]. */
fun daysTogether(since: LocalDate, today: LocalDate = LocalDate.now()): Long =
    ChronoUnit.DAYS.between(since, today)

/** Days until the next yearly occurrence of [anniversary] (0 means today). */
fun daysUntilAnniversary(anniversary: LocalDate, today: LocalDate = LocalDate.now()): Long {
    var next = anniversary.withYear(today.year)
    if (next.isBefore(today)) next = next.withYear(today.year + 1)
    return ChronoUnit.DAYS.between(today, next)
}
