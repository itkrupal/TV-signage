package com.kpcc.signage.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.dbl
import com.kpcc.signage.core.i
import com.kpcc.signage.core.o
import com.kpcc.signage.core.obj
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.strings
import com.kpcc.signage.core.with
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Columns
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Empty
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.KV
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.ListDetail
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.Loader
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.LocalToaster
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.Meter
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.NumberField
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.SliderField
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.ask
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberConfirm
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

private val TABS = listOf(
    Triple("general", "General", Icons.Outlined.Settings), Triple("audio", "Audio", Icons.Outlined.MusicNote),
    Triple("storage", "Storage", Icons.Outlined.Storage), Triple("security", "Network & security", Icons.Outlined.Security),
    Triple("backups", "Backups", Icons.Outlined.Archive), Triple("about", "About", Icons.Outlined.Info))

@Composable
fun SettingsPage() {
    val w = LocalWindow.current
    var tab by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(w.twoPane) { if (w.twoPane && tab == null) tab = "general" }
    val l = rememberLoad("settings") { admin.settings() }
    LoadBox(l) { data ->
        ListDetail(tab != null, { tab = null }, listFraction = 0.28f, list = {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Muted("All settings are stored locally on the signage PC and survive restarts."); Spacer(Modifier.size(8.dp)) }
                items(TABS) { (k, label, icon) ->
                    ListItem(headlineContent = { Text(label) }, leadingContent = { Icon(icon, null) },
                        colors = ListItemDefaults.colors(containerColor = if (tab == k) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { tab = k })
                }
            }
        }, detail = {
            Column(Modifier.fillMaxSize()) {
                if (!w.twoPane) Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ tab = null }) { Icon(Icons.Outlined.Close, "Back") }
                    Text(TABS.firstOrNull { it.first == tab }?.second ?: "", style = MaterialTheme.typography.titleMedium)
                }
                when (tab) {
                    "general" -> General(data, l)
                    "audio" -> AudioTab()
                    "storage" -> StorageTab()
                    "security" -> Security(data, l)
                    "backups" -> Backups(data)
                    "about" -> About(data)
                    else -> Unit
                }
            }
        })
    }
}

@Composable
private fun General(data: JsonObject, l: Loader<JsonObject>) {
    val s = LocalSession.current
    val c = data.o("config")
    var name by remember { mutableStateOf(data.s("system_name")) }
    var tweaks by remember { mutableStateOf(data.b("session_tweaks")) }
    var browser by remember { mutableStateOf(c.s("browser")) }
    var relogin by remember { mutableStateOf(c["relogin_seconds"].dbl()?.toInt() ?: 10) }
    var hw by remember { mutableStateOf(c.b("hw_video_flags")) }
    var flags by remember { mutableStateOf(c.a("browser_extra_flags").strings().joinToString(" ")) }
    var level by remember { mutableStateOf(c.s("log_level")) }
    val a = rememberActions()
    PageColumn {
        Columns(first = {
            Section("System") {
                Field("System name", name, { name = it }, hint = "Shown in the admin header and on this app's server list")
                Dropdown("Log level", level, listOf("DEBUG", "INFO", "WARNING", "ERROR").map { it to it }, { level = it })
                Toggle("Keep the desktop awake", tweaks, { tweaks = it }, sub = "Disable screen blanking, lock and notifications")
                NumberField("Sign back in after a sign-out", relogin, { relogin = it ?: 10 }, suffix = "sec",
                    hint = if (data.s("login_guard") == "active") "If someone signs out of the desktop, the signage PC signs back in after this delay and the TV resumes."
                        else "Not active on this PC: run  sudo bash scripts/kiosk-login-guard.sh  once to enable it.")
                if (data.s("login_guard") == "active") Badge("Active", Kind.Ok, dot = true) else Badge("Not installed", Kind.Warn, dot = true)
            }
        }, second = {
            Section("Player browser") {
                Dropdown("Browser", browser, listOf("auto" to "Automatic (Chrome, then Chromium)", "chromium" to "Chromium", "google-chrome-stable" to "Google Chrome"), { browser = it },
                    hint = "Detected: ${data.s("browser").ifEmpty { "none — install with: sudo snap install chromium" }}")
                Toggle("Enable VA-API hardware video decoding flags", hw, { hw = it })
                Field("Extra Chromium flags", flags, { flags = it }, hint = "Advanced: space-separated, each starting with --")
            }
        })
        BusyButton("Save settings", { a.run("save", "Settings saved — browser changes apply at the next player restart") {
            l.data = s.admin.saveSettings(obj("system_name" to name, "session_tweaks" to tweaks, "config" to obj("browser" to browser, "hw_video_flags" to hw,
                "browser_extra_flags" to flags, "log_level" to level, "relogin_seconds" to relogin)))
        } }, primary = true, busy = a.busy == "save")
    }
}

@Composable
private fun AudioTab() {
    val s = LocalSession.current
    val l = rememberLoad("audio") { admin.audio() }
    val scr = rememberLoad("audio-scr") { admin.screen(1) }
    var vol by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(l.data) { if (vol == null) l.data?.let { vol = it["volume"].dbl() } }
    val a = rememberActions()
    LoadBox(l) { data ->
        val screen = scr.data?.o("screen") ?: return@LoadBox
        val sound = screen.o("settings").o("video")["muted"]?.toString() == "false"
        PageColumn {
            Columns(first = {
                Section("Sound on the TV", subtitle = "What plays with sound") {
                    Toggle("Play video sound (videos and YouTube slides)", sound, { on -> a.run("snd", if (on) "Videos now play with sound (from the next item)" else "Videos now play muted") {
                        s.admin.saveScreen(1, obj("settings" to screen.o("settings").with("video", screen.o("settings").o("video").with("muted", !on)))); scr.reload() } })
                    Muted("Each playlist item can still override this (item → Sound). Background music is set on the Music page.")
                    SliderField("TV output volume · ${vol?.let { "${(it * 100).toInt()}%" } ?: "—"}", vol ?: 0.8, 0.0..1.0, 0.05, { v -> vol = v },
                        hint = "The system volume of the signage PC; the TV's own volume still applies")
                    BusyButton("Set volume", { a.run("vol", "Volume set") { l.data = s.admin.setAudio(data.s("mode"), data.s("profile").ifEmpty { null }, vol) } }, busy = a.busy == "vol")
                    BusyButton("Play test sound", { a.run("test", "Playing a test chime on the current output") { s.admin.audioTest() } }, icon = Icons.Outlined.PlayArrow, busy = a.busy == "test")
                }
            }, second = {
                Section("Sound output", subtitle = "Which connector the sound is sent to") {
                    if (!data.b("available")) Callout("No audio outputs found (PipeWire not reachable).", Kind.Warn)
                    else {
                        fun set(mode: String, profile: String?) = a.run("mode", "Sound output updated") { l.data = s.admin.setAudio(mode, profile) }
                        OutputOption(data.s("mode") == "follow", true, "Follow the signage display (recommended)",
                            "Sound goes to the HDMI port of the screen the player is on" + (data.s("follow_connector").takeIf { it.isNotEmpty() }?.let { " — now $it" } ?: "") +
                                ". Re-applied automatically after reboots and when the TV is switched off and on.") { set("follow", null) }
                        data.a("outputs").objects().filter { it.b("hdmi") || it.s("profile").contains("analog") }.forEach { o ->
                            OutputOption(data.s("mode") == "manual" && data.s("profile") == o.s("profile"), o.b("available"),
                                o.s("description") + if (o.b("active")) " · active" else "",
                                if (o.a("connectors").isNotEmpty()) "Connector ${o.a("connectors").strings().joinToString()}" else if (o.b("hdmi")) "No display detected on this port" else "Headphone / line out of the PC") { set("manual", o.s("profile")) }
                        }
                    }
                    data.s("last_error").takeIf { it.isNotEmpty() }?.let { Callout(it, Kind.Danger) }
                }
            })
        }
    }
}

@Composable
private fun OutputOption(selected: Boolean, enabled: Boolean, title: String, sub: String, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).selectable(selected, enabled) { onSelect() }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onSelect, enabled = enabled)
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Muted(sub) }
    }
}

@Composable
private fun StorageTab() {
    val s = LocalSession.current
    val l = rememberLoad("storage") { admin.storage() }
    var root by remember { mutableStateOf("") }
    var migrate by remember { mutableStateOf(true) }
    LaunchedEffect(l.data) { l.data?.let { root = it.s("media_root") } }
    val a = rememberActions()
    val confirm = rememberConfirm()
    val t = LocalToaster.current
    LoadBox(l) { d ->
        PageColumn {
            Columns(first = {
                Section("Media folder", subtitle = "Large files live on disk, never in the database") {
                    Field("Location", root, { root = it }, hint = "Absolute path. Sub-folders images/, videos/, banners/ and backgrounds/ are created automatically.")
                    Toggle("Move existing media to the new location", migrate, { migrate = it })
                    if (d.b("exists") && d.b("writable")) Badge("Folder OK and writable", Kind.Ok) else Badge("Folder missing or not writable", Kind.Danger)
                    BusyButton("Apply", { confirm.ask("Change media folder?", if (migrate) "Existing files will be moved to $root. Large libraries can take a while."
                        else "Existing files stay where they are and will show as missing until you move them yourself.", "Change folder") {
                        a.run("apply") { val r = s.admin.changeStorage(root, migrate); l.data = r; t.show("Media folder changed" + if (r.i("moved") > 0) " — ${r.i("moved")} files moved" else "") }
                    } }, primary = true, enabled = root != d.s("media_root"), busy = a.busy == "apply")
                }
            }, second = {
                Section("Disk usage") {
                    Row { Text("${Fmt.bytes(d.d("disk_used"))} used", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Muted("${Fmt.bytes(d.d("disk_free"))} free of ${Fmt.bytes(d.d("disk_total"))}") }
                    Meter(if (d.d("disk_total") > 0) (d.d("disk_used") / d.d("disk_total")).toFloat() else 0f)
                    d.o("categories").forEach { (k, v) -> KV(k.replaceFirstChar { it.uppercase() }, "${v.i("count")} files · ${Fmt.bytes(v.d("bytes"))}") }
                    KV("Thumbnails (cache)", Fmt.bytes(d.d("thumbnails_bytes")))
                    KV("Total media", "${d.i("media_count")} files · ${Fmt.bytes(d.d("media_bytes"))}")
                    if (d.i("missing") > 0) Callout("${d.i("missing")} file(s) are registered but missing on disk. They are skipped during playback.", Kind.Warn)
                }
            })
        }
    }
}

@Composable
private fun Security(data: JsonObject, l: Loader<JsonObject>) {
    val s = LocalSession.current
    val t = LocalToaster.current
    val c = data.o("config")
    var host by remember { mutableStateOf(c.s("bind_host")) }
    var port by remember { mutableStateOf<Int?>(c.i("port")) }
    var nets by remember { mutableStateOf(c.a("allowed_networks").strings().joinToString("\n")) }
    var hours by remember { mutableStateOf<Int?>(c.i("session_hours")) }
    var maxMb by remember { mutableStateOf<Int?>(c.i("max_upload_mb")) }
    var secure by remember { mutableStateOf(c.b("cookie_secure")) }
    var restart by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    val a = rememberActions()
    val confirm = rememberConfirm()
    PageColumn {
        Columns(first = {
            Section("Network access", subtitle = "Who can reach the admin panel") {
                Field("Listen address", host, { host = it }, hint = "0.0.0.0 = all LAN interfaces · 127.0.0.1 = this PC only")
                NumberField("Port", port, { port = it })
                Field("Allowed client networks", nets, { nets = it }, singleLine = false, minLines = 4,
                    hint = "One CIDR per line. Requests from anywhere else are refused — make sure this phone's Wi-Fi network stays in the list.")
                if (restart) Callout("Address or port changes apply after a backend restart (playback is not interrupted).", Kind.Warn) {
                    BusyButton("Restart backend now", { a.run("rb") { s.admin.restartBackend(); t.show("Backend restarting… reconnecting automatically", true) } }, busy = a.busy == "rb")
                }
            }
        }, second = {
            Section("Sessions & uploads") {
                NumberField("Session length", hours, { hours = it }, suffix = "hours")
                NumberField("Maximum upload size", maxMb, { maxMb = it }, suffix = "MB")
                Toggle("Secure cookies", secure, { secure = it }, sub = "Only when served over HTTPS by a reverse proxy (this app then needs an https:// address)")
                Field("Player access token", if (showToken) data.s("player_token") else "•".repeat(24), {}, enabled = false,
                    hint = "Lets a player on another machine fetch content. Local players do not need it.")
                Wrap {
                    BusyButton(if (showToken) "Hide" else "Show", { showToken = !showToken })
                    BusyButton("Regenerate", { confirm.ask("Regenerate player token?", "Players on this PC are relaunched automatically with the new token.", "Regenerate") {
                        a.run("tok", "Player token regenerated") { s.admin.regenerateToken(); l.reload() } } }, busy = a.busy == "tok")
                }
            }
        })
        Callout("Passwords are stored as salted scrypt hashes. All changes require a signed-in administrator, and media access is restricted to the media folder. Admin address on your network: http://${s.server.host}:${c.i("port")}/admin/", Kind.Info)
        BusyButton("Save network & security settings", { a.run("save", "Saved") {
            val r = s.admin.saveSettings(obj("config" to obj("bind_host" to host, "port" to port, "allowed_networks" to nets.split(Regex("\\s+")).filter { it.isNotBlank() },
                "session_hours" to hours, "max_upload_mb" to maxMb, "cookie_secure" to secure)))
            l.data = r; if (r.b("restart_needed")) restart = true
        } }, primary = true, busy = a.busy == "save")
    }
}

@Composable
private fun Backups(data: JsonObject) {
    val s = LocalSession.current
    val t = LocalToaster.current
    val ctx = LocalContext.current
    val l = rememberLoad("backups") { admin.backups() }
    var cfg by remember { mutableStateOf(data.o("backup")) }
    var pending by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val a = rememberActions()
    val confirm = rememberConfirm()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri: Uri? ->
        val name = pending; pending = null
        if (uri != null && name != null) scope.launch {
            try { withContext(Dispatchers.IO) { s.api.download("/api/backups/$name/download") { src -> ctx.contentResolver.openOutputStream(uri)!!.use { src.inputStream().copyTo(it) } } }; t.show("Backup saved") }
            catch (e: Exception) { t.show(e.message ?: "Download failed", true) }
        }
    }
    PageColumn {
        Columns(first = {
            Section("Backups", subtitle = l.data?.s("dir"), actions = { BusyButton("Back up now", { a.run("new") { val r = s.admin.createBackup(); t.show("Backup created: ${r.s("name")}"); l.reload() } },
                icon = Icons.Outlined.Archive, primary = true, busy = a.busy == "new") }) {
                LoadBox(l) { b ->
                    val items = b.a("items").objects()
                    if (items.isEmpty()) Empty(Icons.Outlined.Archive, "No backups yet")
                    items.forEach { x ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(x.s("name"), style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
                                Muted("${Fmt.dateTime(x.d("created"))} · ${Fmt.bytes(x.d("size"))}" + x.o("meta").o("counts").takeIf { it.isNotEmpty() }?.let { " · ${it.i("playlists")} playlists · ${it.i("media")} media" }.orEmpty())
                            }
                            IconButton({ pending = x.s("name"); save.launch(x.s("name")) }) { Icon(Icons.Outlined.Download, "Download") }
                            IconButton({ confirm.ask("Restore this backup?", "Playlists, clocks, screens, schedules and settings will be replaced with the contents of ${x.s("name")}. A safety backup of the current state is made first. Media files are not affected.", "Restore", true) {
                                a.run("rs", "Backup restored") { s.admin.restoreBackup(x.s("name")); l.reload() } } }) { Icon(Icons.Outlined.Restore, "Restore") }
                            IconButton({ confirm.ask("Delete backup?", x.s("name"), "Delete", true) { a.run("del") { s.admin.deleteBackup(x.s("name")); l.reload() } } }) {
                                Icon(Icons.Outlined.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }, second = {
            Section("Automatic backups") {
                Toggle("Back up the database daily", cfg.b("enabled"), { cfg = cfg.with("enabled", it) })
                Field("Time", cfg.s("time"), { cfg = cfg.with("time", it) }, placeholder = "HH:MM")
                NumberField("Keep", cfg.i("keep"), { cfg = cfg.with("keep", it ?: 14) }, suffix = "daily backups")
                BusyButton("Save", { a.run("cfg", "Backup schedule saved") { s.admin.saveSettings(obj("backup" to cfg)) } }, primary = true, busy = a.busy == "cfg")
                Muted("Backups contain the database, configuration and playlist exports — not media files. Copy the media folder separately (e.g. to USB) for a full backup.")
            }
        })
    }
}

@Composable
private fun About(data: JsonObject) {
    val s = LocalSession.current
    PageColumn {
        Section("KPCC Signage", subtitle = "Server version ${data.s("version")}") {
            data.o("paths").forEach { (k, v) -> KV(k.replace("_", " ").replaceFirstChar { it.uppercase() }, v.toString().trim('"'), mono = true) }
            KV("Player control", if (data.s("player_mode") == "systemd") "systemd user services" else "Managed process (development mode)")
            KV("Player browser", data.s("browser").ifEmpty { "not found" }, mono = true)
            Muted("Command line: kpcc-signage check (self-test) · kpcc-signage reset-password · kpcc-signage backup create")
        }
        Section("This app") {
            KV("App version", com.kpcc.signage.BuildConfig.VERSION_NAME)
            KV("Connected to", "${s.server.host}:${s.server.port} as ${s.username}")
        }
    }
}
