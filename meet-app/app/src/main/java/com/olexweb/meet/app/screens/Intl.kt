package com.olexweb.meet.app.screens

import java.util.Date
import java.util.Locale

/** Dates and numbers the way the browser's Intl writes them: the same CLDR patterns, picked by the phone's language. */
object Intl {
    private val cache = HashMap<String, android.icu.text.DateFormat>()
    /** toLocaleString(undefined, {...}) by its ICU skeleton: EEE = weekday short, d = day, MMM = month short, j = hour, mm = minutes. */
    fun date(d: Date, skeleton: String, locale: Locale = Locale.getDefault()): String =
        synchronized(cache) { cache.getOrPut("$skeleton|$locale") { android.icu.text.DateFormat.getInstanceForSkeleton(skeleton, locale) } }.format(d)
    fun number(n: Number, locale: Locale): String = android.icu.text.NumberFormat.getInstance(locale).format(n)
}
/** ui.jsx when(): weekday, day, month, time. */
internal fun fmt(d: Date) = Intl.date(d, "EEEdMMMjmm")
/** MeetingsPage fmtLong(): the same, written out. */
internal fun fmtLong(d: Date) = Intl.date(d, "EEEEdMMMMjmm")
/** ui.jsx naira(): ₦ and the amount with Nigerian grouping. */
internal fun naira(v: Double) = "\u20a6" + Intl.number(Math.round(v), Locale.forLanguageTag("en-NG"))
/** The phone's time zone name, as the website shows it (Africa/Lagos → Africa/Lagos, underscores as spaces). */
internal fun tzName() = java.util.TimeZone.getDefault().id.let { if (it == "Etc/UTC" || it == "Etc/GMT" || it == "GMT") "UTC" else it }.replace('_', ' ')
