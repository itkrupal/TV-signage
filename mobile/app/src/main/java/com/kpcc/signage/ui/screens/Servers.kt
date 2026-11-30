package com.kpcc.signage.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kpcc.signage.AppViewModel
import com.kpcc.signage.core.playbackBadge
import com.kpcc.signage.data.Link
import com.kpcc.signage.data.LoginProfile
import com.kpcc.signage.data.SavedServer
import com.kpcc.signage.data.ServerStatus
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Dropdown
import com.kpcc.signage.ui.common.Empty
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.Toggle
import com.kpcc.signage.ui.common.Wrap
import com.kpcc.signage.ui.common.kindOf
import kotlinx.coroutines.launch

/** Start screen: discovered and saved servers, plus login profiles. Two panes on wide screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(vm: AppViewModel) {
    val w = LocalWindow.current
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.notices.collect { snack.showSnackbar(it) } }
    var login by remember { mutableStateOf<SavedServer?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(0) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(title = { Text("KPCC Signage") }, scrollBehavior = scroll, actions = {
                IconButton({ vm.refreshKnown(); vm.scan() }) { Icon(Icons.Outlined.Refresh, "Scan again") }
            })
        },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { addOpen = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Add by address") }) },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (w.twoPane) {
                Row(Modifier.widthIn(max = 1300.dp).fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.weight(0.6f)) { ServerList(vm) { login = it } }
                    Box(Modifier.weight(0.4f)) { ProfilesPane(vm) }
                }
            } else {
                Column {
                    TabRow(tab) {
                        Tab(tab == 0, { tab = 0 }, text = { Text("Servers") }, icon = { Icon(Icons.Outlined.Router, null) })
                        Tab(tab == 1, { tab = 1 }, text = { Text("Login profiles") }, icon = { Icon(Icons.Outlined.Key, null) })
                    }
                    Box(Modifier.padding(horizontal = 12.dp)) { if (tab == 0) ServerList(vm) { login = it } else ProfilesPane(vm) }
                }
            }
        }
    }
    login?.let { s -> LoginDialog(vm, s) { login = null } }
    if (addOpen) AddServerDialog(vm, { addOpen = false }) { login = it; addOpen = false }
}

@Composable
private fun ServerList(vm: AppViewModel, onOpen: (SavedServer) -> Unit) {
    val scan by vm.scan.collectAsState()
    val servers by vm.servers.servers.collectAsState()
    val status by vm.status.collectAsState()
    val sorted = servers.sortedWith(compareByDescending<SavedServer> { status[it.key]?.online == true }.thenByDescending { it.lastSeen })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScanCard(vm, scan) }
        if (sorted.isEmpty() && !scan.running) item {
            ElevatedCard { Empty(Icons.Outlined.WifiFind, "No KPCC Signage server found",
                "Make sure this phone is on the same Wi-Fi as the signage PC, then scan again — or add the PC's address (e.g. 192.168.0.126) by hand.") }
        }
        items(sorted, key = { it.key }) { s -> ServerCard(vm, s, status[s.key]) { onOpen(s) } }
    }
}

@Composable
private fun ScanCard(vm: AppViewModel, scan: com.kpcc.signage.ScanUi) {
    var ports by remember { mutableStateOf(vm.servers.scanPorts) }
    var usb by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WifiFind, null)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (scan.running) "Scanning the local network…" else "Network scan", style = MaterialTheme.typography.titleMedium)
                    Muted(when {
                        scan.running -> "${scan.subnets.joinToString()} · port ${vm.ports().joinToString()} · ${scan.done} of ${scan.total}"
                        scan.lastMillis != null && scan.subnets.isEmpty() -> "Checked the USB cable link in ${"%.1f".format(scan.lastMillis / 1000.0)} s · ${scan.lastFound} found"
                        scan.lastMillis != null -> "Checked ${scan.total} addresses on ${scan.subnets.joinToString()} + USB in ${"%.1f".format(scan.lastMillis / 1000.0)} s · ${scan.lastFound} found"
                        else -> "Looks for KPCC Signage on every address of this Wi-Fi network"
                    })
                }
                if (scan.running) IconButton(vm::stopScan) { Icon(Icons.Outlined.Stop, "Stop") }
                else BusyButton("Scan", vm::scan, icon = Icons.Outlined.Refresh, primary = true)
            }
            if (scan.running) LinearProgressIndicator(progress = { if (scan.total > 0) scan.done.toFloat() / scan.total else 0f }, Modifier.fillMaxWidth())
            scan.message?.let { Callout(it, Kind.Warn) }
            Field("Ports to scan", ports, { ports = it; vm.setPorts(it) }, hint = "Admin port of the signage PC (default 8080). Several: 8080, 8099")
            TextButton({ usb = true }) { Icon(Icons.Outlined.Usb, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Connect with a USB cable instead") }
        }
    }
    if (usb) UsbGuideDialog(vm) { usb = false }
}

/** How to reach the signage PC over a USB cable: adb reverse (USB debugging) or USB tethering. */
@Composable
private fun UsbGuideDialog(vm: AppViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onClose, icon = { Icon(Icons.Outlined.Usb, null) }, title = { Text("Connect with a USB cable") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Option 1 · USB cable (recommended)", fontWeight = FontWeight.SemiBold)
            Muted("1. On this phone: Settings → About phone → tap “Build number” 7 times, then Developer options → turn on USB debugging.\n" +
                "2. Once, on the signage PC:  scripts/usb-connect.sh install  (and  sudo scripts/usb-connect.sh install-udev).\n" +
                "3. Plug the phone into the signage PC and tap “Allow” on the USB debugging prompt (tick “Always allow”).\n" +
                "4. Tap Check below. The server appears in the list as “USB cable” (127.0.0.1) and works without Wi-Fi.")
            Text("Option 2 · USB tethering", fontWeight = FontWeight.SemiBold)
            Muted("Plug in, then on the phone: Settings → Network → Hotspot & tethering → USB tethering. The PC gets an address from the phone; press Scan — the server is listed as “USB tethering”.")
            result?.let { Callout(it, if (ok) Kind.Ok else Kind.Warn) }
        }
    }, confirmButton = {
        BusyButton("Check USB cable", {
            scope.launch {
                busy = true
                val f = vm.checkUsb()
                ok = f != null
                result = if (f != null) "Found “${f.name}” over the USB cable (127.0.0.1:${f.port}). It is now in the server list." else
                    "No server on the USB cable yet. Check that USB debugging is on, the prompt on the phone was allowed, and the helper runs on the PC (scripts/usb-connect.sh status)."
                busy = false
            }
        }, busy = busy, primary = true)
    }, dismissButton = { TextButton(onClose) { Text(if (ok) "Done" else "Close") } })
}

@Composable
private fun ServerCard(vm: AppViewModel, s: SavedServer, st: ServerStatus?, onOpen: () -> Unit) {
    val profile = vm.profiles.get(s.lastProfileId)
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Tv, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Muted("${s.host}:${s.port}" + (if (s.version.isNotEmpty()) " · v${s.version}" else "") + (st?.takeIf { it.online }?.let { " · ${it.latencyMs} ms" } ?: ""))
                }
                when {
                    st == null -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    st.online && st.method == "refused" -> Badge("Refused", Kind.Warn, dot = true)
                    st.online -> Badge("Online", Kind.Ok, dot = true)
                    else -> Badge("Offline", Kind.Danger, dot = true)
                }
                IconButton({ vm.forget(s.key) }) { Icon(Icons.Outlined.Delete, "Forget") }
            }
            st?.link?.let { link ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(when (link) { Link.UsbAdb, Link.UsbTether -> Icons.Outlined.Usb; Link.Wifi -> Icons.Outlined.Wifi; else -> Icons.Outlined.Router }, null,
                        Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Muted("Connected via " + link.label + if (link == Link.UsbAdb) " (adb reverse)" else "")
                }
            }
            if (st != null && st.screens.isNotEmpty()) Wrap {
                st.screens.forEach { sc ->
                    val (k, l) = playbackBadge(sc.playback)
                    Badge("${sc.name}: ${if (sc.enabled) l else "Disabled"}", kindOf(k), dot = true)
                }
            }
            st?.note?.let { Muted(it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Key, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Muted(profile?.let { "Signs in with “${it.name}” (${it.username})" } ?: "No login profile chosen yet", Modifier.weight(1f))
                TextButton(onOpen) { Icon(Icons.AutoMirrored.Outlined.Login, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Sign in") }
            }
        }
    }
}

@Composable
private fun AddServerDialog(vm: AppViewModel, onClose: () -> Unit, onAdded: (SavedServer) -> Unit) {
    var addr by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun go(force: Boolean) = scope.launch {
        busy = true
        val (e, s) = vm.addManual(addr, force)
        err = e; busy = false
        if (e == null) { if (s != null) onAdded(s) else onClose() }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("Add a server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("IP address or host", addr, { addr = it; err = null }, placeholder = "192.168.0.126 or 192.168.0.126:8080",
                    hint = "Port 8080 is used when none is given", error = err)
                if (err != null) Muted("You can still add it — it will show as offline until the server answers.")
            }
        },
        confirmButton = { BusyButton("Add", { go(false) }, busy = busy, primary = true, enabled = addr.isNotBlank()) },
        dismissButton = { Row { if (err != null) TextButton({ go(true) }) { Text("Add anyway") }; TextButton(onClose) { Text("Cancel") } } })
}

/** Sign in with a saved profile, or type credentials (optionally saving them as a new profile). */
@Composable
private fun LoginDialog(vm: AppViewModel, server: SavedServer, onClose: () -> Unit) {
    val profiles by vm.profiles.profiles.collectAsState()
    var pid by remember { mutableStateOf(vm.servers.get(server.key)?.lastProfileId?.takeIf { id -> profiles.any { it.id == id } } ?: profiles.firstOrNull()?.id ?: "") }
    var user by remember { mutableStateOf("admin") }
    var pass by remember { mutableStateOf("") }
    var save by remember { mutableStateOf(true) }
    var saveName by remember { mutableStateOf(server.name) }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val chosen = profiles.firstOrNull { it.id == pid }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Sign in to ${server.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Muted("${server.host}:${server.port}")
                Dropdown("Login profile", pid, profiles.map { it.id to "${it.name} · ${it.username}" } + ("" to "Type a username and password…"), { pid = it; err = null })
                if (chosen == null) {
                    Field("Username", user, { user = it })
                    Field("Password", pass, { pass = it }, password = true)
                    Toggle("Save as a login profile", save, { save = it }, sub = "Stored encrypted with this phone's Keystore")
                    if (save) Field("Profile name", saveName, { saveName = it })
                }
                err?.let { Callout(it, Kind.Danger) }
            }
        },
        confirmButton = {
            BusyButton("Sign in", {
                scope.launch {
                    busy = true
                    err = if (chosen != null) vm.login(server, chosen.username, chosen.password, chosen, null)
                    else vm.login(server, user, pass, null, if (save) saveName.ifBlank { server.name } else null)
                    busy = false
                    if (err == null) onClose()
                }
            }, busy = busy, primary = true, enabled = chosen != null || (user.isNotBlank() && pass.isNotEmpty()))
        },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

@Composable
private fun ProfilesPane(vm: AppViewModel) {
    val profiles by vm.profiles.profiles.collectAsState()
    var edit by remember { mutableStateOf<LoginProfile?>(null) }
    var confirmDel by remember { mutableStateOf<LoginProfile?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Login profiles", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        BusyButton("New", { edit = LoginProfile(name = "", username = "admin", password = "") }, icon = Icons.Outlined.Add)
                    }
                    Muted("Named username + password sets. Pick one when signing in to any server; the app remembers which one each server uses. Encrypted with AES-256 (Android Keystore); never backed up.")
                }
            }
        }
        if (profiles.isEmpty()) item { ElevatedCard { Empty(Icons.Outlined.Key, "No profiles yet", "Create one here, or tick “Save as a login profile” when signing in.") } }
        items(profiles, key = { it.id }) { p ->
            val used = vm.servers.servers.value.filter { it.lastProfileId == p.id }
            ElevatedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Key, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        Muted("${p.username} · ••••••••" + if (used.isNotEmpty()) " · used by ${used.joinToString { it.name }}" else "")
                    }
                    IconButton({ edit = p }) { Icon(Icons.Outlined.Edit, "Edit") }
                    IconButton({ confirmDel = p }) { Icon(Icons.Outlined.Delete, "Delete") }
                }
            }
        }
    }
    edit?.let { p ->
        var name by remember(p) { mutableStateOf(p.name) }
        var user by remember(p) { mutableStateOf(p.username) }
        var pass by remember(p) { mutableStateOf(p.password) }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(if (p.name.isEmpty()) "New login profile" else "Edit profile") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Profile name", name, { name = it }, placeholder = "e.g. Reception admin")
                Field("Username", user, { user = it })
                Field("Password", pass, { pass = it }, password = true)
            } },
            confirmButton = { TextButton({ vm.saveProfile(p.copy(name = name.ifBlank { user }, username = user, password = pass)); edit = null },
                enabled = user.isNotBlank() && pass.isNotEmpty()) { Text("Save") } },
            dismissButton = { TextButton({ edit = null }) { Text("Cancel") } })
    }
    confirmDel?.let { p ->
        AlertDialog(onDismissRequest = { confirmDel = null }, title = { Text("Delete “${p.name}”?") }, text = { Text("The saved password is removed from this phone.") },
            confirmButton = { TextButton({ vm.deleteProfile(p.id); confirmDel = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirmDel = null }) { Text("Cancel") } })
    }
}
