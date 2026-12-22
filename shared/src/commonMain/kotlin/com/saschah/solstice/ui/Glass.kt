package com.saschah.solstice.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import kotlinx.coroutines.delay

/** What floating glass refracts: the backdrop and the page on it. */
val LocalHaze = staticCompositionLocalOf<HazeState> { error("no haze") }

/**
 * Glass for cards. They only ever sit on the backdrop, which is already soft light, so blurring it
 * would change nothing but the battery: a lit fill and a bright rim are the whole effect.
 */
fun Modifier.card(radius: Dp = 28.dp, tint: Color = Color.White, strength: Float = 1f) = drawWithCache {
    val r = CornerRadius(radius.toPx())
    val fill = Brush.linearGradient(
        listOf(tint.copy(alpha = 0.13f * strength), tint.copy(alpha = 0.05f * strength)), Offset.Zero, Offset(size.width * 0.4f, size.height),
    )
    val rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.42f * strength), 0.35f to Color.White.copy(alpha = 0.08f),
        0.7f to Color.White.copy(alpha = 0.05f), 1f to Color.White.copy(alpha = 0.2f * strength),
        start = Offset.Zero, end = Offset(size.width, size.height),
    )
    val line = 1.dp.toPx()
    onDrawBehind {
        drawRoundRect(fill, cornerRadius = r)
        drawRoundRect(rim, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), r, style = Stroke(line))
    }
}

/** Real refracting glass, for the few things that float over content. */
@Composable
fun Modifier.floatingGlass(radius: Dp, tint: Color = Color(0x66101D2B)): Modifier {
    val style = remember(radius, tint) {
        GlassStyle.regular.then {
            shape(RoundedCornerShape(radius))
            backgroundColor(Tone.Night)
            tint(tint)
            chromaticAberrationStrength(0.25f)
        }
    }
    return hazeGlass(input = HazeInput.Backdrop(LocalHaze.current), style = style)
}

/** Clickable that gives under the finger and springs back. */
fun Modifier.tappable(label: String? = null, enabled: Boolean = true, role: Role = Role.Button, squeeze: Float = 0.95f, onClick: () -> Unit) = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) squeeze else 1f, bouncy())
    val haptics = LocalHapticFeedback.current
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(source, null, enabled, role = role) { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onClick() }
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
}

/** Cards rise into place one after another when their page opens. */
@Composable
fun Modifier.rise(order: Int): Modifier {
    if (LocalCalm.current) return this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(45L * order); p.animateTo(1f, spring(0.75f, 210f)) }
    return graphicsLayer {
        alpha = p.value.coerceIn(0f, 1f)
        translationY = (1 - p.value) * 46.dp.toPx()
        val s = 0.96f + 0.04f * p.value
        scaleX = s; scaleY = s
    }
}

private fun spring(damping: Float, stiffness: Float) = androidx.compose.animation.core.spring<Float>(damping, stiffness)

@Composable
fun Card(
    modifier: Modifier = Modifier, order: Int = 0, tint: Color = Color.White, onClick: (() -> Unit)? = null, label: String? = null,
    padding: PaddingValues = PaddingValues(20.dp), gap: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit,
) = Box(modifier.fillMaxWidth().rise(order), propagateMinConstraints = true) {
    val tap = if (onClick != null) Modifier.tappable(label, squeeze = 0.975f, onClick = onClick) else Modifier
    Column(tap.clip(RoundedCornerShape(28.dp)).card(tint = tint).padding(padding), Arrangement.spacedBy(gap), content = content)
}
