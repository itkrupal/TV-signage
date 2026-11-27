package com.kpcc.signage.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kpcc.signage.core.Fmt
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.bool
import com.kpcc.signage.core.d
import com.kpcc.signage.core.dbl
import com.kpcc.signage.core.get
import com.kpcc.signage.core.i
import com.kpcc.signage.core.o
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.strings
import com.kpcc.signage.core.with
import com.kpcc.signage.ui.common.Badge
import com.kpcc.signage.ui.common.BusyButton
import com.kpcc.signage.ui.common.Callout
import com.kpcc.signage.ui.common.Columns
import com.kpcc.signage.ui.common.KV
import com.kpcc.signage.ui.common.Kind
import com.kpcc.signage.ui.common.LoadBox
import com.kpcc.signage.ui.common.LocalSession
import com.kpcc.signage.ui.common.Muted
import com.kpcc.signage.ui.common.PageColumn
import com.kpcc.signage.ui.common.Section
import com.kpcc.signage.ui.common.Sparkline
import com.kpcc.signage.ui.common.TileGrid
import com.kpcc.signage.ui.common.rememberActions
import com.kpcc.signage.ui.common.rememberLoad
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Composable
fun DiagnosticsPage() {
    val s = LocalSession.current
    val l = rememberLoad("diag") { admin.diagnostics() }
    var hw by remember { mutableStateOf<JsonObject?>(null) }
    val a = rememberActions()
    fun runHw() = a.run("hw") { hw = s.admin.hwVideo() }
    LaunchedEffect(Unit) { runHw() }
    LaunchedEffect(Unit) {
        s.events.collect { e ->
            val d = l.data ?: return@collect
            when (e.event) {
                "metrics" -> { val sys = d.o("system"); l.data = d.with("system", sys.with("latest" to e.data, "history" to JsonArray((sys.a("history") + e.data.o("point")).takeLast(180)))) }
                "player" -> l.data = d.with("players", JsonArray(d.a("players").objects().map { p -> if (p.o("screen").i("id") == e.data.i("screen_id")) JsonObject(p + (e.data as JsonObject)) else p }))
            }
        }
    }
    LoadBox(l) { data ->
        val sys = data.o("system"); val m = sys.o("latest"); val h = sys.a("history").objects()
        PageColumn {
            Muted("Performance, playback health and hardware video decoding — verified rather than assumed.")
            TileGrid(4, minTile = 200.dp, max = 4) { k ->
                when (k) {
                    0 -> Tile(Icons.Outlined.Memory, "CPU", "${m.d("cpu").toInt()}%", "") { Sparkline(h.map { it["cpu"].dbl() }) }
                    1 -> Tile(Icons.Outlined.Layers, "Memory", "${m.o("mem").d("percent").toInt()}%", Fmt.bytes(m.o("mem").d("used"))) { Sparkline(h.map { it["mem"].dbl() }, color = MaterialTheme.colorScheme.secondary) }
                    2 -> { val last = h.lastOrNull()
                        Tile(Icons.Outlined.Tv, "Player browser", Fmt.bytes(last.d("player_rss")), "%.1f%% CPU".format(last.d("player_cpu"))) {
                            Sparkline(h.map { it.d("player_rss") / 1048576 }, max = maxOf(1024.0, h.maxOfOrNull { it.d("player_rss") / 1048576 } ?: 0.0), color = Color(0xFF10A36B)) } }
                    else -> Tile(Icons.Outlined.Bolt, "CPU temperature", m["temp"].dbl()?.toString() ?: "—", "°C") { Sparkline(h.map { it["temp"].dbl() }, color = Color(0xFFD98A00)) }
                }
            }
            Columns(ratio = 0.5f, first = {
                Section("Hardware video decoding (VA-API)", actions = { BusyButton("Run check", { runHw() }, icon = Icons.Outlined.Refresh, busy = a.busy == "hw") }) {
                    val x = hw
                    if (x == null) Muted("Checking…") else {
                        KV("GPU", x.s("gpu"))
                        KV("Render node", if (x.b("render_node")) (if (x.b("render_access")) "/dev/dri/renderD128 · accessible" else "present · NO ACCESS") else "missing")
                        KV("VA-API driver", x.s("driver").replace(Regex("\\s*\\(\\s*\\)\\s*$"), "").ifEmpty { if (x.b("vainfo_installed")) "not loaded" else "vainfo not installed" })
                        KV("Driver files", x.a("drivers_present").strings().joinToString().ifEmpty { "none" }, mono = true)
                        x.o("decode").forEach { (k, v) -> Row(verticalAlignment = Alignment.CenterVertically) { Text(k, Modifier.weight(1f)); if (v.bool() == true) Badge("Supported", Kind.Ok) else Badge("No") } }
                        x.a("recommendations").strings().forEach { Callout(it, Kind.Warn) }
                        if (x.s("raw").isNotEmpty()) Raw("Raw vainfo output", x.s("raw"))
                    }
                }
                Section("How to confirm the browser really uses the GPU") {
                    listOf("Driver level: the table above must show H.264 supported.",
                        "Browser level: “Decoder capabilities reported by the player” — power efficient = yes means Chromium selected a hardware decoder.",
                        "Playback level: while a 4K video plays, player CPU should stay well below 50% and dropped frames near 0.",
                        "Ground truth on the PC: sudo intel_gpu_top shows load on the Video engine; chrome://media-internals shows VaapiVideoDecoder.").forEachIndexed { i, t -> Text("${i + 1}. $t", style = MaterialTheme.typography.bodyMedium) }
                }
            }, second = {
                data.a("players").objects().forEach { p ->
                    val hb = p.o("heartbeat"); val caps = hb.o("capabilities")
                    Section("Player · ${p.o("screen").s("name")}", subtitle = if (p.o("service").s("mode") == "systemd") "systemd unit · PID ${p.o("service").s("pid", "—")}" else "managed process") {
                        KV("Service state", p.o("service").s("state", "—") + if (p.o("service").i("systemd_restarts") > 0) " · ${p.o("service").i("systemd_restarts")} automatic restarts" else "")
                        KV("Player uptime", if (hb.d("uptime") > 0) Fmt.dur(hb.d("uptime")) else "—")
                        KV("JS heap", if (hb.o("memory").isNotEmpty()) "${Fmt.bytes(hb.o("memory").d("used"))} / ${Fmt.bytes(hb.o("memory").d("limit"))}" else "—")
                        KV("Viewport / screen", if (hb.o("viewport").isNotEmpty()) "${hb.o("viewport").i("w")}×${hb.o("viewport").i("h")} · screen ${hb.o("screen").i("w")}×${hb.o("screen").i("h")}" else "—")
                        KV("Browser time zone", hb.s("timezone", "—"))
                        KV("Errors since start", (hb["errors"]?.toString() ?: "—") + (hb.o("last_error").s("message").takeIf { it.isNotEmpty() }?.let { " · last: $it" } ?: ""))
                        KV("User agent", hb.s("user_agent", "—"))
                        if (caps.isNotEmpty()) {
                            Text("Decoder capabilities reported by the player", fontWeight = FontWeight.SemiBold)
                            caps.forEach { (k, v) -> KV(k, "supported ${yn(v["supported"])} · smooth ${yn(v["smooth"])} · HW ${yn(v["powerEfficient"])}") }
                        } else Muted("Capabilities appear once the TV player has connected.")
                        val vs = hb.a("video_stats").objects()
                        if (vs.isNotEmpty()) {
                            Text("Recent video playback", fontWeight = FontWeight.SemiBold)
                            vs.forEach { v -> val pct = v.d("dropped") / maxOf(1.0, v.d("decoded")) * 100
                                KV(v.s("title"), "${v.i("width")}×${v.i("height")} · ${v.i("decoded")} frames · ${v.i("dropped")} dropped (${"%.1f".format(pct)}%)",
                                    valueColor = if (pct > 2) com.kpcc.signage.ui.common.kindColor(Kind.Danger) else Color.Unspecified) }
                        }
                        val rs = p.a("restarts").objects()
                        if (rs.isNotEmpty()) { Text("Restarts", fontWeight = FontWeight.SemiBold); rs.takeLast(5).reversed().forEach { Muted("${Fmt.dateTime(it.d("ts"))} — ${it.s("reason")}") } }
                    }
                }
                Section("Host") {
                    KV("Hostname", sys.s("host")); KV("OS", sys.s("os")); KV("Kernel", sys.s("kernel")); KV("CPU", "${sys.s("cpu_model")} (${sys.i("cpu_count")} threads)")
                    KV("System uptime", Fmt.dur(sys.d("uptime"))); KV("Backend uptime", "${Fmt.dur(sys.d("app_uptime"))} · ${Fmt.bytes(m.d("backend_rss"))} RSS")
                    KV("Browser", data.o("browser").s("version").ifEmpty { data.o("browser").s("path").ifEmpty { "not installed" } })
                    KV("GPU frequency", if (m.o("gpu").d("freq_mhz") > 0) "${m.o("gpu").i("freq_mhz")} / ${m.o("gpu").i("max_mhz")} MHz" else "—")
                    val launch = data.o("launch")
                    if (launch.isNotEmpty()) Raw("Player launch command", (listOf(launch.s("browser")) + launch.a("args").strings()).joinToString(" \\\n  "))
                }
            })
        }
    }
}

private fun yn(v: JsonElement?): String = when (v.bool()) { null -> "—"; true -> "yes"; false -> "no" }

@Composable
private fun Raw(title: String, text: String) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = !open }) { Text((if (open) "▾ " else "▸ ") + title) }
    if (open) Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
}

@Composable
private fun Tile(icon: ImageVector, title: String, value: String, small: String, chart: @Composable () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(title, style = MaterialTheme.typography.labelLarge) }
            Row(verticalAlignment = Alignment.Bottom) { Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold); Spacer(Modifier.width(6.dp)); Muted(small) }
            chart()
        }
    }
}
