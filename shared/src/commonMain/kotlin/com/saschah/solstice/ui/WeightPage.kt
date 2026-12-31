package com.saschah.solstice.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.data.AppState
import com.saschah.solstice.data.Store
import com.saschah.solstice.data.WITHINGS
import com.saschah.solstice.data.sourceName
import com.saschah.solstice.model.*
import com.saschah.solstice.HealthStatus
import kotlin.math.abs

private enum class Range(val title: String) { Month("30 days"), Plan("Plan"), All("All") }

@Composable
fun WeightPage(store: Store, state: AppState) {
    val sheets = LocalSheets.current
    val today = today()
    val units = state.units
    val goal = state.profile.goal
    val health by store.healthStatus.collectAsState()
    Page("Weight", { RoundButton(Glyph.Plus, "Add a weigh-in") { sheets.open { AddWeight(store, state) } } }) {
        Column(Modifier.padding(start = 6.dp).rise(0), Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Rolling(units.weight(state.latestKg, false), 60.sp)
                Label(units.weight, Modifier.padding(bottom = 10.dp), 20.sp, color = Tone.Soft)
            }
            if (state.trend.isNotEmpty()) Note("Trend ${units.weight(state.currentKg)}" + if (goal != null) " · Planned today ${units.weight(goal.planned(today.toDouble()))}" else "")
            if (goal != null) {
                val d = planDiff(goal, state.currentKg, today)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(if (d.aheadKg >= -0.05) Glyph.Check else Glyph.Up, size = 18.dp, color = if (d.aheadKg >= -0.05) Tone.Leaf else Tone.Sun)
                    Label(diffText(d, units), size = 17.sp, weight = FontWeight.Medium)
                }
            }
        }

        var range by remember { mutableStateOf(if (goal != null) Range.Plan else Range.Month) }
        Card(order = 1, padding = PaddingValues(16.dp)) {
            Segments(Range.entries.filter { it != Range.Plan || goal != null }, range, { it.title }, Modifier.fillMaxWidth(), Tone.Sky) { range = it }
            val first = state.weights.firstOrNull()?.day ?: today
            val (from, to) = when (range) {
                Range.Month -> today - 29 to today + 1
                Range.Plan -> goal!!.startDay to maxOf(goal.goalDay, today) + 1
                Range.All -> minOf(first, goal?.startDay ?: first, today - 7) to maxOf(goal?.goalDay ?: today, today) + 1
            }
            WeightChart(state.weights, state.trend, goal, units, from, to)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Key("Weigh-ins", Tone.Ink.copy(alpha = 0.6f), false, dot = true); Key("Trend", Tone.Sky, false); if (goal != null) Key("Plan", Tone.Soft, true) }
        }

        Card(order = 2, onClick = { sheets.open { EditGoal(store, state) } }, label = "Change goal") {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Heading("Goal"); Icon(Glyph.Pencil, size = 18.dp, color = Tone.Soft) }
            if (goal == null) Note("No goal set") else {
                val left = (goal.goalDay - today).coerceAtLeast(0)
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Fact("Target", units.weight(goal.goalKg)); Fact("By", goal.goalDay.long()); Fact("Left", "$left days")
                }
                val togo = goal.goalKg - state.currentKg
                if (left > 0 && abs(togo) > 0.1) Note("${units.weight(abs(togo) / left * 7)} per week needed")
            }
        }

        Card(order = 3) {
            Heading("Weigh-ins")
            when {
                health == HealthStatus.Connected -> ScaleHint(store, state.weightRows.any { it.origin == WITHINGS })
                health == HealthStatus.Disconnected -> Note("Connect Health Connect in Settings to import from Withings.")
                state.weights.isEmpty() -> Note("No weigh-ins yet")
            }
            state.weightRows.filter { r -> state.weights.any { it.timeMs == r.timeMs && it.source == r.origin } }.takeLast(6).reversed().forEach { r ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Label(r.timeMs.whenLabel()); Note(sourceName(r.origin)) }
                    Label(units.weight(r.kg), size = 17.sp, weight = FontWeight.Medium)
                    if (r.origin.isEmpty()) RoundButton(Glyph.Trash, "Delete this weigh-in", size = 44.dp, color = Tone.Soft) { store.deleteWeight(r.id) }
                }
            }
        }
    }
}

@Composable
private fun Key(name: String, color: androidx.compose.ui.graphics.Color, dotted: Boolean, dot: Boolean = false) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    androidx.compose.foundation.Canvas(Modifier.size(if (dot) 6.dp else 20.dp, 6.dp)) {
        if (dot) { drawCircle(color); return@Canvas }
        val dots = if (dotted) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(0.1f, 6.dp.toPx())) else null
        drawLine(color, center.copy(x = 2f), center.copy(x = size.width), 2.5.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round, dots)
    }
    Note(name)
}

/** Weight on a ruler, in the person's own units. */
@Composable
fun WeightRuler(kg: Double, units: Units, color: androidx.compose.ui.graphics.Color, name: String, onChange: (Double) -> Unit) = Ruler(
    units.fromKg(kg), { onChange(units.toKg(it)) }, if (units.imperial) 66.0 else 30.0, if (units.imperial) 550.0 else 250.0, 0.1, color, name,
    { units.weight(units.toKg(it)) },
)

@Composable
private fun ColumnScope.AddWeight(store: Store, state: AppState) {
    val sheets = LocalSheets.current
    var kg by remember { mutableStateOf(state.weights.lastOrNull()?.kg ?: state.currentKg) }
    Heading("Weigh-in")
    Rolling(state.units.weight(kg), 44.sp, Modifier.align(Alignment.CenterHorizontally))
    WeightRuler(kg, state.units, Tone.Sky, "Weight") { kg = it }
    PrimaryButton("Save", Tone.Sky, Modifier.fillMaxWidth()) { store.addWeight(kg); sheets.close() }
}

/** Target weight and date with what they mean per week; used in setup and when editing. */
@Composable
fun ColumnScope.GoalPicker(currentKg: Double, goalKg: Double, days: Int, units: Units, onKg: (Double) -> Unit, onDays: (Int) -> Unit) {
    Note("Target weight", Modifier.align(Alignment.CenterHorizontally))
    Rolling(units.weight(goalKg), 40.sp, Modifier.align(Alignment.CenterHorizontally))
    WeightRuler(goalKg, units, Tone.Sky, "Target weight", onKg)
    Note("Target date", Modifier.align(Alignment.CenterHorizontally))
    Rolling((today() + days).long(), 30.sp, Modifier.align(Alignment.CenterHorizontally))
    Ruler(days.toDouble(), { onDays(it.toInt()) }, 7.0, 730.0, 1.0, Tone.Sun, "Goal date", { (today() + it.toLong()).long() }, major = 7)
    val perWeek = abs(goalKg - currentKg) / days * 7
    val gap = dailyGap(WeightGoal(today(), currentKg, today() + days, goalKg), currentKg, today())
    val text = when {
        perWeek < 0.01 -> "No change"
        abs(gap) > MAX_DAILY_GAP -> "${units.weight(perWeek)} per week is too fast. Pick a later date."
        else -> "${units.weight(perWeek)} per week, ${abs(gap).toInt().grouped()} kcal/day ${if (gap < 0) "deficit" else "surplus"}"
    }
    Label(text, Modifier.fillMaxWidth(), color = Tone.Soft, align = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
private fun ColumnScope.EditGoal(store: Store, state: AppState) {
    val sheets = LocalSheets.current
    val old = state.profile.goal
    val today = today()
    var kg by remember { mutableStateOf(old?.goalKg ?: (state.currentKg - 4)) }
    var days by remember { mutableStateOf(((old?.goalDay ?: 0) - today).toInt().let { if (it < 7) 90 else it }) }
    var restart by remember { mutableStateOf(old == null || old.goalDay <= today) }
    Heading("Goal")
    GoalPicker(state.currentKg, kg, days, state.units, { kg = it }, { days = it })
    if (old != null) Segments(listOf(false, true), restart, { if (it) "Restart today" else "Keep start ${old.startDay.short()}" }, Modifier.fillMaxWidth(), Tone.Sky) { restart = it }
    PrimaryButton("Save goal", Tone.Sky, Modifier.fillMaxWidth()) {
        val start = if (restart || old == null) today to state.currentKg else old.startDay to old.startKg
        store.update { it.copy(goal = WeightGoal(start.first, start.second, today + days, kg)) }
        sheets.close()
    }
    if (old != null) GlassButton("Remove goal", Modifier.fillMaxWidth()) { store.update { it.copy(goal = null) }; sheets.close() }
}
