package com.kpcc.signage.core

import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.roundToLong

object Fmt {
    fun bytes(n: Double?): String {
        if (n == null) return "—"
        val u = listOf("B", "KB", "MB", "GB", "TB")
        var v = n
        var i = 0
        while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
        return if (v >= 100 || i == 0) "${v.roundToLong()} ${u[i]}" else "${"%.1f".format(v)} ${u[i]}"
    }
    fun bytes(n: Long?) = bytes(n?.toDouble())

    fun dur(sec: Double?): String {
        if (sec == null || sec.isNaN()) return "—"
        val s = sec.roundToLong()
        val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
        return when { h > 0 -> "${h}h ${m}m"; m > 0 -> "${m}m ${"%02d".format(r)}s"; else -> "${r}s" }
    }

    fun ago(ts: Double?): String {
        if (ts == null || ts == 0.0) return "never"
        val d = System.currentTimeMillis() / 1000.0 - ts
        return when {
            d < 5 -> "just now"
            d < 60 -> "${d.toInt()}s ago"
            d < 3600 -> "${(d / 60).toInt()}m ago"
            d < 86400 -> "${(d / 3600).toInt()}h ago"
            else -> "${(d / 86400).toInt()}d ago"
        }
    }

    private val dt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    fun dateTime(ts: Double?): String = if (ts == null || ts == 0.0) "—"
        else LocalDateTime.ofInstant(Instant.ofEpochMilli((ts * 1000).toLong()), ZoneId.systemDefault()).format(dt)
    fun time(ts: Double): String = LocalDateTime.ofInstant(Instant.ofEpochMilli((ts * 1000).toLong()), ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))

    fun utcOffset(minutes: Int): String {
        val sign = if (minutes < 0) "−" else "+"
        val a = abs(minutes)
        return "$sign${a / 60}" + if (a % 60 != 0) ":" + "%02d".format(a % 60) else ""
    }
}

/** Badge colour key + label for a player playback state (mirrors lib.js playbackBadge). */
fun playbackBadge(p: String?): Pair<String, String> = when (p) {
    "playing" -> "ok" to "Playing"
    "idle" -> "warn" to "Idle screen"
    "starting" -> "info" to "Starting"
    "stopped" -> "neutral" to "Stopped"
    "unresponsive" -> "danger" to "Unresponsive"
    null, "" -> "neutral" to "Unknown"
    else -> "neutral" to p
}

val TYPE_LABEL = mapOf(
    "image" to "Image", "video" to "Video", "clock" to "World clock", "split" to "Clock + banner",
    "promo" to "Info / promo", "idle" to "Idle screen", "youtube" to "YouTube / stream",
    "qr" to "Scan me (QR code)", "playlist" to "Playlist (queued)",
)

fun sourceReason(reason: String?, scheduleName: String?): String = when (reason) {
    "override" -> "Switched manually"
    "schedule" -> "Time slot “${scheduleName ?: ""}”"
    "screen-default" -> "Screen default"
    "global-default" -> "Global default"
    "none" -> "Nothing assigned"
    "preview" -> "Preview"
    else -> "—"
}

/** YouTube id from a link (client-side hint only; the server validates). */
fun ytId(url: String?): String? = Regex("(?:youtu\\.be/|[?&]v=|/(?:shorts|live|embed|v)/)([A-Za-z0-9_-]{11})").find(url ?: "")?.groupValues?.get(1)
fun ytThumb(url: String?): String? = ytId(url)?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" }

// ------------------------------------------------------------------ schedules
/** Mirrors Content.schedule_matches on the server and schedule.js on the web admin. */
object ScheduleMath {
    val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun toMin(t: String): Int = t.split(":").let { (it.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (it.getOrNull(1)?.toIntOrNull() ?: 0) }

    fun matches(s: JsonObject, at: LocalDateTime): Boolean {
        if (!s.b("enabled")) return false
        val hm = "%02d:%02d".format(at.hour, at.minute)
        val wd = at.dayOfWeek.value - 1
        var day = wd
        var date = at.toLocalDate()
        val st = s.s("start_time"); val en = s.s("end_time")
        val inWin = when {
            st == en -> true
            st < en -> st <= hm && hm < en
            else -> {
                val w = hm >= st || hm < en
                if (hm < en) { day = (wd + 6) % 7; date = date.minusDays(1) }
                w
            }
        }
        val days = s.s("days", "0000000")
        if (!inWin || days.getOrNull(day) != '1') return false
        val iso = date.toString()
        val sd = s.s("start_date"); val ed = s.s("end_date")
        if (sd.isNotEmpty() && iso < sd) return false
        if (ed.isNotEmpty() && iso > ed) return false
        return true
    }

    fun slotAt(list: List<JsonObject>, screenId: Int, at: LocalDateTime): JsonObject? = list
        .filter { it.isNull("screen_id") || it.i("screen_id") == screenId }
        .sortedWith(compareByDescending<JsonObject> { it.i("priority") }
            .thenBy { if (it.isNull("screen_id")) 1 else 0 }.thenByDescending { it.i("id") })
        .firstOrNull { matches(it, at) }

    fun nextChange(list: List<JsonObject>, screenId: Int, now: LocalDateTime = LocalDateTime.now()): Pair<LocalDateTime, JsonObject?>? {
        val start = now.withSecond(0).withNano(0)
        val cur = slotAt(list, screenId, start)?.i("id")
        for (i in 1..7 * 1440) {
            val t = start.plusMinutes(i.toLong())
            val s = slotAt(list, screenId, t)
            if (s?.i("id") != cur) return t to s
        }
        return null
    }

    fun daysText(d: String): String = when (d) {
        "1111111" -> "Every day"
        "1111100" -> "Mon–Fri"
        "0000011" -> "Sat–Sun"
        else -> DAYS.filterIndexed { i, _ -> d.getOrNull(i) == '1' }.joinToString(" ")
    }

    /** Blocks per weekday (0=Mon): start minute, end minute, slot. Overnight slots spill into the next day. */
    fun blocks(list: List<JsonObject>, day: Int): List<Triple<Int, Int, JsonObject>> = list.filter { it.b("enabled") }.flatMap { s ->
        val st = toMin(s.s("start_time")); val en = toMin(s.s("end_time")); val d = s.s("days", "0000000")
        buildList {
            when {
                st == en -> if (d.getOrNull(day) == '1') add(Triple(0, 1440, s))
                st < en -> if (d.getOrNull(day) == '1') add(Triple(st, en, s))
                else -> {
                    if (d.getOrNull(day) == '1') add(Triple(st, 1440, s))
                    if (d.getOrNull((day + 6) % 7) == '1') add(Triple(0, en, s))
                }
            }
        }
    }
}
