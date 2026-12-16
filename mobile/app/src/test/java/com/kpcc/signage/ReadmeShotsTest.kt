package com.kpcc.signage

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.kpcc.signage.core.Admin
import com.kpcc.signage.core.KpccApi
import com.kpcc.signage.core.o
import com.kpcc.signage.core.s
import com.kpcc.signage.data.SavedServer
import com.kpcc.signage.data.Session
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.WindowInfo
import com.kpcc.signage.ui.screens.AdminShell
import com.kpcc.signage.ui.screens.Dest
import com.kpcc.signage.ui.screens.ServersScreen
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

/**
 * README screenshots: the server list with several signage servers, and the main modules on a phone
 * and an unfolded foldable. Needs demo servers running (see docs/screenshots/README.md).
 *
 *   ./gradlew :app:testDebugUnitTest --tests com.kpcc.signage.ReadmeShotsTest \
 *       -Dkpcc.url=http://HOST:8099 -Dkpcc.pass=… -Dkpcc.extra=HOST:8098,HOST:8097
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1400dp-h1200dp-xhdpi")
class ReadmeShotsTest {
    @get:Rule val rule = createComposeRule()

    private val url = System.getProperty("kpcc.url").orEmpty()
    private val pass = System.getProperty("kpcc.pass").orEmpty()
    private val extra = System.getProperty("kpcc.extra").orEmpty().split(',').filter { it.isNotBlank() }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    private fun info(w: Int, h: Int) = WindowInfo.of(WindowSizeClass.calculateFromSize(DpSize(w.dp, h.dp)), w.dp, h.dp, null, 0)

    private fun pump(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper(); rule.mainClock.advanceTimeBy(100); Thread.sleep(40)
        }
    }

    @Test fun readmeShots() {
        assumeTrue("set -Dkpcc.url, -Dkpcc.pass and -Dkpcc.extra", url.isNotEmpty() && pass.isNotEmpty() && extra.isNotEmpty())
        val app = ApplicationProvider.getApplicationContext<Application>()
        val api = KpccApi(url)
        val login = runBlocking { Admin(api).login("admin", pass) }
        val me = runBlocking { Admin(api).me() }
        val session = Session(app, SavedServer(api.base.host, api.base.port, me.s("system_name"), "1.0.0"), api, login.o("user"), me.s("system_name"))
        session.start()
        val vm = AppViewModel(app)
        runBlocking { (extra.reversed() + "${api.base.host}:${api.base.port}").forEach { vm.addManual(it) } }
        var size by mutableStateOf(411 to 891)
        var servers by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            KpccTheme {
                CompositionLocalProvider(LocalWindow provides info(size.first, size.second)) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.size(size.first.dp, size.second.dp).testTag("device")) { if (servers) ServersScreen(vm) else AdminShell(vm, session) }
                    }
                }
            }
        }
        fun shot(name: String) = rule.onNodeWithTag("device").captureRoboImage("build/outputs/roborazzi/readme/$name.png")
        pump(2500)
        vm.stopScan(); vm.forget("127.0.0.1:8080")  // the USB-cable probe finds whatever runs on this PC's 8080: keep demo servers only
        vm.refreshKnown(); pump(2500); shot("phone-servers")
        size = 1104 to 1320; pump(2000); shot("fold-servers"); size = 411 to 891
        servers = false
        for (d in listOf(Dest.Overview, Dest.Playlists, Dest.Media, Dest.Clocks, Dest.Schedule, Dest.Displays, Dest.Music, Dest.Preview)) {
            com.kpcc.signage.ui.screens.testNavigate?.invoke(d); pump(if (d == Dest.Overview) 4000 else 2200); shot("phone-${d.name.lowercase()}")
        }
        size = 1104 to 884
        for (d in listOf(Dest.Overview, Dest.Playlists, Dest.Displays)) {
            com.kpcc.signage.ui.screens.testNavigate?.invoke(d); pump(2500); shot("fold-${d.name.lowercase()}")
        }
        session.close()
    }
}
