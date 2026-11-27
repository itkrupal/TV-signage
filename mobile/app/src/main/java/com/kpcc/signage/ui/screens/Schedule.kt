package com.kpcc.signage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kpcc.signage.core.ScheduleMath
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.i
import com.kpcc.signage.core.isNull
import com.kpcc.signage.core.o
import com.kpcc.signage.core.obj
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.with
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Columns
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Empty
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.Label
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.NumberField
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.TileGrid
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.ask
import com.kpcc.signage.ui.common.kindColor
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberConfirm
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val COLORS = listOf(0xFF4F5DFF, 0xFF0EA5E9, 0xFF10B981, 0xFFF59E0B, 0xFFEF4444, 0xFF8B5CF6, 0xFFEC4899, 0xFF14B8A6).map { Color(it) }

private data class Preset(val name: String, val sub: String, val v: JsonObject)
private val PRESETS get() = listOf(
    Preset("Business hours", "Mon–Fri · 09:00–18:00", obj("name" to "Business hours", "days" to "1111100", "start_time" to "09:00", "end_time" to "18:00")),
    Preset("Morning welcome", "Every day · 07:00–10:00", obj("name" to "Morning welcome", "days" to "1111111", "start_time" to "07:00", "end_time" to "10:00")),
    Preset("Lunch time", "Mon–Fri · 12:00–14:00", obj("name" to "Lunch time", "days" to "1111100", "start_time" to "12:00", "end_time" to "14:00", "priority" to 20)),
    Preset("After hours", "Every day · 20:00–07:00", obj("name" to "After hours", "days" to "1111111", "start_time" to "20:00", "end_time" to "07:00")),
    Preset("Weekend", "Sat–Sun · all day", obj("name" to "Weekend", "days" to "0000011", "start_time" to "00:00", "end_time" to "00:00")),
    Preset("One-off event", "A single date", obj("name" to "Event", "days" to "1111111", "start_time" to "09:00", "end_time" to "17:00", "priority" to 50,
        "start_date" to LocalDate.now().toString(), "end_date" to LocalDate.now().toString())),
)

private fun whenText(d: LocalDateTime): String {
    val hm = d.format(DateTimeFormatter.ofPattern("HH:mm"))
    val today = LocalDate.now()
    return when (d.toLocalDate()) { today -> "today $hm"; today.plusDays(1) -> "tomorrow $hm"; else -> "${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} $hm" }
}

@Composable
fun SchedulePage() {
    val l = rememberLoad("schedules") { admin.schedules() }
    val playlists = rememberLoad("sch-pl") { admin.playlists() }
    val screens = rememberLoad("sch-scr") { admin.screens() }
    var edit by remember { mutableStateOf<JsonObject?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60000); tick++ } }
    LoadBox(l) { data ->
        val pls = playlists.data?.a("items")?.objects() ?: return@LoadBox
        val scr = screens.data?.a("items")?.objects() ?: return@LoadBox
        val slots = data.a("items").objects()
        fun color(pid: Int) = COLORS[(pls.indexOfFirst { it.i("id") == pid }.coerceAtLeast(0)) % COLORS.size]
        fun plName(id: Int) = pls.firstOrNull { it.i("id") == id }?.s("name") ?: "—"
        val def = pls.firstOrNull { it.b("is_default") }
        val first = scr.firstOrNull()
        val a1 = data.o("active").o(first?.o("screen")?.i("id")?.toString() ?: "1")
        val level = when (a1.s("reason")) { "override" -> 1; "schedule" -> 2; else -> 3 }
        fun screenDefault(s: JsonObject) = if (!s.o("screen").isNull("default_playlist_id")) plName(s.o("screen").i("default_playlist_id")) else def?.s("name") ?: "—"
        fun newSlot(preset: JsonObject = obj()) { edit = obj("name" to "", "playlist_id" to pls.firstOrNull()?.i("id"), "screen_id" to null, "days" to "1111100",
            "start_time" to "09:00", "end_time" to "18:00", "start_date" to "", "end_date" to "", "priority" to 10, "enabled" to true).with(*preset.entries.map { it.key to it.value }.toTypedArray()) }
        PageColumn {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Muted("Your programme guide: choose which playlist plays at which time of the week, like a TV channel.", Modifier.weight(1f))
                BusyButton("Add time slot", { newSlot() }, icon = Icons.Outlined.Add, primary = true)
            }
            Section("How the TV decides what to play", subtitle = "The first rule that applies wins. The highlighted rule is in control right now" + if (scr.size > 1) " on ${first?.o("screen")?.s("name")}." else ".") {
                Rung(1, level == 1, "Switch channel now", "A manual, temporary override from Live Preview or below. Ends by itself after the time you pick.") {
                    if (a1.o("override").isNotEmpty()) Badge("On air · ${a1.o("override").s("playlist_name")}", Kind.Danger, dot = true) else Badge("Not used") }
                Rung(2, level == 2, "Time slots", "Repeating weekly slots, e.g. Lunch menu, Mon–Fri 12:00–14:00. If slots overlap, higher priority wins.") {
                    val n = slots.count { it.b("enabled") }
                    if (a1.s("reason") == "schedule") Badge("Now · ${slots.firstOrNull { it.i("id") == a1.i("schedule_id") }?.s("name")}", Kind.Accent, dot = true)
                    else Badge("$n slot${if (n == 1) "" else "s"}, none right now") }
                Rung(3, level == 3, "Default playlist", "Fills every gap, day and night. Change it on the Playlists page (Set default) or per screen on Displays.") {
                    Badge(first?.let { screenDefault(it) } ?: def?.s("name") ?: "—", if (level == 3) Kind.Ok else Kind.Neutral, dot = true) }
            }
            Columns(first = {
                scr.forEach { sc ->
                    val act = data.o("active").o(sc.o("screen").i("id").toString())
                    val nx = remember(slots, tick) { ScheduleMath.nextChange(slots, sc.o("screen").i("id")) }
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(kindColor(Kind.Danger)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Muted("${sc.o("screen").s("name")} · on air now")
                                Text(plName(act.i("playlist_id")), style = MaterialTheme.typography.titleMedium)
                                Muted(when (act.s("reason")) { "override" -> "Switched manually"; "schedule" -> "Time slot “${slots.firstOrNull { it.i("id") == act.i("schedule_id") }?.s("name")}”"; else -> "Default playlist" })
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.widthIn(max = 150.dp), horizontalAlignment = Alignment.End) {
                                Muted("Next change")
                                Text(if (act.s("reason") == "override") act.o("override").d("until").takeIf { it > 0 }?.let { whenText(LocalDateTime.ofInstant(Instant.ofEpochSecond(it.toLong()), ZoneId.systemDefault())) } ?: "when you switch back"
                                    else nx?.let { whenText(it.first) } ?: "none this week", fontWeight = FontWeight.SemiBold)
                                Muted(if (act.s("reason") == "override") "back to schedule" else nx?.let { "→ ${it.second?.s("playlist_name") ?: screenDefault(sc)}" } ?: "")
                            }
                        }
                    }
                }
                Section("Weekly programme guide", subtitle = "Coloured blocks are time slots; empty time plays the default playlist. Tap a block to edit it.") {
                    WeekGrid(slots, ::color) { edit = it }
                }
            }, second = {
                ChannelSwitcher(first?.o("screen")?.i("id") ?: 1) { l.reload() }
                Section("Quick start", subtitle = "Common time slots — pick one, then choose its playlist") {
                    TileGrid(PRESETS.size, minTile = 150.dp, max = 2) { k ->
                        val p = PRESETS[k]
                        OutlinedCard(onClick = { newSlot(p.v) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) { Text(p.name, fontWeight = FontWeight.SemiBold); Muted(p.sub) }
                        }
                    }
                }
            })
            Section("Time slots", pad = slots.isEmpty()) {
                if (slots.isEmpty()) Empty(Icons.Outlined.CalendarMonth, "No time slots yet", "Right now the default playlist plays around the clock. Add a slot to play, for example, a lunch menu at noon or a welcome loop in the morning.")
                slots.forEach { sl ->
                    ListItem(
                        leadingContent = { Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(color(sl.i("playlist_id")))) },
                        headlineContent = { Text(sl.s("name"), fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text("${sl.s("playlist_name")} · ${sl.s("screen_name").ifEmpty { "All screens" }} · ${ScheduleMath.daysText(sl.s("days"))} · ${sl.s("start_time")}–${sl.s("end_time")}" +
                            (if (sl.s("start_date").isNotEmpty() || sl.s("end_date").isNotEmpty()) " · ${sl.s("start_date").ifEmpty { "…" }} → ${sl.s("end_date").ifEmpty { "…" }}" else "") + " · priority ${sl.i("priority")}") },
                        trailingContent = { if (sl.b("enabled")) Badge("Active", Kind.Ok) else Badge("Paused") },
                        modifier = Modifier.clickable { edit = sl })
                }
            }
        }
        edit?.let { e -> ScheduleDialog(e, pls, scr) { changed -> edit = null; if (changed) l.reload() } }
    }
}

@Composable
private fun Rung(n: Int, on: Boolean, title: String, text: String, status: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) { Text("$n", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, fontWeight = FontWeight.SemiBold); Muted(text); status() }
        }
    }
}

/** Mon–Sun columns, 24 h tall; blocks positioned by start/end minute, overnight slots spill into the next morning. */
@Composable
private fun WeekGrid(slots: List<JsonObject>, color: (Int) -> Color, onEdit: (JsonObject) -> Unit) {
    val today = LocalDate.now().dayOfWeek.value - 1
    val now = LocalDateTime.now()
    val nowFrac = (now.hour * 60 + now.minute) / 1440f
    val h = 480.dp
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Column(Modifier.width(40.dp)) {
            Spacer(Modifier.height(22.dp))
            Box(Modifier.height(h)) { listOf(0, 3, 6, 9, 12, 15, 18, 21).forEach { hr -> Text("%02d".format(hr), Modifier.offset(y = h * (hr / 24f)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        }
        BoxWithConstraints(Modifier.weight(1f, fill = true).width(560.dp)) {
            Row(Modifier.fillMaxWidth()) {
                for (d in 0 until 7) Column(Modifier.weight(1f).padding(horizontal = 1.dp)) {
                    Text(ScheduleMath.DAYS[d], Modifier.fillMaxWidth().height(22.dp), style = MaterialTheme.typography.labelMedium,
                        color = if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal)
                    Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                        ScheduleMath.blocks(slots, d).sortedBy { it.third.i("priority") }.forEach { (st, en, s) ->
                            Box(Modifier.fillMaxWidth().offset(y = h * (st / 1440f)).height((h * ((en - st) / 1440f)).coerceAtLeast(14.dp))
                                .clip(RoundedCornerShape(4.dp)).background(color(s.i("playlist_id"))).clickable { onEdit(s) }.padding(3.dp)) {
                                Text(s.s("name"), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (d == today) Box(Modifier.fillMaxWidth().offset(y = h * nowFrac).height(2.dp).background(kindColor(Kind.Danger)))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleDialog(s0: JsonObject, pls: List<JsonObject>, scr: List<JsonObject>, onClose: (Boolean) -> Unit) {
    val s = LocalSession.current
    var f by remember { mutableStateOf(s0.with("start_date", s0.s("start_date")).with("end_date", s0.s("end_date"))) }
    var timePick by remember { mutableStateOf<String?>(null) }
    var datePick by remember { mutableStateOf<String?>(null) }
    val a = rememberActions()
    val confirm = rememberConfirm()
    val isNew = s0.isNull("id")
    fun set(vararg p: Pair<String, Any?>) { f = f.with(*p) }
    val st = f.s("start_time"); val en = f.s("end_time")
    val overnight = st > en; val allDay = st == en
    val pl = pls.firstOrNull { it.i("id") == f.i("playlist_id") }
    val sc = scr.firstOrNull { it.o("screen").i("id") == f.i("screen_id") }
    val days = f.s("days", "0000000")
    val sentence = "“${pl?.s("name") ?: "—"}” plays on ${sc?.o("screen")?.s("name") ?: "all screens"} " +
        ScheduleMath.daysText(days).lowercase().replace("mon–fri", "Monday to Friday").replace("sat–sun", "Saturday and Sunday") + " " +
        (if (allDay) "all day" else "from $st to $en" + if (overnight) " (next morning)" else "") +
        (if (f.s("start_date").isNotEmpty()) ", starting ${f.s("start_date")}" else "") + (if (f.s("end_date").isNotEmpty()) ", until ${f.s("end_date")}" else "") +
        ". Outside this slot the default playlist plays."
    Dialog(onDismissRequest = { onClose(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.94f), shape = RoundedCornerShape(20.dp)) {
            Column {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isNew) "New time slot" else "Edit time slot", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton({ onClose(false) }) { Icon(Icons.Outlined.Close, "Close") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Callout(sentence, Kind.Info)
                    Field("Name", f.s("name"), { set("name" to it) }, placeholder = "e.g. Lunch menu")
                    Dropdown("Playlist to play", f.i("playlist_id").toString(), pls.map { it.i("id").toString() to it.s("name") }, { set("playlist_id" to it.toInt()) })
                    Dropdown("Screen", if (f.isNull("screen_id")) "" else f.i("screen_id").toString(), listOf("" to "All screens") + scr.map { it.o("screen").i("id").toString() to it.o("screen").s("name") },
                        { set("screen_id" to it.toIntOrNull()) })
                    NumberField("Priority", f.i("priority"), { set("priority" to (it ?: 0)) }, hint = "Higher wins when schedules overlap")
                    Label("Days")
                    Wrap {
                        ScheduleMath.DAYS.forEachIndexed { i, d ->
                            FilterChip(days.getOrNull(i) == '1', { set("days" to days.toCharArray().also { c -> c[i] = if (c[i] == '1') '0' else '1' }.concatToString()) }, label = { Text(d) })
                        }
                        TextButton({ set("days" to "1111100") }) { Text("Weekdays") }
                        TextButton({ set("days" to "1111111") }) { Text("All") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedCard(onClick = { timePick = "start_time" }, modifier = Modifier.weight(1f)) { Column(Modifier.padding(12.dp)) { Muted("Start time"); Text(st, style = MaterialTheme.typography.titleLarge) } }
                        OutlinedCard(onClick = { timePick = "end_time" }, modifier = Modifier.weight(1f)) { Column(Modifier.padding(12.dp)) { Muted("End time"); Text(en, style = MaterialTheme.typography.titleLarge) } }
                    }
                    Muted(if (allDay) "Same as start = all day" else if (overnight) "Ends the next morning (overnight)" else "Same as start = all day")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("start_date" to "From date (optional)", "end_date" to "Until date (optional)").forEach { (k, l) ->
                            OutlinedCard(onClick = { datePick = k }, modifier = Modifier.weight(1f)) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { Muted(l); Text(f.s(k).ifEmpty { "—" }, style = MaterialTheme.typography.titleMedium) }
                                    if (f.s(k).isNotEmpty()) IconButton({ set(k to "") }) { Icon(Icons.Outlined.Close, "Clear") }
                                }
                            }
                        }
                    }
                    Toggle("Time slot is active", f.b("enabled", true), { set("enabled" to it) })
                }
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!isNew) BusyButton("Delete", { confirm.ask("Delete time slot?", "“${s0.s("name")}” will be removed.", "Delete", true) {
                        a.run("del", "Time slot deleted") { s.admin.deleteSchedule(s0.i("id")); onClose(true) } } }, icon = Icons.Outlined.Delete, danger = true)
                    Spacer(Modifier.weight(1f))
                    TextButton({ onClose(false) }) { Text("Cancel") }
                    BusyButton("Save time slot", { a.run("save", "Time slot saved") {
                        val body = obj("name" to f.s("name").ifBlank { "Schedule" }, "playlist_id" to f.i("playlist_id"), "screen_id" to (if (f.isNull("screen_id")) null else f.i("screen_id")),
                            "days" to days, "start_time" to st, "end_time" to en, "start_date" to f.s("start_date").ifEmpty { null }, "end_date" to f.s("end_date").ifEmpty { null },
                            "priority" to f.i("priority"), "enabled" to f.b("enabled", true))
                        if (isNew) s.admin.createSchedule(body) else s.admin.saveSchedule(s0.i("id"), body)
                        onClose(true)
                    } }, primary = true, busy = a.busy == "save")
                }
            }
        }
    }
    timePick?.let { k ->
        val (hh, mm) = f.s(k, "09:00").split(":").map { it.toIntOrNull() ?: 0 }.let { (it.getOrElse(0) { 9 }) to (it.getOrElse(1) { 0 }) }
        val tp = rememberTimePickerState(hh, mm, is24Hour = true)
        AlertDialog(onDismissRequest = { timePick = null }, title = { Text(if (k == "start_time") "Start time" else "End time") }, text = { TimePicker(tp) },
            confirmButton = { TextButton({ set(k to "%02d:%02d".format(tp.hour, tp.minute)); timePick = null }) { Text("OK") } },
            dismissButton = { TextButton({ timePick = null }) { Text("Cancel") } })
    }
    datePick?.let { k ->
        val initial = f.s(k).takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull() }
        val dp = rememberDatePickerState(initialSelectedDateMillis = initial ?: System.currentTimeMillis())
        DatePickerDialog(onDismissRequest = { datePick = null }, confirmButton = { TextButton({
            dp.selectedDateMillis?.let { ms -> set(k to Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()) }; datePick = null }) { Text("OK") } },
            dismissButton = { TextButton({ datePick = null }) { Text("Cancel") } }) { DatePicker(dp) }
    }
}
