package com.kpcc.signage.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.Options
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.i
import com.kpcc.signage.core.merge
import com.kpcc.signage.core.o
import com.kpcc.signage.core.obj
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.strings
import com.kpcc.signage.core.with
import com.kpcc.signage.core.without
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.ClockBoard
import com.kpcc.signage.ui.common.Columns
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Empty
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.Label
import com.kpcc.signage.ui.common.ListDetail
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Segmented
import com.kpcc.signage.ui.common.SliderField
import com.kpcc.signage.ui.common.TvScale
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.ask
import com.kpcc.signage.ui.common.cityTime
import com.kpcc.signage.ui.common.flag
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberConfirm
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.ZonedDateTime

@Composable
fun ClocksPage() {
    val s = LocalSession.current
    val w = LocalWindow.current
    val list = rememberLoad("clocks") { admin.clocks() }
    var sel by rememberSaveable { mutableStateOf<Int?>(null) }
    val boards = list.data?.a("items")?.objects().orEmpty()
    LaunchedEffect(boards.size, w.twoPane) { if (sel == null && w.twoPane) sel = boards.firstOrNull()?.i("id") }
    val a = rememberActions()
    @Suppress("UNCHECKED_CAST")
    val drafts = remember { s.memory.getOrPut("clock-drafts") { mutableMapOf<Int, JsonObject>() } as MutableMap<Int, JsonObject> }
    LoadBox(list) {
        ListDetail(sel != null, { sel = null }, listFraction = 0.3f, list = {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Muted("Clock boards are reusable: use them as full-screen items, in split layouts, or as the idle screen.")
                    Spacer(Modifier.height(8.dp))
                    BusyButton("New clock board", { a.run("new") {
                        val b = s.admin.createBoard("New clock board", JsonArray(listOf(obj("name" to "London", "country" to "UK", "cc" to "GB", "tz" to "Europe/London"))))
                        list.reload(); sel = b.i("id") } }, icon = Icons.Outlined.Add, primary = true, busy = a.busy == "new", modifier = Modifier.fillMaxWidth())
                }
                if (boards.isEmpty()) item { Empty(Icons.Outlined.Public, "No clock boards") }
                items(boards, key = { it.i("id") }) { b ->
                    ListItem(headlineContent = { Text(b.s("name") + if (drafts.containsKey(b.i("id"))) " •" else "", fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text(b.a("cities").objects().joinToString { it.s("name") }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(Icons.Outlined.Public, null) },
                        colors = ListItemDefaults.colors(containerColor = if (b.i("id") == sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { sel = b.i("id") })
                }
            }
        }, detail = {
            val id = sel
            if (id == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Empty(Icons.Outlined.Public, "Choose a clock board") }
            else BoardEditor(id, drafts, onBack = { sel = null }, onChanged = { list.reload() }, onDeleted = { drafts.remove(id); sel = null; list.reload() })
        })
    }
}

@Composable
private fun BoardEditor(id: Int, drafts: MutableMap<Int, JsonObject>, onBack: () -> Unit, onChanged: () -> Unit, onDeleted: () -> Unit) {
    val s = LocalSession.current
    val w = LocalWindow.current
    val l = rememberLoad("board", id) { admin.board(id) }
    val cities = rememberLoad("cities") { admin.cities() }
    var b by remember(id) { mutableStateOf(drafts[id]) }
    LaunchedEffect(l.data) { if (b == null) b = l.data }
    val dirty = drafts.containsKey(id)
    fun set(nb: JsonObject) { b = nb; drafts[id] = nb }
    val a = rememberActions()
    val confirm = rememberConfirm()
    var pickBg by remember { mutableStateOf(false) }
    val board = b ?: run { LoadBox(l) {}; return }
    val st = board.o("settings")
    fun setS(vararg p: Pair<String, Any?>) = set(board.with("settings", st.with(*p)))
    val list = board.a("cities").objects()
    val home = st.i("home_index")
    fun move(from: Int, to: Int) {
        if (to !in list.indices) return
        val m = list.toMutableList(); val x = m.removeAt(from); m.add(to, x)
        val h = when { home == from -> to; from < home && to >= home -> home - 1; from > home && to <= home -> home + 1; else -> home }
        set(board.with("cities", JsonArray(m)).with("settings", st.with("home_index", h)))
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            PageColumn {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!w.twoPane) IconButton(onBack) { Icon(Icons.Outlined.Close, "Back") }
                    Text(board.s("name"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton({ confirm.ask("Delete clock board?", "“${board.s("name")}” will be removed.", "Delete", true) { a.run("del", "Deleted") { s.admin.deleteBoard(id); onDeleted() } } }) {
                        Icon(Icons.Outlined.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
                }
                Columns(first = {
                    Section("Live preview", subtitle = "Rendered natively, updating every second", actions = { Badge("${list.size} cities", Kind.Info) }) {
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(10.dp))) {
                            ClockBoard(board, TvScale(maxWidth / 1920f))
                        }
                    }
                    Section("Cities", subtitle = "The starred city is the reference for time offsets") {
                        val now = ZonedDateTime.now()
                        list.forEachIndexed { i, c ->
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(flag(c.s("cc")), style = MaterialTheme.typography.titleLarge); Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("${c.s("name")}  ", fontWeight = FontWeight.SemiBold)
                                            Muted("${c.s("country")} · ${c.s("tz")} · UTC${Fmt.utcOffset(cityTime(c.s("tz"), now).offset.totalSeconds / 60)}")
                                        }
                                        IconButton({ setS("home_index" to i) }) { Icon(if (i == home) Icons.Outlined.Star else Icons.Outlined.StarBorder, "Reference city",
                                            tint = if (i == home) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                                        IconButton({ move(i, i - 1) }, enabled = i > 0) { Icon(Icons.Outlined.ArrowUpward, "Up") }
                                        IconButton({ move(i, i + 1) }, enabled = i < list.size - 1) { Icon(Icons.Outlined.ArrowDownward, "Down") }
                                        IconButton({ set(board.with("cities", JsonArray(list.filterIndexed { j, _ -> j != i })).with("settings", st.with("home_index", (home - if (i < home) 1 else 0).coerceAtLeast(0)))) }) {
                                            Icon(Icons.Outlined.Close, "Remove", tint = MaterialTheme.colorScheme.error) }
                                    }
                                    Field("Label (optional)", c.s("label"), { v -> set(board.with("cities", JsonArray(list.mapIndexed { j, x -> if (j == i) x.with("label", v) else x }))) })
                                }
                            }
                        }
                        cities.data?.let { db -> CityAdder(db) { c -> set(board.with("cities", JsonArray(list + c))) } }
                    }
                }, second = {
                    Section("Board settings") {
                        Field("Board name", board.s("name"), { v -> set(board.with("name", v)) })
                        Field("Title shown on screen", st.s("title"), { v -> setS("title" to v) }, placeholder = "e.g. Our Global Offices")
                        Field("Subtitle", st.s("subtitle"), { v -> setS("subtitle" to v) }, placeholder = "Optional")
                        Dropdown("Layout", st.s("layout"), Options.CLOCK_LAYOUTS, { v -> setS("layout" to v) })
                        Label("Time format")
                        Segmented(listOf("24" to "24-hour", "12" to "12-hour"), if (st.b("hour12")) "12" else "24", { v -> setS("hour12" to (v == "12")) })
                        Toggle("Show seconds", st.b("show_seconds"), { v -> setS("show_seconds" to v) })
                        Dropdown("Date format", st.s("date_format"), Options.DATE_FORMATS, { v -> setS("date_format" to v) })
                        Dropdown("Theme", st.s("theme"), Options.CLOCK_THEMES, { v -> setS("theme" to v) })
                        val bg = st.o("background")
                        Dropdown("Background", bg.s("type", "theme"), listOf("theme" to "Theme default", "gradient" to "Gradient preset", "color" to "Solid colour", "media" to "Image from library"),
                            { v -> set(board.with("settings", st.merge("background", "type" to v))) })
                        when (bg.s("type")) {
                            "gradient" -> Dropdown("Gradient", bg.s("gradient", "aurora"), Options.GRADIENTS, { v -> set(board.with("settings", st.merge("background", "gradient" to v))) })
                            "color" -> Field("Colour", bg.s("color", "#06080f"), { v -> set(board.with("settings", st.merge("background", "color" to v))) }, hint = "Hex colour, e.g. #06080f")
                            "media" -> BusyButton(if (bg.i("media_id") > 0) "Image #${bg.i("media_id")} — change" else "Choose image", { pickBg = true }, icon = Icons.Outlined.Image)
                        }
                        SliderField("Text size · ${(st.d("font_scale", 1.0) * 100).toInt()}%", st.d("font_scale", 1.0), 0.6..1.6, 0.05, { v -> setS("font_scale" to v) })
                        Toggle("Show country flags", st.b("show_flags"), { v -> setS("show_flags" to v) })
                        Toggle("Show time difference to reference city", st.b("show_offset"), { v -> setS("show_offset" to v) })
                        Toggle("Show day / night indicator", st.b("show_daynight"), { v -> setS("show_daynight" to v) })
                    }
                    Callout("Clocks run entirely offline using the time-zone database on the signage PC. Daylight-saving changes are applied automatically.", Kind.Info)
                })
            }
        }
        if (dirty) Surface(color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Unsaved changes", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton({ drafts.remove(id); b = l.data }) { Text("Discard") }
                BusyButton("Save board", { a.run("save", "Clock board saved") {
                    val d = s.admin.saveBoard(id, board.s("name"), board.a("cities"), st.without("background_media_url", "background_media"))
                    drafts.remove(id); b = d; l.data = d; onChanged()
                } }, icon = Icons.Outlined.Check, primary = true, busy = a.busy == "save")
            }
        }
    }
    if (pickBg) MediaPicker("image", multi = false, onClose = { pickBg = false }) { ms -> set(board.with("settings", st.merge("background", "media_id" to ms.first().i("id")))); pickBg = false }
}


@Composable
private fun CityAdder(db: JsonObject, onAdd: (JsonObject) -> Unit) {
    var q by remember { mutableStateOf("") }
    var custom by remember { mutableStateOf<JsonObject?>(null) }
    val all = db.a("cities").objects()
    val res = remember(q) {
        if (q.isBlank()) emptyList() else { val x = q.lowercase(); all.filter { it.s("name").lowercase().contains(x) || it.s("country").lowercase().contains(x) || it.s("tz").lowercase().contains(x) }.take(12) }
    }
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Add a city — e.g. Tokyo, Paris, Mumbai") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true)
    res.forEach { c ->
        ListItem(headlineContent = { Text("${flag(c.s("cc"))}  ${c.s("name")}") }, supportingContent = { Text("${c.s("country")} · ${c.s("tz")}") },
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onAdd(c.with("label", "")); q = "" })
    }
    TextButton({ custom = obj("name" to q, "country" to "", "cc" to "", "tz" to "UTC") }) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(6.dp)); Text("Custom city") }
    custom?.let { c ->
        AlertDialog(onDismissRequest = { custom = null }, title = { Text("Add a custom city") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("City name", c.s("name"), { custom = c.with("name", it) })
                Field("Country", c.s("country"), { custom = c.with("country", it) })
                Field("Country code (for flag)", c.s("cc"), { custom = c.with("cc", it.take(2).uppercase()) }, hint = "Two letters, e.g. IN")
                Dropdown("Time zone", c.s("tz"), db.a("timezones").strings().map { it to it }, { custom = c.with("tz", it) })
            }
        }, confirmButton = { TextButton({ onAdd(c); custom = null; q = "" }, enabled = c.s("name").isNotBlank()) { Text("Add city") } },
            dismissButton = { TextButton({ custom = null }) { Text("Cancel") } })
    }
}
