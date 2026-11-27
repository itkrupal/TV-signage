package com.kpcc.signage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kpcc.signage.core.DesignDefaults
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.deepMerge
import com.kpcc.signage.core.i
import com.kpcc.signage.core.o
import com.kpcc.signage.core.obj
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.with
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
import com.kpcc.signage.ui.common.LocalToaster
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Segmented
import com.kpcc.signage.ui.common.SliderField
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.kindColor
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Background music: one continuous soundtrack per screen, independent of playlists (music.js). */
@Composable
fun MusicPage() {
    val s = LocalSession.current
    val t = LocalToaster.current
    val screens = rememberLoad("music-screens") { admin.screens() }
    var sid by rememberSaveable { mutableIntStateOf(1) }
    val scr = screens.data?.a("items")?.objects()?.firstOrNull { it.o("screen").i("id") == sid }
    @Suppress("UNCHECKED_CAST")
    val drafts = remember { s.memory.getOrPut("music-drafts") { mutableMapOf<Int, JsonObject>() } as MutableMap<Int, JsonObject> }
    var m by remember(sid) { mutableStateOf(drafts[sid]) }
    var now by remember(sid) { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(scr) { if (scr != null) { if (m == null) m = deepMerge(DesignDefaults.music, scr.o("screen").o("settings").o("music")); now = scr.o("status").o("heartbeat").o("music").takeIf { it.isNotEmpty() } } }
    LaunchedEffect(sid) { s.events.collect { e -> if (e.event == "player" && e.data.i("screen_id") == sid) now = e.data.o("heartbeat").o("music").takeIf { it.isNotEmpty() } } }
    val info = rememberLoad("music-audio") { admin.media(kind = "audio") }
    val byId = info.data?.a("items")?.objects()?.associateBy { it.i("id") }.orEmpty()
    val a = rememberActions()
    var pick by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    fun set(n: JsonObject) { m = n; drafts[sid] = n }
    LoadBox(screens) { data ->
        val mm = m ?: return@LoadBox
        val tracks = mm.a("tracks").objects()
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                PageColumn {
                    Muted("One continuous soundtrack for the TV. It keeps playing across slides, playlists and schedules, and pauses while a video with sound plays.")
                    if (data.a("items").size > 1) Dropdown("Screen", sid.toString(), data.a("items").objects().map { it.o("screen").i("id").toString() to it.o("screen").s("name") }, { sid = it.toInt() })
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(kindColor(if (now != null && !now!!.b("ducked")) Kind.Ok else Kind.Neutral)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Muted("${scr?.o("screen")?.s("name")} · now playing")
                                Text(now?.s("title") ?: if (mm.b("enabled")) "Waiting for the TV…" else "Music is off", style = MaterialTheme.typography.titleMedium)
                                now?.let { Muted(if (it.b("ducked")) "Paused while a video with sound plays" else "At ${Fmt.dur(it.d("position"))}") }
                            }
                        }
                    }
                    Columns(first = {
                        Section("Background music", subtitle = "Plays on the TV continuously", actions = { androidx.compose.material3.Switch(mm.b("enabled"), { v -> set(mm.with("enabled", v)) }) }) {
                            if (tracks.isEmpty()) Empty(Icons.Outlined.MusicNote, "No music yet", "Add MP3 files from the Media Library, or YouTube links.")
                            tracks.forEachIndexed { i, tr ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (tr.s("url").isNotEmpty()) Icons.Outlined.SmartDisplay else Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        val lib = byId[tr.i("media_id")]
                                        Text(if (tr.s("url").isNotEmpty()) tr.s("title", "YouTube") else lib?.s("title") ?: "Audio #${tr.i("media_id")}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Muted(if (tr.s("url").isNotEmpty()) tr.s("url") else lib?.let { "${Fmt.dur(it.d("duration"))} · ${it.s("format")}" } ?: "Library file")
                                    }
                                    IconButton({ if (i > 0) { val l = tracks.toMutableList(); val x = l.removeAt(i); l.add(i - 1, x); set(mm.with("tracks", JsonArray(l))) } }, enabled = i > 0) { Icon(Icons.Outlined.ArrowUpward, "Move up") }
                                    IconButton({ set(mm.with("tracks", JsonArray(tracks.filterIndexed { j, _ -> j != i }))) }) { Icon(Icons.Outlined.Close, "Remove", tint = MaterialTheme.colorScheme.error) }
                                }
                            }
                            BusyButton("Add audio files", { pick = true }, icon = Icons.Outlined.LibraryMusic)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Field("…or paste a YouTube link", url, { url = it }, Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                BusyButton("Add", { a.run("yt") {
                                    val r = s.admin.streamCheck(url.trim())
                                    if (r.s("source") != "youtube") { t.show("Use a YouTube link here, or upload MP3 files to the Media Library", true); return@run }
                                    set(mm.with("tracks", JsonArray(tracks + obj("url" to r.s("url"), "title" to when { r.s("kind") == "playlist" -> "YouTube playlist"; r.s("kind").contains("live") -> "YouTube live"; else -> "YouTube" })))
                                        .with("enabled", true)); url = ""
                                } }, enabled = url.isNotBlank(), busy = a.busy == "yt")
                            }
                        }
                    }, second = {
                        Section("How it plays") {
                            SliderField("Music volume · ${(mm.d("volume", 0.6) * 100).toInt()}%", mm.d("volume", 0.6), 0.0..1.0, 0.05, { v -> set(mm.with("volume", v)) }, hint = "Relative to the TV's volume")
                            Toggle("Pause music while a video or YouTube slide plays with sound", mm.b("duck", true), { v -> set(mm.with("duck", v)) })
                            Toggle("Shuffle the track order", mm.b("shuffle"), { v -> set(mm.with("shuffle", v)) })
                            if (tracks.any { it.s("url").isNotEmpty() }) {
                                Label("YouTube mini player corner")
                                Segmented(listOf("tl" to "↖", "tr" to "↗", "bl" to "↙", "br" to "↘"), mm.s("player_position", "bl"), { v -> set(mm.with("player_position", v)) })
                                Muted("YouTube requires its player to stay visible, so a small player shows while a YouTube track plays")
                            }
                        }
                        Callout("Videos have their own sound, so the music pauses while they play (if the option above is on). Without internet, YouTube tracks are skipped and library files keep playing. Sound goes to the TV's HDMI output — see Settings → Audio.", Kind.Info)
                    })
                }
            }
            if (drafts.containsKey(sid)) Surface(color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Unsaved changes", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    TextButton({ drafts.remove(sid); m = deepMerge(DesignDefaults.music, scr?.o("screen")?.o("settings")?.o("music")) }) { Text("Discard") }
                    BusyButton("Save", { a.run("save", if (mm.b("enabled")) "Music saved — the TV starts it within a few seconds" else "Music saved") {
                        s.admin.saveScreen(sid, obj("settings" to scr!!.o("screen").o("settings").with("music", mm)))
                        drafts.remove(sid); screens.reload()
                    } }, icon = Icons.Outlined.Check, primary = true, busy = a.busy == "save")
                }
            }
        }
        if (pick) MediaPicker("audio", multi = true, action = "Add {n} to music", onClose = { pick = false }) { ms ->
            set(mm.with("tracks", JsonArray(tracks + ms.map { obj("media_id" to it.i("id")) })).with("enabled", true)); info.reload(); pick = false
        }
    }
}
