package com.kpcc.signage

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.kpcc.signage.ui.common.LocalWindow
import com.kpcc.signage.ui.common.WindowInfo
import com.kpcc.signage.ui.screens.AdminShell
import com.kpcc.signage.ui.screens.ServersScreen
import com.kpcc.signage.ui.theme.KpccTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val layoutInfo = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this)
        setContent {
            val sizeClass = calculateWindowSizeClass(this)
            val layout by layoutInfo.collectAsStateWithLifecycle(null)
            val fold = layout?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull()
            KpccTheme {
                BoxWithConstraints {
                    val info = remember(sizeClass, maxWidth, maxHeight, fold) {
                        val vertical = fold?.isSeparating == true && fold.orientation == FoldingFeature.Orientation.VERTICAL
                        WindowInfo.of(sizeClass, maxWidth, maxHeight,
                            hingeX = if (vertical) fold!!.bounds.left else null, hingeW = if (vertical) fold!!.bounds.width() else 0,
                            tabletop = fold?.state == FoldingFeature.State.HALF_OPENED && fold.orientation == FoldingFeature.Orientation.HORIZONTAL)
                    }
                    CompositionLocalProvider(LocalWindow provides info) { Root(vm) }
                }
            }
        }
    }
}

@Composable
fun Root(vm: AppViewModel) {
    val session by vm.session.collectAsState()
    val s = session
    if (s == null) ServersScreen(vm) else AdminShell(vm, s)
}
