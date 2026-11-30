package com.kpcc.signage.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Integration tests against a real KPCC Signage server, using exactly the calls the app screens make.
 *
 *   ./gradlew :core:test -Dkpcc.url=http://127.0.0.1:8099 -Dkpcc.pass=… [-Dkpcc.scan=1]
 *
 * Skipped when kpcc.url is not given. Everything they create is named "mobile-test …" and removed again.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class LiveServerTest {
    companion object {
        private val url = System.getProperty("kpcc.url").orEmpty()
        private val user = System.getProperty("kpcc.user").orEmpty().ifEmpty { "admin" }
        private val pass = System.getProperty("kpcc.pass").orEmpty()
        lateinit var admin: Admin

        @BeforeClass @JvmStatic
        fun login() {
            if (url.isEmpty() || pass.isEmpty()) return
            admin = Admin(KpccApi(url))
            runBlocking { admin.login(user, pass) }
        }
    }

    private fun live() = assumeTrue("set -Dkpcc.url and -Dkpcc.pass", url.isNotEmpty() && pass.isNotEmpty())
    private fun t(block: suspend () -> Unit) { live(); runBlocking { withTimeout(60_000) { block() } } }

    private fun png(w: Int = 64, h: Int = 36): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until w) for (y in 0 until h) img.setRGB(x, y, (x * 3 shl 16) or (y * 5 shl 8) or 200)
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test fun a01_discoveryIdentity() = t {
        val host = KpccApi(url).base
        val found = Discovery().probe(host.host, host.port) ?: fail("server not identified")
        println("discovered: $found")
        assertTrue(found.method == "discover" || found.method == "health")
        assertTrue(found.name.isNotBlank() && found.version.isNotBlank())
        // a port with nothing on it is not a server
        assertEquals(null, Discovery().probe(host.host, 1))
    }

    @Test fun a02_scanFindsServer() = t {
        val host = KpccApi(url).base
        val events = Discovery().scan(listOf(Subnet(host.host, 30)), listOf(host.port, 8080)).toList()
        val found = events.filterIsInstance<ScanEvent.Found>().map { it.server }
        println("scan of ${host.host}/30: ${found.map { "${it.key} ${it.name} ${it.version} ${it.method} ${it.screens}" }}")
        assertTrue(found.any { it.port == host.port }, "scan must find the server")
        assertTrue(events.last() is ScanEvent.Finished)
    }

    @Test fun a03_lanScan() = t {
        assumeTrue("set -Dkpcc.scan=1 to scan this machine's LAN", System.getProperty("kpcc.scan").orEmpty().isNotEmpty())
        val subnets = Discovery.localSubnets()
        val t0 = System.currentTimeMillis()
        val found = Discovery().scan(subnets).toList().filterIsInstance<ScanEvent.Found>().map { it.server }
        println("LAN scan of $subnets on 8080 took ${System.currentTimeMillis() - t0} ms: " +
            found.joinToString { "${it.key} '${it.name}' v${it.version} via ${it.method} screens=${it.screens}" })
        assertTrue(found.isNotEmpty(), "expected a KPCC server on the LAN")
    }

    @Test fun b01_session() = t {
        val me = admin.me()
        assertEquals(user, me.o("user").s("username"))
        assertTrue(me.s("system_name").isNotBlank())
        val anon = Admin(KpccApi(url))
        try { anon.overview(); fail("must need login") } catch (e: ApiException) { assertEquals(401, e.status) }
        try { anon.login(user, "wrong-password"); fail() } catch (e: ApiException) { assertEquals(401, e.status) }
    }

    @Test fun b02_overviewAndLive() = t {
        val o = admin.overview()
        assertTrue(o.o("app").s("version").isNotEmpty())
        assertTrue(o.a("screens").isNotEmpty())
        val sid = o.a("screens").objects().first().o("screen").i("id")
        println("screen $sid playback=${o.a("screens").objects().first().o("status").s("playback")}")
        admin.screenStatus(sid)
        admin.playerNow(sid)
        val m = admin.manifest(sid)
        assertTrue(m.containsKey("items"))
        // admin event stream opens with "hello"
        val ev = withTimeout(10_000) { admin.api.events().first() }
        assertEquals("hello", ev.event)
    }

    @Test fun c01_mediaUploadSelectAddDelete() = t {
        val bytes = png()
        var progress = 0f
        val a = admin.api.upload("mobile-test-a.png", null, { bytes.inputStream() }, bytes.size.toLong()) { progress = it }
        val b = admin.api.upload("mobile-test-b.png", "banners", { png(80, 40).inputStream() }, png(80, 40).size.toLong())
        assertEquals(1f, progress)
        assertEquals("image", a.s("kind"))
        val ids = listOf(a.i("id"), b.i("id"))
        val list = admin.media(search = "mobile-test")
        assertTrue(list.a("items").objects().map { it.i("id") }.containsAll(ids))
        assertTrue(admin.media(category = "banners").a("items").objects().any { it.i("id") == b.i("id") })
        val d = admin.updateMedia(a.i("id"), "mobile-test renamed", "images", listOf("x", "y"))
        assertEquals("mobile-test renamed", d.s("title"))
        assertEquals(listOf("x", "y"), admin.mediaDetail(a.i("id")).a("tags").strings())
        // thumbnail with the session cookie (what Coil loads)
        admin.api.download(a.s("thumb")) { src -> assertTrue(src.readByteArray().size > 100) }
        // "Upload straight into a playlist" + "add selection to playlist"
        val pl = admin.createPlaylist("mobile-test uploads")
        val r = admin.appendToPlaylist(pl.i("id"), ids)
        assertEquals(2, r.i("added"))
        admin.deletePlaylist(pl.i("id"))
        // bulk delete (multi-select)
        val del = admin.deleteMediaMany(ids)
        assertEquals(2, del.a("deleted").size)
        admin.browse("")
        admin.scan()
        admin.storage()
    }

    @Test fun d01_playlistEditorDesignQrAndApply() = t {
        val p = admin.createPlaylist("mobile-test playlist")
        val other = admin.createPlaylist("mobile-test queued")
        val id = p.i("id")
        val design = deepMerge(DesignDefaults.design, obj(
            "layout" to "lband",
            "bar" to obj("text" to "Hello from the phone", "speed" to 1.5),
            "qr" to obj("enabled" to true, "kind" to "link", "url" to "https://example.com", "placement" to "zone", "zone_pos" to "top"),
        ))
        val resolved = admin.designPreview(design)
        assertEquals("lband", resolved.o("design").s("layout"))
        admin.streamCheck("https://youtu.be/dQw4w9WgXcQ")
        val body = obj(
            "name" to "mobile-test playlist", "description" to "from the app",
            "settings" to obj("transition" to "fade", "image_duration" to 9, "shuffle" to false, "video_volume" to 0.5, "design" to design),
            "items" to listOf(
                obj("type" to "promo", "title" to "Info", "media_id" to null, "clock_board_id" to null, "duration" to 15, "enabled" to true,
                    "transition" to null, "options" to obj("title" to "Welcome", "body" to "a\nb", "show_clock" to true)),
                obj("type" to "qr", "title" to "Scan", "media_id" to null, "clock_board_id" to null, "duration" to 20, "enabled" to true,
                    "transition" to null, "options" to deepMerge(DesignDefaults.qr, obj("kind" to "wifi", "ssid" to "Guest", "password" to "pw12345678"))),
                obj("type" to "youtube", "title" to "Video", "media_id" to null, "clock_board_id" to null, "duration" to null, "enabled" to true,
                    "transition" to null, "options" to obj("url" to "https://youtu.be/dQw4w9WgXcQ", "muted" to null, "start" to 0, "captions" to false, "volume" to 0.3)),
                obj("type" to "playlist", "title" to "", "media_id" to null, "clock_board_id" to null, "duration" to null, "enabled" to true,
                    "transition" to null, "options" to obj("playlist_id" to other.i("id"))),
            ))
        val restarted = admin.savePlaylistAndApply(id, body)
        println("apply now restarted: $restarted")
        val saved = admin.playlist(id)
        assertEquals(4, saved.a("items").size)
        assertEquals("lband", saved.o("settings").o("design").s("layout"))
        assertEquals(true, saved.o("settings").o("design").o("qr").b("enabled"))
        // volume: playlist default + per-item override (what the playlist editor sends)
        assertEquals(0.5, saved.o("settings").d("video_volume"))
        assertEquals(0.3, saved.a("items").objects().first { it.s("type") == "youtube" }.o("options").d("volume"))
        // null playlist volume = the screen's default; out-of-range is refused
        admin.savePlaylist(id, body.with("settings", body.o("settings").with("video_volume", null)))
        assertTrue(admin.playlist(id).o("settings").isNull("video_volume"))
        try { admin.savePlaylist(id, body.with("settings", body.o("settings").with("video_volume", 1.5))); fail("1.5 must be refused") } catch (e: ApiException) { assertEquals(400, e.status) }
        val dup = admin.duplicatePlaylist(id)
        admin.manifest(1, id)
        admin.deletePlaylist(dup.i("id"))
        admin.deletePlaylist(id)
        admin.deletePlaylist(other.i("id"))
    }

    @Test fun e01_clocks() = t {
        val c = admin.cities()
        assertTrue(c.a("cities").isNotEmpty() && c.a("timezones").isNotEmpty())
        val b = admin.createBoard("mobile-test clocks", JsonArray(listOf(obj("name" to "London", "country" to "UK", "cc" to "GB", "tz" to "Europe/London"))))
        val full = admin.board(b.i("id"))
        val cities = JsonArray(full.a("cities") + obj("name" to "Tokyo", "country" to "Japan", "cc" to "JP", "tz" to "Asia/Tokyo", "label" to ""))
        val saved = admin.saveBoard(b.i("id"), "mobile-test clocks 2", cities, full.o("settings").with("hour12", true, ).with("home_index", 1))
        assertEquals(2, saved.a("cities").size)
        assertEquals(true, saved.o("settings").b("hour12"))
        admin.clocks()
        admin.deleteBoard(b.i("id"))
    }

    @Test fun f01_musicOnScreen() = t {
        val s = admin.screen(1).o("screen")
        val music = obj("enabled" to false, "tracks" to listOf(obj("url" to "https://youtu.be/dQw4w9WgXcQ", "title" to "YouTube")),
            "volume" to 0.4, "shuffle" to true, "duck" to true, "player_position" to "br")
        val r = admin.saveScreen(1, obj("settings" to s.o("settings").with("music", music)))
        assertEquals(0.4, r.o("screen").o("settings").o("music").d("volume"))
        admin.saveScreen(1, obj("settings" to s.o("settings")))  // restore
    }

    @Test fun g01_scheduleAndOverride() = t {
        val pl = admin.createPlaylist("mobile-test sched")
        val body = obj("name" to "mobile-test slot", "playlist_id" to pl.i("id"), "screen_id" to null, "days" to "1111100",
            "start_time" to "09:00", "end_time" to "18:00", "start_date" to null, "end_date" to null, "priority" to 10, "enabled" to true)
        val s = admin.createSchedule(body)
        admin.saveSchedule(s.i("id"), body.with("end_time", "17:00"))
        val all = admin.schedules()
        assertTrue(all.a("items").objects().any { it.i("id") == s.i("id") && it.s("end_time") == "17:00" })
        ScheduleMath.nextChange(all.a("items").objects(), 1)
        val ov = admin.override(1, pl.i("id"), null, null, 15)
        assertEquals(pl.i("id"), ov.i("playlist_id"))
        assertTrue(admin.schedules().o("active").o("1").o("override").isNotEmpty())
        admin.clearOverride(1)
        admin.deleteSchedule(s.i("id"))
        admin.deletePlaylist(pl.i("id"))
    }

    @Test fun h01_displaysAndScreens() = t {
        val d = admin.displays()
        assertTrue(d.containsKey("monitors") && d.containsKey("screens"))
        val sc = admin.screens()
        assertTrue(sc.a("items").isNotEmpty())
        val s = admin.createScreen("mobile-test screen")
        val id = s.i("id")
        val full = admin.screen(id).o("screen")
        admin.saveScreen(id, obj("name" to "mobile-test screen 2", "enabled" to false, "target" to full.o("target"),
            "default_playlist_id" to null, "settings" to full.o("settings").merge("idle", "mode" to "black")))
        assertEquals("black", admin.screen(id).o("screen").o("settings").o("idle").s("mode"))
        admin.player(id, "identify")
        admin.deleteScreen(id)
    }

    @Test fun i01_settingsAudioBackups() = t {
        val st = admin.settings()
        val name = st.s("system_name")
        val r = admin.saveSettings(obj("system_name" to "$name"))
        assertEquals(name, r.s("system_name"))
        admin.audio()
        val b = admin.createBackup()
        assertTrue(admin.backups().a("items").objects().any { it.s("name") == b.s("name") })
        admin.deleteBackup(b.s("name"))
    }

    @Test fun j01_logsAndDiagnostics() = t {
        val l = admin.logs(limit = 20)
        assertTrue(l.a("items").size <= 20)
        if (l.a("items").isNotEmpty()) admin.logs(before = l.a("items").objects().last()["id"].long())
        admin.logs(level = "WARNING", search = "mobile")
        val d = admin.diagnostics()
        assertTrue(d.containsKey("system") && d.containsKey("players"))
    }
}
