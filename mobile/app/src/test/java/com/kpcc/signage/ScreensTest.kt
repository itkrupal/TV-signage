package com.kpcc.signage

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.kpcc.signage.core.KpccApi
import com.kpcc.signage.core.Admin
import com.kpcc.signage.core.o
import com.kpcc.signage.core.s
import com.kpcc.signage.data.SavedServer
import com.kpcc.signage.data.Session
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.WindowInfo
import com.kpcc.signage.ui.screens.AdminShell
import com.kpcc.signage.ui.screens.Dest
import com.kpcc.signage.ui.theme.KpccTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Renders every admin module with real data from a running KPCC server, at the window sizes the app
 * adapts to, and saves screenshots to app/build/outputs/roborazzi/. A page whose API calls fail shows
 * its error box, and the test fails on it.
 *
 *   ./gradlew :app:testDebugUnitTest -Dkpcc.url=http://127.0.0.1:8099 -Dkpcc.pass=…
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1400dp-h1200dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private val url = System.getProperty("kpcc.url").orEmpty()
    private val pass = System.getProperty("kpcc.pass").orEmpty()

    data class Device(val name: String, val w: Int, val h: Int, val hingeX: Int? = null)
    private val devices = listOf(
        Device("phone", 411, 891),
        Device("fold-folded", 344, 882),          // Galaxy Z Fold cover screen, ~21:9
        Device("fold-unfolded", 884, 1104),       // inner screen portrait, close to square
        Device("fold-unfolded-land", 1104, 884),
        Device("tablet-16x9", 1280, 720),
        Device("tablet-4x3", 1024, 768),
        Device("phone-land", 891, 411),
        Device("flip-cover", 300, 340),
        Device("fold-book-posture", 1104, 884, hingeX = 552),
    )

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    private fun info(d: Device) = WindowInfo.of(WindowSizeClass.calculateFromSize(DpSize(d.w.dp, d.h.dp)), d.w.dp, d.h.dp, d.hingeX?.let { (it * 2f).toInt() }, if (d.hingeX != null) 0 else 0)

    private fun pump(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(40)
        }
    }

    @Test fun everyModuleOnEveryWindow() {
        assumeTrue("set -Dkpcc.url and -Dkpcc.pass", url.isNotEmpty() && pass.isNotEmpty())
        val app = ApplicationProvider.getApplicationContext<Application>()
        val api = KpccApi(url)
        val login = runBlocking { Admin(api).login("admin", pass) }
        val me = runBlocking { Admin(api).me() }
        val session = Session(app, SavedServer(api.base.host, api.base.port, me.s("system_name"), "1.0.0"), api, login.o("user"), me.s("system_name"))
        session.start()
        val vm = AppViewModel(app)
        val only = System.getProperty("kpcc.devices").orEmpty().split(',').filter { it.isNotBlank() }
        val failures = mutableListOf<String>()
        var device by androidx.compose.runtime.mutableStateOf(devices.first())
        var servers by androidx.compose.runtime.mutableStateOf(true)
        runBlocking { vm.addManual("${api.base.host}:${api.base.port}") }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            KpccTheme {
                CompositionLocalProvider(LocalWindow provides info(device)) {
                    Box(Modifier.fillMaxSize()) { Box(Modifier.size(device.w.dp, device.h.dp).testTag("device")) { if (servers) com.kpcc.signage.ui.screens.ServersScreen(vm) else AdminShell(vm, session) } }
                }
            }
        }
        for (d in devices.filter { only.isEmpty() || it.name in only }) {
            device = d
            servers = true; pump(1500)
            rule.onNodeWithTag("device").captureRoboImage("build/outputs/roborazzi/${d.name}/servers.png")
            servers = false
            for (dest in Dest.entries) {
                session.memory["test-dest"] = dest
                com.kpcc.signage.ui.screens.testNavigate?.invoke(dest)
                pump(if (dest == Dest.Overview && d == devices.first()) 4000 else 1800)
                val out = File("build/outputs/roborazzi/${d.name}/${dest.ordinal.toString().padStart(2, '0')}-${dest.name}.png")
                rule.onNodeWithTag("device").captureRoboImage(out.path)
                val err = rule.onAllNodes(androidx.compose.ui.test.hasText("Try again")).fetchSemanticsNodes()
                if (err.isNotEmpty()) failures += "${d.name}/${dest.name}"
            }
        }
        session.close()
        assert(failures.isEmpty()) { "Pages showing an API error: $failures" }
    }
}
