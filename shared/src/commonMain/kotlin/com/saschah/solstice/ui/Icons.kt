package com.saschah.solstice.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Line icons on a 24 grid, one stroke width throughout. */
enum class Glyph(val path: String) {
    Sun("M12 8a4 4 0 1 0 .01 0z M12 2v2 M12 20v2 M4.9 4.9l1.4 1.4 M17.7 17.7l1.4 1.4 M2 12h2 M20 12h2 M4.9 19.1l1.4-1.4 M17.7 6.3l1.4-1.4"),
    Ring("M12 3a9 9 0 1 1-8.5 6 M12 7.5V12l3 2"),
    Bowl("M3 11h18a9 9 0 0 1-6 8.5V21H9v-1.500A9 9 0 0 1 3 11z M9 7.500c-1.200-1.300 1.200-2.200 0-4 M14 7.500c-1.200-1.300 1.200-2.200 0-4"),
    Scale("M6 3h12a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3z M7 10a7 7 0 0 1 10 0l-2.500 2.500h-5z M12 10l1.200-2"),
    Dumbbell("M6.500 6v12 M17.500 6v12 M3 9v6 M21 9v6 M6.500 12h11"),
    Pushup("M2 17h2l3-5 9 .500 4 4.500h2 M7 12l1 5 M18.500 8.500a1.800 1.800 0 1 0 .01 0z"),
    Squat("M13 3.200a1.800 1.800 0 1 0 .01 0z M12.500 8l-4 5h6l-1.500 4 2 4 M12.500 9.500h6"),
    Core("M3 17h18 M4 14l5-1 4-4 4 5 4 .500 M14.500 4.500a1.800 1.800 0 1 0 .01 0z"),
    Run("M14.500 3.200a1.800 1.800 0 1 0 .01 0z M7 9l4-2 3 1.500 2 3h3 M12 8l-2 5 3.500 2.500L13 21 M10 13l-2 4H4"),
    Bike("M6 12.500a4 4 0 1 0 .01 0z M18 12.500a4 4 0 1 0 .01 0z M6 16.500l3.500-7H16l-4 7H6 M9.500 9.500l2.500 7 M7.500 6.500h3 M9 6.500l.500 3 M18 16.500L15.200 6H18"),
    Stretch("M12 3.200a1.800 1.800 0 1 0 .01 0z M12 8v6 M5 5l7 4 7-4 M12 14l-4 7 M12 14l4 7"),
    Gear("M12 9a3 3 0 1 0 .01 0z M4 7h9 M17 7h3 M4 17h3 M11 17h9"),
    Sliders("M4 7h8 M18 7h2 M15 4.500a2.500 2.500 0 1 0 .01 0z M4 17h2 M12 17h8 M9 14.500a2.500 2.500 0 1 0 .01 0z"),
    Plus("M12 5v14 M5 12h14"),
    Minus("M5 12h14"),
    Close("M6 6l12 12 M18 6L6 18"),
    Check("M4.500 12.500l5 5 10-11"),
    Back("M15 5l-7 7 7 7"),
    Forward("M9 5l7 7-7 7"),
    Up("M12 19V5 M6 11l6-6 6 6"),
    Camera("M4 7.500h3l2-3h6l2 3h3a1.500 1.500 0 0 1 1.500 1.500v9a1.500 1.500 0 0 1-1.500 1.500H4A1.500 1.500 0 0 1 2.500 18V9A1.500 1.500 0 0 1 4 7.500z M12 9.500a3.500 3.500 0 1 0 .01 0z"),
    Photo("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z M3 16l5-5 5 5 M12 15l3.500-3.500L21 17 M15 7.500a1.200 1.200 0 1 0 .01 0z"),
    Search("M10.500 4a6.500 6.500 0 1 0 .01 0z M15.300 15.300L20 20"),
    Trash("M4 7h16 M9 7V4h6v3 M6 7l1 13h10l1-13 M10 11v5 M14 11v5"),
    Pencil("M4 20l1-4L16 5l3 3L8 19z M14 7l3 3"),
    Undo("M8 5L4 9l4 4 M4 9h10a5.500 5.500 0 0 1 0 11h-3"),
    Cloud("M7 18a4.500 4.500 0 0 1-.500-8.950A6 6 0 0 1 18 10.500a3.800 3.800 0 0 1-.500 7.500z"),
    Heart("M12 20C5 15 3 11.500 3 8.500A4.500 4.500 0 0 1 12 7a4.500 4.500 0 0 1 9 1.500C21 11.500 19 15 12 20z"),
    Spark("M12 3l2 6.500L20.500 12 14 14.500 12 21l-2-6.500L3.500 12 10 9.500z"),
    Database("M12 3c4.500 0 8 1.300 8 3s-3.500 3-8 3-8-1.300-8-3 3.500-3 8-3z M4 6v12c0 1.700 3.500 3 8 3s8-1.300 8-3V6 M4 12c0 1.700 3.500 3 8 3s8-1.300 8-3"),
}

val EXERCISE_ICONS = linkedMapOf(
    "pushup" to Glyph.Pushup, "squat" to Glyph.Squat, "dumbbell" to Glyph.Dumbbell,
    "core" to Glyph.Core, "run" to Glyph.Run, "bike" to Glyph.Bike, "stretch" to Glyph.Stretch,
)

@Composable
fun Icon(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = Tone.Ink) {
    val path = remember(glyph) { PathParser().parsePathString(glyph.path).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, Offset.Zero) {
            drawPath(path, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
