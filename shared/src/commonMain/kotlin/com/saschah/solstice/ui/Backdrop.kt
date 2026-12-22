package com.saschah.solstice.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private class Sky(val hour: Float, val top: Color, val low: Color, val glow: Color)

/** The sky over a day, kept dark enough that white text reads at every hour. */
private val SKIES = listOf(
    Sky(0f, Color(0xFF060C18), Color(0xFF0E1D33), Color(0xFF274872)),
    Sky(5f, Color(0xFF0A1226), Color(0xFF20264A), Color(0xFF5B4A78)),
    Sky(7f, Color(0xFF10203A), Color(0xFF4A3148), Color(0xFFC96F4E)),
    Sky(10f, Color(0xFF0A2438), Color(0xFF14465C), Color(0xFF3C8CAB)),
    Sky(15f, Color(0xFF0A2336), Color(0xFF1B4557), Color(0xFF6E9A8C)),
    Sky(18f, Color(0xFF10182F), Color(0xFF4A2B3F), Color(0xFFD2683C)),
    Sky(20f, Color(0xFF0A1024), Color(0xFF272142), Color(0xFF6B3F63)),
    Sky(24f, Color(0xFF060C18), Color(0xFF0E1D33), Color(0xFF274872)),
)

private fun skyAt(hour: Float): Sky {
    val i = SKIES.indexOfLast { it.hour <= hour }.coerceIn(0, SKIES.size - 2)
    val a = SKIES[i]; val b = SKIES[i + 1]
    val f = ((hour - a.hour) / (b.hour - a.hour)).coerceIn(0f, 1f)
    return Sky(hour, lerp(a.top, b.top, f), lerp(a.low, b.low, f), lerp(a.glow, b.glow, f))
}

/** Seconds that pass only while visible, at 30 steps a second: enough for slow drift, half the work. */
@Composable
fun rememberDrift(): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    if (!LocalCalm.current) LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            val t = ((now - start) / 33_333_333L) / 30f
            if (t != time.floatValue) time.floatValue = t
        }
    }
    return time
}

@Composable
fun Backdrop(hour: Float, accent: Color, modifier: Modifier = Modifier) {
    val sky = remember((hour * 4).toInt()) { skyAt(hour) }
    val tint by animateColorAsState(accent, tween(900))
    val drift = rememberDrift()
    val stars = remember { Random(21).let { r -> List(46) { Triple(r.nextFloat(), r.nextFloat() * 0.7f, r.nextFloat()) } } }
    val night = when { hour < 5 -> 1f; hour < 7 -> (7 - hour) / 2; hour > 21 -> 1f; hour > 19 -> (hour - 19) / 2; else -> 0f }
    Canvas(modifier.fillMaxSize()) {
        val t = drift.value
        drawRect(Brush.verticalGradient(listOf(sky.top, sky.low)))
        if (night > 0) stars.forEach { (x, y, phase) ->
            val twinkle = 0.35f + 0.3f * sin(t * (0.4f + phase) + phase * 20)
            drawCircle(Color.White.copy(alpha = twinkle * night), (0.6f + phase) * density * 0.8f, Offset(x * size.width, y * size.height))
        }
        val w = size.width; val h = size.height
        glow(sky.glow, 0.55f, Offset(w * (0.85f + 0.12f * sin(t * 0.11f)), h * (0.95f + 0.05f * cos(t * 0.13f))), h * 0.55f)
        glow(tint, 0.34f, Offset(w * (0.12f + 0.16f * cos(t * 0.09f)), h * (0.22f + 0.06f * sin(t * 0.12f))), h * 0.42f)
        glow(tint, 0.16f, Offset(w * (0.9f + 0.1f * sin(t * 0.07f + PI.toFloat())), h * (0.5f + 0.08f * cos(t * 0.1f))), h * 0.34f)
    }
}

private fun DrawScope.glow(color: Color, alpha: Float, at: Offset, radius: Float) = drawCircle(
    Brush.radialGradient(
        0f to color.copy(alpha = alpha), 0.45f to color.copy(alpha = alpha * 0.42f), 1f to color.copy(alpha = 0f),
        center = at, radius = radius,
    ), radius, at,
)
