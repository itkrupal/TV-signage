package com.kpcc.signage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kpcc.signage.core.Admin
import com.kpcc.signage.core.ApiException
import com.kpcc.signage.core.Discovery
import com.kpcc.signage.core.FoundServer
import com.kpcc.signage.core.KpccApi
import com.kpcc.signage.core.ScanEvent
import com.kpcc.signage.core.Subnet
import com.kpcc.signage.core.o
import com.kpcc.signage.core.s
import com.kpcc.signage.data.Link
import com.kpcc.signage.data.LinkNet
import com.kpcc.signage.data.LocalNetwork
import com.kpcc.signage.data.LoginProfile
import com.kpcc.signage.data.SavedServer
import com.kpcc.signage.data.ServerStatus
import com.kpcc.signage.data.Session
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl

data class ScanUi(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val subnets: List<Subnet> = emptyList(),
    val lastMillis: Long? = null,
    val lastFound: Int? = null,
    val message: String? = null,
)

/** App-wide state: servers, discovery, profiles and the signed-in session. Survives fold/unfold and rotation. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = (app as KpccApplication)
    val profiles = graph.profiles
    val servers = graph.servers
    private val discovery = Discovery()

    private val _status = MutableStateFlow<Map<String, ServerStatus>>(emptyMap())
    val status: StateFlow<Map<String, ServerStatus>> = _status

    private val _scan = MutableStateFlow(ScanUi())
    val scan: StateFlow<ScanUi> = _scan
    private var scanJob: Job? = null

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session

    /** One-off messages for the server list (e.g. "signed out — sign in again"). */
    val notices = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** The phone's networks, used to label each server with the link it is reached over. */
    private var links: List<LinkNet> = emptyList()
    private fun refreshLinks(): List<LinkNet> = LocalNetwork.links(getApplication()).also { links = it }

    init {
        refreshLinks()
        refreshKnown()
        if (servers.servers.value.isEmpty()) scan() else viewModelScope.launch { checkUsb() }
    }

    /**
     * USB cable: with `adb reverse` running on the PC (scripts/usb-connect.sh), the server answers on
     * 127.0.0.1 on the phone. Probes it on the scan ports and lists it as a "USB cable" server.
     */
    suspend fun checkUsb(): FoundServer? {
        for (p in ports()) {
            val f = discovery.probe(LocalNetwork.USB_HOST, p)
            if (f != null) { record(f); return f }
        }
        return null
    }

    fun ports(): List<Int> = servers.scanPorts.split(',', ' ', ';').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..65535 }
        .ifEmpty { listOf(Discovery.DEFAULT_PORT) }

    fun setPorts(v: String) { servers.scanPorts = v }

    fun scan() {
        scanJob?.cancel()
        val subnets = refreshLinks().map { it.subnet }
        _scan.value = ScanUi(running = true, subnets = subnets, message = if (subnets.isEmpty())
            "Not connected to Wi-Fi or a local network. Checking the USB cable link only — or add the PC's address by hand." else null)
        scanJob = viewModelScope.launch {
            // the USB cable address is probed first, then saved servers, then the subnets nearest-first
            val known = listOf(LocalNetwork.USB_HOST) + servers.servers.value.map { it.host }
            discovery.scan(subnets, ports(), extraHosts = known).collect { ev ->
                when (ev) {
                    is ScanEvent.Started -> _scan.value = _scan.value.copy(total = ev.total)
                    is ScanEvent.Progress -> _scan.value = _scan.value.copy(done = ev.done, total = ev.total)
                    is ScanEvent.Found -> record(ev.server)
                    is ScanEvent.Finished -> _scan.value = _scan.value.copy(running = false, lastMillis = ev.millis, lastFound = ev.found)
                }
            }
        }
    }

    fun stopScan() { scanJob?.cancel(); _scan.value = _scan.value.copy(running = false) }

    private fun record(f: FoundServer, manual: Boolean = false) {
        servers.upsert(SavedServer(f.host, f.port, f.name, f.version, lastSeen = System.currentTimeMillis(), addedManually = manual))
        _status.value = _status.value + (f.key to ServerStatus(true, f.screens, f.method, f.note, f.latencyMs, LocalNetwork.linkFor(f.host, links)))
    }

    /** Re-probes saved servers so the list shows who is online and each screen's state. */
    fun refreshKnown() {
        viewModelScope.launch {
            val list = servers.servers.value
            val r = discovery.probeAll(list.map { it.host to it.port })
            _status.value = _status.value + r.mapValues { (k, f) ->
                val link = LocalNetwork.linkFor(k.substringBeforeLast(':'), links)
                if (f != null) { servers.upsert(servers.get(k)!!.copy(name = f.name, version = f.version, lastSeen = System.currentTimeMillis())) ; ServerStatus(true, f.screens, f.method, f.note, f.latencyMs, link) }
                else ServerStatus(false, emptyList(), "", if (link == Link.UsbAdb) "USB cable not connected" else "Not answering", 0, link)
            }
        }
    }

    /** Adds "192.168.0.126", "192.168.0.126:8099" or a host name. Returns an error message or null. */
    suspend fun addManual(input: String, force: Boolean = false): Pair<String?, SavedServer?> {
        val url = runCatching { KpccApi.normalize(input, ports().first()).toHttpUrl() }.getOrElse { return "That is not a valid address" to null }
        val key = "${url.host}:${url.port}"
        val f = discovery.probe(url.host, url.port)
        if (f != null) { record(f, manual = true); return null to servers.get(key) }
        if (force) {
            servers.upsert(SavedServer(url.host, url.port, "KPCC Signage (offline)", addedManually = true))
            _status.value = _status.value + (key to ServerStatus(false, emptyList(), "", "Not answering", 0))
            return null to servers.get(key)
        }
        return "No KPCC Signage server answered at $key" to null
    }

    fun forget(key: String) { servers.remove(key); _status.value = _status.value - key }

    // ------------------------------------------------------------ login
    /**
     * Signs in. With [profile] the credentials come from the encrypted store; with [saveAs] new
     * credentials are saved as a profile first. The profile used is remembered for this server.
     */
    suspend fun login(server: SavedServer, username: String, password: String, profile: LoginProfile?, saveAs: String?): String? {
        val api = KpccApi(server.baseUrl)
        val admin = Admin(api)
        return try {
            val r = admin.login(username, password, remember = true)
            val me = runCatching { admin.me() }.getOrNull()
            var used = profile
            if (used == null && !saveAs.isNullOrBlank()) { used = LoginProfile(name = saveAs.trim(), username = username, password = password); profiles.upsert(used) }
            servers.upsert(server.copy(name = me?.s("system_name")?.ifBlank { null } ?: server.name, lastProfileId = used?.id))
            servers.rememberProfile(server.key, used?.id)
            open(Session(getApplication(), servers.get(server.key) ?: server, api, r.o("user"), me?.s("system_name") ?: server.name))
            null
        } catch (e: ApiException) {
            when (e.status) {
                401 -> "Wrong username or password"
                429 -> e.message
                0 -> "Cannot reach ${server.host}:${server.port} — ${e.message}"
                else -> e.message
            }
        } catch (e: Exception) { "Sign-in failed: " + (e.message ?: e.javaClass.simpleName) }
    }

    private fun open(s: Session) {
        _session.value?.close()
        _session.value = s
        s.start()
        viewModelScope.launch {
            s.signedOut.first()
            if (_session.value !== s) return@launch
            // the cookie expired: try the remembered profile once, otherwise back to the list
            val p = profiles.get(servers.get(s.server.key)?.lastProfileId)
            s.close(); _session.value = null
            val err = if (p != null) login(s.server, p.username, p.password, p, null) else "Signed out"
            if (err != null) notices.tryEmit("${s.systemName}: signed out — sign in again")
        }
    }

    fun logout() {
        val s = _session.value ?: return
        viewModelScope.launch { runCatching { s.admin.logout() }; s.close() }
        _session.value = null
    }

    fun saveProfile(p: LoginProfile) = profiles.upsert(p)
    fun deleteProfile(id: String) { profiles.delete(id); servers.dropProfile(id) }

    override fun onCleared() { _session.value?.close() }
}
