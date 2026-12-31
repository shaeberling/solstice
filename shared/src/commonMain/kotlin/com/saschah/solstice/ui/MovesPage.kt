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
import com.saschah.solstice.data.sourceName
import com.saschah.solstice.model.*
import com.saschah.solstice.rememberHealthConnector
import kotlin.math.abs
import kotlin.math.roundToInt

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
            state.exercises.forEachIndexed { i, e -> key(e.id) { ExerciseRow(store, state, e, month, i + 1) } }
        }
        if (state.biking == null && state.rides.isNotEmpty()) GlassButton("Add biking, 5 km a day", Modifier.fillMaxWidth(), Glyph.Bike) {
            store.saveExercise(Exercise(name = "Biking", icon = "bike", unit = "km", dailyGoal = 5, createdDay = today()))
        }
    }
}

/** An exercise's sets and pace over the week or month around today. */
private class Period(state: AppState, e: Exercise, month: Boolean) {
    val today = today()
    val sets = state.sets.filter { it.exerciseId == e.id }
    private val byDay = state.amounts(e)
    val done = byDay[today] ?: 0.0
    val start = if (month) today.monthStart() else today.weekStart()
    val length = if (month) today.monthLength() else 7
    val pace = pace(byDay, e.dailyGoal, start, length, today)
    val paceText = when { abs(pace.diff) < 0.05 -> "On pace"; pace.diff > 0 -> "${pace.diff.amount()} ahead"; else -> "${(-pace.diff).amount()} behind" }
    val rides = if (e.id == state.biking?.id) state.rides.filter { it.day in start until start + length } else emptyList()
    fun describe(i: Int) = "${(start + i).short()}: ${pace.days[i].amount()}"
}

@Composable
private fun ExerciseRow(store: Store, state: AppState, e: Exercise, month: Boolean, order: Int) {
    val sheets = LocalSheets.current
    val p = Period(state, e, month)
    val burst = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    val calm = LocalCalm.current
    var before by remember { mutableStateOf(p.done) }
    LaunchedEffect(p.done) {
        val crossed = before < e.dailyGoal && p.done >= e.dailyGoal
        before = p.done
        if (crossed) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); if (!calm) { burst.snapTo(0.001f); burst.animateTo(1f, tween(1300)); burst.snapTo(0f) } }
    }
    fun open() = sheets.open { LogExercise(store, e.id, month) }

    Card(order = order, onClick = ::open, label = "Open ${e.name}", padding = PaddingValues(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SunRing((p.done / e.dailyGoal).toFloat(), Tone.Ember, Modifier.size(50.dp), 4.5.dp, burst = { burst.value }) { Icon(EXERCISE_ICONS[e.icon] ?: Glyph.Dumbbell, size = 20.dp) }
            Column(Modifier.weight(1f)) {
                Label(e.name, weight = FontWeight.Medium, maxLines = 1)
                Note("${p.done.amount()} of ${e.dailyGoal} ${e.unit}")
                Note(p.paceText)
            }
            key(month) { MiniBars(p.pace.days, e.dailyGoal.toDouble(), Tone.Ember, (p.today - p.start).toInt(), p::describe, Modifier.size(96.dp, 44.dp)) }
            RoundButton(Glyph.Plus, "Log ${e.name}", size = 40.dp, onClick = ::open)
        }
    }
}

/** Logs a set, and shows the exercise's graph in full. */
@Composable
private fun ColumnScope.LogExercise(store: Store, id: Long, month: Boolean) {
    val sheets = LocalSheets.current
    val loaded by store.loaded.collectAsState()
    val state = loaded?.state ?: return
    val e = state.exercises.firstOrNull { it.id == id } ?: return
    val p = Period(state, e, month)
    var amount by remember { mutableStateOf(p.sets.lastOrNull()?.amount ?: quickAmounts(e.dailyGoal)[1].toDouble()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Heading(e.name); Note("${p.done.amount()} of ${e.dailyGoal} ${e.unit} today") }
        RoundButton(Glyph.Pencil, "Edit ${e.name}", size = 44.dp, color = Tone.Soft) { sheets.open { EditExercise(store, e) } }
    }
    Rolling("${amount.amount()} ${e.unit}", 44.sp, Modifier.align(Alignment.CenterHorizontally))
    Ruler(amount, { amount = (it * 10).roundToInt() / 10.0 }, 1.0, 500.0, if (e.unit == "km") 0.1 else 1.0, Tone.Ember, "Amount", { "${it.amount()} ${e.unit}" })
    PrimaryButton("Add", Tone.Ember, Modifier.fillMaxWidth(), glyph = Glyph.Plus) { store.addSet(e, amount); sheets.close() }
    val last = p.sets.lastOrNull { it.day == p.today }
    if (last != null) GlassButton("Undo last (${last.amount.amount()})", Modifier.fillMaxWidth(), Glyph.Undo) { store.deleteSet(last) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Note("${if (month) "This month" else "This week"}: ${p.pace.done.amount()} of ${p.pace.goal.grouped()}")
        Label(p.paceText, weight = FontWeight.SemiBold)
    }
    Bars(
        p.pace.days, e.dailyGoal.toDouble(),
        List(p.length) { i -> if (month) (if (i == 0 || (i + 1) % 5 == 0) "${i + 1}" else "") else (p.start + i).weekday() },
        Tone.Ember, p::describe, height = 112.dp, today = (p.today - p.start).toInt(), goalLabel = "Goal ${e.dailyGoal}",
    )
    p.rides.takeLast(5).asReversed().forEach { r ->
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column {
                Label(r.startMs.whenLabel(), size = 15.sp)
                Note(sourceName(r.origin))
            }
            Column(horizontalAlignment = Alignment.End) {
                Label(listOfNotNull(if (r.km > 0) "${r.km.fixed()} km" else "No distance", state.totalKcal(r)?.let { "${it.roundToInt().grouped()} kcal" }).joinToString(", "), size = 15.sp)
                r.kcal?.let { Note("${it.roundToInt().grouped()} active") }
            }
        }
    }
    val ridesOff by store.ridesOff.collectAsState()
    if (ridesOff && e.id == state.biking?.id) GlassButton("Import bike rides", Modifier.fillMaxWidth(), Glyph.Heart, onClick = rememberHealthConnector { store.sync() })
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
    Segments(listOf("reps", "sec", "min", "km"), unit, { it }, Modifier.fillMaxWidth(), Tone.Ember) { unit = it }
    Rolling("$goal $unit a day", 32.sp, Modifier.align(Alignment.CenterHorizontally))
    Ruler(goal.toDouble(), { goal = it.toInt() }, 1.0, 500.0, 1.0, Tone.Ember, "Daily goal", { "${it.toInt()} $unit" })
    PrimaryButton("Save", Tone.Ember, Modifier.fillMaxWidth(), enabled = name.isNotBlank()) {
        store.saveExercise((old ?: Exercise(name = "", icon = "", unit = "", dailyGoal = 1, createdDay = today())).copy(name = name.trim(), icon = icon, unit = unit, dailyGoal = goal))
        sheets.close()
    }
    if (old != null) GlassButton("Remove from list", Modifier.fillMaxWidth()) { store.saveExercise(old.copy(archived = true)); sheets.close() }
}
