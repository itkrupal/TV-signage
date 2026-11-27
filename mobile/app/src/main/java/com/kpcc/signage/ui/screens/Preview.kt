package com.kpcc.signage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.Options
import com.kpcc.signage.core.TYPE_LABEL
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.i
import com.kpcc.signage.core.o
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.playbackBadge
import com.kpcc.signage.core.s
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Columns
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.KV
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.LiveTv
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Segmented
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.kindColor
import com.kpcc.signage.ui.common.kindOf
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberLoad
import com.kpcc.signage.ui.common.LocalToaster
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

@Composable
fun PreviewPage() {
    val s = LocalSession.current
    val screens = rememberLoad("screens") { admin.screens() }
    val playlists = rememberLoad("playlists") { admin.playlists() }
    var sid by rememberSaveable { mutableIntStateOf(1) }
    var mode by rememberSaveable { mutableStateOf("live") }
    var plId by rememberSaveable { mutableStateOf("") }
    var nonce by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(screens.data, sid) { status = screens.data?.a("items")?.objects()?.firstOrNull { it.o("screen").i("id") == sid }?.o("status") }
    LaunchedEffect(sid) { s.events.collect { e -> if (e.event == "player" && e.data.i("screen_id") == sid) status = JsonObject((status ?: JsonObject(emptyMap())) + (e.data as JsonObject)) } }
    LaunchedEffect(playlists.data) { if (plId.isEmpty()) playlists.data?.a("items")?.objects()?.firstOrNull()?.let { plId = it.i("id").toString() } }
    val a = rememberActions()
    fun cmd(action: String, label: String) = a.run(action, label) { s.admin.player(sid, action) }
    LoadBox(screens) { data ->
        PageColumn {
            Muted("Mirrors what the TV shows right now, item by item. Previewing never affects the TV; nothing plays sound here.")
            Segmented(listOf("live" to "Screen output", "playlist" to "Preview a playlist"), mode, { mode = it })
            Columns(first = {
                if (mode == "live") LiveTv(sid, nonce = nonce)
                else plId.toIntOrNull()?.let { LiveTv(sid, playlistId = it, nonce = nonce) }
                Wrap {
                    val items = data.a("items").objects()
                    if (items.size > 1) Dropdown("Screen", sid.toString(), items.map { it.o("screen").i("id").toString() to it.o("screen").s("name") }, { sid = it.toInt() }, Modifier.width(220.dp))
                    if (mode == "playlist") Dropdown("Playlist", plId, playlists.data?.a("items")?.objects().orEmpty().map { it.i("id").toString() to it.s("name") }, { plId = it }, Modifier.width(260.dp))
                    BusyButton("Restart preview", { nonce++ }, icon = Icons.Outlined.Refresh)
                }
            }, second = {
                val hb = status?.o("heartbeat") ?: JsonObject(emptyMap())
                val (pk, pl) = playbackBadge(status?.s("playback"))
                Section("On the TV now", actions = { Badge(pl, kindOf(pk), dot = true) }) {
                    if (hb.isEmpty()) Muted("No heartbeat from the TV player yet. Start the player from the Overview page.")
                    else {
                        val it = hb.o("item")
                        KV("Item", if (it.isNotEmpty()) "${it.i("index") + 1}/${it.i("count")} · ${it.s("title")}" else "—")
                        KV("Type", TYPE_LABEL[it.s("type")] ?: "—")
                        KV("Playlist", hb.o("playlist").s("name", "—"))
                        KV("Update pending", if (hb.b("pending_update")) "Yes — applies after current item" else "No")
                        KV("Player uptime", Fmt.dur(hb.d("uptime")))
                        KV("Errors since start", hb.i("errors").toString())
                    }
                }
                ChannelSwitcher(sid) { nonce++ }
                Section("Remote control", subtitle = "Commands are sent to the TV over the local network") {
                    Wrap {
                        BusyButton("Previous", { cmd("previous", "Previous item") }, icon = Icons.Outlined.SkipPrevious, busy = a.busy == "previous")
                        BusyButton("Next item", { cmd("next", "Skipping to next item") }, icon = Icons.Outlined.SkipNext, busy = a.busy == "next")
                        BusyButton("Apply changes now", { cmd("apply_now", "Restarting playlist with latest content") }, icon = Icons.Outlined.Bolt, busy = a.busy == "apply_now")
                        BusyButton("Identify screen", { cmd("identify", "Showing screen number on the TV") }, icon = Icons.Outlined.GpsFixed, busy = a.busy == "identify")
                        BusyButton("Reload page", { cmd("reload", "Reloading player page") }, icon = Icons.Outlined.Refresh, busy = a.busy == "reload")
                        BusyButton("Restart player", { cmd("restart", "Restarting player") }, icon = Icons.Outlined.RestartAlt, busy = a.busy == "restart")
                    }
                    Muted("Normal edits are applied automatically at the next item boundary, so a video is never cut off mid-play.")
                }
            })
        }
    }
}

/** "Switch channel now": override what a screen plays, for a while or until stopped (channel.js). */
@Composable
fun ChannelSwitcher(screenId: Int, onChange: () -> Unit = {}) {
    val s = LocalSession.current
    val t = LocalToaster.current
    val playlists = rememberLoad("cs-pl", screenId) { admin.playlists() }
    val sched = rememberLoad("cs-sched", screenId) { admin.schedules() }
    var mode by rememberSaveable { mutableStateOf("playlist") }
    var pid by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var sound by rememberSaveable { mutableStateOf(false) }
    var mins by rememberSaveable { mutableStateOf("60") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(30000); tick++ } }
    LaunchedEffect(Unit) { s.events.collect { if (it.event == "manifest") sched.reload() } }
    LaunchedEffect(playlists.data) { if (pid.isEmpty()) playlists.data?.a("items")?.objects()?.firstOrNull()?.let { pid = it.i("id").toString() } }
    val ov = sched.data?.o("active")?.o(screenId.toString())?.o("override")?.takeIf { it.isNotEmpty() }
    val a = rememberActions()
    Section("Switch channel now", subtitle = "Put something on the TV immediately. It overrides schedules, then returns automatically.") {
        if (ov != null) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(kindColor(Kind.Danger).copy(alpha = 0.1f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(10.dp).clip(CircleShape).background(kindColor(Kind.Danger)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(ov.s("playlist_name"), fontWeight = FontWeight.SemiBold)
                    val until = ov.d("until")
                    Muted(if (until > 0) "On air until ${Fmt.time(until)} (${((until - System.currentTimeMillis() / 1000.0) / 60).toInt().coerceAtLeast(0)} min left)".also { tick } else "On air until you switch back")
                }
                BusyButton("Back to schedule", { a.run("stop", "Back to the normal schedule") { s.admin.clearOverride(screenId); sched.reload(); onChange() } },
                    icon = Icons.Outlined.Close, busy = a.busy == "stop")
            }
        }
        Segmented(listOf("playlist" to "A playlist", "link" to "YouTube link"), mode, { mode = it })
        if (mode == "playlist") Dropdown("Playlist", pid, playlists.data?.a("items")?.objects().orEmpty().map { it.i("id").toString() to it.s("name") }, { pid = it })
        else {
            Field("YouTube or stream link", url, { url = it }, placeholder = "https://youtu.be/…", hint = "Video, live stream or playlist link")
            Toggle("Play with sound", sound, { sound = it })
        }
        Dropdown("For how long", mins, Options.DURATIONS, { mins = it })
        BusyButton("Put on air", {
            if (mode == "link" && url.isBlank()) { t.show("Paste a YouTube link first", true); return@BusyButton }
            a.run("go", "Switched — the TV changes now") {
                s.admin.override(screenId, pid.toIntOrNull(), if (mode == "link") url.trim() else null, if (mode == "link") !sound else null, mins.toIntOrNull())
                sched.reload(); playlists.reload(); onChange()
            }
        }, primary = true, icon = Icons.Outlined.Sensors, busy = a.busy == "go", modifier = Modifier.fillMaxWidth())
    }
}
