package com.kpcc.signage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.TYPE_LABEL
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.dbl
import com.kpcc.signage.core.i
import com.kpcc.signage.core.isNull
import com.kpcc.signage.core.o
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.playbackBadge
import com.kpcc.signage.core.s
import com.kpcc.signage.core.sourceReason
import com.kpcc.signage.core.with
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Columns
import com.kpcc.signage.ui.common.KV
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.LiveTv
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.MediaImage
import com.kpcc.signage.ui.common.Meter
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Sparkline
import com.kpcc.signage.ui.common.TileGrid
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.kindColor
import com.kpcc.signage.ui.common.kindOf
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@Composable
fun OverviewPage() {
    val s = LocalSession.current
    val nav = LocalNav.current
    val l = rememberLoad("overview") { admin.overview() }
    var hist by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    LaunchedEffect(l.data) { l.data?.let { hist = it.a("history").objects() } }
    // live updates, same events the web admin listens to
    LaunchedEffect(Unit) {
        s.events.collect { e ->
            val d = l.data ?: return@collect
            when (e.event) {
                "metrics" -> { hist = (hist + e.data.o("point")).takeLast(60); l.data = d.with("metrics", e.data) }
                "player" -> l.data = d.with("screens", JsonArray(d.a("screens").objects().map { sc ->
                    if (sc.o("screen").i("id") == e.data.i("screen_id")) {
                        val st = sc.o("status"); val p = (e.data as? JsonObject) ?: JsonObject(emptyMap())
                        sc.with("status", JsonObject(st + p + ("service" to (if (p.isNull("service")) st.o("service") else p.o("service")))))
                    } else sc }))
                "log" -> l.data = d.with("events", JsonArray((listOf(e.data) + d.a("events")).take(12)))
                "manifest" -> l.reload()
                "net" -> l.data = d.with("net", e.data)
            }
        }
    }
    var tick by remember { mutableLongStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    LoadBox(l) { data ->
        val m = data.o("metrics"); val st = data.o("storage"); val s0 = data.a("screens").objects().firstOrNull()
        PageColumn {
            Muted("${data.o("app").s("system_name")} · version ${data.o("app").s("version")} · backend up ${Fmt.dur(data.o("app").d("uptime") + tick)}")
            TileGrid(4, minTile = 200.dp, max = 4) { i ->
                when (i) {
                    0 -> { val (k, lbl) = playbackBadge(s0?.o("status")?.s("playback"))
                        Stat(Icons.Outlined.PlayArrow, "Playback") {
                            Badge(lbl, kindOf(k), dot = true)
                            Muted(s0?.o("status")?.o("heartbeat")?.o("item")?.s("title")?.ifEmpty { null } ?: "—")
                            val net = data.o("net")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Wifi, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
                                Text(when { net.isNull("online") -> "Internet: checking…"; net.b("online") -> "Internet connected"; else -> "No internet — YouTube slides skipped" },
                                    style = MaterialTheme.typography.bodySmall, color = kindColor(if (net.b("online")) Kind.Ok else Kind.Warn))
                            }
                        } }
                    1 -> Stat(Icons.Outlined.PermMedia, "Media library") {
                        Big("${st.i("media_count")}", "files")
                        Muted("${st.i("images")} images · ${st.i("videos")} videos" + (if (st.i("audio") > 0) " · ${st.i("audio")} audio" else "") +
                            if (st.i("missing") > 0) " · ${st.i("missing")} missing" else "")
                    }
                    2 -> Stat(Icons.Outlined.Storage, "Storage") {
                        Big(Fmt.bytes(st.d("media_bytes")), "media")
                        Meter(if (st.d("disk_total") > 0) (st.d("disk_used") / st.d("disk_total")).toFloat() else 0f)
                        Muted("${Fmt.bytes(st.d("disk_free"))} free of ${Fmt.bytes(st.d("disk_total"))}")
                    }
                    else -> Stat(Icons.Outlined.Memory, "System load") {
                        Big("${m.d("cpu").toInt()}%", "CPU  ${m.o("mem").d("percent").toInt()}% RAM")
                        Sparkline(hist.map { it["cpu"].dbl() }, height = 28.dp)
                    }
                }
            }
            Columns(first = {
                data.a("screens").objects().forEach { ScreenCard(it) }
                Section("Recent activity", actions = { TextButton({ nav.go(Dest.Logs) }) { Text("View all") } }) {
                    val ev = data.a("events").objects()
                    if (ev.isEmpty()) Muted("No events yet.")
                    ev.forEach { EventRow(it) }
                }
            }, second = {
                Section("Quick actions") { QuickPlayer(s0?.o("screen")?.i("id") ?: 1) }
                Section("Go to") {
                    Wrap {
                        BusyButton("Live preview", { nav.go(Dest.Preview) }, icon = Icons.Outlined.Visibility)
                        BusyButton("Media library", { nav.go(Dest.Media) }, icon = Icons.Outlined.PermMedia)
                        BusyButton("Playlists", { nav.go(Dest.Playlists) }, icon = Icons.AutoMirrored.Outlined.PlaylistPlay, primary = true)
                        BusyButton("Displays", { nav.go(Dest.Displays) }, icon = Icons.Outlined.Tv)
                        BusyButton("World clocks", { nav.go(Dest.Clocks) }, icon = Icons.Outlined.Public)
                    }
                }
                Section("System", subtitle = "Signage PC health") {
                    KV("CPU", "${m.d("cpu").toInt()}% · load ${m.a("load").joinToString(" ") { "%.2f".format(it.dbl() ?: 0.0) }}")
                    KV("Memory", "${Fmt.bytes(m.o("mem").d("used"))} / ${Fmt.bytes(m.o("mem").d("total"))}")
                    KV("CPU temperature", m["temp"].dbl()?.let { "$it °C" } ?: "—")
                    KV("GPU clock", m.o("gpu").d("freq_mhz").takeIf { it > 0 }?.let { "${it.toInt()} MHz" } ?: "—")
                    KV("Player memory", Fmt.bytes(m.o("players").values.sumOf { it.d("rss") }))
                    KV("Displays", "${data.o("displays").i("count")} detected via ${data.o("displays").s("backend")}")
                    Muted("Memory ${m.o("mem").d("percent").toInt()}%")
                    Sparkline(hist.map { it["mem"].dbl() }, color = MaterialTheme.colorScheme.secondary)
                    if (data.o("displays").b("mirrored")) Callout("Displays are mirrored. Signage will appear on every mirrored screen — switch to Extended under Displays.", Kind.Warn)
                }
            })
        }
    }
}

@Composable
private fun Stat(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp).height(112.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun Big(v: String, small: String) = Row(verticalAlignment = Alignment.Bottom) {
    Text(v, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.width(6.dp)); Muted(small, Modifier.padding(bottom = 4.dp))
}

@Composable
fun EventRow(e: JsonObject) {
    val k = when (e.s("level")) { "ERROR" -> Kind.Danger; "WARNING" -> Kind.Warn; else -> Kind.Info }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(kindColor(k)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(e.s("message"), style = MaterialTheme.typography.bodyMedium)
            Muted("${e.s("source")} · ${Fmt.ago(e.d("ts"))}")
        }
    }
}

@Composable
fun QuickPlayer(sid: Int) {
    val s = LocalSession.current
    val a = rememberActions()
    Wrap {
        BusyButton("Start player", { a.run("start", "Player started") { s.admin.player(sid, "start") } }, busy = a.busy == "start", icon = Icons.Outlined.PlayArrow)
        BusyButton("Stop player", { a.run("stop", "Player stopped") { s.admin.player(sid, "stop") } }, busy = a.busy == "stop", icon = Icons.Outlined.Stop)
        BusyButton("Restart player", { a.run("restart", "Player restarting") { s.admin.player(sid, "restart") } }, busy = a.busy == "restart", icon = Icons.Outlined.RestartAlt)
        BusyButton("Reload content", { a.run("reload", "Player reloaded") { s.admin.player(sid, "reload") } }, busy = a.busy == "reload", icon = Icons.Outlined.Refresh)
    }
}

/** One signage screen: native follow-mode mirror of the TV, what's on now, and why. */
@Composable
private fun ScreenCard(sc: JsonObject) {
    val st = sc.o("status"); val hb = st.o("heartbeat"); val item = hb.o("item"); val t = sc.o("target")
    val (pk, pl) = playbackBadge(st.s("playback"))
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val elapsed = if (item.d("started_at") > 0) (now - item.d("started_at")) / 1000.0 else 0.0
    Section(sc.o("screen").s("name"), subtitle = "Screen ${sc.o("screen").i("id")} · " + if (t.b("ok")) "${t.s("connector")} — ${t.s("name")}" else t.s("reason", "no display"),
        actions = {
            if (sc.o("override").isNotEmpty()) Badge("On air: ${sc.o("override").s("playlist_name")}", Kind.Danger, dot = true)
            Badge(pl, kindOf(pk), dot = true)
        }) {
        Columns(minWidth = 560.dp, ratio = 0.55f, first = { LiveTv(sc.o("screen").i("id")) }, second = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 72.dp, height = 44.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    if (item.i("media_id") > 0) MediaImage("/api/media/${item.i("media_id")}/thumbnail", Modifier.fillMaxWidth(), androidx.compose.ui.layout.ContentScale.Crop)
                    else Icon(Icons.Outlined.Tv, null)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Muted("Now showing" + if (item.isNotEmpty()) " · ${item.i("index") + 1} of ${item.i("count")} · ${TYPE_LABEL[item.s("type")] ?: ""}" else "")
                    Text(item.s("title").ifEmpty { if (st.s("playback") == "stopped") "Player stopped" else "Waiting for player…" },
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (item.d("duration") > 0) LinearProgressIndicator(progress = { (elapsed / item.d("duration")).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            KV("Playlist", sc.o("playlist").s("name", "—"))
            KV("Why it plays", sourceReason(sc.o("source").s("reason"), sc.o("source").o("schedule").s("name")))
            KV("Display output", if (t.b("ok")) "${t.i("width")}×${t.i("height")} · ${t.o("mode").d("refresh").toInt().takeIf { it > 0 } ?: "?"} Hz" else "—")
            val vp = hb.o("viewport")
            KV("Player viewport", if (vp.isNotEmpty()) "${vp.i("w")}×${vp.i("h")}" + (if (vp.d("dpr", 1.0) != 1.0) " (×${vp.d("dpr")})" else "") else "—")
            val age = st["heartbeat_age"].dbl()
            KV("Last heartbeat", age?.let { if (it < 5) "Just now" else "${it.toInt()} s ago" } ?: "—", valueColor = if ((age ?: 0.0) > 60) kindColor(Kind.Warn) else androidx.compose.ui.graphics.Color.Unspecified)
            KV("Last restart", st.o("service").o("last_restart").d("ts").takeIf { it > 0 }?.let { Fmt.ago(it) } ?: st.o("service").s("since", "—"))
            if (t.b("mirrored")) Callout("This output is mirrored with another display.", Kind.Warn)
            if (t.b("used_fallback")) Callout(t.s("reason"), Kind.Warn)
        })
    }
}
