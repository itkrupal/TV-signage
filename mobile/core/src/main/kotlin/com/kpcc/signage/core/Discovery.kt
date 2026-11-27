package com.kpcc.signage.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** An IPv4 network the phone is on, e.g. 192.168.1.23/24. */
data class Subnet(val address: String, val prefix: Int) {
    override fun toString() = "$address/$prefix"
}

data class ScreenState(val id: Int, val name: String, val playback: String, val enabled: Boolean)

data class FoundServer(
    val host: String,
    val port: Int,
    val name: String,
    val version: String,
    val screens: List<ScreenState>,
    /** "discover" (full identity), "health" (older server, identified by its Server header) or "refused". */
    val method: String,
    val latencyMs: Long,
    val note: String? = null,
) {
    val baseUrl: String get() = "http://${if (host.contains(':')) "[$host]" else host}:$port"
    val key: String get() = "$host:$port"
}

sealed interface ScanEvent {
    data class Started(val total: Int, val subnets: List<Subnet>) : ScanEvent
    data class Progress(val done: Int, val total: Int) : ScanEvent
    data class Found(val server: FoundServer) : ScanEvent
    data class Finished(val found: Int, val millis: Long) : ScanEvent
}

/**
 * Finds KPCC Signage servers the way router apps find devices: try every address of the local
 * subnet on the admin port(s), then confirm each answer with the unauthenticated identity endpoint.
 */
class Discovery(
    base: OkHttpClient = KpccApi.sharedClient,
    connectTimeoutMs: Long = 450,
    readTimeoutMs: Long = 2500,
) {
    private val client = base.newBuilder()
        .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(readTimeoutMs + connectTimeoutMs + 500, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .build()

    /** Every host address of [subnet]. Networks larger than /22 are narrowed to the phone's own /24. */
    fun hosts(subnet: Subnet, maxPrefix: Int = 22): List<String> {
        val ip = ipToInt(subnet.address)
        val prefix = if (subnet.prefix < maxPrefix) 24 else subnet.prefix.coerceIn(0, 32)
        if (prefix >= 31) return listOf(subnet.address)
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        val network = ip and mask
        val broadcast = network or mask.inv()
        val out = ArrayList<String>(broadcast - network)
        for (a in (network + 1) until broadcast) out += intToIp(a)
        // nearest addresses first: servers usually sit close to the router / the phone
        return out.sortedBy { kotlin.math.abs(ipToInt(it).toLong() - ip.toLong()) }
    }

    fun scan(subnets: List<Subnet>, ports: List<Int> = listOf(DEFAULT_PORT), concurrency: Int = 96,
             extraHosts: List<String> = emptyList()): Flow<ScanEvent> = channelFlow {
        val t0 = System.currentTimeMillis()
        val targets = (subnets.flatMap { hosts(it) } + extraHosts).distinct().flatMap { h -> ports.distinct().map { h to it } }
        send(ScanEvent.Started(targets.size, subnets))
        val done = AtomicInteger()
        val found = AtomicInteger()
        val sem = Semaphore(concurrency)
        coroutineScope {
            targets.map { (h, p) ->
                launch(Dispatchers.IO) {
                    val r = sem.withPermit { probe(h, p) }
                    if (r != null) { found.incrementAndGet(); send(ScanEvent.Found(r)) }
                    val d = done.incrementAndGet()
                    if (d % 8 == 0 || d == targets.size) send(ScanEvent.Progress(d, targets.size))
                }
            }
        }
        send(ScanEvent.Finished(found.get(), System.currentTimeMillis() - t0))
    }

    /** Confirms one host. Returns null when nothing (or something else) answers. */
    suspend fun probe(host: String, port: Int = DEFAULT_PORT): FoundServer? = withContext(Dispatchers.IO) {
        val base = "http://${if (host.contains(':')) "[$host]" else host}:$port"
        val t0 = System.currentTimeMillis()
        val (code, server, body) = fetch("$base/api/discover") ?: return@withContext null
        val ms = System.currentTimeMillis() - t0
        val kpccHeader = server?.startsWith("KPCC-Signage") == true
        when {
            code == 200 && body.s("service") == SERVICE -> FoundServer(
                host, port, body.s("name", "KPCC Signage"), body.s("version", "?"),
                body.a("screens").objects().map { ScreenState(it.i("id"), it.s("name"), it.s("playback", "unknown"), it.b("enabled", true)) },
                "discover", ms)
            code == 403 && kpccHeader -> FoundServer(host, port, "KPCC Signage", "?", emptyList(), "refused", ms,
                body.s("error").ifBlank { "Refuses this device" } + " — add this phone's network under Settings → Network & security")
            code == 404 && kpccHeader -> {
                // older server without /api/discover: confirm with /api/health + the public system name
                val (hc, _, h) = fetch("$base/api/health") ?: return@withContext null
                if (hc != 200 || !h.b("ok") || h.s("version").isEmpty()) return@withContext null
                val name = fetch("$base/api/auth/me")?.third.s("system_name", "KPCC Signage")
                FoundServer(host, port, name, h.s("version"), emptyList(), "health", ms,
                    "Older server: screen status appears after signing in")
            }
            else -> null
        }
    }

    private fun fetch(url: String): Triple<Int, String?, kotlinx.serialization.json.JsonElement?>? = try {
        client.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            val text = r.body?.let { b -> if ((b.contentLength()) > 256 * 1024) "" else b.string() }.orEmpty()
            Triple(r.code, r.header("Server"), runCatching { parseJson(text) }.getOrNull())
        }
    } catch (_: Exception) { null }

    /** Probes a list of known servers in parallel (to refresh their status). */
    suspend fun probeAll(targets: List<Pair<String, Int>>): Map<String, FoundServer?> = coroutineScope {
        targets.map { (h, p) -> async { "$h:$p" to probe(h, p) } }.awaitAll().toMap()
    }

    companion object {
        const val DEFAULT_PORT = 8080
        const val SERVICE = "kpcc-signage"

        fun ipToInt(ip: String): Int {
            val b = (InetAddress.getByName(ip) as? Inet4Address ?: error("IPv4 only: $ip")).address
            return (b[0].toInt() and 0xff shl 24) or (b[1].toInt() and 0xff shl 16) or (b[2].toInt() and 0xff shl 8) or (b[3].toInt() and 0xff)
        }
        fun intToIp(v: Int) = "${v ushr 24 and 0xff}.${v ushr 16 and 0xff}.${v ushr 8 and 0xff}.${v and 0xff}"

        /** Subnets of this machine's interfaces (JVM). Android uses ConnectivityManager instead. */
        fun localSubnets(): List<Subnet> = java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { ni -> ni.interfaceAddresses.filter { it.address is Inet4Address }.map { Subnet(it.address.hostAddress, it.networkPrefixLength.toInt()) } }
            .filter { !it.address.startsWith("169.254.") }
    }
}
