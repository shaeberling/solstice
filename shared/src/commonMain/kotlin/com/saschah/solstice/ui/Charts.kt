package com.saschah.solstice.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.model.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.async

/**
 * The app's signature: a sun travelling round a circle. The lit arc is what has passed, the dim
 * track what remains. Past a full turn a second, brighter lap begins. [burst] goes 0..1 once to
 * throw sparks.
 */
@Composable
fun SunRing(
    fraction: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 16.dp, ticks: Int = 0, live: Boolean = false,
    burst: () -> Float = { 0f }, description: String = "", content: @Composable BoxScope.() -> Unit = {},
) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(fraction) { shown.animateTo(fraction, if (abs(fraction - shown.value) < 0.002f) tween(900, easing = LinearEasing) else slow()) }
    val drift = if (live) rememberDrift() else null
    val sparks = remember { Random(5).let { r -> List(34) { Triple(r.nextFloat(), 0.5f + r.nextFloat(), r.nextFloat()) } } }
    Box(modifier.aspectRatio(1f).semantics { contentDescription = description }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx()
            val inset = w * 1.35f
            val radius = size.minDimension / 2 - inset
            val box = Offset(center.x - radius, center.y - radius)
            val dim = Size(radius * 2, radius * 2)
            val f = shown.value.coerceAtLeast(0f)
            val breath = drift?.let { 0.5f + 0.5f * sin(it.value * 1.6f) } ?: 0.5f
            drawCircle(Color.White.copy(alpha = 0.09f), radius, style = Stroke(w))
            drawCircle(Color.White.copy(alpha = 0.12f), radius + w / 2, style = Stroke(1.dp.toPx()))
            for (i in 0 until ticks) {
                val a = 2 * PI * i / ticks - PI / 2
                val passed = i.toFloat() / ticks <= f
                val r1 = radius - w * 1.05f; val r2 = r1 - (if (i % 4 == 0) 7.dp else 4.dp).toPx()
                drawLine(
                    if (passed) color.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.22f),
                    Offset(center.x + r1 * cos(a).toFloat(), center.y + r1 * sin(a).toFloat()),
                    Offset(center.x + r2 * cos(a).toFloat(), center.y + r2 * sin(a).toFloat()), 1.6.dp.toPx(), StrokeCap.Round,
                )
            }
            if (live || f > 0.001f) {
                val lap = f.coerceAtMost(1f)
                val hot = lerp(color, Color.White, 0.55f)
                rotate(-90f) {
                    val sweep = Brush.sweepGradient(0f to color.copy(alpha = 0.55f), lap.coerceAtLeast(0.02f) to color, 1f to color, center = center)
                    for ((grow, a) in GLOW) drawArc(color.copy(alpha = a * (0.75f + 0.5f * breath)), 0f, 360 * lap, false, box, dim, style = Stroke(w * grow, cap = StrokeCap.Round))
                    drawArc(sweep, 0f, 360 * lap, false, box, dim, style = Stroke(w, cap = StrokeCap.Round))
                    if (f > 1f) drawArc(hot, 0f, 360 * (f - 1).coerceAtMost(1f), false, box, dim, style = Stroke(w * 0.45f, cap = StrokeCap.Round))
                }
                val a = 2 * PI * f - PI / 2
                val sun = Offset(center.x + radius * cos(a).toFloat(), center.y + radius * sin(a).toFloat())
                val halo = w * (1.25f + 0.15f * breath)
                drawCircle(Brush.radialGradient(listOf(hot.copy(alpha = 0.8f), color.copy(alpha = 0f)), sun, halo), halo, sun)
                drawCircle(Color.White, w * 0.34f, sun)
            }
            val b = burst()
            if (b > 0f && b < 1f) {
                drawCircle(color.copy(alpha = (1 - b) * 0.5f), radius * (1 + 0.28f * b), style = Stroke(w * (1 - b)))
                sparks.forEach { (turn, speed, tone) ->
                    val angle = turn * 2 * PI
                    val eased = 1 - (1 - b).pow(3)
                    val dist = radius + eased * speed * radius * 0.45f
                    drawCircle(
                        lerp(color, Color.White, tone).copy(alpha = 1 - b), w * 0.2f * (1.2f - b),
                        Offset(center.x + dist * cos(angle).toFloat(), center.y + dist * sin(angle).toFloat() + b * b * 30.dp.toPx()),
                    )
                }
            }
        }
        content()
    }
}

private val GLOW = listOf(2.3f to 0.05f, 1.75f to 0.08f, 1.35f to 0.12f)

/** Round axis steps: 1, 2 or 5 times a power of ten. */
private fun niceStep(span: Double, count: Int): Double {
    val raw = (span / count).coerceAtLeast(1e-6)
    val mag = 10.0.pow(floor(log10(raw)))
    return listOf(1.0, 2.0, 5.0, 10.0).first { it * mag >= raw } * mag
}

private fun DrawScope.text(m: TextMeasurer, s: String, at: Offset, color: Color = Tone.Soft, align: Float = 0f, bold: Boolean = false, clampTo: Float = size.width) {
    val r = m.measure(s, type(11.sp, if (bold) FontWeight.SemiBold else FontWeight.Normal, color), maxLines = 1, softWrap = false)
    val x = (at.x - r.size.width * align).coerceIn(0f, (clampTo - r.size.width).coerceAtLeast(0f))
    drawText(r, topLeft = Offset(x, at.y - r.size.height / 2f))
}

/** Daily bars against a dashed goal line. Tap a bar to read it. */
@Composable
fun Bars(
    values: List<Double>, goal: Double?, labels: List<String>, color: Color, describe: (Int) -> String, modifier: Modifier = Modifier,
    height: Dp = 132.dp, today: Int = values.lastIndex, goalLabel: String = "",
) {
    val measurer = rememberTextMeasurer()
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, slow()) }
    var picked by remember(values.size) { mutableStateOf(-1) }
    val haptics = LocalHapticFeedback.current
    val summary = remember(values, labels) { values.indices.joinToString("; ") { describe(it) } }
    // Bars glide when their numbers change, so a new set visibly adds to today.
    val heights = values.map { animateFloatAsState(it.toFloat(), bouncy()).value }
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = summary }.pointerInput(values.size) {
        detectTapGestures { at ->
            val i = (at.x / (size.width / values.size.toFloat())).toInt().coerceIn(values.indices)
            picked = if (picked == i) -1 else i
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }) {
        val top = 22.dp.toPx(); val bottom = size.height - 20.dp.toPx()
        val max = (maxOf(values.maxOrNull() ?: 0.0, goal ?: 0.0) * 1.08).coerceAtLeast(1.0)
        val slot = size.width / values.size
        val bar = minOf(slot - 2.dp.toPx(), 22.dp.toPx()).coerceAtLeast(2f)
        fun y(v: Double) = bottom - ((v / max) * (bottom - top)).toFloat()
        drawLine(Tone.Line, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        heights.forEachIndexed { i, v ->
            val x = slot * i + (slot - bar) / 2
            val delay = (grow.value * (1 + 0.5f) - 0.5f * i / values.size).coerceIn(0f, 1.1f)
            val h = (bottom - y(v.toDouble())) * delay
            if (h > 0.5f) {
                val r = CornerRadius(minOf(4.dp.toPx(), bar / 2, h))
                val shape = Path().apply { addRoundRect(RoundRect(Rect(x, bottom - h, x + bar, bottom), r, r, CornerRadius.Zero, CornerRadius.Zero)) }
                drawPath(shape, color.copy(alpha = if (i == picked || (picked < 0 && i == today)) 1f else 0.55f))
            }
            if (labels[i].isNotEmpty()) text(measurer, labels[i], Offset(x + bar / 2, size.height - 7.dp.toPx()), if (i == today) Tone.Ink else Tone.Soft, 0.5f)
        }
        if (goal != null) drawLine(Tone.Soft, Offset(0f, y(goal)), Offset(size.width, y(goal)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        if (picked in values.indices) text(measurer, describe(picked), Offset(slot * picked + slot / 2, 8.dp.toPx()), Tone.Ink, 0.5f, true)
        else if (goal != null) text(measurer, goalLabel, Offset(size.width, 8.dp.toPx()), Tone.Soft, 1f)
    }
}

/** [Bars] without any text, for the side of a row. */
@Composable
fun MiniBars(values: List<Double>, goal: Double, color: Color, today: Int, describe: (Int) -> String, modifier: Modifier = Modifier) {
    val summary = values.indices.joinToString("; ") { describe(it) }
    val heights = values.map { animateFloatAsState(it.toFloat(), bouncy()).value }
    Canvas(modifier.semantics { contentDescription = summary }) {
        val max = (maxOf(values.maxOrNull() ?: 0.0, goal) * 1.08).toFloat().coerceAtLeast(1f)
        val slot = size.width / values.size
        val bar = minOf(slot * 0.7f, 9.dp.toPx())
        heights.forEachIndexed { i, v ->
            // A day without any still gets a mark, so the days can be counted.
            val h = (v / max * size.height).coerceIn(1.5.dp.toPx(), size.height)
            val shade = if (v <= 0f) Tone.Line else color.copy(alpha = if (i == today) 1f else 0.55f)
            drawRoundRect(shade, Offset(slot * i + (slot - bar) / 2, size.height - h), Size(bar, h), CornerRadius(minOf(2.5.dp.toPx(), bar / 2)))
        }
        val y = size.height * (1 - goal.toFloat() / max)
        drawLine(Tone.Soft, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
    }
}

/**
 * Weight against the plan: a dotted straight line from start to goal, the smoothed weight as a
 * solid trend line, single weigh-ins as dots, and a bracket at the end showing the gap. Drag to read
 * any day.
 */
@Composable
fun WeightChart(points: List<WeighIn>, trend: List<WeighIn>, goal: WeightGoal?, units: Units, from: Day, to: Day, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val haptics = LocalHapticFeedback.current
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(from, to) { reveal.snapTo(0f); reveal.animateTo(1f, tween(1100)) }
    val lo = remember { Animatable(0f) }; val hi = remember { Animatable(0f) }
    fun pos(w: WeighIn) = w.timeMs.localDateTime().let { w.day + (it.hour + it.minute / 60.0) / 24 }
    val seen = remember(points, from, to) { points.filter { it.day in from..to } }
    val line = remember(trend, from, to) { trend.filter { it.day in from..to } }
    val values = seen.map { it.kg } + if (goal != null) listOf(goal.planned(from.toDouble()), goal.planned(to.toDouble())) else emptyList()
    val min = values.minOrNull() ?: 70.0; val max = values.maxOrNull() ?: 80.0
    val pad = ((max - min) * 0.16).coerceAtLeast(0.4)
    // The scale glides between ranges instead of jumping.
    LaunchedEffect(min, max) {
        if (hi.value == 0f) { lo.snapTo((min - pad).toFloat()); hi.snapTo((max + pad).toFloat()) }
        else { kotlinx.coroutines.coroutineScope { launchBoth(lo, (min - pad).toFloat(), hi, (max + pad).toFloat()) } }
    }
    var scrub by remember(from, to) { mutableStateOf<Int?>(null) }
    val description = remember(seen, line, goal) {
        val now = line.lastOrNull()?.let { "Last weigh-in ${units.weight(seen.last().kg)}, trend ${units.weight(it.kg)}. " } ?: "No weigh-ins yet. "
        now + (goal?.let { "Plan from ${units.weight(it.startKg)} on ${it.startDay.short()} to ${units.weight(it.goalKg)} on ${it.goalDay.long()}." } ?: "")
    }
    Canvas(modifier.fillMaxWidth().height(260.dp).semantics { contentDescription = description }.pointerInput(line, from, to) {
        fun pick(x: Float) {
            if (line.isEmpty()) return
            val day = from + (x / (size.width - 38.dp.toPx())) * (to - from).toFloat()
            val i = line.indices.minBy { abs(pos(line[it]) - day) }
            if (i != scrub) { scrub = i; haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
        }
        detectHorizontalDragGestures(onDragStart = { pick(it.x) }, onDragEnd = { scrub = null }, onDragCancel = { scrub = null }) { c, _ -> c.consume(); pick(c.position.x) }
    }.pointerInput(line, from, to) {
        // A plain press reads the chart too, without waiting for the drag to start.
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            if (line.isNotEmpty()) scrub = line.indices.minBy { abs(pos(line[it]) - (from + (d.position.x / (size.width - 38.dp.toPx())) * (to - from).toFloat())) }
            do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
            scrub = null
        }
    }) {
        if (hi.value <= lo.value) return@Canvas
        val right = size.width - 38.dp.toPx(); val top = 30.dp.toPx(); val bottom = size.height - 24.dp.toPx()
        val span = (to - from).toDouble().coerceAtLeast(1.0)
        fun x(day: Double) = ((day - from) / span * right).toFloat()
        fun y(kg: Double) = (bottom - (kg - lo.value) / (hi.value - lo.value) * (bottom - top)).toFloat()

        val step = niceStep(units.fromKg(hi.value.toDouble()) - units.fromKg(lo.value.toDouble()), 4)
        var v = ceil(units.fromKg(lo.value.toDouble()) / step) * step
        while (v <= units.fromKg(hi.value.toDouble())) {
            val gy = y(units.toKg(v))
            drawLine(Tone.Line, Offset(0f, gy), Offset(right, gy), 1.dp.toPx())
            text(measurer, v.fixed(if (step < 1) 1 else 0), Offset(size.width, gy), align = 1f)
            v += step
        }
        text(measurer, from.short(), Offset(0f, size.height - 8.dp.toPx()))
        text(measurer, to.short(), Offset(right, size.height - 8.dp.toPx()), align = 1f)

        clipRect(right = right * reveal.value + 8.dp.toPx() * reveal.value, top = 0f, bottom = size.height) {
            if (goal != null) {
                val knots = listOf(from.toDouble(), goal.startDay.toDouble(), goal.goalDay.toDouble(), to.toDouble()).filter { it >= from && it <= to }.sorted()
                val plan = Path().apply { knots.forEachIndexed { i, d -> if (i == 0) moveTo(x(d), y(goal.planned(d))) else lineTo(x(d), y(goal.planned(d))) } }
                drawPath(plan, Tone.Soft, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 7.dp.toPx()))))
                if (goal.goalDay in from..to) {
                    val at = Offset(x(goal.goalDay.toDouble()), y(goal.goalKg))
                    drawCircle(Tone.Night, 7.dp.toPx(), at); drawCircle(Tone.Ink, 5.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                    text(measurer, "Goal ${units.weight(goal.goalKg)}", at + Offset(0f, 17.dp.toPx() * if (goal.losing) 1 else -1), Tone.Ink, 1f, clampTo = right)
                }
            }
            // Behind the trend, so that crowded weigh-ins don't hide it.
            seen.forEach { drawCircle(Tone.Ink.copy(alpha = 0.6f), 2.dp.toPx(), Offset(x(pos(it)), y(it.kg))) }
            if (line.isNotEmpty()) {
                val path = Path()
                line.forEachIndexed { i, p ->
                    val px = x(pos(p)); val py = y(p.kg)
                    if (i == 0) path.moveTo(px, py) else {
                        val q = line[i - 1]; val qx = x(pos(q)); val mid = (qx + px) / 2
                        path.cubicTo(mid, y(q.kg), mid, py, px, py)
                    }
                }
                val area = Path().apply { addPath(path); lineTo(x(pos(line.last())), bottom); lineTo(x(pos(line.first())), bottom); close() }
                drawPath(area, Brush.verticalGradient(listOf(Tone.Sky.copy(alpha = 0.2f), Color.Transparent), top, bottom))
                drawPath(path, Tone.Sky.copy(alpha = 0.25f), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, Tone.Sky, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        val i = scrub?.coerceAtMost(line.lastIndex) ?: line.lastIndex
        if (i < 0 || reveal.value < 0.98f) return@Canvas
        val p = line[i]; val at = Offset(x(pos(p)), y(p.kg))
        if (scrub != null) drawLine(Tone.Faint, Offset(at.x, top - 8.dp.toPx()), Offset(at.x, bottom), 1.dp.toPx())
        var readout = seen.firstOrNull { it.timeMs == p.timeMs }?.let { "${units.weight(it.kg)} · " }.orEmpty() + "trend ${units.weight(p.kg, false)}"
        if (goal != null && p.day >= goal.startDay) {
            // The gap between plan and reality, drawn where it is.
            val planned = goal.planned(pos(p))
            drawLine(Tone.Ink, Offset(at.x, y(planned)), at, 1.5.dp.toPx())
            drawCircle(Tone.Ink, 3.dp.toPx(), Offset(at.x, y(planned)))
            if (scrub != null) readout += " · plan ${units.weight(planned, false)}"
        }
        drawCircle(Tone.Night, 7.dp.toPx(), at); drawCircle(Tone.Sky, 5.dp.toPx(), at)
        if (scrub != null) text(measurer, "${p.day.short()} · $readout", Offset(at.x, 8.dp.toPx()), Tone.Ink, 0.5f, true)
    }
}

private suspend fun kotlinx.coroutines.CoroutineScope.launchBoth(
    a: Animatable<Float, *>, aTo: Float, b: Animatable<Float, *>, bTo: Float,
) {
    val first = async { a.animateTo(aTo, slow()) }
    b.animateTo(bTo, slow()); first.await()
}

/** A bare trend line for small cards. */
@Composable
fun Sparkline(values: List<Double>, color: Color, modifier: Modifier = Modifier) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(1000, 250)) }
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = values.min(); val span = (values.max() - min).coerceAtLeast(0.1)
        val r = 4.dp.toPx()
        fun at(i: Int) = Offset(r + (size.width - 2 * r) * i / (values.size - 1), r + ((1 - (values[i] - min) / span) * (size.height - 2 * r)).toFloat())
        val path = Path().apply { moveTo(at(0).x, at(0).y); for (i in 1 until values.size) { val a = at(i - 1); val b = at(i); val m = (a.x + b.x) / 2; cubicTo(m, a.y, m, b.y, b.x, b.y) } }
        clipRect(right = size.width * reveal.value) { drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)) }
        if (reveal.value > 0.97f) drawCircle(color, r, at(values.lastIndex))
    }
}
