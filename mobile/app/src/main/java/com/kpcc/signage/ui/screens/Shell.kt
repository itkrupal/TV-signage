package com.kpcc.signage.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kpcc.signage.AppViewModel
import com.kpcc.signage.core.playbackBadge
import com.kpcc.signage.core.s
import com.kpcc.signage.data.Session
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Field
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.LocalSessionOrNull
import com.kpcc.signage.ui.common.LocalToaster
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.Toaster
import com.kpcc.signage.ui.common.kindOf
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.coroutines.launch

enum class Dest(val label: String, val short: String, val icon: ImageVector, val group: String) {
    Overview("Overview", "Overview", Icons.Outlined.Dashboard, ""),
    Preview("Live Preview", "Preview", Icons.Outlined.Visibility, ""),
    Media("Media Library", "Media", Icons.Outlined.PermMedia, "Content"),
    Playlists("Playlists", "Playlists", Icons.AutoMirrored.Outlined.PlaylistPlay, "Content"),
    Clocks("World Clocks", "Clocks", Icons.Outlined.Public, "Content"),
    Music("Music", "Music", Icons.Outlined.MusicNote, "Content"),
    Schedule("Schedule", "Schedule", Icons.Outlined.CalendarMonth, "Content"),
    Displays("Displays", "Displays", Icons.Outlined.Tv, "System"),
    Settings("Settings", "Settings", Icons.Outlined.Settings, "System"),
    Logs("System Logs", "Logs", Icons.AutoMirrored.Outlined.ListAlt, "System"),
    Diagnostics("Diagnostics", "Diagnostics", Icons.Outlined.MonitorHeart, "System"),
}

/** Lets UI tests switch pages without tapping through the navigation. */
internal var testNavigate: ((Dest) -> Unit)? = null

private val BOTTOM = listOf(Dest.Overview, Dest.Preview, Dest.Playlists, Dest.Media)

/** Navigation state shared with pages (e.g. Overview → "Manage playlists", Media → open a playlist). */
class Nav(private val set: (Dest) -> Unit) {
    var playlistToOpen by mutableStateOf<Int?>(null)
    fun go(d: Dest) = set(d)
    fun openPlaylist(id: Int) { playlistToOpen = id; set(Dest.Playlists) }
}
val LocalNav = androidx.compose.runtime.staticCompositionLocalOf<Nav> { error("no nav") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminShell(vm: AppViewModel, session: Session) {
    val w = LocalWindow.current
    var destName by rememberSaveable(session.server.key) { mutableStateOf(Dest.Overview.name) }
    val dest = Dest.valueOf(destName)
    val nav = remember(session) { Nav { destName = it.name } }
    var more by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val toaster = remember { Toaster(snack, scope) }
    val user by session.user.collectAsState()
    var pw by remember { mutableStateOf(false) }
    val forced = user["must_change"]?.toString() == "true"
    androidx.compose.runtime.SideEffect { testNavigate = { destName = it.name } }

    CompositionLocalProvider(LocalSession provides session, LocalSessionOrNull provides session, LocalToaster provides toaster, LocalNav provides nav) {
        val page: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) { PageFor(dest) } }
        val topBar: @Composable () -> Unit = {
            TopAppBar(title = {
                Column {
                    Text(dest.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!w.shortHeight) Text(session.systemName + " · " + session.server.host, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }, actions = {
                LivePill { nav.go(Dest.Preview) }
                AccountMenu(session, onPassword = { pw = true }, onSwitch = { vm.logout() })
            })
        }
        when {
            w.widthDp >= 1200.dp && !w.shortHeight -> Row(Modifier.fillMaxSize()) {
                PermanentDrawerSheet(Modifier.width(248.dp)) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                        Brand(session)
                        var group = ""
                        Dest.entries.forEach { d ->
                            if (d.group != group) { group = d.group; Text(group, Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            NavigationDrawerItem(label = { Text(d.label) }, icon = { Icon(d.icon, null) }, selected = d == dest, onClick = { destName = d.name })
                        }
                    }
                }
                Scaffold(topBar = topBar, snackbarHost = { SnackbarHost(snack) }, contentWindowInsets = WindowInsets(0)) { pad -> Box(Modifier.padding(pad)) { page() } }
            }
            w.useRail -> Row(Modifier.fillMaxSize()) {
                NavigationRail(Modifier.fillMaxHeight()) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Dest.entries.forEach { d -> NavigationRailItem(d == dest, { destName = d.name }, { Icon(d.icon, d.label) }, label = { Text(d.short, maxLines = 1) },
                            alwaysShowLabel = !w.shortHeight) }
                    }
                }
                Scaffold(topBar = topBar, snackbarHost = { SnackbarHost(snack) }) { pad -> Box(Modifier.padding(pad)) { page() } }
            }
            else -> Scaffold(topBar = topBar, snackbarHost = { SnackbarHost(snack) }, bottomBar = {
                NavigationBar {
                    BOTTOM.forEach { d -> NavigationBarItem(d == dest, { destName = d.name }, { Icon(d.icon, null) }, label = { Text(d.short, maxLines = 1) }) }
                    NavigationBarItem(dest !in BOTTOM || more, { more = true }, { Icon(Icons.Outlined.MoreHoriz, null) }, label = { Text("More") })
                }
            }) { pad -> Box(Modifier.padding(pad)) { page() } }
        }
        if (more) ModalBottomSheet(onDismissRequest = { more = false }) {
            LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.padding(horizontal = 12.dp).navigationBarsPadding()) {
                items(Dest.entries.filter { it !in BOTTOM }) { d ->
                    Surface(onClick = { destName = d.name; more = false }, shape = MaterialTheme.shapes.large,
                        color = if (d == dest) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(12.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(d.icon, null); Spacer(Modifier.height(6.dp)); Text(d.label, style = MaterialTheme.typography.labelMedium, maxLines = 2)
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AccountCircle, null); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) { Text(session.username, fontWeight = FontWeight.SemiBold); Muted("Administrator · ${session.server.host}") }
                TextButton({ more = false; pw = true }) { Text("Password") }
                TextButton({ more = false; vm.logout() }) { Text("Sign out") }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (pw || forced) ChangePasswordDialog(forced) { ok -> pw = false; if (ok) session.passwordChanged() }
    }
}

@Composable
private fun Brand(session: Session) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primary) { Icon(Icons.Outlined.Tv, null, Modifier.padding(8.dp).size(20.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        Spacer(Modifier.width(10.dp))
        Column { Text(session.systemName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Muted("Local signage control") }
    }
}

@Composable
private fun PageFor(d: Dest) = when (d) {
    Dest.Overview -> OverviewPage()
    Dest.Preview -> PreviewPage()
    Dest.Media -> MediaPage()
    Dest.Playlists -> PlaylistsPage()
    Dest.Clocks -> ClocksPage()
    Dest.Music -> MusicPage()
    Dest.Schedule -> SchedulePage()
    Dest.Displays -> DisplaysPage()
    Dest.Settings -> SettingsPage()
    Dest.Logs -> LogsPage()
    Dest.Diagnostics -> DiagnosticsPage()
}

/** Screen 1 playback state, like the web admin's live pill; tapping opens Live Preview. */
@Composable
private fun LivePill(onClick: () -> Unit) {
    val s = LocalSession.current
    val st = rememberLoad("pill") { admin.screenStatus(1) }
    var playback by remember { mutableStateOf<String?>(null) }
    val online by s.online.collectAsState()
    LaunchedEffect(st.data) { st.data?.let { playback = it.s("playback") } }
    LaunchedEffect(Unit) { s.events.collect { e -> if (e.event == "player" && e.data.s("screen_id") == "1") e.data.s("playback").takeIf { it.isNotEmpty() }?.let { playback = it } } }
    val (k, l) = if (online) playbackBadge(playback) else "danger" to "Offline"
    Box(Modifier.padding(end = 4.dp)) { TextButton(onClick) { Badge(l, kindOf(k), dot = true) } }
}

@Composable
private fun AccountMenu(session: Session, onPassword: () -> Unit, onSwitch: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Outlined.AccountCircle, "Account") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("${session.username} · ${session.server.host}:${session.server.port}") }, onClick = {}, enabled = false)
            DropdownMenuItem(text = { Text("Change password") }, leadingIcon = { Icon(Icons.Outlined.Key, null) }, onClick = { open = false; onPassword() })
            DropdownMenuItem(text = { Text("Switch server") }, leadingIcon = { Icon(Icons.Outlined.SwapHoriz, null) }, onClick = { open = false; onSwitch() })
            DropdownMenuItem(text = { Text("Sign out") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, null) }, onClick = { open = false; onSwitch() })
        }
    }
}

@Composable
fun ChangePasswordDialog(forced: Boolean, onClose: (Boolean) -> Unit) {
    val s = LocalSession.current
    val t = LocalToaster.current
    val scope = rememberCoroutineScope()
    var cur by remember { mutableStateOf("") }
    var n1 by remember { mutableStateOf("") }
    var n2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!forced) onClose(false) }, title = { Text(if (forced) "Set your administrator password" else "Change password") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (forced) Callout("This system still uses the generated initial password. Choose your own before making changes.", Kind.Info)
                Field("Current password", cur, { cur = it }, password = true)
                Field("New password", n1, { n1 = it }, password = true, hint = "At least 8 characters")
                Field("Repeat new password", n2, { n2 = it }, password = true, error = err)
            }
        },
        confirmButton = {
            TextButton({
                when {
                    n1.length < 8 -> err = "Use at least 8 characters"
                    n1 != n2 -> err = "The new passwords do not match"
                    else -> scope.launch {
                        try { s.call { changePassword(cur, n1) }; t.show("Password changed — update the login profile for this server"); onClose(true) }
                        catch (e: Exception) { err = e.message }
                    }
                }
            }) { Text("Save password") }
        },
        dismissButton = { if (!forced) TextButton({ onClose(false) }) { Text("Cancel") } })
}
