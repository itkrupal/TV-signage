package com.kpcc.signage.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kpcc.signage.data.Session
import com.kpcc.signage.ui.theme.LocalStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

val LocalSessionOrNull = staticCompositionLocalOf<Session?> { null }
val LocalSession = staticCompositionLocalOf<Session> { error("no session") }
val LocalToaster = staticCompositionLocalOf<Toaster> { error("no toaster") }

/** Toasts (snackbars) like the web admin's toast(). */
class Toaster(val host: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(msg: String, error: Boolean = false) {
        scope.launch { host.currentSnackbarData?.dismiss(); host.showSnackbar(if (error) "⚠ $msg" else msg) }
    }
}

// ------------------------------------------------------------------ loading
@Stable
class Loader<T>(private val scope: CoroutineScope, private val block: suspend () -> T) {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    fun reload() {
        scope.launch {
            loading = true
            try { data = block(); error = null } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: e.javaClass.simpleName }
            loading = false
        }
    }
}

/** `useApi` equivalent: loads once per key, keeps the data across recompositions and fold/unfold. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend Session.() -> T): Loader<T> {
    val s = LocalSession.current
    val scope = rememberCoroutineScope()
    val l = remember(*keys) { Loader(scope) { s.guard { s.block() } } }
    LaunchedEffect(l) { l.reload() }
    return l
}

/** Runs a write: shows a busy state, toasts the result or the server's error message. */
@Stable
class Actions(private val scope: CoroutineScope, private val toaster: Toaster, private val session: Session?) {
    var busy by mutableStateOf<String?>(null)
    fun run(key: String = "x", success: String? = null, block: suspend () -> Unit) {
        if (busy != null) return
        scope.launch {
            busy = key
            try { if (session != null) session.guard { block() } else block(); success?.let { toaster.show(it) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { toaster.show(e.message ?: e.javaClass.simpleName, error = true) }
            finally { busy = null }
        }
    }
}

@Composable
fun rememberActions(): Actions {
    val t = LocalToaster.current
    val s = LocalSessionOrNull.current
    val scope = rememberCoroutineScope()
    return remember { Actions(scope, t, s) }
}

@Composable
fun <T> LoadBox(l: Loader<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val d = l.data
    when {
        d != null -> content(d)
        l.error != null -> ErrorBox(l.error!!, modifier) { l.reload() }
        else -> Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
fun ErrorBox(msg: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Callout(msg, Kind.Danger)
        if (retry != null) OutlinedButton(onClick = retry) { Text("Try again") }
    }
}

// ------------------------------------------------------------------ layout
@Composable
fun Section(
    title: String? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    pad: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedCard(modifier.fillMaxWidth()) {
        if (title != null) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = if (pad) 0.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), content = actions)
            }
        }
        Column(if (pad) Modifier.padding(16.dp) else Modifier, verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** Page body: scrollable column with comfortable max width on huge tablets. */
@Composable
fun PageColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 1400.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
        )
    }
}

/** Two columns when there is room (tablets, unfolded foldables, landscape), one column otherwise. */
@Composable
fun Columns(minWidth: Dp = 680.dp, ratio: Float = 0.6f, first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= minWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(ratio), verticalArrangement = Arrangement.spacedBy(12.dp), content = first)
                Column(Modifier.weight(1 - ratio), verticalArrangement = Arrangement.spacedBy(12.dp), content = second)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { first(); second() }
        }
    }
}

/** Equal-width tiles: 1 column on phones up to [max] on wide screens. */
@Composable
fun TileGrid(count: Int, minTile: Dp = 260.dp, max: Int = 4, content: @Composable (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = (maxWidth / minTile).toInt().coerceIn(1, max)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (r in 0 until (count + cols - 1) / cols) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (c in 0 until cols) {
                        val i = r * cols + c
                        Box(Modifier.weight(1f)) { if (i < count) content(i) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Wrap(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)

// ------------------------------------------------------------------ bits
enum class Kind { Ok, Warn, Danger, Info, Neutral, Accent }

fun kindOf(k: String): Kind = when (k) { "ok" -> Kind.Ok; "warn" -> Kind.Warn; "danger" -> Kind.Danger; "info" -> Kind.Info; "accent" -> Kind.Accent; else -> Kind.Neutral }

@Composable
fun kindColor(k: Kind): Color { val s = LocalStatus.current
    return when (k) { Kind.Ok -> s.ok; Kind.Warn -> s.warn; Kind.Danger -> s.danger; Kind.Info -> s.info; Kind.Neutral -> s.neutral; Kind.Accent -> s.accent } }

@Composable
fun Badge(text: String, kind: Kind = Kind.Neutral, dot: Boolean = false) {
    val c = kindColor(kind)
    Row(Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (dot) { Box(Modifier.size(7.dp).clip(CircleShape).background(c)); Spacer(Modifier.width(5.dp)) }
        Text(text, color = c, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Callout(text: String, kind: Kind = Kind.Info, modifier: Modifier = Modifier, content: (@Composable ColumnScope.() -> Unit)? = null) {
    val c = kindColor(kind)
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.copy(alpha = 0.10f)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(when (kind) { Kind.Danger -> Icons.Outlined.ErrorOutline; Kind.Warn -> Icons.Outlined.WarningAmber; else -> Icons.Outlined.Info }, null, tint = c, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            content?.invoke(this)
        }
    }
}

@Composable
fun KV(label: String, value: String, valueColor: Color = Color.Unspecified, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(0.42f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.58f), style = if (mono) MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            else MaterialTheme.typography.bodyMedium, color = valueColor)
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Empty(icon: ImageVector, title: String, text: String? = null, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) { Icon(icon, null, Modifier.padding(14.dp).size(26.dp)) }
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (text != null) Muted(text)
        action?.invoke()
    }
}

@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier) {
    val pct = fraction.coerceIn(0f, 1f)
    val k = if (pct > 0.9f) Kind.Danger else if (pct > 0.75f) Kind.Warn else Kind.Ok
    LinearProgressIndicator(progress = { pct }, modifier = modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = kindColor(k),
        trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {})
}

@Composable
fun Sparkline(points: List<Double?>, max: Double = 100.0, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 36.dp) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(height)) {
        val pts = points.map { (it ?: 0.0).coerceIn(0.0, max) }
        if (pts.size < 2) return@Canvas
        val p = androidx.compose.ui.graphics.Path()
        pts.forEachIndexed { i, v ->
            val x = size.width * i / (pts.size - 1)
            val y = size.height - 2 - (v / max * (size.height - 4)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        val fill = androidx.compose.ui.graphics.Path().apply { addPath(p); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, color.copy(alpha = 0.12f))
        drawPath(p, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
    }
}

// ------------------------------------------------------------------ inputs
@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String? = null,
          placeholder: String? = null, singleLine: Boolean = true, minLines: Int = 1, password: Boolean = false,
          keyboard: KeyboardType = KeyboardType.Text, suffix: String? = null, enabled: Boolean = true, error: String? = null) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.fillMaxWidth(), label = { Text(label) }, enabled = enabled,
        placeholder = placeholder?.let { { Text(it) } }, singleLine = singleLine, minLines = minLines,
        supportingText = (error ?: hint)?.let { { Text(it) } }, isError = error != null,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
        suffix = suffix?.let { { Text(it) } },
    )
}

/** Number input that allows an empty value (null), like the web admin's `<Input type=number>`. */
@Composable
fun NumberField(label: String, value: Number?, onChange: (Int?) -> Unit, modifier: Modifier = Modifier, hint: String? = null,
                suffix: String? = null, placeholder: String? = null) {
    var text by remember(value) { mutableStateOf(value?.let { if (it.toDouble() % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "") }
    Field(label, text, { t -> val f = t.filter { it.isDigit() || it == '-' }; text = f; onChange(f.toIntOrNull()) }, modifier, hint = hint,
        keyboard = KeyboardType.Number, suffix = suffix, placeholder = placeholder)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Dropdown(label: String, value: String?, options: List<Pair<String, String>>, onChange: (String) -> Unit, modifier: Modifier = Modifier,
             hint: String? = null, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    val cur = options.firstOrNull { it.first == (value ?: "") }?.second ?: value.orEmpty()
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { if (enabled) open = it }, modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(cur, {}, readOnly = true, enabled = enabled, label = { Text(label) }, singleLine = true,
            supportingText = hint?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled))
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { open = false; onChange(k) }) }
        }
    }
}

@Composable
fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, sub: String? = null, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled) { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Muted(sub)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
fun SliderField(label: String, value: Double, range: ClosedFloatingPointRange<Double>, step: Double, onChange: (Double) -> Unit,
                hint: String? = null, enabled: Boolean = true) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        val steps = ((range.endInclusive - range.start) / step).roundToInt() - 1
        Slider(value.toFloat().coerceIn(range.start.toFloat(), range.endInclusive.toFloat()), {
            onChange(((it / step).roundToInt() * step).let { v -> (v * 1000).roundToInt() / 1000.0 })
        }, valueRange = range.start.toFloat()..range.endInclusive.toFloat(), steps = steps.coerceAtLeast(0), enabled = enabled)
        if (hint != null) Muted(hint)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Segmented(options: List<Pair<String, String>>, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (k, l) ->
            SegmentedButton(selected = value == k, onClick = { onChange(k) }, shape = SegmentedButtonDefaults.itemShape(i, options.size),
                label = { Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis) })
        }
    }
}

@Composable
fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun BusyButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, busy: Boolean = false, icon: ImageVector? = null,
               primary: Boolean = false, danger: Boolean = false, enabled: Boolean = true) {
    val content: @Composable RowScope.() -> Unit = {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        else if (icon != null) Icon(icon, null, Modifier.size(18.dp))
        if (busy || icon != null) Spacer(Modifier.width(8.dp))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (primary || danger) Button(onClick, modifier, enabled = enabled && !busy, content = content,
        colors = if (danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp))
    else OutlinedButton(onClick, modifier, enabled = enabled && !busy, content = content, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp))
}

// ------------------------------------------------------------------ confirm
class ConfirmState { val req = mutableStateOf<ConfirmReq?>(null) }
data class ConfirmReq(val title: String, val message: String, val confirm: String, val danger: Boolean, val onYes: () -> Unit)

@Composable
fun rememberConfirm(): ConfirmState {
    val st = remember { ConfirmState() }
    st.req.value?.let { r ->
        AlertDialog(onDismissRequest = { st.req.value = null }, title = { Text(r.title) }, text = { Text(r.message) },
            confirmButton = {
                TextButton({ st.req.value = null; r.onYes() }) { Text(r.confirm, color = if (r.danger) MaterialTheme.colorScheme.error else Color.Unspecified, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton({ st.req.value = null }) { Text("Cancel") } })
    }
    return st
}

fun ConfirmState.ask(title: String, message: String, confirm: String = "Confirm", danger: Boolean = false, onYes: () -> Unit) {
    req.value = ConfirmReq(title, message, confirm, danger, onYes)
}

/** Simple state holder for "which dialog is open". */
@Composable
fun <T> rememberSheet(): MutableState<T?> = remember { mutableStateOf<T?>(null) }
