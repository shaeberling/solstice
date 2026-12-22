package com.saschah.solstice.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Each part of the app has its light: sun for fasting, leaf for food, sky for weight, ember for moves. */
object Tone {
    val Sun = Color(0xFFFFB454)
    val Leaf = Color(0xFF6FD79B)
    val Sky = Color(0xFF63C5F5)
    val Ember = Color(0xFFFF8566)
    val Ink = Color(0xFFF4F7FA)
    val Soft = Color(0xB8F4F7FA)
    val Faint = Color(0x80F4F7FA)
    val Line = Color(0x1FFFFFFF)
    val Night = Color(0xFF0A1420)
}

/** True when the phone asks for less motion: springs still settle, but nothing drifts, rolls or bursts. */
val LocalCalm = staticCompositionLocalOf { false }

fun <T> bouncy() = spring<T>(dampingRatio = 0.62f, stiffness = 320f)
fun <T> smooth() = spring<T>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
fun <T> slow() = spring<T>(dampingRatio = 0.85f, stiffness = 60f)

fun type(size: TextUnit, weight: FontWeight = FontWeight.Normal, color: Color = Tone.Ink, align: TextAlign = TextAlign.Unspecified) =
    TextStyle(
        color = color, fontSize = size, fontWeight = weight, textAlign = align,
        lineHeight = if (size.value > 24) 1.1.em else 1.35.em,
        letterSpacing = if (size.value > 24) (-0.02).em else 0.em,
        fontFeatureSettings = "tnum",
    )

@Composable
fun Label(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, weight: FontWeight = FontWeight.Normal,
    color: Color = Tone.Ink, align: TextAlign = TextAlign.Unspecified, maxLines: Int = Int.MAX_VALUE,
) = BasicText(text, modifier, type(size, weight, color, align), overflow = TextOverflow.Ellipsis, maxLines = maxLines)

@Composable fun Title(text: String, modifier: Modifier = Modifier) = Label(text, modifier, 30.sp, FontWeight.SemiBold)
@Composable fun Heading(text: String, modifier: Modifier = Modifier) = Label(text, modifier, 17.sp, FontWeight.SemiBold)
@Composable fun Note(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Unspecified) =
    Label(text, modifier, 13.sp, color = Tone.Soft, align = align)
