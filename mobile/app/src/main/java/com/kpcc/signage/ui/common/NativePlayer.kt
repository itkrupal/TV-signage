package com.kpcc.signage.ui.common

import android.graphics.Bitmap
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.kpcc.signage.core.QrPayload
import com.kpcc.signage.core.a
import com.kpcc.signage.core.b
import com.kpcc.signage.core.d
import com.kpcc.signage.core.i
import com.kpcc.signage.core.o
import com.kpcc.signage.core.objects
import com.kpcc.signage.core.s
import com.kpcc.signage.core.str
import com.kpcc.signage.core.ytThumb
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Native rendering of a KPCC manifest — what the TV shows, drawn with Compose instead of a web view:
 * images, videos (muted), clocks, info/QR slides, the screen design (side panel, ticker, logo, QR zone).
 * It is a faithful preview, not a pixel copy of the browser player.
 */
@Composable
fun SignagePlayer(
    manifest: JsonObject?,
    modifier: Modifier = Modifier,
    /** Follow mode: the item the TV shows and seconds into it; null = cycle through the items locally. */
    followItemId: String? = null,
    followElapsed: Double = 0.0,
    /** Show only this item (playlist item preview). */
    holdItemId: String? = null,
    designOverride: JsonObject? = null,
    boardsOverride: JsonObject? = null,
    ratio: Float = 16f / 9f,
    overlay: String? = null,
) {
    val items = manifest?.a("items")?.objects().orEmpty()
    var index by remember(manifest, holdItemId) { mutableIntStateOf(0) }
    var startedAt by remember(manifest) { mutableLongStateOf(System.currentTimeMillis()) }
    val follow = followItemId != null
    LaunchedEffect(followItemId, followElapsed, items.size) {
        if (follow) {
            val i = items.indexOfFirst { it["id"].str() == followItemId }
            if (i >= 0) { index = i; startedAt = System.currentTimeMillis() - (followElapsed * 1000).toLong() }
        }
    }
    LaunchedEffect(manifest, holdItemId) {
        if (holdItemId != null) { index = items.indexOfFirst { it["id"].str() == holdItemId }.coerceAtLeast(0); return@LaunchedEffect }
        if (follow) return@LaunchedEffect
        while (items.isNotEmpty()) {
            val it = items.getOrNull(index) ?: items.first()
            val secs = it.d("duration").takeIf { d -> d > 0 } ?: it.o("media").d("duration").takeIf { d -> d > 0 } ?: 12.0
            startedAt = System.currentTimeMillis()
            delay((secs.coerceIn(3.0, 120.0) * 1000).toLong())
            index = (index + 1) % items.size
        }
    }
    val item = items.getOrNull(index)
    val boards = boardsOverride ?: manifest?.o("boards")
    val design = designOverride ?: item?.let { manifest?.o("designs")?.o(it.s("design_ref")) } ?: manifest?.o("design")
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(10.dp)).background(Color(0xFF06080F))) {
        val u = maxWidth / 1920f  // 1 "TV pixel" in dp
        val tv = TvScale(u)
        if (manifest == null) { Center { TvText("Loading…", tv, 40) }; return@BoxWithConstraints }
        val frameOn = design != null && item?.o("options")?.s("frame") != "full"
        Frame(design.takeIf { frameOn }, boards, tv, manifest) {
            when {
                item != null -> ItemView(item, boards, tv, startedAt)
                else -> IdleView(manifest, boards, tv)
            }
        }
        if (overlay != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.7f)).padding(vertical = tv.dp(14)),
            contentAlignment = Alignment.Center) { TvText(overlay, tv, 40, Color(0xFFFBBF24), maxLines = 1) }
    }
}

/** Converts sizes given in 1920-wide TV pixels to dp/sp for the current preview width. */
class TvScale(val u: Dp) {
    fun dp(px: Number): Dp = u * px.toFloat()
    fun sp(px: Number): TextUnit = (u.value * px.toFloat()).sp
}

@Composable
private fun Center(content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)

@Composable
private fun TvText(text: String, tv: TvScale, px: Int, color: Color = Color.White, weight: FontWeight = FontWeight.Normal, maxLines: Int = 3, modifier: Modifier = Modifier) =
    androidx.compose.material3.Text(text, modifier, color = color, style = TextStyle(fontSize = tv.sp(px), fontWeight = weight, lineHeight = tv.sp(px * 1.25f)),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)

// ------------------------------------------------------------------ design frame
@Composable
private fun Frame(d: JsonObject?, boards: JsonObject?, tv: TvScale, manifest: JsonObject, content: @Composable BoxScope.() -> Unit) {
    if (d == null) { Box(Modifier.fillMaxSize(), content = content); return }
    val layout = d.s("layout", "full")
    val side = d.o("side"); val bar = d.o("bar"); val qr = d.o("qr")
    val hasSide = layout == "side" || layout == "lband"
    val hasBar = layout == "bar" || layout == "lband"
    val qrZone = qr.b("enabled") && qr.s("placement", "zone") == "zone"
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                val left = side.s("position", "right") == "left"
                val sideW = side.d("size", 0.26).toFloat().coerceIn(0.1f, 0.6f)
                val qrCol = qrZone && !hasSide
                val colLeft = qr.s("column_side", "right") == "left"
                if (hasSide && left) SidePanel(side, qr.takeIf { qrZone }, boards, tv, Modifier.weight(sideW).fillMaxHeight())
                if (qrCol && colLeft) QrColumn(qr, tv)
                Box(Modifier.weight(if (hasSide) 1 - sideW else 1f).fillMaxHeight(), content = content)
                if (qrCol && !colLeft) QrColumn(qr, tv)
                if (hasSide && !left) SidePanel(side, qr.takeIf { qrZone }, boards, tv, Modifier.weight(sideW).fillMaxHeight())
            }
            if (hasBar) Ticker(bar, tv)
        }
        val logo = d.o("logo").o("media")
        if (logo.isNotEmpty()) {
            val pos = d.o("logo").s("position", "tr")
            Corner(pos, tv) { MediaImage(logo.s("url"), Modifier.size(tv.dp(1080 * d.o("logo").d("size", 0.09))).alpha(d.o("logo").d("opacity", 0.92).toFloat()), ContentScale.Fit) }
        }
        if (qr.b("enabled") && qr.s("placement") == "corner") Corner(qr.s("position", "br"), tv) { QrCard(qr, tv, 1080 * qr.d("size", 0.18)) }
    }
}

@Composable
private fun BoxScope.Corner(pos: String, tv: TvScale, content: @Composable () -> Unit) {
    val a = when (pos) { "tl" -> Alignment.TopStart; "tr" -> Alignment.TopEnd; "bl" -> Alignment.BottomStart; else -> Alignment.BottomEnd }
    Box(Modifier.align(a).padding(tv.dp(36))) { content() }
}

@Composable
private fun SidePanel(side: JsonObject, qr: JsonObject?, boards: JsonObject?, tv: TvScale, modifier: Modifier) {
    Column(modifier.background(Color(0xFF10141F)).padding(tv.dp(24)), verticalArrangement = Arrangement.spacedBy(tv.dp(20))) {
        if (qr != null && qr.s("zone_pos", "bottom") == "top") QrCard(qr, tv, 1080 * qr.d("size", 0.18))
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(tv.dp(18))).background(Color(0xFF161B28)), contentAlignment = Alignment.Center) {
            when (side.s("mode", "ads")) {
                "clock" -> side["board"].str()?.let { boards?.o(it) }?.takeIf { it.isNotEmpty() }?.let { MiniClock(it, tv) } ?: TvText("World clock", tv, 30)
                "text" -> Column(Modifier.fillMaxSize().padding(tv.dp(28)), verticalArrangement = Arrangement.spacedBy(tv.dp(14))) {
                    TvText(side.s("title"), tv, 46, weight = FontWeight.Bold)
                    side.s("text").lines().filter { it.isNotBlank() }.forEach { TvText("•  $it", tv, 32, Color(0xFFCBD5E1)) }
                }
                else -> {
                    val media = side.a("media").objects()
                    var k by remember(media.size) { mutableIntStateOf(0) }
                    LaunchedEffect(media.size) { while (media.size > 1) { delay(side.i("seconds", 8).coerceAtLeast(2) * 1000L); k = (k + 1) % media.size } }
                    media.getOrNull(k)?.let { MediaImage(it.s("thumb").ifEmpty { it.s("url") }.takeIf { _ -> it.s("kind") == "video" } ?: it.s("url"), Modifier.fillMaxSize(), fit(side.s("fit", "cover"))) }
                        ?: TvText("Ads panel", tv, 30, Color(0xFF64748B))
                }
            }
        }
        if (qr != null && qr.s("zone_pos", "bottom") != "top") QrCard(qr, tv, 1080 * qr.d("size", 0.18))
    }
}

@Composable
private fun QrColumn(qr: JsonObject, tv: TvScale) {
    Box(Modifier.fillMaxHeight().background(Color(0xFF10141F)).padding(tv.dp(24)), contentAlignment = Alignment.Center) { QrCard(qr, tv, 1080 * qr.d("size", 0.18)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Ticker(bar: JsonObject, tv: TvScale) {
    val bg = when (bar.s("style", "accent")) { "dark" -> Color(0xFF0B0E16); "light" -> Color(0xFFF1F5F9); else -> Color(0xFF4F5DFF) }
    val fg = if (bar.s("style") == "light") Color(0xFF0F172A) else Color.White
    val h = tv.dp(1080 * bar.d("size", 0.09))
    Row(Modifier.fillMaxWidth().height(h).background(bg), verticalAlignment = Alignment.CenterVertically) {
        if (bar.s("label").isNotBlank()) Box(Modifier.fillMaxHeight().background(Color.Black.copy(alpha = 0.25f)).padding(horizontal = tv.dp(28)), contentAlignment = Alignment.Center) {
            TvText(bar.s("label"), tv, 34, fg, FontWeight.Bold, 1)
        }
        val text = bar.s("text").lines().filter { it.isNotBlank() }.joinToString("     ◆     ").ifEmpty { "Your ticker messages scroll here" }
        androidx.compose.material3.Text(text, Modifier.weight(1f).padding(horizontal = tv.dp(24))
            .basicMarquee(iterations = Int.MAX_VALUE, velocity = (60 * bar.d("speed", 1.0)).dp),
            color = fg, style = TextStyle(fontSize = tv.sp(36)), maxLines = 1)
        if (bar.b("show_clock", true)) {
            val now by clockTick(false)
            TvText(now.format(DateTimeFormatter.ofPattern("HH:mm")), tv, 38, fg, FontWeight.SemiBold, 1, Modifier.padding(horizontal = tv.dp(28)))
        }
    }
}


// ------------------------------------------------------------------ items
@Composable
private fun BoxScope.ItemView(it: JsonObject, boards: JsonObject?, tv: TvScale, startedAt: Long) {
    val o = it.o("options")
    val media = it.o("media")
    when (it.s("type")) {
        "image" -> MediaImage(media.s("url"), Modifier.fillMaxSize(), fit(o.s("fit", "contain")))
        "video" -> VideoBox(media.s("url"), media.s("thumb"), startedAt)
        "youtube" -> {
            val th = ytThumb(o.s("url"))
            if (th != null) MediaImage(th, Modifier.fillMaxSize(), ContentScale.Crop)
            Box(Modifier.align(Alignment.Center).clip(RoundedCornerShape(tv.dp(24))).background(Color(0xCCFF0000)).padding(horizontal = tv.dp(40), vertical = tv.dp(22))) {
                TvText("▶  YouTube · ${it.s("title")}", tv, 40, weight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        "clock" -> it["board"].str()?.let { b -> boards?.o(b) }?.takeIf { b -> b.isNotEmpty() }?.let { ClockBoard(it, tv) } ?: Center { TvText("World clock", tv, 60) }
        "split" -> Row(Modifier.fillMaxSize()) {
            val right = o.s("clock_side", "right") != "left"
            val r = o.d("ratio", 0.36).toFloat().coerceIn(0.15f, 0.7f)
            val clock: @Composable () -> Unit = {
                Box(Modifier.weight(r).fillMaxHeight().background(Color(0xFF0E1320))) {
                    it["board"].str()?.let { b -> boards?.o(b) }?.takeIf { b -> b.isNotEmpty() }?.let { b -> MiniClock(b, tv, o.i("max_cities", 4)) }
                }
            }
            if (!right) clock()
            Box(Modifier.weight(1 - r).fillMaxHeight()) {
                if (media.isNotEmpty()) MediaImage(media.s("url").takeIf { media.s("kind") == "image" } ?: media.s("thumb"), Modifier.fillMaxSize(), fit(o.s("fit", "contain")))
                Column(Modifier.align(Alignment.BottomStart).padding(tv.dp(40))) {
                    if (o.s("headline").isNotBlank()) TvText(o.s("headline"), tv, 64, weight = FontWeight.Bold)
                    if (o.s("caption").isNotBlank()) TvText(o.s("caption"), tv, 34, Color(0xFFE2E8F0))
                }
            }
            if (right) clock()
        }
        "promo" -> Promo(it, tv)
        "qr" -> Row(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0E1324), Color(0xFF1B2140)))).padding(tv.dp(110)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(tv.dp(90))) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(tv.dp(24))) {
                TvText(o.s("title", "Scan me").ifBlank { "Scan me" }, tv, 110, weight = FontWeight.Bold, maxLines = 2)
                if (o.s("subtitle").isNotBlank()) TvText(o.s("subtitle"), tv, 48, Color(0xFFCBD5E1))
                TvText(o.s("caption").ifBlank { QrPayload.defaultCaption(o.s("kind")) }, tv, 40, accent(o.s("accent")))
            }
            QrImage(QrPayload.of(o), Modifier.size(tv.dp(640)))
        }
        "idle" -> Center { TvText(it.s("title"), tv, 60) }
        else -> Center { TvText(it.s("title"), tv, 56) }
    }
}

@Composable
private fun Promo(it: JsonObject, tv: TvScale) {
    val o = it.o("options"); val media = it.o("media")
    val side = if (media.isEmpty()) "none" else o.s("media_side", "left")
    Row(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0D1222), Color(0xFF151C33))))) {
        val m: @Composable () -> Unit = { Box(Modifier.weight(0.45f).fillMaxHeight()) { MediaImage(media.s("url").takeIf { media.s("kind") == "image" } ?: media.s("thumb"), Modifier.fillMaxSize(), ContentScale.Crop) } }
        if (side == "left") m()
        Column(Modifier.weight(0.55f).fillMaxHeight().padding(tv.dp(90)), verticalArrangement = Arrangement.spacedBy(tv.dp(22), Alignment.CenterVertically)) {
            if (o.s("badge").isNotBlank()) Box(Modifier.clip(RoundedCornerShape(tv.dp(40))).background(accent(o.s("accent"))).padding(horizontal = tv.dp(26), vertical = tv.dp(10))) {
                TvText(o.s("badge"), tv, 28, weight = FontWeight.Bold, maxLines = 1)
            }
            TvText(o.s("title"), tv, 96, weight = FontWeight.Bold, maxLines = 2)
            if (o.s("subtitle").isNotBlank()) TvText(o.s("subtitle"), tv, 46, Color(0xFFCBD5E1))
            o.s("body").lines().filter { l -> l.isNotBlank() }.take(7).forEach { l -> TvText("•  $l", tv, 40, Color(0xFFE2E8F0), maxLines = 2) }
            if (o.s("footer").isNotBlank()) TvText(o.s("footer"), tv, 32, Color(0xFF94A3B8))
            if (o.b("show_clock")) { val now by clockTick(false); TvText(now.format(DateTimeFormatter.ofPattern("HH:mm · EEE d MMM")), tv, 36, accent(o.s("accent"))) }
        }
        if (side == "right") m()
    }
}

@Composable
private fun IdleView(manifest: JsonObject, boards: JsonObject?, tv: TvScale) {
    val idle = manifest.o("screen").o("idle")
    when (idle.s("mode", "clock")) {
        "clock" -> idle["clock_board_id"].str()?.let { boards?.o(it) }?.takeIf { it.isNotEmpty() }?.let { ClockBoard(it, tv) } ?: Center { TvText("Nothing to play", tv, 50) }
        "black" -> Unit
        else -> Center { TvText(idle.s("message").ifBlank { manifest.o("screen").o("brand").s("name", "KPCC") }, tv, 70, weight = FontWeight.Bold) }
    }
}

// ------------------------------------------------------------------ clocks
@Composable
private fun clockTick(seconds: Boolean): androidx.compose.runtime.State<ZonedDateTime> {
    val st = remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(seconds) { while (true) { st.value = ZonedDateTime.now(); delay(if (seconds) 1000 else 15000) } }
    return st
}

fun cityTime(tz: String, now: ZonedDateTime): ZonedDateTime = runCatching { now.withZoneSameInstant(ZoneId.of(tz)) }.getOrDefault(now)

@Composable
fun ClockBoard(board: JsonObject, tv: TvScale) {
    val s = board.o("settings")
    val now by clockTick(s.b("show_seconds"))
    val fmt = DateTimeFormatter.ofPattern(if (s.b("hour12")) (if (s.b("show_seconds")) "h:mm:ss a" else "h:mm a") else (if (s.b("show_seconds")) "HH:mm:ss" else "HH:mm"))
    val cities = board.a("cities").objects()
    val home = cities.getOrNull(s.i("home_index"))
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF070A12), Color(0xFF121830)))).padding(tv.dp(70)),
        verticalArrangement = Arrangement.spacedBy(tv.dp(30))) {
        if (s.s("title").isNotBlank()) TvText(s.s("title"), tv, 64, weight = FontWeight.Bold, maxLines = 1)
        if (s.s("subtitle").isNotBlank()) TvText(s.s("subtitle"), tv, 34, Color(0xFF94A3B8), maxLines = 1)
        val cols = when { cities.size <= 2 -> cities.size.coerceAtLeast(1); cities.size <= 4 -> 2; cities.size <= 9 -> 3; else -> 4 }
        cities.chunked(cols).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tv.dp(30))) {
                row.forEach { c ->
                    val t = cityTime(c.s("tz"), now)
                    val off = home?.let { h -> (t.offset.totalSeconds - cityTime(h.s("tz"), now).offset.totalSeconds) / 60 }
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(tv.dp(24))).background(Color.White.copy(alpha = 0.06f)).padding(tv.dp(30)),
                        verticalArrangement = Arrangement.Center) {
                        TvText((if (s.b("show_flags", true)) flag(c.s("cc")) + "  " else "") + c.s("label").ifBlank { c.s("name") }, tv, 40, Color(0xFFCBD5E1), maxLines = 1)
                        TvText(t.format(fmt), tv, if (cities.size > 6) 84 else 120, weight = FontWeight.Light, maxLines = 1)
                        val dayNight = if (s.b("show_daynight", true)) (if (t.hour in 6..17) "☀ " else "☾ ") else ""
                        TvText(dayNight + t.format(DateTimeFormatter.ofPattern("EEE d MMM")) + if (s.b("show_offset", true) && off != null && c !== home)
                            "  ·  ${com.kpcc.signage.core.Fmt.utcOffset(off)}h" else "", tv, 30, Color(0xFF94A3B8), maxLines = 1)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun MiniClock(board: JsonObject, tv: TvScale, max: Int = 6) {
    val now by clockTick(false)
    val h12 = board.o("settings").b("hour12")
    Column(Modifier.fillMaxSize().padding(tv.dp(26)), verticalArrangement = Arrangement.spacedBy(tv.dp(18), Alignment.CenterVertically)) {
        board.a("cities").objects().take(max).forEach { c ->
            val t = cityTime(c.s("tz"), now)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvText(flag(c.s("cc")) + "  " + c.s("label").ifBlank { c.s("name") }, tv, 34, Color(0xFFCBD5E1), maxLines = 1, modifier = Modifier.weight(1f))
                TvText(t.format(DateTimeFormatter.ofPattern(if (h12) "h:mm a" else "HH:mm")), tv, 46, weight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

fun flag(cc: String): String = if (cc.length != 2) "🌐" else cc.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

// ------------------------------------------------------------------ media
@Composable
fun MediaImage(url: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit) {
    val s = LocalSessionOrNull.current
    if (url.isNullOrEmpty()) return
    val full = s?.abs(url) ?: url
    if (s != null) AsyncImage(model = full, contentDescription = null, imageLoader = s.images, modifier = modifier, contentScale = scale, filterQuality = FilterQuality.Medium)
    else AsyncImage(full, null, modifier, contentScale = scale)
}

@Composable
private fun VideoBox(url: String, thumb: String, startedAt: Long) {
    val s = LocalSessionOrNull.current ?: return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        MediaImage(thumb, Modifier.fillMaxSize(), ContentScale.Fit)
        AndroidView(factory = { ctx -> VideoView(ctx) }, modifier = Modifier.fillMaxSize(), update = { v ->
            if (v.tag != url) {
                v.tag = url
                v.setVideoURI(Uri.parse(s.abs(url)), mapOf("Cookie" to s.api.cookieHeader()))
                v.setOnPreparedListener { mp ->
                    mp.setVolume(0f, 0f); mp.isLooping = true
                    val pos = ((System.currentTimeMillis() - startedAt).coerceAtLeast(0) % mp.duration.coerceAtLeast(1)).toInt()
                    if (pos > 1500) mp.seekTo(pos)
                    v.start()
                }
                v.setOnErrorListener { _, _, _ -> true }
            }
        }, onRelease = { it.stopPlayback() })
    }
}

fun fit(f: String) = when (f) { "cover" -> ContentScale.Crop; "stretch" -> ContentScale.FillBounds; else -> ContentScale.Fit }

private fun accent(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF4F8DFF))

// ------------------------------------------------------------------ QR
@Composable
fun QrImage(text: String, modifier: Modifier = Modifier) {
    val bmp = remember(text) { qrBitmap(text) }
    if (bmp != null) Image(bmp.asImageBitmap(), "QR code", modifier.clip(RoundedCornerShape(6.dp)), filterQuality = FilterQuality.None)
}

fun qrBitmap(text: String, quiet: Int = 2): Bitmap? = runCatching {
    val m = QRCodeWriter().encode(text.ifEmpty { " " }, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to quiet))
    val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
    for (x in 0 until m.width) for (y in 0 until m.height) bmp.setPixel(x, y, if (m[x, y]) 0xFF0B0D12.toInt() else 0xFFFFFFFF.toInt())
    bmp
}.getOrNull()

@Composable
private fun QrCard(qr: JsonObject, tv: TvScale, sizePx: Double) {
    val style = qr.s("style", "auto")
    val bg = when (style) { "light" -> Color.White; "dark" -> Color(0xFF0B0E16); "none" -> Color.Transparent; else -> Color(0xFF161B28) }.let {
        if (style == "none") it else it.copy(alpha = qr.d("opacity", 0.85).toFloat()) }
    Column(Modifier.clip(RoundedCornerShape(tv.dp(20))).background(bg).padding(tv.dp(16)), horizontalAlignment = Alignment.CenterHorizontally) {
        QrImage(QrPayload.of(qr), Modifier.size(tv.dp(sizePx)))
        TvText(qr.s("caption").ifBlank { QrPayload.defaultCaption(qr.s("kind")) }, tv, 24, if (style == "light") Color(0xFF0F172A) else Color.White,
            maxLines = 2, modifier = Modifier.width(tv.dp(sizePx)).padding(top = tv.dp(8)))
    }
}
