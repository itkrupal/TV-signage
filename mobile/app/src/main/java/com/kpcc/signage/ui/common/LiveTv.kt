package com.kpcc.signage.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.i
import com.kpcc.signage.core.o
import com.kpcc.signage.core.s
import com.kpcc.signage.core.str
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/**
 * A screen's output rendered natively. Follow mode (no [playlistId]) mirrors the TV item by item,
 * like the web admin's `/player/?preview=1&follow=1`; with [playlistId] it previews that playlist.
 */
@Composable
fun LiveTv(
    screenId: Int,
    modifier: Modifier = Modifier,
    playlistId: Int? = null,
    holdItemId: String? = null,
    nonce: Int = 0,
    designOverride: JsonObject? = null,
    boardsOverride: JsonObject? = null,
    onNow: (JsonObject?) -> Unit = {},
) {
    val s = LocalSession.current
    var manifest by remember(screenId, playlistId) { mutableStateOf<JsonObject?>(null) }
    var now by remember(screenId) { mutableStateOf<JsonObject?>(null) }
    var mVersion by remember { mutableStateOf(0) }
    val follow = playlistId == null
    LaunchedEffect(screenId, playlistId, nonce, mVersion) { manifest = runCatching { s.call { manifest(screenId, playlistId) } }.getOrNull() ?: manifest }
    LaunchedEffect(screenId, follow) {
        if (!follow) return@LaunchedEffect
        while (true) { now = runCatching { s.call { playerNow(screenId) } }.getOrNull(); onNow(now); delay(15000) }
    }
    LaunchedEffect(screenId, follow) {
        s.events.collect { e ->
            when (e.event) {
                "manifest" -> if (e.data.i("screen_id") == screenId) mVersion++
                "player" -> if (follow && e.data.i("screen_id") == screenId) {
                    val it = e.data.o("heartbeat").o("item")
                    if (it.s("id") != now?.s("item_id")) { now = runCatching { s.call { playerNow(screenId) } }.getOrNull(); onNow(now) }
                }
            }
        }
    }
    val live = now?.b("live") == true
    // a newer manifest than the player has: fetch again so the item ids line up
    LaunchedEffect(now?.s("manifest_version")) {
        val v = now?.s("manifest_version"); if (follow && v != null && manifest != null && v != manifest!!.s("version")) mVersion++
    }
    SignagePlayer(
        manifest, modifier,
        followItemId = if (follow && live) now!!["item_id"].str() else null,
        followElapsed = now?.d("elapsed") ?: 0.0,
        holdItemId = holdItemId,
        designOverride = designOverride, boardsOverride = boardsOverride,
        overlay = if (follow && now != null && !live) "TV player is not reporting — showing what it would play" else null,
    )
}
