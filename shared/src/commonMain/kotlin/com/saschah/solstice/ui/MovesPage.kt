package com.saschah.solstice.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.data.AppState
import com.saschah.solstice.data.Exercise
import com.saschah.solstice.data.Store
import com.saschah.solstice.model.*
import kotlin.math.abs

@Composable
fun MovesPage(store: Store, state: AppState) {
    val sheets = LocalSheets.current
    var month by remember { mutableStateOf(false) }
    Page("Exercise", { RoundButton(Glyph.Plus, "Add an exercise") { sheets.open { EditExercise(store, null) } } }) {
        if (state.exercises.isEmpty()) Card(order = 0) {
            Heading("Add an exercise")
            Note("You can change the goal later.")
            listOf(Triple("Push-ups", "pushup", 30), Triple("Squats", "squat", 40), Triple("Dumbbell curls", "dumbbell", 30)).forEach { (name, icon, goal) ->
                GlassButton("$name, $goal a day", Modifier.fillMaxWidth(), EXERCISE_ICONS[icon]) {
                    store.saveExercise(Exercise(name = name, icon = icon, unit = "reps", dailyGoal = goal, createdDay = today()))
                }
            }
            GlassButton("Custom exercise", Modifier.fillMaxWidth(), Glyph.Plus) { sheets.open { EditExercise(store, null) } }
        } else {
            Segments(listOf(false, true), month, { if (it) "This month" else "This week" }, Modifier.fillMaxWidth().rise(0), Tone.Ember) { month = it }
            state.exercises.forEachIndexed { i, e -> key(e.id) { ExerciseCard(store, state, e, month, i + 1) } }
        }
    }
}

@Composable
private fun ExerciseCard(store: Store, state: AppState, e: Exercise, month: Boolean, order: Int) {
    val sheets = LocalSheets.current
    val today = today()
    val sets = remember(state.sets, e.id) { state.sets.filter { it.exerciseId == e.id } }
    val byDay = remember(sets) { sets.groupBy { it.day }.mapValues { (_, s) -> s.sumOf { it.amount } } }
    val done = byDay[today] ?: 0
    val start = if (month) today.monthStart() else today.weekStart()
    val length = if (month) today.monthLength() else 7
    val pace = pace(byDay, e.dailyGoal, start, length, e.createdDay, today)

    val burst = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    val calm = LocalCalm.current
    var before by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        val crossed = before < e.dailyGoal && done >= e.dailyGoal
        before = done
        if (crossed) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); if (!calm) { burst.snapTo(0.001f); burst.animateTo(1f, tween(1300)); burst.snapTo(0f) } }
    }

    Card(order = order) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            SunRing(done.toFloat() / e.dailyGoal, Tone.Ember, Modifier.size(92.dp), 8.dp, burst = { burst.value }) { Icon(EXERCISE_ICONS[e.icon] ?: Glyph.Dumbbell, size = 30.dp) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Heading(e.name)
                Row(verticalAlignment = Alignment.Bottom) {
                    Rolling("$done", 32.sp, weight = FontWeight.Medium)
                    Note(" of ${e.dailyGoal} ${e.unit} today", Modifier.padding(bottom = 5.dp))
                }
            }
            RoundButton(Glyph.Pencil, "Edit ${e.name}", size = 44.dp, color = Tone.Soft) { sheets.open { EditExercise(store, e) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quickAmounts(e.dailyGoal).forEach { n -> GlassButton("+$n", Modifier.weight(1f)) { store.addSet(e, n) } }
            val last = sets.lastOrNull { it.day == today }
            if (last != null) RoundButton(Glyph.Undo, "Undo the last ${last.amount}", color = Tone.Soft) { store.deleteSet(last) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Note("${pace.done.grouped()} of ${pace.goal.grouped()} ${e.unit}")
            Label(
                when { pace.diff > 0 -> "${pace.diff.grouped()} ahead"; pace.diff < 0 -> "${abs(pace.diff).grouped()} behind"; else -> "On pace" },
                weight = FontWeight.SemiBold,
            )
        }
        key(month) {
            Bars(
                pace.days.map { it.toDouble() }, e.dailyGoal.toDouble(),
                List(length) { i -> if (month) (if (i == 0 || (i + 1) % 5 == 0) "${i + 1}" else "") else (start + i).weekday() },
                Tone.Ember, { i -> "${(start + i).short()}: ${pace.days[i]}" }, height = 112.dp, today = (today - start).toInt(), goalLabel = "Goal ${e.dailyGoal}",
            )
        }
    }
}

@Composable
private fun ColumnScope.EditExercise(store: Store, old: Exercise?) {
    val sheets = LocalSheets.current
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var icon by remember { mutableStateOf(old?.icon ?: "dumbbell") }
    var unit by remember { mutableStateOf(old?.unit ?: "reps") }
    var goal by remember { mutableStateOf(old?.dailyGoal ?: 30) }
    Heading(if (old == null) "New exercise" else "Edit exercise")
    Field(name, { name = it }, "Name, e.g. Push-ups", Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        EXERCISE_ICONS.forEach { (id, glyph) ->
            RoundButton(glyph, "$id icon", color = if (id == icon) Tone.Night else Tone.Ink, fill = if (id == icon) Tone.Ember else null) { icon = id }
        }
    }
    Segments(listOf("reps", "sec", "min"), unit, { it }, Modifier.fillMaxWidth(), Tone.Ember) { unit = it }
    Rolling("$goal $unit a day", 32.sp, Modifier.align(Alignment.CenterHorizontally))
    Ruler(goal.toDouble(), { goal = it.toInt() }, 1.0, 500.0, 1.0, Tone.Ember, "Daily goal", { "${it.toInt()} $unit" })
    PrimaryButton("Save", Tone.Ember, Modifier.fillMaxWidth(), enabled = name.isNotBlank()) {
        store.saveExercise((old ?: Exercise(name = "", icon = "", unit = "", dailyGoal = 1, createdDay = today())).copy(name = name.trim(), icon = icon, unit = unit, dailyGoal = goal))
        sheets.close()
    }
    if (old != null) GlassButton("Remove from list", Modifier.fillMaxWidth()) { store.saveExercise(old.copy(archived = true)); sheets.close() }
}
