package com.kpcc.signage.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kpcc.signage.core.Admin
import com.kpcc.signage.core.DesignDefaults
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.Options
import com.kpcc.signage.core.QrPayload
import com.kpcc.signage.core.TYPE_LABEL
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.dbl
import com.kpcc.signage.core.deepMerge
import com.kpcc.signage.core.i
import com.kpcc.signage.core.int
import com.kpcc.signage.core.isNull
import com.kpcc.signage.core.merge
import com.kpcc.signage.core.o
import com.kpcc.signage.core.obj
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.with
import com.kpcc.signage.core.without
import com.kpcc.signage.core.ytId
import com.kpcc.signage.core.ytThumb
import com.kpcc.signage.data.Session
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Columns
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Empty
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.Label
import com.kpcc.signage.ui.common.ListDetail
import com.kpcc.signage.ui.common.LiveTv
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.LocalToaster
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.MediaImage
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.NumberField
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.QrImage
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Segmented
import com.kpcc.signage.ui.common.SignagePlayer
import com.kpcc.signage.ui.common.SliderField
import com.kpcc.signage.ui.common.TileGrid
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.ask
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberConfirm
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private data class AddType(val type: String, val icon: ImageVector, val label: String, val sub: String)
private val ADD = listOf(
    AddType("image", Icons.Outlined.Image, "Images", "Photos, posters, banners"),
    AddType("video", Icons.Outlined.Movie, "Videos", "MP4 files from the library"),
    AddType("youtube", Icons.Outlined.SmartDisplay, "YouTube / stream", "Video, live or playlist link"),
    AddType("clock", Icons.Outlined.AccessTime, "World clock", "Full-screen time zones"),
    AddType("split", Icons.Outlined.VerticalSplit, "Clock + banner", "Media beside a clock panel"),
    AddType("promo", Icons.Outlined.ViewQuilt, "Info screen", "Title, bullet points, media"),
    AddType("qr", Icons.Outlined.QrCode2, "Scan me (QR)", "Link, contact or Wi-Fi code"),
    AddType("playlist", Icons.AutoMirrored.Outlined.PlaylistPlay, "Another playlist", "Queue a whole playlist here"),
)
fun typeIcon(t: String) = ADD.firstOrNull { it.type == t }?.icon ?: if (t == "idle") Icons.Outlined.PauseCircle else Icons.Outlined.Image

private var keySeq = 0
private fun newKey() = "k${++keySeq}"
private fun blank(type: String, vararg extra: Pair<String, Any?>) = obj("type" to type, "title" to "", "media_id" to null, "clock_board_id" to null,
    "duration" to null, "enabled" to true, "transition" to null, "options" to obj()).with(*extra).with("_k", newKey())

/** Editor state for one playlist, kept above the list/detail layout so folding never loses unsaved edits. */
@Stable
class PlaylistEditor(val id: Int) {
    var loaded by mutableStateOf<JsonObject?>(null)
    val items = mutableStateListOf<JsonObject>()
    var name by mutableStateOf("")
    var description by mutableStateOf("")
    var settings by mutableStateOf(JsonObject(emptyMap()))
    var dirty by mutableStateOf(false)
    var tab by mutableStateOf(0)
    var error by mutableStateOf<String?>(null)

    val design: JsonObject get() = settings.o("design")

    suspend fun load(a: Admin) {
        try {
            val d = a.playlist(id)
            loaded = d; items.clear(); items.addAll(d.a("items").objects().map { it.with("_k", newKey()) })
            name = d.s("name"); description = d.s("description")
            settings = d.o("settings").with("design", DesignDefaults.mergeDesign(d.o("settings").o("design")))
            dirty = false; error = null
        } catch (e: Exception) { error = e.message }
    }
    fun change(block: () -> Unit) { block(); dirty = true }
    fun setSettings(vararg p: Pair<String, Any?>) = change { settings = settings.with(*p) }
    fun setDesign(d: JsonObject) = change { settings = settings.with("design", d) }

    fun body(): JsonObject = obj("name" to name, "description" to description, "settings" to settings,
        "items" to items.map { it -> obj("type" to it.s("type"), "title" to it["title"], "media_id" to it["media_id"], "clock_board_id" to it["clock_board_id"],
            "duration" to (it["duration"].int()?.takeIf { d -> d > 0 }), "enabled" to it.b("enabled", true), "transition" to it["transition"], "options" to it.o("options")) })
}

private fun itemTitle(it: JsonObject, index: Map<Int, JsonObject>): String =
    if (it.s("type") == "playlist") "Playlist: ${index[it.o("options").i("playlist_id")]?.s("name") ?: "(deleted)"}"
    else it.s("title").ifEmpty { it.s("media_title").ifEmpty { TYPE_LABEL[it.s("type")] ?: it.s("type") } }

private fun itemSeconds(it: JsonObject, settings: JsonObject, index: Map<Int, JsonObject>): Double? {
    val dur = it["duration"].dbl()?.takeIf { d -> d > 0 }
    return when {
        it.s("type") == "playlist" -> index[it.o("options").i("playlist_id")]?.d("total_seconds")
        dur != null -> dur
        it.s("type") == "video" -> it.d("media_duration").takeIf { d -> d > 0 } ?: 30.0
        it.s("type") == "image" -> settings["image_duration"].dbl() ?: 12.0
        it.s("type") == "youtube" -> null
        it.s("type") == "clock" -> 30.0
        else -> 20.0
    }
}

private fun itemThumb(it: JsonObject): String? = if (it.s("type") == "youtube") ytThumb(it.o("options").s("url")) else it.s("thumb").ifEmpty { null }

@Composable
fun PlaylistsPage() {
    val s = LocalSession.current
    val nav = LocalNav.current
    val list = rememberLoad("pl-list") { admin.playlists() }
    val boards = rememberLoad("pl-boards") { admin.clocks() }
    var sel by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(nav.playlistToOpen) { nav.playlistToOpen?.let { sel = it; nav.playlistToOpen = null; list.reload() } }
    val a = rememberActions()
    val items = list.data?.a("items")?.objects().orEmpty()
    val index = items.associateBy { it.i("id") }
    val w = LocalWindow.current
    LaunchedEffect(items.size, w.twoPane) { if (sel == null && w.twoPane) items.firstOrNull()?.let { sel = it.i("id") } }
    @Suppress("UNCHECKED_CAST")
    val editors = remember { s.memory.getOrPut("pl-editors") { mutableMapOf<Int, PlaylistEditor>() } as MutableMap<Int, PlaylistEditor> }
    val create: () -> Unit = { a.run("new") { val p = s.admin.createPlaylist("New playlist"); list.reload(); sel = p.i("id") } }
    LoadBox(list) {
        ListDetail(showDetail = sel != null, onBack = { sel = null }, listFraction = 0.32f, list = {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Muted("A playlist is a channel: content that loops, plus an optional screen design with ads, a ticker and your logo.")
                    Spacer(Modifier.size(8.dp))
                    BusyButton("New playlist", create, icon = Icons.Outlined.Add, primary = true, busy = a.busy == "new", modifier = Modifier.fillMaxWidth())
                }
                if (items.isEmpty()) item { Empty(Icons.AutoMirrored.Outlined.PlaylistPlay, "No playlists", "Create your first playlist.") }
                items(items, key = { it.i("id") }) { p ->
                    val on = p.i("id") == sel
                    val dirty = editors[p.i("id")]?.dirty == true
                    ListItem(
                        headlineContent = { Text(p.s("name") + if (dirty) " •" else "", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${p.i("enabled_items")} items · ${Fmt.dur(p.d("total_seconds"))}") },
                        leadingContent = { Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, null) },
                        trailingContent = { if (p.b("is_default")) Badge("Default", Kind.Accent) },
                        colors = ListItemDefaults.colors(containerColor = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { sel = p.i("id") })
                }
            }
        }, detail = {
            val id = sel
            if (id == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Empty(Icons.AutoMirrored.Outlined.PlaylistPlay, "Choose a playlist") }
            else {
                val ed = editors.getOrPut(id) { PlaylistEditor(id) }
                Editor(ed, index, boards.data?.a("items")?.objects().orEmpty(), onList = { list.reload() },
                    onDeleted = { editors.remove(id); sel = null; list.reload() }, onOpen = { sel = it; list.reload() }, onBack = { sel = null })
            }
        })
    }
}

@Composable
private fun Editor(ed: PlaylistEditor, index: Map<Int, JsonObject>, boards: List<JsonObject>, onList: () -> Unit, onDeleted: () -> Unit, onOpen: (Int) -> Unit, onBack: () -> Unit) {
    val s = LocalSession.current
    val t = LocalToaster.current
    val w = LocalWindow.current
    val a = rememberActions()
    val confirm = rememberConfirm()
    LaunchedEffect(ed.id) { if (ed.loaded == null) ed.load(s.admin) }
    var picker by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var preview by remember { mutableStateOf<Pair<String?, String>?>(null) }
    val p = ed.loaded
    if (p == null) {
        val e = ed.error
        if (e != null) com.kpcc.signage.ui.common.ErrorBox(e) { a.run { ed.load(s.admin) } }
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        return
    }
    val st = ed.settings
    val enabled = ed.items.filter { it.b("enabled", true) }
    val total = enabled.sumOf { itemSeconds(it, st, index) ?: 0.0 }
    val open = enabled.any { it.s("type") == "youtube" && it["duration"].dbl() == null }
    val layout = Options.LAYOUTS.firstOrNull { it.first == ed.design.s("layout") }?.second ?: "Full screen"

    fun save(apply: Boolean) = a.run(if (apply) "apply" else "save") {
        if (!apply) { s.admin.savePlaylist(ed.id, ed.body()); t.show("Saved — the TV switches over after the current item") }
        else {
            val on = s.admin.savePlaylistAndApply(ed.id, ed.body())
            t.show(if (on.isNotEmpty()) "Saved and applied — ${on.joinToString()} restarted with the new content" else "Saved — this playlist is not playing on any screen right now", on.isEmpty())
        }
        ed.load(s.admin); onList()
    }
    fun add(type: String) {
        when (type) {
            "image", "video" -> picker = type
            "playlist" -> { val other = index.values.firstOrNull { it.i("id") != ed.id } ?: return t.show("Create another playlist first", true)
                editing = blank("playlist", "options" to obj("playlist_id" to other.i("id"))).with("_new", true) }
            else -> {
                val b = boards.firstOrNull()
                if ((type == "clock" || type == "split") && b == null) return t.show("Create a world clock board first", true)
                editing = when (type) {
                    "clock" -> blank("clock", "clock_board_id" to b!!.i("id"), "title" to "World Clock", "duration" to 30, "board_name" to b.s("name"))
                    "split" -> blank("split", "clock_board_id" to b!!.i("id"), "title" to "Clock + Banner", "duration" to 20, "board_name" to b.s("name"),
                        "options" to obj("clock_side" to "right", "ratio" to 0.36, "max_cities" to 4))
                    "promo" -> blank("promo", "title" to "Information screen", "duration" to 30, "options" to obj("badge" to "RECEPTION", "title" to "Welcome",
                        "subtitle" to "", "body" to "", "footer" to "", "media_side" to "left", "show_clock" to true))
                    "qr" -> blank("qr", "title" to "Scan me", "duration" to 20, "options" to DesignDefaults.qr.with("kind" to "contact", "title" to "Scan me", "subtitle" to "", "accent" to ""))
                    else -> blank("youtube", "options" to obj("url" to "", "muted" to null, "start" to 0, "captions" to false))
                }.with("_new", true)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!w.twoPane) IconButton(onBack) { Icon(Icons.Outlined.Close, "Back to list") }
                androidx.compose.material3.OutlinedTextField(ed.name, { v -> ed.change { ed.name = v } }, Modifier.weight(1f), singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium, label = { Text("Playlist name") })
            }
            Muted("${enabled.size} items · ${if (open) "open-ended (has a stream)" else "loop ≈ ${Fmt.dur(total)}"} · $layout")
            Wrap {
                if (p.b("is_default")) Badge("Default", Kind.Accent)
                else BusyButton("Set default", { a.run("def", "Set as default playlist") { s.admin.setDefaultPlaylist(ed.id); ed.load(s.admin); onList() } }, icon = Icons.Outlined.Star, busy = a.busy == "def")
                BusyButton("Preview", { preview = null to "Plays the whole playlist in a loop." }, icon = Icons.Outlined.Visibility, primary = true)
                BusyButton("Duplicate", { a.run("dup", "Playlist duplicated") { val n = s.admin.duplicatePlaylist(ed.id); onOpen(n.i("id")) } }, icon = Icons.Outlined.ContentCopy, busy = a.busy == "dup")
                BusyButton("Delete", { confirm.ask("Delete playlist?", "“${p.s("name")}” and its schedules will be deleted. Media files are kept.", "Delete", true) {
                    a.run("del", "Playlist deleted") { s.admin.deletePlaylist(ed.id); onDeleted() } } }, icon = Icons.Outlined.Delete, danger = true)
            }
        }
        TabRow(ed.tab) {
            Tab(ed.tab == 0, { ed.tab = 0 }, text = { Text("Content (${ed.items.size})", maxLines = 1) })
            Tab(ed.tab == 1, { ed.tab = 1 }, text = { Text("Screen design", maxLines = 1) })
            Tab(ed.tab == 2, { ed.tab = 2 }, text = { Text("Settings", maxLines = 1) })
        }
        Box(Modifier.weight(1f)) {
            when (ed.tab) {
                0 -> PageColumn {
                    if (ed.items.isEmpty()) Empty(Icons.Outlined.ViewQuilt, "This playlist is empty", "Add content below. Items play top to bottom and then loop.")
                    ed.items.forEachIndexed { i, it -> ItemRow(i, it, ed, st, index,
                        onEdit = { editing = it },
                        onPreview = {
                            when {
                                it.isNull("id") -> t.show("Save the playlist first to preview this new item", true)
                                !it.b("enabled", true) -> t.show("This item is switched off — switch it on and save to preview it", true)
                                else -> preview = it.s("id") to "Showing only “${itemTitle(it, index)}”."
                            }
                        }) }
                    Label("Add content")
                    TileGrid(ADD.size, minTile = 160.dp, max = 4) { k ->
                        val x = ADD[k]
                        OutlinedCard(onClick = { add(x.type) }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(x.icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(10.dp))
                                Column { Text(x.label, fontWeight = FontWeight.SemiBold, maxLines = 1); Muted(x.sub) }
                            }
                        }
                    }
                    Spacer(Modifier.size(80.dp))
                }
                1 -> DesignEditor(ed, boards)
                else -> PageColumn {
                    Section("Playlist settings") {
                        Field("Description", ed.description, { v -> ed.change { ed.description = v } }, placeholder = "Optional note for other admins")
                        Dropdown("Transition between items", st.s("transition"), Options.TRANSITIONS, { v -> ed.setSettings("transition" to v.ifEmpty { null }) })
                        val own = ed.items.count { it.s("type") == "image" && (it["duration"].dbl() ?: 0.0) > 0 }
                        NumberField("Image duration", st["image_duration"].dbl(), { v -> ed.setSettings("image_duration" to v?.takeIf { it > 0 }) }, suffix = "sec", placeholder = "12",
                            hint = if (own > 0) "$own image(s) have their own duration and ignore this" else "Every image in this playlist uses this")
                        if (own > 0) BusyButton("Use for all images", { ed.change { for (k in ed.items.indices) if (ed.items[k].s("type") == "image") ed.items[k] = ed.items[k].with("duration", null) } })
                        Toggle("Shuffle the order on every loop", st.b("shuffle"), { v -> ed.setSettings("shuffle" to v) })
                        // settings.video_volume: 0..1, or null = the screen's default volume (item → playlist → screen)
                        val vv = st["video_volume"].dbl()
                        Toggle("Use the screen's default volume", vv == null, { v -> ed.setSettings("video_volume" to if (v) null else 0.8) },
                            sub = "For every video and YouTube item in this playlist; an item can set its own")
                        if (vv != null) SliderField("Video volume · ${(vv * 100).toInt()}%", vv, 0.0..1.0, 0.05, { v -> ed.setSettings("video_volume" to v) })
                        val ownVol = ed.items.count { (it.s("type") == "video" || it.s("type") == "youtube") && !it.o("options").isNull("volume") }
                        if (ownVol > 0) BusyButton("Use for all videos ($ownVol set their own)", { ed.change {
                            for (k in ed.items.indices) { val x = ed.items[k]; if ((x.s("type") == "video" || x.s("type") == "youtube") && !x.o("options").isNull("volume"))
                                ed.items[k] = x.with("options", x.o("options").with("volume", null)) } } })
                    }
                    Callout(if (p.b("is_default")) "When does this playlist play? It is the default playlist: it plays whenever no schedule or override is active."
                        else "When does this playlist play? Only when a schedule or “Switch channel now” selects it, or when it is a screen's default on the Displays page.", Kind.Info)
                }
            }
        }
        if (ed.dirty) Surface(color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Unsaved changes", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton({ a.run { ed.load(s.admin) } }) { Text("Discard") }
                BusyButton("Save", { save(false) }, icon = Icons.Outlined.Check, busy = a.busy == "save")
                BusyButton(if (w.compact) "Apply now" else "Save & apply now", { save(true) }, icon = Icons.Outlined.Bolt, primary = true, busy = a.busy == "apply")
            }
        }
    }

    picker?.let { k -> MediaPicker(k, multi = true, onClose = { picker = null }) { ms ->
        ed.change { ed.items.addAll(ms.map { m -> blank(m.s("kind"), "media_id" to m.i("id"), "title" to m.s("title"), "thumb" to m.s("thumb"), "media_title" to m.s("title"),
            "media_kind" to m.s("kind"), "media_duration" to m["duration"], "media_width" to m["width"], "media_height" to m["height"]) }) }
        picker = null
    } }
    editing?.let { it -> ItemEditor(it, boards, ed, index, onClose = { editing = null }) { patch ->
        ed.change {
            if (patch.b("_new")) ed.items.add(patch.without("_new"))
            else { val k = ed.items.indexOfFirst { x -> x.s("_k") == patch.s("_k") }; if (k >= 0) ed.items[k] = patch }
        }
        editing = null
    } }
    preview?.let { (item, note) ->
        Dialog(onDismissRequest = { preview = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth(0.96f), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Preview · ${p.s("name")}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)); IconButton({ preview = null }) { Icon(Icons.Outlined.Close, "Close") } }
                    if (ed.dirty) Callout("The preview shows the last saved version. Save to see your changes.", Kind.Warn)
                    LiveTv(1, playlistId = ed.id, holdItemId = item)
                    Muted("$note The TV is not affected.")
                }
            }
        }
    }
}

@Composable
private fun ItemRow(i: Int, it: JsonObject, ed: PlaylistEditor, st: JsonObject, index: Map<Int, JsonObject>, onEdit: () -> Unit, onPreview: () -> Unit) {
    val on = it.b("enabled", true)
    val secs = itemSeconds(it, st, index)
    val w = LocalWindow.current
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(8.dp).then(if (on) Modifier else Modifier.background(Color.Transparent)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 84.dp, height = 50.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onEdit), contentAlignment = Alignment.Center) {
                val th = itemThumb(it)
                if (th != null) MediaImage(th, Modifier.fillMaxSize(), ContentScale.Crop) else Icon(typeIcon(it.s("type")), null)
                Text("${i + 1}", Modifier.align(Alignment.TopStart).padding(3.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).clickable(onClick = onEdit)) {
                Text(itemTitle(it, index), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (on) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
                Muted(if (it.s("type") == "playlist") "${index[it.o("options").i("playlist_id")]?.i("enabled_items") ?: 0} items · ≈ ${Fmt.dur(secs)} · plays with its own design"
                    else "${TYPE_LABEL[it.s("type")]} · " + when { secs != null -> "${secs.toInt()} s" + if (it.s("type") == "image" && it["duration"].dbl() == null) " (default)" else ""; it.s("type") == "youtube" -> "until it ends"; else -> "auto" } +
                        (if (it.o("options").s("frame") == "full" && ed.design.s("layout") != "full") " · Full screen" else "") +
                        if (it.s("media_status") == "missing") " · FILE MISSING" else "")
            }
            Switch(on, { v -> ed.change { ed.items[i] = it.with("enabled", v) } })
            if (!w.compact) IconButton(onPreview) { Icon(Icons.Outlined.Visibility, "Preview this item") }
            Column {
                IconButton({ if (i > 0) ed.change { val x = ed.items.removeAt(i); ed.items.add(i - 1, x) } }, Modifier.size(32.dp), enabled = i > 0) { Icon(Icons.Outlined.ArrowUpward, "Move up", Modifier.size(18.dp)) }
                IconButton({ if (i < ed.items.size - 1) ed.change { val x = ed.items.removeAt(i); ed.items.add(i + 1, x) } }, Modifier.size(32.dp), enabled = i < ed.items.size - 1) { Icon(Icons.Outlined.ArrowDownward, "Move down", Modifier.size(18.dp)) }
            }
            Column {
                IconButton(onEdit, Modifier.size(32.dp)) { Icon(Icons.Outlined.Edit, "Edit", Modifier.size(18.dp)) }
                IconButton({ ed.change { ed.items.removeAt(i) } }, Modifier.size(32.dp)) { Icon(Icons.Outlined.Close, "Remove", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

// ------------------------------------------------------------------ item editor
@Composable
private fun ItemEditor(item: JsonObject, boards: List<JsonObject>, ed: PlaylistEditor, index: Map<Int, JsonObject>, onClose: () -> Unit, onSave: (JsonObject) -> Unit) {
    val s = LocalSession.current
    val t = LocalToaster.current
    var it by remember(item) { mutableStateOf(item) }
    var pick by remember { mutableStateOf(false) }
    val o = it.o("options")
    fun setO(vararg p: Pair<String, Any?>) { it = it.with("options", o.with(*p)) }
    val type = it.s("type")
    val isNew = item.b("_new")
    val boardOpts = boards.map { b -> b.i("id").toString() to "${b.s("name")} (${b.a("cities").size} cities)" }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(10.dp), shape = RoundedCornerShape(20.dp)) {
            Column {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${if (isNew) "Add" else "Edit"} · ${TYPE_LABEL[type]}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClose) { Icon(Icons.Outlined.Close, "Close") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (type == "youtube") StreamField(o.s("url")) { u -> setO("url" to u) }
                    if (type != "playlist") {
                        Field("Name", it.s("title"), { v -> it = it.with("title", v) }, hint = "Shown in the admin and logs", placeholder = it.s("media_title"))
                        NumberField("Duration", it["duration"].dbl(), { v -> it = it.with("duration", v?.takeIf { d -> d > 0 }) }, suffix = "seconds",
                            hint = when (type) { "video" -> "Empty = play the whole video"; "youtube" -> "Empty = until the video ends (live: stays on air)"; else -> "Empty = default" })
                        Dropdown("Transition in", it.s("transition"), Options.TRANSITIONS, { v -> it = it.with("transition", v.ifEmpty { null }) })
                        Label("Screen design")
                        Segmented(listOf("design" to "With frame", "full" to "Full screen"), if (o.s("frame") == "full") "full" else "design", { v -> setO("frame" to v) })
                        Muted(if (ed.design.s("layout") == "full") "This playlist has no side panel or ticker yet" else "Full screen hides the ad panel and ticker for this item")
                    }
                    val mediaRow: @Composable () -> Unit = {
                        if (!it.isNull("media_id")) Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(width = 84.dp, height = 50.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                MediaImage(it.s("thumb"), Modifier.fillMaxSize(), ContentScale.Crop) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) { Text(it.s("media_title").ifEmpty { "Media #${it.i("media_id")}" }, maxLines = 1, overflow = TextOverflow.Ellipsis); Muted(it.s("media_kind")) }
                            TextButton({ pick = true }) { Text("Change") }
                            if (type != "image" && type != "video") TextButton({ it = it.with("media_id" to null, "thumb" to null, "media_title" to null) }) { Text("Remove") }
                        } else BusyButton("Choose image or video", { pick = true }, icon = Icons.Outlined.Image)
                    }
                    when (type) {
                        "image", "video" -> {
                            mediaRow()
                            Dropdown("Fit", o.s("fit"), Options.FITS, { v -> setO("fit" to v.ifEmpty { null }) })
                            Dropdown("Background behind contained media", o.s("backdrop"), listOf("" to "Screen default", "blur" to "Blurred copy of the image", "theme" to "Theme background", "black" to "Black"), { v -> setO("backdrop" to v.ifEmpty { null }) })
                            if (type == "image") Toggle("Slow zoom (Ken Burns effect)", o.b("zoom"), { v -> setO("zoom" to v) })
                            else NumberField("Play count", o.i("plays", 1), { v -> setO("plays" to (v ?: 1)) }, hint = "Loop the video this many times")
                        }
                        "clock" -> Dropdown("World clock board", it.i("clock_board_id").toString(), boardOpts, { v -> it = it.with("clock_board_id", v.toInt()) })
                        "playlist" -> Dropdown("Playlist to play here", o.i("playlist_id").toString(),
                            index.values.filter { x -> x.i("id") != ed.id }.map { x -> x.i("id").toString() to "${x.s("name")} · ${x.i("enabled_items")} items · ≈ ${Fmt.dur(x.d("total_seconds"))}" },
                            { v -> setO("playlist_id" to v.toInt()) }, hint = "Its slides play in this position with their own screen design, durations and transitions. Playlists inside it are skipped.")
                        "qr" -> {
                            QrFields(o) { p -> it = it.with("options", o.with(*p)) }
                            Field("Heading", o.s("title"), { v -> setO("title" to v) }, placeholder = "Scan me")
                            Field("Sub-heading", o.s("subtitle"), { v -> setO("subtitle" to v) }, placeholder = "Save our contact in one tap")
                            Field("Accent colour", o.s("accent"), { v -> setO("accent" to v) }, placeholder = "#4f8dff", hint = "Hex colour; empty = theme default")
                        }
                        "split" -> {
                            Dropdown("World clock board", it.i("clock_board_id").toString(), boardOpts, { v -> it = it.with("clock_board_id", v.toInt()) })
                            Segmented(listOf("left" to "Clock left", "right" to "Clock right"), o.s("clock_side", "right"), { v -> setO("clock_side" to v) })
                            SliderField("Clock panel width · ${(o.d("ratio", 0.36) * 100).toInt()}%", o.d("ratio", 0.36), 0.2..0.6, 0.01, { v -> setO("ratio" to v) })
                            NumberField("Cities shown", o.i("max_cities", 4), { v -> setO("max_cities" to (v ?: 4)) })
                            mediaRow()
                            Dropdown("Media fit", o.s("fit", "contain"), Options.FITS.drop(1), { v -> setO("fit" to v) })
                            Field("Headline over media (optional)", o.s("headline"), { v -> setO("headline" to v) })
                            Field("Caption (optional)", o.s("caption"), { v -> setO("caption" to v) })
                        }
                        "promo" -> {
                            Field("Badge", o.s("badge"), { v -> setO("badge" to v) }, placeholder = "e.g. RECEPTION")
                            Field("Accent colour", o.s("accent"), { v -> setO("accent" to v) }, placeholder = "#4f8dff", hint = "Hex colour; empty = theme default")
                            Field("Title", o.s("title"), { v -> setO("title" to v) })
                            Field("Subtitle", o.s("subtitle"), { v -> setO("subtitle" to v) })
                            Field("Information lines", o.s("body"), { v -> setO("body" to v) }, singleLine = false, minLines = 4, hint = "One bullet per line")
                            Field("Footer", o.s("footer"), { v -> setO("footer" to v) })
                            Dropdown("Media position", if (it.isNull("media_id")) "none" else o.s("media_side", "left"),
                                listOf("left" to "Media left", "right" to "Media right", "none" to "No media (full-width text)"), { v -> setO("media_side" to v) })
                            mediaRow()
                            Toggle("Show local time and date", o.b("show_clock"), { v -> setO("show_clock" to v) })
                        }
                    }
                    if (type == "video" || type == "youtube") Dropdown("Sound", when { o.isNull("muted") -> ""; o.b("muted") -> "1"; else -> "0" },
                        listOf("" to "Screen default", "1" to "Muted", "0" to "With sound"), { v -> setO("muted" to when (v) { "" -> null; "1" -> true; else -> false }) })
                    if (type == "video" || type == "youtube") {
                        // options.volume: 0..1, or null = the playlist's video volume
                        val own = !o.isNull("volume")
                        val plVol = ed.settings["video_volume"].dbl()
                        Toggle("Use the playlist's video volume", !own, { v -> setO("volume" to if (v) null else (plVol ?: 0.8)) },
                            sub = "Playlist: " + (plVol?.let { "${(it * 100).toInt()}%" } ?: "the screen's default volume") + " · set in the playlist's Settings tab")
                        if (own) SliderField("Volume · ${(o.d("volume") * 100).toInt()}%", o.d("volume"), 0.0..1.0, 0.05, { v -> setO("volume" to v) },
                            hint = "Only matters when this item plays with sound")
                    }
                    if (type == "youtube") {
                        NumberField("Start at", o.i("start").takeIf { x -> x > 0 }, { v -> setO("start" to (v ?: 0)) }, suffix = "sec", hint = "Skip an intro")
                        Toggle("Show YouTube captions when available", o.b("captions"), { v -> setO("captions" to v) })
                    }
                }
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClose) { Text("Cancel") }
                    BusyButton(if (isNew) "Add to playlist" else "Apply", {
                        if (type == "youtube" && o.s("url").isBlank()) { t.show("Paste a YouTube link or stream URL", true); return@BusyButton }
                        var out = it
                        if (type == "youtube" && out.s("title").isBlank()) out = out.with("title", if (Regex("/live/").containsMatchIn(o.s("url"))) "Live stream" else if (ytId(o.s("url")) != null) "YouTube video" else "Stream")
                        onSave(out)
                    }, primary = true)
                }
            }
        }
    }
    if (pick) MediaPicker(if (type == "image" || type == "video") type else null, multi = false, onClose = { pick = false }) { ms ->
        val m = ms.first()
        it = it.with("media_id" to m.i("id"), "thumb" to m.s("thumb"), "media_title" to m.s("title"), "media_kind" to m.s("kind"), "media_duration" to m["duration"])
        pick = false
    }
}

@Composable
private fun StreamField(url: String, onUrl: (String) -> Unit) {
    val s = LocalSession.current
    var check by remember { mutableStateOf<JsonObject?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(url) {
        if (url.isBlank()) { check = null; err = null; return@LaunchedEffect }
        delay(500)
        try { check = s.admin.streamCheck(url); err = null } catch (e: Exception) { check = null; err = e.message }
    }
    Field("YouTube link or stream URL", url, { onUrl(it.trim()) }, placeholder = "https://youtu.be/…", error = err,
        hint = "Paste a link from YouTube's Share button: a video, Short, live stream or playlist. Direct .mp4 / .m3u8 URLs also work.")
    check?.let { c ->
        val kind = mapOf("video" to "YouTube video", "live" to "YouTube live stream", "playlist" to "YouTube playlist", "channel-live" to "YouTube channel live stream",
            "file" to "Direct video file", "hls" to "HLS live stream (.m3u8)")[c.s("kind")] ?: "Stream"
        Row(verticalAlignment = Alignment.CenterVertically) {
            ytThumb(url)?.let { MediaImage(it, Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)), ContentScale.Crop); Spacer(Modifier.width(10.dp)) }
            Column(Modifier.weight(1f)) {
                Text(kind, fontWeight = FontWeight.SemiBold)
                Muted(when (c.s("kind")) { "live", "channel-live", "hls" -> "Live: plays until the item's duration ends — leave it empty to keep it on air"
                    "playlist" -> "Plays the YouTube playlist — set a duration to move on"; else -> "Plays to the end of the video, then the playlist continues" })
            }
            Badge("Link OK", Kind.Ok)
        }
    }
    Callout("YouTube needs an internet connection on the signage PC. If the link cannot play (offline, private or not embeddable) the player skips it and retries in 10 minutes.", Kind.Info)
}

// ------------------------------------------------------------------ QR
@Composable
fun QrFields(q: JsonObject, set: (Array<Pair<String, Any?>>) -> Unit) {
    fun f(label: String, key: String, ph: String = "", hint: String? = null) = @Composable {
        Field(label, q.s(key), { v -> set(arrayOf(key to v)) }, placeholder = ph, hint = hint)
    }
    Label("What the code opens")
    Segmented(Options.QR_KINDS, q.s("kind", "contact"), { v -> set(arrayOf("kind" to v)) })
    when (q.s("kind", "contact")) {
        "link" -> f("Web address", "url", "https://www.krupal.com", "A website, Google Maps link, form…")()
        "text" -> Field("Text", q.s("text"), { v -> set(arrayOf("text" to v)) }, singleLine = false, minLines = 3)
        "contact" -> { f("Name", "name", "Krupal Projects")(); f("Company", "org", "Krupal")(); f("Phone", "phone", "+91 90999 79977")(); f("Email", "email", "kp@krupal.com")()
            f("Website", "website", "www.krupal.com")(); f("Address", "address", "Ashram Road, Ahmedabad")() }
        "wifi" -> {
            f("Wi-Fi name", "ssid", "KPCC-Guest")()
            Dropdown("Security", q.s("security", "WPA"), listOf("WPA" to "WPA / WPA2 / WPA3", "WEP" to "WEP (old)", "nopass" to "Open (no password)"), { v -> set(arrayOf("security" to v)) })
            if (q.s("security") != "nopass") f("Password", "password", "", "Guests join without typing it")()
            Toggle("Hidden network", q.b("hidden"), { v -> set(arrayOf("hidden" to v)) })
        }
        "whatsapp" -> { f("WhatsApp number", "wa_phone", "+91 90999 79977", "With country code")(); f("Starting message", "wa_message", "Hello, I'd like to know more", "Optional, pre-filled for the visitor")() }
    }
    f("Caption", "caption", QrPayload.defaultCaption(q.s("kind")), "Short text under or next to the code")()
    QrPreview(q)
}

@Composable
fun QrPreview(q: JsonObject) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        QrImage(QrPayload.of(q), Modifier.size(120.dp))
        Spacer(Modifier.width(12.dp))
        Column { Text(q.s("caption").ifBlank { QrPayload.defaultCaption(q.s("kind")) }, fontWeight = FontWeight.SemiBold); Muted("Live preview — scan it with your phone to check") }
    }
}

// ------------------------------------------------------------------ screen design
@Composable
private fun DesignEditor(ed: PlaylistEditor, boards: List<JsonObject>) {
    val s = LocalSession.current
    val d = ed.design
    var pick by remember { mutableStateOf<String?>(null) }
    var resolved by remember { mutableStateOf<JsonObject?>(null) }
    var manifest by remember(ed.id) { mutableStateOf<JsonObject?>(null) }
    var sec by remember { mutableStateOf(if (d.o("qr").b("enabled")) "qr" else if (d.s("layout") in listOf("side", "lband")) "side" else if (d.s("layout") == "bar") "bar" else "qr") }
    LaunchedEffect(ed.id) { manifest = runCatching { s.admin.manifest(1, ed.id) }.getOrNull() }
    // push the unsaved design into the native preview (debounced), like the web admin's postMessage
    LaunchedEffect(d) { delay(250); resolved = runCatching { s.admin.designPreview(d) }.getOrNull() }
    val info = remember(resolved) {
        val m = mutableMapOf<Int, JsonObject>()
        resolved?.o("design")?.o("side")?.a("media")?.objects()?.forEach { m[it.i("id")] = it }
        resolved?.o("design")?.o("logo")?.o("media")?.takeIf { it.isNotEmpty() }?.let { m[it.i("id")] = it }
        m
    }
    val hasSide = d.s("layout") == "side" || d.s("layout") == "lband"
    val hasBar = d.s("layout") == "bar" || d.s("layout") == "lband"
    fun set(vararg p: Pair<String, Any?>) = ed.setDesign(d.with(*p))
    fun sub(k: String, vararg p: Pair<String, Any?>) = ed.setDesign(d.merge(k, *p))
    val side = d.o("side"); val bar = d.o("bar"); val logo = d.o("logo"); val q = d.o("qr")

    PageColumn {
        Columns(ratio = 0.55f, first = {
            SignagePlayer(manifest, designOverride = resolved?.o("design"),
                boardsOverride = resolved?.o("boards")?.let { b -> JsonObject((manifest?.o("boards") ?: JsonObject(emptyMap())) + b) })
            Muted("Live preview of your unsaved design. Slides set to Full screen hide the frame.")
        }, second = {
            Section("Layout") {
                TileGrid(4, minTile = 120.dp, max = 4) { k ->
                    val (key, label, subT) = Options.LAYOUTS[k]
                    val on = d.s("layout") == key
                    Surface(onClick = { set("layout" to key) }, shape = RoundedCornerShape(12.dp),
                        color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.padding(10.dp)) {
                            LayoutIcon(key)
                            Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Muted(subT)
                        }
                    }
                }
            }
        })
        val sections = listOf(
            "side" to "Side panel · " + if (hasSide) mapOf("ads" to "Ads", "clock" to "Clock", "text" to "Text")[side.s("mode")] else "not in layout",
            "bar" to "Ticker · " + if (hasBar) "On" else "not in layout",
            "logo" to "Logo · " + if (logo.isNull("media_id")) "Off" else "On",
            "qr" to "QR code · " + if (!q.b("enabled")) "Off" else if (q.s("placement") == "corner") "Corner" else "Own space")
        androidx.compose.material3.ScrollableTabRow(sections.indexOfFirst { it.first == sec }.coerceAtLeast(0), edgePadding = 0.dp) {
            sections.forEach { (k, l) -> Tab(sec == k, { sec = k }, text = { Text(l, maxLines = 1) }) }
        }
        val notIn: @Composable (String, List<Pair<String, String>>) -> Unit = { what, layouts ->
            Callout("The $what is not part of the current layout. Choose a layout that includes it:", Kind.Info) {
                Wrap { layouts.forEach { (k, l) -> BusyButton(l, { set("layout" to k) }) } }
            }
        }
        Section {
            when (sec) {
                "side" -> if (!hasSide) notIn("side panel", listOf("side" to "Side panel", "lband" to "L-band")) else {
                    Label("Shows")
                    Segmented(listOf("ads" to "Ads / images", "clock" to "World clock", "text" to "Text"), side.s("mode", "ads"), { v -> sub("side", "mode" to v) })
                    when (side.s("mode", "ads")) {
                        "ads" -> {
                            Label("Ads in rotation · images and videos rotate in order; videos play muted")
                            Wrap {
                                side.a("media_ids").mapIndexed { i, mid -> i to mid.int() }.forEach { (i, mid) ->
                                    Box(Modifier.size(width = 96.dp, height = 60.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                        MediaImage(info[mid]?.s("thumb"), Modifier.fillMaxSize(), ContentScale.Crop)
                                        IconButton({ sub("side", "media_ids" to JsonArray(side.a("media_ids").filterIndexed { j, _ -> j != i })) }, Modifier.align(Alignment.TopEnd).size(28.dp)) {
                                            Icon(Icons.Outlined.Close, "Remove", tint = Color.White) }
                                    }
                                }
                                BusyButton("Add", { pick = "ads" }, icon = Icons.Outlined.Add)
                            }
                            NumberField("Seconds per image", side.i("seconds", 8), { v -> sub("side", "seconds" to (v ?: 8)) }, suffix = "sec")
                            Dropdown("Fit", side.s("fit", "cover"), Options.FITS.drop(1), { v -> sub("side", "fit" to v) })
                        }
                        "clock" -> Dropdown("Clock board", (side["clock_board_id"].int() ?: boards.firstOrNull()?.i("id") ?: 0).toString(), boards.map { it.i("id").toString() to it.s("name") },
                            { v -> sub("side", "clock_board_id" to v.toInt()) })
                        else -> {
                            Field("Heading", side.s("title"), { v -> sub("side", "title" to v) }, placeholder = "Today at KPCC")
                            Field("Lines", side.s("text"), { v -> sub("side", "text" to v) }, singleLine = false, minLines = 4, hint = "One bullet per line")
                        }
                    }
                    Label("Side")
                    Segmented(listOf("left" to "Left", "right" to "Right"), side.s("position", "right"), { v -> sub("side", "position" to v) })
                    SliderField("Width · ${(side.d("size", 0.26) * 100).toInt()}% of the screen", side.d("size", 0.26), 0.15..0.5, 0.01, { v -> sub("side", "size" to v) })
                }
                "bar" -> if (!hasBar) notIn("ticker", listOf("bar" to "Ticker", "lband" to "L-band")) else {
                    Field("Messages", bar.s("text"), { v -> sub("bar", "text" to v) }, singleLine = false, minLines = 4, placeholder = "Welcome to KPCC Headquarters\nVisitor Wi-Fi: KPCC-Guest",
                        hint = "One message per line; they scroll continuously")
                    Field("Label", bar.s("label"), { v -> sub("bar", "label" to v) }, hint = "Short tag on the left, e.g. NEWS")
                    Label("Style")
                    Segmented(listOf("accent" to "Brand", "dark" to "Dark", "light" to "Light"), bar.s("style", "accent"), { v -> sub("bar", "style" to v) })
                    SliderField("Speed · ${bar.d("speed", 1.0)}×", bar.d("speed", 1.0), 0.25..3.0, 0.25, { v -> sub("bar", "speed" to v) })
                    SliderField("Height · ${(bar.d("size", 0.09) * 100).toInt()}% of the screen", bar.d("size", 0.09), 0.05..0.16, 0.01, { v -> sub("bar", "size" to v) })
                    Toggle("Show the time at the right end", bar.b("show_clock", true), { v -> sub("bar", "show_clock" to v) })
                }
                "logo" -> {
                    Muted("Stays on top of everything, like a TV channel logo. A transparent PNG works best.")
                    if (logo.isNull("media_id")) BusyButton("Choose logo image", { pick = "logo" }, icon = Icons.Outlined.Image)
                    else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) { MediaImage(info[logo.i("media_id")]?.s("thumb"), Modifier.fillMaxSize(), ContentScale.Fit) }
                            BusyButton("Change", { pick = "logo" }); TextButton({ sub("logo", "media_id" to null) }) { Text("Remove") }
                        }
                        Dropdown("Corner", logo.s("position", "tr"), Options.CORNERS, { v -> sub("logo", "position" to v) })
                        SliderField("Size · ${(logo.d("size", 0.09) * 100).toInt()}% of screen height", logo.d("size", 0.09), 0.03..0.25, 0.01, { v -> sub("logo", "size" to v) })
                        SliderField("Opacity · ${(logo.d("opacity", 0.92) * 100).toInt()}%", logo.d("opacity", 0.92), 0.1..1.0, 0.05, { v -> sub("logo", "opacity" to v) })
                    }
                }
                else -> {
                    Toggle("QR code", q.b("enabled"), { v -> sub("qr", "enabled" to v) }, sub = "A code visitors scan with their phone: a link, contact card, Wi-Fi login or WhatsApp chat.")
                    if (q.b("enabled")) {
                        QrFields(q) { p -> sub("qr", *p) }
                        HorizontalDivider()
                        Label("Where and how it shows")
                        Segmented(listOf("zone" to "Own space", "corner" to "Floating corner"), q.s("placement", "zone"), { v -> sub("qr", "placement" to v) })
                        Muted(if (q.s("placement") == "corner") "Floats over the content — may cover part of a slide or panel" else if (hasSide) "A block in the side panel; the panel content uses the rest" else "Its own slim column beside the content, like the ticker")
                        when {
                            q.s("placement") == "corner" -> Dropdown("Corner", q.s("position", "br"), Options.CORNERS, { v -> sub("qr", "position" to v) })
                            hasSide -> { Label("In the side panel"); Segmented(listOf("top" to "Top", "bottom" to "Bottom"), q.s("zone_pos", "bottom"), { v -> sub("qr", "zone_pos" to v) }) }
                            else -> { Label("Column side"); Segmented(listOf("left" to "Left", "right" to "Right"), q.s("column_side", "right"), { v -> sub("qr", "column_side" to v) }) }
                        }
                        SliderField("Size · ${(q.d("size", 0.18) * 100).toInt()}% of screen height", q.d("size", 0.18), 0.08..0.35, 0.01, { v -> sub("qr", "size" to v) }, hint = "Bigger codes scan from further away")
                        Label("Background")
                        Segmented(listOf("auto" to "Theme", "light" to "Light", "dark" to "Dark", "none" to "None"), q.s("style", "auto"), { v -> sub("qr", "style" to v) })
                        SliderField("Background opacity · ${(q.d("opacity", 0.85) * 100).toInt()}%", q.d("opacity", 0.85), 0.0..1.0, 0.05, { v -> sub("qr", "opacity" to v) },
                            hint = if (q.s("style") == "none") "No background in this style" else "Lower = more see-through", enabled = q.s("style") != "none")
                        Toggle("Hide on slides set to Full screen", q.b("hide_on_full", true), { v -> sub("qr", "hide_on_full" to v) })
                    }
                }
            }
        }
        Spacer(Modifier.size(80.dp))
    }
    pick?.let { k -> MediaPicker(if (k == "logo") "image" else null, multi = k == "ads", action = "Add {n} to the panel", onClose = { pick = null }) { ms ->
        if (k == "logo") sub("logo", "media_id" to ms.first().i("id"))
        else sub("side", "media_ids" to JsonArray(side.a("media_ids") + ms.map { JsonPrimitive(it.i("id")) }))
        pick = null
    } }
}

@Composable
private fun LayoutIcon(k: String) {
    val main = MaterialTheme.colorScheme.primary; val ad = MaterialTheme.colorScheme.tertiary; val barC = MaterialTheme.colorScheme.secondary
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().size(height = 40.dp, width = 70.dp).padding(bottom = 6.dp)) {
        val u = size.width / 64f
        fun r(x: Float, y: Float, w: Float, h: Float, c: Color) = drawRoundRect(c, androidx.compose.ui.geometry.Offset(x * u, y * u * (size.height / (36 * u))),
            androidx.compose.ui.geometry.Size(w * u, h * u * (size.height / (36 * u))), androidx.compose.ui.geometry.CornerRadius(2 * u))
        r(1f, 1f, 62f, 34f, Color.Gray.copy(alpha = 0.25f))
        when (k) {
            "full" -> r(4f, 4f, 56f, 28f, main)
            "side" -> { r(4f, 4f, 40f, 28f, main); r(46f, 4f, 14f, 28f, ad) }
            "bar" -> { r(4f, 4f, 56f, 21f, main); r(4f, 27f, 56f, 5f, barC) }
            else -> { r(4f, 4f, 40f, 21f, main); r(46f, 4f, 14f, 21f, ad); r(4f, 27f, 56f, 5f, barC) }
        }
    }
}
