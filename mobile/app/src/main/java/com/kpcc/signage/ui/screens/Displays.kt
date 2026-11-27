package com.kpcc.signage.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kpcc.signage.core.Options
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.dbl
import com.kpcc.signage.core.i
import com.kpcc.signage.core.isNull
import com.kpcc.signage.core.merge
import com.kpcc.signage.core.o
import com.kpcc.signage.core.obj
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.playbackBadge
import com.kpcc.signage.core.s
import com.kpcc.signage.core.strings
import com.kpcc.signage.core.with
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.KV
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.Label
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.LocalToaster
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.NumberField
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Segmented
import com.kpcc.signage.ui.common.SliderField
import com.kpcc.signage.ui.common.TileGrid
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.ask
import com.kpcc.signage.ui.common.kindColor
import com.kpcc.signage.ui.common.kindOf
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberConfirm
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@Composable
fun DisplaysPage() {
    val s = LocalSession.current
    var tab by rememberSaveable { mutableStateOf(0) }
    val disp = rememberLoad("displays") { admin.displays() }
    val a = rememberActions()
    LaunchedEffect(Unit) { s.events.collect { if (it.event == "displays") disp.reload() } }
    Column(Modifier.fillMaxSize()) {
        TabRow(tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Signage screens") })
            Tab(tab == 1, { tab = 1 }, text = { Text("Physical displays") })
        }
        LoadBox(disp) { d ->
            PageColumn {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted("Physical monitors detected from the operating system, and the signage screens that run on them.", Modifier.weight(1f))
                    BusyButton("Re-detect", { a.run("re", "Displays re-detected") { disp.data = s.admin.displays(refresh = true) } }, icon = Icons.Outlined.Refresh, busy = a.busy == "re")
                }
                if (tab == 0) Screens(d) else Physical(d) { disp.reload() }
            }
        }
    }
}

@Composable
private fun Screens(disp: JsonObject) {
    val s = LocalSession.current
    val l = rememberLoad("dsp-screens") { admin.screens() }
    val playlists = rememberLoad("dsp-pl") { admin.playlists() }
    val boards = rememberLoad("dsp-boards") { admin.clocks() }
    var edit by remember { mutableStateOf<Int?>(null) }
    val a = rememberActions()
    LaunchedEffect(Unit) { s.events.collect { if (it.event == "player") l.reload() } }
    LoadBox(l) { data ->
        data.a("items").objects().forEach { x ->
            val sc = x.o("screen"); val st = x.o("status"); val t = x.o("target"); val set = sc.o("settings")
            val (pk, pl) = playbackBadge(st.s("playback"))
            val id = sc.i("id")
            Section(sc.s("name"), subtitle = "Screen $id · ${x.o("playlist").s("name", "no playlist")}", actions = {
                Badge(pl, kindOf(pk), dot = true); if (!sc.b("enabled", true)) Badge("Disabled") }) {
                KV("Target display", if (sc.o("target").s("connector").isNotEmpty()) "${sc.o("target").s("connector")} (${listOf(sc.o("target").s("vendor"), sc.o("target").s("product")).filter { it.isNotEmpty() }.joinToString(" ")})" else "Primary display")
                KV("Resolved to", if (t.b("ok")) "${t.s("connector")} · ${t.i("width")}×${t.i("height")}" else t.s("reason"), valueColor = if (t.b("ok")) androidx.compose.ui.graphics.Color.Unspecified else kindColor(Kind.Danger))
                KV("Fallback", mapOf("primary" to "Primary display", "any" to "Any other display", "none" to "Wait for display")[set.s("fallback")] ?: "—")
                KV("Theme", set.s("theme")); KV("Window", set.s("window_mode")); KV("Auto-start", if (set.b("autostart")) "Yes" else "No")
                Wrap {
                    BusyButton("Start", { a.run("start$id", "Player started") { s.admin.player(id, "start"); l.reload() } }, icon = Icons.Outlined.PlayArrow, busy = a.busy == "start$id")
                    BusyButton("Stop", { a.run("stop$id", "Player stopped") { s.admin.player(id, "stop"); l.reload() } }, icon = Icons.Outlined.Stop, busy = a.busy == "stop$id")
                    BusyButton("Restart", { a.run("rs$id", "Player restarting") { s.admin.player(id, "restart") } }, icon = Icons.Outlined.RestartAlt, busy = a.busy == "rs$id")
                    BusyButton("Identify", { a.run("id$id", "Look at the TV: the screen number is shown") { s.admin.player(id, "identify") } }, icon = Icons.Outlined.GpsFixed, busy = a.busy == "id$id")
                    BusyButton("Configure", { edit = id }, icon = Icons.Outlined.Settings, primary = true)
                }
                if (t.b("used_fallback")) Callout(t.s("reason"), Kind.Warn)
                if (t.b("mirrored")) Callout("Target output is mirrored — signage will also appear on the mirrored display. Switch to Extended under Physical displays.", Kind.Warn)
            }
        }
        BusyButton("Add another signage screen", { a.run("add") { val n = s.admin.createScreen("Screen ${data.a("items").size + 1}"); l.reload(); edit = n.i("id") } }, icon = Icons.Outlined.Add, busy = a.busy == "add")
        edit?.let { id -> ScreenEditor(id, disp, playlists.data?.a("items")?.objects().orEmpty(), boards.data?.a("items")?.objects().orEmpty()) { ch -> edit = null; if (ch) l.reload() } }
    }
}

@Composable
private fun ScreenEditor(id: Int, disp: JsonObject, playlists: List<JsonObject>, boards: List<JsonObject>, onClose: (Boolean) -> Unit) {
    val s = LocalSession.current
    val l = rememberLoad("scr-ed", id) { admin.screen(id).o("screen") }
    var sc by remember(id) { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(l.data) { if (sc == null) sc = l.data }
    var tab by remember { mutableStateOf(0) }
    val a = rememberActions()
    val confirm = rememberConfirm()
    Dialog(onDismissRequest = { onClose(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(10.dp), shape = RoundedCornerShape(20.dp)) {
            val x = sc
            if (x == null) { LoadBox(l) {}; return@Surface }
            val st = x.o("settings")
            fun set(vararg p: Pair<String, Any?>) { sc = x.with(*p) }
            fun setSt(vararg p: Pair<String, Any?>) { sc = x.with("settings", st.with(*p)) }
            fun sub(k: String, vararg p: Pair<String, Any?>) { sc = x.with("settings", st.merge(k, *p)) }
            Column {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Configure · ${x.s("name")}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton({ onClose(false) }) { Icon(Icons.Outlined.Close, "Close") }
                }
                ScrollableTabRow(tab, edgePadding = 8.dp) {
                    listOf("Display & startup", "Content & look", "Playback", "Idle & recovery").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tab) {
                        0 -> {
                            Field("Screen name", x.s("name"), { set("name" to it) })
                            Toggle("Screen enabled", x.b("enabled", true), { set("enabled" to it) })
                            val mons = disp.a("monitors").objects()
                            Dropdown("Target physical display", x.o("target").s("connector"), listOf("" to "Primary display (automatic)") + mons.map { m ->
                                m.s("connector") to "${m.s("connector")} — ${m.s("display_name")}" + if (m.o("current_mode").isNotEmpty()) " (${m.o("current_mode").i("width")}×${m.o("current_mode").i("height")})" else " (off)" },
                                { c -> val m = mons.firstOrNull { it.s("connector") == c }
                                    set("target" to (m?.let { obj("connector" to it.s("connector"), "vendor" to it["vendor"], "product" to it["product"], "serial" to it["serial"]) } ?: obj())) },
                                hint = "Matched by EDID identity first, so moving the cable to another port still works")
                            Dropdown("If the display is unavailable", st.s("fallback"), listOf("primary" to "Fall back to the primary display", "any" to "Use any other connected display", "none" to "Wait until it is reconnected"), { setSt("fallback" to it) })
                            Dropdown("Window mode", st.s("window_mode"), listOf("kiosk" to "Kiosk — true fullscreen, no browser UI (recommended)", "fullscreen" to "Fullscreen app window", "window" to "Window (testing only)"), { setSt("window_mode" to it) })
                            Toggle("Start this player automatically after boot", st.b("autostart"), { setSt("autostart" to it) })
                            Toggle("Hide mouse cursor", st.b("hide_cursor"), { setSt("hide_cursor" to it) })
                            Callout("Resolution, refresh rate, orientation and scaling are properties of the physical display — set them under Physical displays. Changing the target display relaunches the player on the new output.", Kind.Info)
                        }
                        1 -> {
                            Dropdown("Default playlist", if (x.isNull("default_playlist_id")) "" else x.i("default_playlist_id").toString(), listOf("" to "Global default playlist") + playlists.map { it.i("id").toString() to it.s("name") },
                                { set("default_playlist_id" to it.toIntOrNull()) }, hint = "Used when no schedule applies")
                            Dropdown("Theme", st.s("theme"), Options.SCREEN_THEMES, { setSt("theme" to it) })
                            Dropdown("Screen background", st.o("background").s("type"), listOf("theme" to "Theme background", "color" to "Solid colour"), { sub("background", "type" to it) })
                            if (st.o("background").s("type") == "color") Field("Background colour", st.o("background").s("color"), { sub("background", "color" to it) }, hint = "Hex colour")
                            Field("Brand name", st.o("brand").s("name"), { sub("brand", "name" to it) })
                            Field("Tagline", st.o("brand").s("tagline"), { sub("brand", "tagline" to it) })
                            Dropdown("Default transition", st.s("transition"), Options.TRANSITIONS.drop(1), { setSt("transition" to it) })
                            SliderField("Transition time · ${st.i("transition_ms")} ms", st.d("transition_ms"), 0.0..3000.0, 100.0, { setSt("transition_ms" to it.toInt()) })
                        }
                        2 -> {
                            NumberField("Image duration", st.i("image_duration"), { setSt("image_duration" to it) }, suffix = "sec")
                            NumberField("Clock screen duration", st.i("clock_duration"), { setSt("clock_duration" to it) }, suffix = "sec")
                            NumberField("Layout screen duration", st.i("layout_duration"), { setSt("layout_duration" to it) }, suffix = "sec")
                            Dropdown("Image fit", st.s("fit"), listOf("contain" to "Contain (no crop)", "cover" to "Cover (fill)", "stretch" to "Stretch"), { setSt("fit" to it) })
                            Dropdown("Behind contained images", st.s("backdrop"), listOf("blur" to "Blurred copy", "theme" to "Theme", "black" to "Black"), { setSt("backdrop" to it) })
                            Toggle("Play video audio", !st.o("video").b("muted"), { sub("video", "muted" to !it) })
                            SliderField("Volume · ${(st.o("video").d("volume") * 100).toInt()}%", st.o("video").d("volume"), 0.0..1.0, 0.05, { sub("video", "volume" to it) })
                            NumberField("Maximum video length", st.o("video").i("max_seconds"), { sub("video", "max_seconds" to (it ?: 0)) }, suffix = "sec", hint = "0 = always play to the end")
                        }
                        else -> {
                            val idle = st.o("idle")
                            Dropdown("When nothing can play", idle.s("mode"), listOf("clock" to "Show a world clock", "logo" to "Show brand name / message", "black" to "Black screen"), { sub("idle", "mode" to it) })
                            if (idle.s("mode") == "clock") Dropdown("Idle clock board", if (idle.isNull("clock_board_id")) "" else idle.i("clock_board_id").toString(),
                                listOf("" to "First board") + boards.map { it.i("id").toString() to it.s("name") }, { sub("idle", "clock_board_id" to it.toIntOrNull()) })
                            else Field("Idle message", idle.s("message"), { sub("idle", "message" to it) })
                            val r = st.o("restart")
                            NumberField("Watchdog timeout", r.i("watchdog_seconds"), { sub("restart", "watchdog_seconds" to it) }, suffix = "sec", hint = "Restart the player if it stops reporting for this long")
                            NumberField("Reopen after the window is closed", r["reopen_seconds"].dbl() ?: 10.0, { sub("restart", "reopen_seconds" to it) }, suffix = "sec",
                                hint = "If someone closes the signage (e.g. Alt+F4) or the browser crashes, it reopens after this delay")
                            Field("Daily page refresh", r.s("daily_reload"), { sub("restart", "daily_reload" to it) }, placeholder = "HH:MM", hint = "Fresh start at a quiet time (applied between items); empty = off")
                            Field("Daily browser restart", r.s("browser_restart"), { sub("restart", "browser_restart" to it) }, placeholder = "HH:MM", hint = "Full Chromium restart; empty = off")
                        }
                    }
                }
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BusyButton("Delete screen", { confirm.ask("Delete screen?", "“${x.s("name")}” and its player will be removed.", "Delete", true) {
                        a.run("del", "Screen deleted") { s.admin.deleteScreen(id); onClose(true) } } }, icon = Icons.Outlined.Delete, danger = true)
                    Spacer(Modifier.weight(1f))
                    TextButton({ onClose(false) }) { Text("Cancel") }
                    BusyButton("Save settings", { a.run("save", "Screen settings saved") {
                        s.admin.saveScreen(id, obj("name" to x.s("name"), "enabled" to x.b("enabled", true), "target" to x.o("target"), "default_playlist_id" to x["default_playlist_id"], "settings" to st))
                        onClose(true) } }, primary = true, busy = a.busy == "save")
                }
            }
        }
    }
}

@Composable
private fun Physical(disp: JsonObject, reload: () -> Unit) {
    val s = LocalSession.current
    val mons = disp.a("monitors").objects()
    fun initial() = obj("layout" to if (disp.b("mirrored")) "mirror" else "extend", "monitors" to mons.map { m ->
        obj("connector" to m.s("connector"), "enabled" to m.b("enabled"), "mode" to (m.o("current_mode").s("id").ifEmpty { m.a("modes").objects().firstOrNull { it.b("preferred") }?.s("id") }),
            "scale" to m.o("logical").d("scale", 1.0), "transform" to m.o("logical").s("transform", "normal"), "primary" to m.b("primary")) })
    var cfg by remember(disp) { mutableStateOf(initial()) }
    var persistent by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf(mons.firstOrNull()?.s("connector")) }
    val ro = disp.s("backend") != "mutter"
    val a = rememberActions()
    val confirm = rememberConfirm()
    fun setMon(c: String, vararg p: Pair<String, Any?>) {
        val primary = p.any { it.first == "primary" && it.second == true }
        cfg = cfg.with("monitors", JsonArray(cfg.a("monitors").objects().map { m -> if (m.s("connector") == c) m.with(*p) else if (primary) m.with("primary", false) else m }))
    }
    if (disp.b("mirrored")) Callout("Displays are mirrored. Every mirrored screen shows the same picture, so signage would also cover the desk monitor. Choose Extended below and apply to give the signage its own display.", Kind.Warn)
    if (disp.a("errors").isNotEmpty() && ro) Callout("Detection fallback in use (${disp.s("backend")}). ${disp.s("note")} ${disp.a("errors").strings().joinToString(" · ")}", Kind.Info)
    Section("Layout", subtitle = "Detected via " + if (disp.s("backend") == "mutter") "GNOME Mutter (D-Bus) — real connectors and EDID" else disp.s("backend"),
        actions = { if (!disp.isNull("profile")) Badge("KPCC profile saved", Kind.Accent) }) { LayoutMap(disp, sel) { sel = it } }
    TileGrid(mons.size, minTile = 320.dp, max = 2) { k ->
        val m = mons[k]
        val c = cfg.a("monitors").objects().firstOrNull { it.s("connector") == m.s("connector") } ?: return@TileGrid
        val modes = m.a("modes").objects().filter { !it.b("interlaced") }
        val mode = modes.firstOrNull { it.s("id") == c.s("mode") }
        val sizes = modes.map { "${it.i("width")}x${it.i("height")}" }.distinct()
        val rates = modes.filter { mode != null && it.i("width") == mode.i("width") && it.i("height") == mode.i("height") }
        ElevatedCard(Modifier.fillMaxWidth().clickable { sel = m.s("connector") }, ) {
            Column(Modifier.padding(14.dp).then(if (sel == m.s("connector")) Modifier else Modifier), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.s("display_name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Badge(if (m.b("primary")) "Primary" else "Secondary", if (m.b("primary")) Kind.Accent else Kind.Neutral)
                    Spacer(Modifier.size(4.dp)); Badge(if (m.b("enabled")) "On" else "Off", if (m.b("enabled")) Kind.Ok else Kind.Neutral, dot = true)
                }
                KV("Connector", m.s("connector"), mono = true)
                KV("Manufacturer / model", "${m.s("vendor", "—")} · ${m.s("product", "—")}")
                KV("Serial", m.s("serial", "—"), mono = true)
                KV("Current mode", m.o("current_mode").takeIf { it.isNotEmpty() }?.let { "${it.i("width")}×${it.i("height")} @ ${it.d("refresh")} Hz" } ?: "Disabled")
                KV("Position · scale", m.o("logical").takeIf { it.isNotEmpty() }?.let { "${it.i("x")},${it.i("y")} · ${it.d("scale")}×" } ?: "—")
                KV("Max resolution", m.a("modes").objects().maxByOrNull { it.i("width") * it.i("height") }?.let { "${it.i("width")}×${it.i("height")}" } ?: "—")
                if (!ro) {
                    Dropdown("Resolution", mode?.let { "${it.i("width")}x${it.i("height")}" } ?: "", sizes.map { it to it.replace("x", "×") }, { v ->
                        modes.filter { "${it.i("width")}x${it.i("height")}" == v }.maxByOrNull { it.d("refresh") }?.let { best -> setMon(m.s("connector"), "mode" to best.s("id")) } })
                    Dropdown("Refresh rate", c.s("mode"), rates.map { it.s("id") to "%.2f Hz".format(it.d("refresh")) }, { setMon(m.s("connector"), "mode" to it) })
                    Dropdown("Orientation", c.s("transform"), Options.ORIENT, { setMon(m.s("connector"), "transform" to it) })
                    Dropdown("Scale", c.d("scale").toString(), (mode?.a("scales")?.mapNotNull { it.dbl() } ?: listOf(1.0)).map { it.toString() to "${(it * 100).toInt()}%" },
                        { setMon(m.s("connector"), "scale" to it.toDouble()) }, hint = if (c.d("scale") != 1.0) "Use 100% on signage outputs for pixel-exact 4K" else null)
                    Toggle("Enabled", c.b("enabled"), { setMon(m.s("connector"), "enabled" to it) })
                    Toggle("Primary display", c.b("primary"), { if (it) setMon(m.s("connector"), "primary" to true) })
                }
                if (mode != null && mode.i("width") >= 3840 && mode.d("refresh") > 31 && m.s("connector").startsWith("HDMI"))
                    Callout("HD Graphics 530's HDMI port is HDMI 1.4: 4K is limited to 30 Hz. Use DisplayPort for 4K60.", Kind.Warn)
            }
        }
    }
    if (ro) Callout("Display settings can only be changed from KPCC under a GNOME (Mutter) session. Current backend: ${disp.s("backend")}.", Kind.Info)
    else Section("Apply configuration") {
        Label("Arrangement")
        Segmented(listOf("extend" to "Extended (recommended)", "mirror" to "Mirrored"), cfg.s("layout"), { cfg = cfg.with("layout", it) })
        Toggle("Also persist in GNOME settings", persistent, { persistent = it }, sub = "Needs confirmation at the PC within 20 seconds or it reverts")
        Wrap {
            BusyButton("Reset", { cfg = initial() }, enabled = cfg != initial())
            BusyButton("Apply configuration", {
                confirm.ask("Apply display configuration?", "Screens may flicker for a moment. The layout is saved as the KPCC display profile and re-applied automatically after reboot or reconnection." +
                    if (persistent) " You chose to also persist it in GNOME: someone must confirm the dialog on the PC within 20 seconds or it reverts." else "", "Apply now") {
                    a.run("apply", "Display configuration applied") { s.admin.applyDisplays(cfg.with("persistent" to persistent, "auto_apply" to true)); reload() }
                }
            }, icon = Icons.Outlined.Check, primary = true, busy = a.busy == "apply")
        }
        if (!disp.isNull("profile")) Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("A KPCC display profile is saved and re-applied at startup and when displays reconnect.", Modifier.weight(1f))
            TextButton({ a.run("rm", "Display profile removed") { s.admin.deleteDisplayProfile(); reload() } }) { Text("Remove profile") }
        }
    }
}

/** Monitor arrangement, scaled into a box (mirrored outputs drawn as one). */
@Composable
private fun LayoutMap(disp: JsonObject, sel: String?, onSel: (String) -> Unit) {
    val mons = disp.a("monitors").objects().filter { it.o("logical").isNotEmpty() }
    if (mons.isEmpty()) { Muted("No active displays"); return }
    val maxX = mons.maxOf { it.o("logical").i("x") + it.o("logical").i("width") }.coerceAtLeast(1)
    val maxY = mons.maxOf { it.o("logical").i("y") + it.o("logical").i("height") }.coerceAtLeast(1)
    val signage = disp.a("screens").objects().filter { it.o("resolved").b("ok") }.map { it.o("resolved").s("connector") }.toSet()
    val groups = mons.groupBy { "${it.o("logical").i("x")},${it.o("logical").i("y")}" }.values
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(maxX.toFloat() / maxY * 1.15f)) {
        val sx = maxWidth / maxX.toFloat() * 0.94f; val sy = maxHeight / maxY.toFloat() * 0.9f
        groups.forEach { g ->
            val l = g.first().o("logical")
            val on = g.any { it.s("connector") == sel }
            Box(Modifier.offset(x = sx * l.i("x").toFloat() + maxWidth * 0.03f, y = sy * l.i("y").toFloat() + maxHeight * 0.05f)
                .size(sx * l.i("width").toFloat() * 0.97f, sy * l.i("height").toFloat() * 0.95f)
                .clip(RoundedCornerShape(8.dp))
                .background(if (g.any { it.s("connector") in signage }) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                .clickable { onSel(g.first().s("connector")) }.padding(6.dp)) {
                Column {
                    g.forEach { Text(it.s("connector"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium); Muted(it.s("display_name")) }
                    Muted("${l.i("width")}×${l.i("height")}" + if (g.size > 1) " · mirrored" else "")
                    if (l.b("primary")) Text("★ Primary", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
