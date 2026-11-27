package com.kpcc.signage.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.a
import com.kpcc.signage.core.d
import com.kpcc.signage.core.isNull
import com.kpcc.signage.core.long
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.strings
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.ErrorBox
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.LocalToaster
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.Wrap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

@Composable
fun LogsPage() {
    val s = LocalSession.current
    val t = LocalToaster.current
    val ctx = LocalContext.current
    var level by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var q by rememberSaveable { mutableStateOf("") }
    var live by rememberSaveable { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<JsonObject>?>(null) }
    var sources by remember { mutableStateOf<List<String>>(emptyList()) }
    var err by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun load(older: Boolean = false) {
        try {
            val before = if (older) items?.lastOrNull()?.get("id").long() else null
            val r = s.call { logs(level, source, q, before, 200) }
            val got = r.a("items").objects()
            items = if (older) items.orEmpty() + got else got
            sources = r.a("sources").strings(); err = null; more = got.size >= 200
        } catch (e: Exception) { err = e.message }
    }
    LaunchedEffect(level, source) { load() }
    LaunchedEffect(q) { delay(300); load() }
    LaunchedEffect(live, level, source) {
        s.events.collect { e ->
            if (!live || e.event != "log") return@collect
            val ev = e.data as? JsonObject ?: return@collect
            if (source.isNotEmpty() && ev.s("source") != source) return@collect
            if (level == "WARNING" && ev.s("level") == "INFO") return@collect
            if (level == "ERROR" && ev.s("level") != "ERROR") return@collect
            items = (listOf(ev) + items.orEmpty()).take(1000)
        }
    }
    val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) scope.launch {
            try { withContext(Dispatchers.IO) { s.api.download("/api/logs/file") { src -> ctx.contentResolver.openOutputStream(uri)!!.use { src.inputStream().copyTo(it) } } }; t.show("kpcc.log saved") }
            catch (e: Exception) { t.show(e.message ?: "Download failed", true) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Muted("Events from the backend, players, watchdog and display manager. Retained for 30 days.")
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search messages") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true)
            Wrap {
                Dropdown("Level", level, listOf("" to "All levels", "WARNING" to "Warnings & errors", "ERROR" to "Errors only"), { level = it }, Modifier.width(190.dp))
                Dropdown("Source", source, listOf("" to "All sources") + sources.map { it to it }, { source = it }, Modifier.width(190.dp))
                FilterChip(live, { live = !live }, label = { Text(if (live) "Live" else "Paused") }, leadingIcon = { Icon(if (live) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null, Modifier.size(16.dp)) })
                BusyButton("kpcc.log", { saveLog.launch("kpcc.log") }, icon = Icons.Outlined.Download)
            }
        }
        HorizontalDivider()
        val list = items
        when {
            err != null && list == null -> ErrorBox(err!!) { scope.launch { load() } }
            list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (list.isEmpty()) item { Muted("No matching events.") }
                items(list, key = { it.s("id") + it.s("ts") }) { e ->
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Badge(e.s("level"), when (e.s("level")) { "ERROR" -> Kind.Danger; "WARNING" -> Kind.Warn; else -> Kind.Info })
                            Spacer(Modifier.width(8.dp))
                            Text(e.s("source"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.weight(1f))
                            Muted(Fmt.dateTime(e.d("ts")))
                        }
                        Text(e.s("message"), style = MaterialTheme.typography.bodyMedium)
                        if (!e.isNull("data")) Muted(e["data"].toString())
                    }
                }
                if (more) item { TextButton({ scope.launch { load(older = true) } }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Load older") } }
            }
        }
    }
}
