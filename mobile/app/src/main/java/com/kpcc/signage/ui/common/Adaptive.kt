package com.kpcc.signage.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What the layout needs to know about the window: size classes and an optional separating hinge. */
@Immutable
data class WindowInfo(
    val width: WindowWidthSizeClass,
    val height: WindowHeightSizeClass,
    val widthDp: Dp,
    val heightDp: Dp,
    /** Left edge and width (px) of a vertical separating hinge (book posture / dual screens), if any. */
    val hingeX: Int? = null,
    val hingeWidth: Int = 0,
    /** Half-opened with a horizontal fold (tabletop posture). */
    val tabletop: Boolean = false,
) {
    val compact get() = width == WindowWidthSizeClass.Compact
    val expanded get() = width == WindowWidthSizeClass.Expanded
    val shortHeight get() = height == WindowHeightSizeClass.Compact
    /** Bottom bar on narrow windows; side rail when wide or when the height is short (phone landscape). */
    val useRail get() = !compact || shortHeight
    /** Show list and detail side by side. */
    val twoPane get() = !compact
    val aspect get() = if (heightDp.value > 0) widthDp.value / heightDp.value else 1f

    companion object {
        fun of(c: WindowSizeClass, w: Dp, h: Dp, hingeX: Int? = null, hingeW: Int = 0, tabletop: Boolean = false) =
            WindowInfo(c.widthSizeClass, c.heightSizeClass, w, h, hingeX, hingeW, tabletop)
    }
}

val LocalWindow = staticCompositionLocalOf { WindowInfo(WindowWidthSizeClass.Compact, WindowHeightSizeClass.Medium, 400.dp, 800.dp) }

/**
 * List-detail layout. Wide windows show both panes (split at the hinge on a book-posture foldable);
 * compact windows show the list, or the detail with system back returning to the list.
 * Folding or unfolding keeps the selection, so the open item stays open.
 */
@Composable
fun ListDetail(
    showDetail: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    listFraction: Float = 0.36f,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
) {
    val w = LocalWindow.current
    if (w.twoPane) {
        var left by remember { mutableFloatStateOf(0f) }
        BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { left = it.positionInWindow().x }) {
            val density = LocalDensity.current
            val paneW = maxWidth
            val total = with(density) { paneW.toPx() }
            val hinge = w.hingeX?.let { (it - left).toInt() }
            Row(Modifier.fillMaxSize()) {
                if (hinge != null && hinge > 0 && hinge < total) {
                    val leftDp = with(density) { hinge.toDp() }
                    Box(Modifier.width(leftDp).fillMaxHeight()) { list() }
                    Spacer(Modifier.width(with(density) { w.hingeWidth.toDp() }))
                    Box(Modifier.weight(1f).fillMaxHeight()) { detail() }
                } else {
                    // list pane: its share of the width, but never cramped (unfolded Fold) nor huge (big tablets)
                    val listW = (paneW * listFraction).coerceAtLeast(minOf(300.dp, paneW * 0.5f))
                    Box(Modifier.width(listW).fillMaxHeight()) { list() }
                    VerticalDivider()
                    Box(Modifier.weight(1f).fillMaxHeight()) { detail() }
                }
            }
        }
    } else {
        BackHandler(enabled = showDetail, onBack = onBack)
        AnimatedContent(showDetail, modifier.fillMaxSize(), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "list-detail") { d ->
            if (d) detail() else list()
        }
    }
}
