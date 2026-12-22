package com.saschah.solstice.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.OnBack
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Text whose digits roll like a counter when they change. */
@Composable
fun Rolling(text: String, size: TextUnit, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Light, color: Color = Tone.Ink) {
    val calm = LocalCalm.current
    Row(modifier.clearAndSetSemantics { contentDescription = text }) {
        text.forEachIndexed { i, c ->
            // Keyed from the right, so 999 -> 1,000 rolls the ones as ones.
            key(text.length - i) {
                if (calm || !c.isDigit()) Label(c.toString(), size = size, weight = weight, color = color)
                else AnimatedContent(c, transitionSpec = {
                    val up = targetState > initialState
                    (slideInVertically(spring(0.75f, 380f)) { if (up) it * 2 / 3 else -it * 2 / 3 } + fadeIn()) togetherWith
                        (slideOutVertically(spring(1f, 380f)) { if (up) -it * 2 / 3 else it * 2 / 3 } + fadeOut())
                }) { Label(it.toString(), size = size, weight = weight, color = color) }
            }
        }
    }
}

@Composable
fun PrimaryButton(text: String, color: Color, modifier: Modifier = Modifier, enabled: Boolean = true, glyph: Glyph? = null, onClick: () -> Unit) {
    val alpha by animateFloatAsState(if (enabled) 1f else 0.4f)
    Row(
        modifier.graphicsLayer { this.alpha = alpha }.tappable(enabled = enabled, onClick = onClick)
            .clip(CircleShape).background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.82f))))
            .card(40.dp, strength = 1.2f).heightIn(min = 56.dp).padding(horizontal = 28.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (glyph != null) Icon(glyph, color = Tone.Night)
        Label(text, size = 17.sp, weight = FontWeight.SemiBold, color = Tone.Night)
    }
}

@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, onClick: () -> Unit) = Row(
    modifier.tappable(onClick = onClick).clip(CircleShape).card(40.dp).heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 6.dp),
    Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    if (glyph != null) Icon(glyph, size = 18.dp)
    Label(text, weight = FontWeight.Medium)
}

@Composable
fun RoundButton(glyph: Glyph, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, color: Color = Tone.Ink, fill: Color? = null, onClick: () -> Unit) = Box(
    modifier.tappable(label, squeeze = 0.88f, onClick = onClick).size(size).clip(CircleShape)
        .then(if (fill != null) Modifier.background(fill) else Modifier).card(size / 2),
    Alignment.Center,
) { Icon(glyph, size = size * 0.44f, color = color) }

/** A segmented control whose thumb stretches as it travels, the leading edge first. */
@Composable
fun <T> Segments(options: List<T>, selected: T, name: (T) -> String, modifier: Modifier = Modifier, color: Color = Color.White, onSelect: (T) -> Unit) {
    var width by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val index = options.indexOf(selected).coerceAtLeast(0)
    Box(modifier.clip(CircleShape).card(30.dp, strength = 0.6f).padding(4.dp).onSizeChanged { width = it.width }) {
        val slot = with(density) { (width / options.size).toDp() }
        val (left, right) = stretch(slot, index)
        Box(Modifier.matchParentSize()) {
            if (width > 0) Box(
                Modifier.graphicsLayer { translationX = left().toPx() }.width((right() - left()).coerceAtLeast(0.dp)).fillMaxHeight()
                    .clip(CircleShape).background(color.copy(alpha = 0.2f)).card(30.dp)
            )
        }
        Row {
            options.forEach { o ->
                Box(
                    Modifier.weight(1f).tappable(role = Role.Tab) { onSelect(o) }.semantics { this.selected = o == selected }.heightIn(min = 44.dp).padding(horizontal = 6.dp),
                    Alignment.Center,
                ) { Label(name(o), weight = if (o == selected) FontWeight.SemiBold else FontWeight.Normal, color = if (o == selected) Tone.Ink else Tone.Soft, maxLines = 1) }
            }
        }
    }
}

/** Left and right edge of a thumb in [slot]-wide places; the edge in front is stiffer than the one behind. */
@Composable
fun stretch(slot: Dp, index: Int): Pair<() -> Dp, () -> Dp> {
    val last = remember { intArrayOf(index, 1) }
    if (last[0] != index) { last[1] = if (index > last[0]) 1 else -1; last[0] = index }
    val forward = last[1] > 0
    val fast = spring<Dp>(0.72f, 520f); val lazy = spring<Dp>(0.78f, 190f)
    val left = animateDpAsState(slot * index, if (forward) lazy else fast)
    val right = animateDpAsState(slot * (index + 1), if (forward) fast else lazy)
    return Pair({ left.value }, { right.value })
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, secret: Boolean = false,
    number: Boolean = false, singleLine: Boolean = true, action: ImeAction = ImeAction.Done, onAction: () -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val focus = LocalFocusManager.current
    Row(
        modifier.clip(RoundedCornerShape(26.dp)).card(26.dp).heightIn(min = 52.dp).padding(start = 18.dp, end = 4.dp),
        Arrangement.spacedBy(2.dp), Alignment.CenterVertically,
    ) {
        BasicTextField(
            value, onChange, Modifier.weight(1f).padding(vertical = 14.dp).semantics { contentDescription = hint },
            textStyle = type(16.sp), singleLine = singleLine, maxLines = if (singleLine) 1 else 5, cursorBrush = SolidColor(Tone.Ink),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (secret) KeyboardType.Password else if (number) KeyboardType.Decimal else KeyboardType.Text, imeAction = action,
                autoCorrectEnabled = if (secret) false else null,
            ),
            keyboardActions = KeyboardActions { focus.clearFocus(); onAction() },
            decorationBox = { inner -> Box { if (value.isEmpty()) Label(hint, size = 16.sp, color = Tone.Faint, maxLines = 1); inner() } },
        )
        trailing()
    }
}

/**
 * A ruler to flick: the value under the needle is the choice, and every step ticks in the hand.
 * Values are [min] + n * [step].
 */
@Composable
fun Ruler(
    value: Double, onChange: (Double) -> Unit, min: Double, max: Double, step: Double, color: Color, name: String,
    describe: (Double) -> String, modifier: Modifier = Modifier, major: Int = 10,
) {
    val last = ((max - min) / step).roundToInt()
    fun indexOf(v: Double) = ((v - min) / step).roundToInt().coerceIn(0, last)
    fun valueOf(i: Int) = min + i * step
    val gap = with(LocalDensity.current) { 11.dp.toPx() }
    val pos = remember(min, max, step) { Animatable(indexOf(value).toFloat()) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val report by rememberUpdatedState(onChange)
    var held by remember { mutableStateOf(false) }
    // A value set from outside (a sync, say) moves the ruler; its own reports don't.
    LaunchedEffect(value) { if (!held && !pos.isRunning && indexOf(value) != pos.value.roundToInt()) pos.animateTo(indexOf(value).toFloat(), smooth()) }
    LaunchedEffect(pos) {
        var seen = pos.value.roundToInt()
        snapshotFlow { pos.value.roundToInt().coerceIn(0, last) }.collect { i ->
            // Only a hand on the ruler changes the value; gliding to a value set elsewhere doesn't.
            if (i != seen) { seen = i; if (held) { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); report(valueOf(i)) } }
        }
    }
    fun settle() { report(valueOf(pos.value.roundToInt().coerceIn(0, last))); held = false }
    val drag = rememberDraggableState { d -> scope.launch { pos.snapTo((pos.value - d / gap).coerceIn(0f, last.toFloat())) } }
    Canvas(
        modifier.fillMaxWidth().height(72.dp)
            .semantics {
                contentDescription = name; stateDescription = describe(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), min.toFloat()..max.toFloat(), last - 1)
                setProgress { v -> scope.launch { held = true; pos.snapTo(indexOf(v.toDouble()).toFloat()); settle() }; true }
            }
            .pointerInput(last) {
                detectTapGestures { at -> scope.launch { held = true; pos.animateTo((pos.value + (at.x - size.width / 2f) / gap).roundToInt().coerceIn(0, last).toFloat(), smooth()); settle() } }
            }
            .draggable(drag, Orientation.Horizontal, onDragStarted = { held = true; pos.stop() }, onDragStopped = { v ->
                val decay = exponentialDecay<Float>(frictionMultiplier = 1.4f)
                val end = decay.calculateTargetValue(pos.value, -v / gap)
                pos.animateTo(end.coerceIn(0f, last.toFloat()).roundToInt().toFloat(), spring(1f, 90f), -v / gap)
                settle()
            })
    ) {
        val mid = size.width / 2
        val reach = (mid / gap).toInt() + 1
        val center = pos.value
        for (i in (center.toInt() - reach)..(center.toInt() + reach + 1)) {
            if (i !in 0..last) continue
            val x = mid + (i - center) * gap
            val away = (abs(x - mid) / mid).coerceIn(0f, 1f)
            val big = i % major == 0
            val lift = (1 - abs(i - center) / 3f).coerceIn(0f, 1f)
            val h = (if (big) 30.dp else 17.dp).toPx() + lift * 12.dp.toPx()
            drawLine(
                androidx.compose.ui.graphics.lerp(Color.White, color, lift).copy(alpha = (1 - away * away) * (if (big) 0.8f else 0.4f + 0.5f * lift)),
                Offset(x, size.height / 2 - h / 2), Offset(x, size.height / 2 + h / 2), 2.dp.toPx(), StrokeCap.Round,
            )
        }
        drawLine(color, Offset(mid, 0f), Offset(mid, size.height), 3.dp.toPx(), StrokeCap.Round)
    }
}

/** A sheet of glass that springs up over the page. Drag its handle down, tap outside or go back to close. */
@Composable
fun Sheet(open: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { Animatable(0f) }
    var present by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) { present = true; shown.animateTo(1f, spring(0.82f, 300f)) }
        else if (present) { shown.animateTo(0f, spring(1f, 500f)); present = false }
    }
    if (!present) return
    OnBack(open, onClose)
    val scope = rememberCoroutineScope()
    var height by remember { mutableStateOf(1) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value.coerceIn(0f, 1f) }.background(Color(0x73040A12))
            .pointerInput(Unit) { detectTapGestures { onClose() } })
        Column(
            Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 16.dp).padding(horizontal = 8.dp)
                .graphicsLayer { translationY = (1 - shown.value) * (height + 60.dp.toPx()) }
                .onSizeChanged { height = it.height }
                .widthIn(max = 560.dp).fillMaxWidth().imePadding().navigationBarsPadding().padding(bottom = 8.dp)
                .floatingGlass(36.dp, Color(0xB30E1A27)).clip(RoundedCornerShape(36.dp))
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Box(
                Modifier.fillMaxWidth().height(32.dp).draggable(
                    rememberDraggableState { d -> scope.launch { shown.snapTo((shown.value - d / height).coerceAtMost(1.02f)) } },
                    Orientation.Vertical,
                    onDragStopped = { v -> if (v > 900 || shown.value < 0.7f) onClose() else shown.animateTo(1f, bouncy()) },
                ), Alignment.Center,
            ) { Box(Modifier.size(40.dp, 5.dp).clip(CircleShape).background(Tone.Faint)) }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                Arrangement.spacedBy(16.dp), content = content,
            )
        }
    }
}
