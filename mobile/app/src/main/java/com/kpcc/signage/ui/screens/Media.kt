package com.kpcc.signage.ui.screens

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.Options
import com.kpcc.signage.core.a
import com.kpcc.signage.core.d
import com.kpcc.signage.core.i
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.strings
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Empty
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.KV
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.ListDetail
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.LocalToaster
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.MediaImage
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.ask
import com.kpcc.signage.ui.common.kindColor
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberConfirm
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.serialization.json.JsonObject

val CAT_FILTER = listOf("" to "All categories") + Options.CATEGORIES

/** Multi-select with range select: tap toggles; long-press (or Shift+tap with a keyboard) selects the range from the last tap. */
class RangeSelection {
    var on by mutableStateOf(false)
    var ids by mutableStateOf(setOf<Int>())
    private var anchor: Int? = null
    fun toggle(id: Int) { ids = if (id in ids) ids - id else ids + id; anchor = id }
    fun range(order: List<Int>, id: Int) {
        val a = order.indexOf(anchor ?: id); val b = order.indexOf(id)
        if (a < 0 || b < 0) return toggle(id)
        ids = ids + order.subList(minOf(a, b), maxOf(a, b) + 1); anchor = id
    }
    fun all(order: List<Int>) { ids = order.toSet() }
    fun clear() { ids = emptySet() }
    fun end() { on = false; ids = emptySet(); anchor = null }
}

@Composable
fun MediaPage() {
    val s = LocalSession.current
    var tab by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TabRow(tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Library") }, icon = { Icon(Icons.Outlined.PermMedia, null) })
            Tab(tab == 1, { tab = 1 }, text = { Text("Browse folders") }, icon = { Icon(Icons.Outlined.Folder, null) })
        }
        if (tab == 0) Library() else Browser()
    }
}

@Composable
private fun Library() {
    val s = LocalSession.current
    val t = LocalToaster.current
    val w = LocalWindow.current
    // filters + selection live at page level so folding/unfolding keeps them
    var search by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("") }
    var cat by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("") }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf<Int?>(null) }
    val sel = remember { s.memory.getOrPut("media-sel") { RangeSelection() } as RangeSelection }
    var upload by rememberSaveable { mutableStateOf(false) }
    var toPlaylist by remember { mutableStateOf<List<Int>?>(null) }
    var shift by remember { mutableStateOf(false) }
    val l = rememberLoad("media", search, kind, cat, status, sort) { admin.media(search, kind, cat, status, sort) }
    LaunchedEffect(s.uploads.changed) { if (s.uploads.changed > 0) l.reload() }
    val confirm = rememberConfirm()
    val a = rememberActions()
    val items = l.data?.a("items")?.objects().orEmpty()
    val order = items.map { it.i("id") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(sel.on) { if (sel.on) runCatching { focus.requestFocus() } }

    fun tap(m: JsonObject) {
        val id = m.i("id")
        when {
            sel.on && shift -> sel.range(order, id)
            sel.on -> sel.toggle(id)
            shift -> { sel.on = true; sel.toggle(id) }
            else -> detail = id
        }
    }
    fun long(m: JsonObject) { if (!sel.on) { sel.on = true; sel.toggle(m.i("id")) } else sel.range(order, m.i("id")) }

    val grid: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            shift = e.isShiftPressed
            if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.A && sel.on) { sel.all(order); true }
            else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && sel.on) { sel.end(); true } else false
        }) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(search, { search = it }, Modifier.weight(1f), placeholder = { Text("Search title, file name or tag") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true)
                    IconButton({ showFilters = !showFilters }) { Icon(Icons.Outlined.FilterList, "Filters") }
                }
                if (showFilters || !w.compact) Wrap {
                    Dropdown("Type", kind, listOf("" to "All types", "image" to "Images", "video" to "Videos", "audio" to "Audio"), { kind = it }, Modifier.width(150.dp))
                    Dropdown("Category", cat, CAT_FILTER, { cat = it }, Modifier.width(170.dp))
                    Dropdown("Status", status, listOf("" to "Any status", "ok" to "Available", "missing" to "Missing"), { status = it }, Modifier.width(150.dp))
                    Dropdown("Sort", sort, listOf("" to "Newest", "oldest" to "Oldest", "name" to "Name", "size" to "Largest"), { sort = it }, Modifier.width(140.dp))
                }
                if (sel.on) SelectBar(sel, items, order, onAdd = { toPlaylist = it }, onDelete = {
                    val chosen = items.filter { it.i("id") in sel.ids }
                    val used = chosen.filter { it.i("used_in") > 0 }
                    confirm.ask("Delete ${chosen.size} file${if (chosen.size > 1) "s" else ""}?",
                        "${chosen.size} file(s) will be permanently deleted from disk." + if (used.isNotEmpty())
                            " ${used.size} of them are used in playlists (${used.take(4).joinToString { it.s("title") }}${if (used.size > 4) "…" else ""}); those playlist items are removed too." else "",
                        "Delete files", danger = true) {
                        a.run("del") { val r = s.admin.deleteMediaMany(sel.ids); t.show("Deleted ${r.a("deleted").size} file(s)"); sel.end(); l.reload() }
                    }
                })
                else Wrap {
                    BusyButton("Select", { sel.on = true }, icon = Icons.Outlined.Checklist, enabled = items.isNotEmpty())
                    BusyButton("Rescan folders", { a.run("scan") { val r = s.admin.scan()
                        t.show("Scan complete: ${r.i("added")} added, ${r.i("missing")} missing" + if (r.a("invalid").isNotEmpty()) ", ${r.a("invalid").size} invalid" else "", r.a("invalid").isNotEmpty()); l.reload() } },
                        icon = Icons.Outlined.Refresh, busy = a.busy == "scan")
                    BusyButton("Upload media", { s.uploads.reset(); upload = true }, icon = Icons.Outlined.Upload, primary = true)
                }
            }
            LoadBox(l) {
                if (items.isEmpty()) Empty(Icons.Outlined.PermMedia, "No media found", "Upload images or videos, or copy files into the media folders and press “Rescan folders”.") {
                    BusyButton("Upload media", { upload = true }, icon = Icons.Outlined.Upload, primary = true)
                }
                else LazyVerticalGrid(GridCells.Adaptive(if (w.compact) 150.dp else 180.dp), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(items, key = { it.i("id") }) { m ->
                        MediaTile(m, selectable = sel.on, selected = m.i("id") in sel.ids || (!sel.on && detail == m.i("id") && w.twoPane),
                            onClick = { tap(m) }, onLong = { long(m) })
                    }
                }
            }
        }
    }
    ListDetail(showDetail = detail != null, onBack = { detail = null }, listFraction = 0.6f, list = grid, detail = {
        val id = detail
        if (id == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Empty(Icons.Outlined.Image, "Select a file", "Tap a tile to see and edit it here. Long-press to select several.") }
        else MediaDetail(id, onClose = { changed -> detail = null; if (changed) l.reload() }, onChanged = { l.reload() })
    })
    if (upload) UploadDialog { upload = false; l.reload() }
    toPlaylist?.let { ids -> AddToPlaylistDialog(ids) { done -> toPlaylist = null; if (done) { sel.end(); l.reload() } } }
}

@Composable
private fun SelectBar(sel: RangeSelection, items: List<JsonObject>, order: List<Int>, onAdd: (List<Int>) -> Unit, onDelete: () -> Unit) {
    val all = items.isNotEmpty() && items.all { it.i("id") in sel.ids }
    val slides = items.filter { it.i("id") in sel.ids && (it.s("kind") == "image" || it.s("kind") == "video") }.map { it.i("id") }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${sel.ids.size} selected", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton({ if (all) sel.clear() else sel.all(order) }) { Icon(Icons.Outlined.SelectAll, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(if (all) "Deselect all" else "Select all ${items.size}") }
                IconButton({ sel.end() }) { Icon(Icons.Outlined.Close, "Cancel selection") }
            }
            Muted("Tap to toggle · long-press another tile to select the whole range · Shift+tap and Ctrl+A with a keyboard")
            Wrap {
                BusyButton("Add${if (slides.isNotEmpty()) " ${slides.size}" else ""} to playlist", { onAdd(slides) }, icon = Icons.AutoMirrored.Outlined.PlaylistAdd, enabled = slides.isNotEmpty())
                BusyButton("Delete${if (sel.ids.isNotEmpty()) " ${sel.ids.size}" else ""}", onDelete, icon = Icons.Outlined.Delete, danger = true, enabled = sel.ids.isNotEmpty())
            }
        }
    }
}

fun kindIcon(k: String): ImageVector = when (k) { "video" -> Icons.Outlined.Movie; "audio" -> Icons.Outlined.AudioFile; else -> Icons.Outlined.Image }

@Composable
fun MediaTile(m: JsonObject, selectable: Boolean, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit = {}) {
    Card(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLong),
        border = if (selected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16 / 10f).background(Color(0xFF0B0E16))) {
            MediaImage(m.s("thumb"), Modifier.fillMaxSize(), ContentScale.Crop)
            Row(Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(kindIcon(m.s("kind")), null, Modifier.size(12.dp), tint = Color.White); Spacer(Modifier.width(3.dp))
                Text(m.s("format"), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            if ((m.s("kind") == "video" || m.s("kind") == "audio") && m.d("duration") > 0)
                Text(Fmt.dur(m.d("duration")), Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall)
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                when {
                    selectable -> Box(Modifier.size(24.dp).clip(CircleShape).background(if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f))
                        .border(2.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    m.s("status") == "missing" -> Badge("Missing", Kind.Danger)
                    m.a("warnings").isNotEmpty() -> Badge("Check", Kind.Warn)
                }
            }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(m.s("title"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted((if (m.i("width") > 0) "${m.i("width")}×${m.i("height")}" else if (m.s("kind") == "audio") m.s("codec", "audio").uppercase() else "—") +
                " · ${Fmt.bytes(m.d("size"))}" + if (m.i("used_in") > 0) " · in ${m.i("used_in")} item${if (m.i("used_in") > 1) "s" else ""}" else "")
        }
    }
}

// ------------------------------------------------------------------ upload
@Composable
private fun UploadDialog(onClose: () -> Unit) {
    val s = LocalSession.current
    val t = LocalToaster.current
    val nav = LocalNav.current
    val q = s.uploads
    val pls = rememberLoad("up-pl") { admin.playlists() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) q.enqueue(uris)
    }
    val locked = q.createdId != null
    AlertDialog(onDismissRequest = { if (!q.busy) onClose() }, title = { Text("Upload media") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Dropdown("Category", q.category, listOf("" to "Automatic") + Options.CATEGORIES, { q.category = it }, hint = "Leave on automatic to sort images and videos")
            Dropdown("Also add to playlist", if (locked) "new" else q.target,
                listOf("" to "Don't add — library only") + pls.data?.a("items")?.objects().orEmpty().map { it.i("id").toString() to "${it.s("name")} (${it.i("items")} item${if (it.i("items") == 1) "" else "s"})" } + ("new" to "+ Create a new playlist…"),
                { q.target = it }, enabled = !locked && !q.busy,
                hint = if (q.target == "new") "Created when the first image or video finishes uploading" else "Images and videos are added at the end · audio is not")
            if (q.target == "new" || locked) Field("New playlist name", q.newName, { q.newName = it }, placeholder = "e.g. Diwali offers", enabled = !locked)
            Callout("Best results: JPG/PNG/WebP images at 3840×2160 and MP4 (H.264) video up to 4K 30 fps.", Kind.Info)
            q.added?.let { (_, name, n) -> Callout("$n file${if (n == 1) "" else "s"} added to playlist $name. Screens playing it update at the next slide.", Kind.Ok) }
            BusyButton("Choose files", {
                if (q.target == "new" && q.newName.isBlank() && !locked) t.show("Give the new playlist a name first", true)
                else pick.launch(arrayOf("image/*", "video/*", "audio/*"))
            }, icon = Icons.Outlined.Upload, primary = true, modifier = Modifier.fillMaxWidth())
            Muted("JPG, PNG, WebP, GIF, MP4, WebM, MOV, MP3, M4A, AAC, OGG, WAV, FLAC · checked for type and integrity on upload. Uploads continue if you close this window or fold the phone.")
            q.rows.forEach { r ->
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(when (r.state) { "done" -> "Done"; "error" -> "Failed"; "queued" -> "Waiting"; else -> "${(r.progress * 100).toInt()}%" },
                            color = kindColor(when (r.state) { "done" -> Kind.Ok; "error" -> Kind.Danger; else -> Kind.Neutral }), style = MaterialTheme.typography.labelMedium)
                    }
                    LinearProgressIndicator(progress = { r.progress }, Modifier.fillMaxWidth(), color = kindColor(if (r.state == "error") Kind.Danger else Kind.Ok))
                    r.error?.let { Text(it, color = kindColor(Kind.Danger), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }, confirmButton = { TextButton(onClose) { Text(if (q.busy) "Hide (keeps uploading)" else "Done") } },
        dismissButton = { q.added?.let { (id, name, _) -> TextButton({ onClose(); nav.openPlaylist(id) }) { Text("Open “$name”") } } })
}

@Composable
fun AddToPlaylistDialog(ids: List<Int>, onClose: (Boolean) -> Unit) {
    val s = LocalSession.current
    val t = LocalToaster.current
    val pls = rememberLoad("atp") { admin.playlists() }
    var target by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val a = rememberActions()
    val list = pls.data?.a("items")?.objects().orEmpty()
    LaunchedEffect(list.size) { if (target.isEmpty() && list.isNotEmpty()) target = list.first().i("id").toString() }
    AlertDialog(onDismissRequest = { onClose(false) }, title = { Text("Add ${ids.size} file${if (ids.size == 1) "" else "s"} to a playlist") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Dropdown("Playlist", target, list.map { it.i("id").toString() to "${it.s("name")} (${it.i("items")} item${if (it.i("items") == 1) "" else "s"})" } + ("new" to "+ Create a new playlist…"),
                { target = it }, hint = "Added at the end, in library order · audio files are skipped")
            if (target == "new") Field("New playlist name", name, { name = it }, placeholder = "e.g. Diwali offers")
        }
    }, confirmButton = {
        BusyButton("Add to playlist", {
            a.run("add") {
                val pid = if (target == "new") { if (name.isBlank()) { t.show("Give the new playlist a name", true); return@run }; s.admin.createPlaylist(name.trim()).i("id") } else target.toInt()
                val p = s.admin.appendToPlaylist(pid, ids)
                t.show("Added ${p.i("added")} to playlist “${p.s("name")}”"); onClose(true)
            }
        }, primary = true, busy = a.busy == "add", enabled = target.isNotEmpty())
    }, dismissButton = { TextButton({ onClose(false) }) { Text("Cancel") } })
}

// ------------------------------------------------------------------ detail
@Composable
private fun MediaDetail(id: Int, onClose: (Boolean) -> Unit, onChanged: () -> Unit) {
    val s = LocalSession.current
    val w = LocalWindow.current
    val l = rememberLoad("md", id) { admin.mediaDetail(id) }
    var title by remember(id) { mutableStateOf("") }
    var cat by remember(id) { mutableStateOf("") }
    var tags by remember(id) { mutableStateOf("") }
    LaunchedEffect(l.data) { l.data?.let { title = it.s("title"); cat = it.s("category"); tags = it.a("tags").strings().joinToString(", ") } }
    val a = rememberActions()
    val confirm = rememberConfirm()
    LoadBox(l) { m ->
        PageColumn {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.s("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton({ onClose(false) }) { Icon(Icons.Outlined.Close, "Close") }
            }
            Box(Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                when {
                    m.s("status") == "missing" -> Empty(Icons.Outlined.Image, "File missing on disk", m.s("path"))
                    m.s("kind") == "video" || m.s("kind") == "audio" -> {
                        if (m.s("kind") == "audio") MediaImage(m.s("thumb"), Modifier.fillMaxSize(), ContentScale.Fit)
                        AndroidView({ ctx -> VideoView(ctx).apply {
                            setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                            setVideoURI(Uri.parse(s.abs(m.s("url"))), mapOf("Cookie" to s.api.cookieHeader()))
                            setOnPreparedListener { mp -> mp.setVolume(0f, 0f); seekTo(1) }
                            setOnErrorListener { _, _, _ -> true }
                        } }, Modifier.fillMaxSize(), onRelease = { it.stopPlayback() })
                    }
                    else -> MediaImage(m.s("url"), Modifier.fillMaxSize(), ContentScale.Fit)
                }
            }
            m.a("warnings").strings().forEach { Callout(it, Kind.Warn) }
            Section {
                Field("Title", title, { title = it })
                Dropdown("Category", cat, Options.CATEGORIES, { cat = it }, hint = "Moves the file into that folder")
                Field("Tags", tags, { tags = it }, hint = "Comma separated")
                Wrap {
                    BusyButton("Save changes", { a.run("save", "Saved") { s.admin.updateMedia(id, title, cat, tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }); l.reload(); onChanged() } },
                        primary = true, busy = a.busy == "save")
                    BusyButton("Delete", {
                        val used = m.i("used_in")
                        confirm.ask("Delete media file?", if (used > 0) "“${m.s("title")}” is used $used time(s) in: ${m.a("playlists").objects().joinToString { it.s("name") }}. Those items will be removed. The file is deleted from disk."
                            else "“${m.s("title")}” will be permanently deleted from disk.", "Delete file", true) {
                            a.run("del", "Media deleted") { s.admin.deleteMedia(id); onClose(true) }
                        }
                    }, icon = Icons.Outlined.Delete, danger = true, busy = a.busy == "del")
                }
            }
            Section {
                KV("Format", "${m.s("format")} · ${m.s("mime")}")
                KV("Resolution", if (m.i("width") > 0) "${m.i("width")} × ${m.i("height")}" + if (m.i("height") > m.i("width")) " (portrait)" else "" else "—")
                KV("File size", Fmt.bytes(m.d("size")))
                if (m.s("kind") == "video" || m.s("kind") == "audio") {
                    KV("Duration", Fmt.dur(m.d("duration"))); KV("Codec", m.s("codec", "—"))
                    if (m.s("kind") == "video") KV("Frame rate", m.d("fps").takeIf { it > 0 }?.let { "$it fps" } ?: "—")
                    KV("Bitrate", m.d("bitrate").takeIf { it > 0 }?.let { if (m.s("kind") == "video") "%.1f Mbit/s".format(it / 1e6) else "${(it / 1000).toInt()} kbit/s" } ?: "—")
                }
                KV("Status", if (m.s("status") == "ok") "Available" else m.s("status"))
                KV("Used in", m.a("playlists").objects().joinToString { it.s("name") }.ifEmpty { "Not used" })
                KV("Original name", m.s("original_name"))
                KV("Location", m.s("path"), mono = true)
                KV("Added", Fmt.dateTime(m.d("created_at")))
            }
        }
    }
}

// ------------------------------------------------------------------ folders
@Composable
private fun Browser() {
    val s = LocalSession.current
    val t = LocalToaster.current
    var path by rememberSaveable { mutableStateOf("") }
    val l = rememberLoad("browse", path) { admin.browse(path) }
    val a = rememberActions()
    LoadBox(l) { d ->
        val parts = d.s("path").split('/').filter { it.isNotEmpty() }
        val unregistered = d.a("files").objects().count { it.i("media_id") == 0 }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
            item {
                Wrap {
                    TextButton({ path = "" }) { Icon(Icons.Outlined.Folder, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(d.s("root"), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    parts.forEachIndexed { i, p -> TextButton({ path = parts.take(i + 1).joinToString("/") }) { Text("/ $p") } }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (unregistered > 0) Badge("$unregistered not imported", Kind.Warn)
                    Spacer(Modifier.weight(1f))
                    BusyButton("Import new files", { a.run("scan") { val r = s.admin.scan(); t.show("Imported ${r.i("added")} new file(s)"); l.reload() } }, icon = Icons.Outlined.Refresh, busy = a.busy == "scan")
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            items(d.a("dirs").objects()) { dir ->
                ListItem(headlineContent = { Text(dir.s("name"), fontWeight = FontWeight.SemiBold) }, leadingContent = { Icon(Icons.Outlined.Folder, null) },
                    modifier = Modifier.clickable { path = dir.s("path") })
            }
            items(d.a("files").objects()) { f ->
                val n = f.s("name").lowercase()
                val k = when { Regex("\\.(mp4|m4v|webm|mov|mkv)$").containsMatchIn(n) -> "video"; Regex("\\.(mp3|m4a|aac|ogg|oga|opus|wav|flac)$").containsMatchIn(n) -> "audio"; else -> "image" }
                ListItem(headlineContent = { Text(f.s("name"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${Fmt.bytes(f.d("size"))} · ${Fmt.dateTime(f.d("mtime"))}") },
                    leadingContent = { Icon(kindIcon(k), null) },
                    trailingContent = { if (f.i("media_id") > 0) Badge("In library", Kind.Ok) else Badge("Not imported", Kind.Warn) })
            }
            if (d.a("dirs").isEmpty() && d.a("files").isEmpty()) item { Muted("This folder is empty.") }
            item { Spacer(Modifier.size(8.dp)); Muted("Files copied into images/, videos/, banners/, backgrounds/ or audio/ (for example from a USB drive) appear here; press “Import new files” to add them to the library.") }
        }
    }
}

// ------------------------------------------------------------------ picker
/** Library picker used by playlists, screen design, music and clocks (MediaPicker in media.js). */
@Composable
fun MediaPicker(kind: String?, multi: Boolean, action: String = "Add {n} to playlist", onClose: () -> Unit, onPick: (List<JsonObject>) -> Unit) {
    var search by remember { mutableStateOf("") }
    val sel = remember { RangeSelection().apply { on = true } }
    val l = rememberLoad("pick", kind, search) { admin.media(search = search, kind = kind ?: "", status = "ok") }
    val list = l.data?.a("items")?.objects().orEmpty()
    val order = list.map { it.i("id") }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(12.dp), shape = RoundedCornerShape(20.dp)) {
            Column {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Choose " + when (kind) { "video" -> "videos"; "image" -> "images"; "audio" -> "audio files"; else -> "media" }, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClose) { Icon(Icons.Outlined.Close, "Close") }
                }
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), placeholder = { Text("Search") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true)
                Box(Modifier.weight(1f)) {
                    LoadBox(l) {
                        if (list.isEmpty()) Empty(if (kind == "audio") Icons.Outlined.AudioFile else Icons.Outlined.PermMedia, "Nothing here yet",
                            if (kind == "audio") "Upload MP3 or other audio files in the Media Library first." else "Upload media in the Media Library first.")
                        else LazyVerticalGrid(GridCells.Adaptive(140.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list, key = { it.i("id") }) { m ->
                                MediaTile(m, selectable = multi, selected = m.i("id") in sel.ids,
                                    onClick = { if (multi) sel.toggle(m.i("id")) else onPick(listOf(m)) }, onLong = { if (multi) sel.range(order, m.i("id")) })
                            }
                        }
                    }
                }
                if (multi) Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Muted("${sel.ids.size} selected · long-press selects a range", Modifier.weight(1f))
                    TextButton({ if (list.isNotEmpty() && list.all { it.i("id") in sel.ids }) sel.clear() else sel.all(order) }) { Text("All") }
                    BusyButton(action.replace("{n}", if (sel.ids.isEmpty()) "" else "${sel.ids.size}").replace("  ", " "),
                        { onPick(sel.ids.mapNotNull { id -> list.firstOrNull { it.i("id") == id } }) }, primary = true, enabled = sel.ids.isNotEmpty())
                }
            }
        }
    }
}
