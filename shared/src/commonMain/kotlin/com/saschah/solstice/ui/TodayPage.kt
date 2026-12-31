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
import com.saschah.solstice.model.*
import kotlin.math.abs

@Composable
fun TodayPage(store: Store, state: AppState, onTab: (Tab) -> Unit, onSettings: () -> Unit) {
    val now by LocalNow.current
    val today = dayOf(now)
    val greeting = when (now.localDateTime().hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening" }
    Page(greeting, { RoundButton(Glyph.Sliders, "Settings", onClick = onSettings) }) {
        val b = state.budget(today)
        Card(order = 0, onClick = { onTab(Tab.Food) }, label = "Food, ${b.left} kilocalories left") {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                SunRing(b.eaten.toFloat() / b.target, Tone.Leaf, Modifier.size(132.dp), 11.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Rolling(abs(b.left).grouped(), 28.sp, weight = FontWeight.Medium)
                        Note(if (b.left >= 0) "kcal left" else "kcal over")
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fact("Eaten", "${b.eaten.grouped()} kcal")
                    Fact(if (b.measured) "Daily burn" else "Daily burn (est.)", "${b.burn.grouped()} kcal")
                    Fact("Target", "${b.target.grouped()} kcal")
                }
            }
        }

        Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(14.dp)) {
            val fast = state.running
            val p = fast?.let { fastProgress(it.startMs, it.goalHours, now) }
            Card(Modifier.weight(1f).fillMaxHeight(), 1, onClick = { onTab(Tab.Fast) }, label = "Fasting", padding = PaddingValues(16.dp)) {
                Heading("Fast")
                SunRing(p?.fraction ?: 0f, Tone.Sun, Modifier.fillMaxWidth(), 10.dp, live = fast != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (p != null) { Rolling(p.elapsedMs.hms(false), 24.sp, weight = FontWeight.Medium); Note("of ${fast.goalHours} h") }
                        else Note("Not fasting")
                    }
                }
                Note(when { p == null -> "Tap to start"; p.reached -> "Goal reached"; else -> "${p.remainingMs.hoursMinutes()} left" })
            }
            Card(Modifier.weight(1f).fillMaxHeight(), 2, onClick = { onTab(Tab.Weight) }, label = "Weight", padding = PaddingValues(16.dp)) {
                Heading("Weight")
                if (state.trend.isEmpty()) Note("No weigh-ins yet") else {
                    Rolling(state.units.weight(state.latestKg), 24.sp, weight = FontWeight.Medium)
                    Note("Trend ${state.units.weight(state.currentKg)}")
                    Sparkline(state.trend.takeLast(30).map { it.kg }, Tone.Sky, Modifier.fillMaxWidth().weight(1f).heightIn(min = 56.dp))
                }
                state.profile.goal?.let { Note(diffText(planDiff(it, state.currentKg, today), state.units)) }
            }
        }

        Card(order = 3, onClick = { onTab(Tab.Moves) }, label = "Exercise") {
            Heading("Exercise")
            if (state.exercises.isEmpty()) Note("No exercises yet")
            state.exercises.forEach { e ->
                val done = state.amounts(e)[today] ?: 0.0
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    SunRing((done / e.dailyGoal).toFloat(), Tone.Ember, Modifier.size(46.dp), 4.dp) { Icon(EXERCISE_ICONS[e.icon] ?: Glyph.Dumbbell, size = 18.dp) }
                    Column(Modifier.weight(1f)) { Label(e.name, weight = FontWeight.Medium); Note("${done.amount()} of ${e.dailyGoal} ${e.unit}") }
                    val add = quickAmounts(e.dailyGoal)[1]
                    GlassButton("+$add") { store.addSet(e, add.toDouble()) }
                }
            }
        }
    }
}

@Composable
fun Fact(name: String, value: String) = Column { Note(name); Label(value, size = 16.sp, weight = FontWeight.Medium) }

/** "0.8 kg ahead of plan" */
fun diffText(d: PlanDiff, units: Units): String =
    if (units.fromKg(abs(d.aheadKg)) < 0.05) "On plan" else "${units.weight(abs(d.aheadKg))} ${if (d.aheadKg > 0) "ahead of" else "behind"} plan"
