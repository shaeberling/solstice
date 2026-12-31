package com.saschah.solstice.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.OnBack
import com.saschah.solstice.data.Store
import com.saschah.solstice.data.WITHINGS
import com.saschah.solstice.data.sourceName
import com.saschah.solstice.model.*
import kotlin.math.roundToInt

private const val STEPS = 6

/** Setup: a sun climbs its ring one step at a time while the numbers behind the base load are set. */
@Composable
fun Onboarding(store: Store) {
    var step by remember { mutableStateOf(0) }
    var profile by remember { mutableStateOf(Profile()) }
    var kg by remember { mutableStateOf(80.0) }
    var goalKg by remember { mutableStateOf<Double?>(null) }
    var days by remember { mutableStateOf(90) }
    var typed by remember { mutableStateOf(false) }
    // A connected scale fills in the weight, unless it was already set by hand.
    val synced by store.latestWeight.collectAsState(null)
    LaunchedEffect(synced) { synced?.let { if (!typed || it.source == WITHINGS) { kg = it.kg; typed = false } } }
    OnBack(step > 0) { step-- }
    val units = Units(profile.imperial)

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        SunRing((step + 1f) / STEPS, Tone.Sun, Modifier.padding(top = 20.dp).size(if (step == 0) 150.dp else 96.dp), 9.dp, live = true) { Note("${step + 1} of $STEPS") }
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally(spring(0.8f, 260f)) { dir * it / 2 } + fadeIn()) togetherWith (slideOutHorizontally(spring(1f, 300f)) { -dir * it / 2 } + fadeOut())
        }) { s ->
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                @Composable fun head(title: String, about: String) {
                    Label(title, size = 30.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold, align = TextAlign.Center)
                    Label(about, color = Tone.Soft, align = TextAlign.Center)
                }
                when (s) {
                    0 -> { head("Welcome to Solstice", "Connect Health Connect to import your weight, burned calories and bike rides."); HealthRow(store); CloudRow(store, setup = true) }
                    1 -> { head("About you", "Used to calculate your base load."); BodyFields(profile) { profile = it(profile) } }
                    2 -> {
                        head("Current weight", synced?.takeIf { !typed }?.let { "${sourceName(it.source)}, ${it.timeMs.whenLabel()}" } ?: "Enter your weight.")
                        Rolling(units.weight(kg), 52.sp)
                        WeightRuler(kg, units, Tone.Sky, "Weight") { kg = it; typed = true }
                        Label("Base load: ${bmr(profile, kg, today().date().year).roundToInt().grouped()} kcal/day", color = Tone.Soft)
                        ScaleHint(store, synced?.source == WITHINGS)
                    }
                    3 -> { head("Weight goal", "Set a target weight and date."); GoalPicker(kg, goalKg ?: kg, days, units, { goalKg = it }, { days = it }) }
                    4 -> {
                        head("Fasting goal", "You can change this later.")
                        Rolling("${profile.fastGoalHours} hours", 48.sp)
                        Segments(FAST_GOALS, profile.fastGoalHours, { "$it h" }, Modifier.fillMaxWidth(), Tone.Sun) { h -> profile = profile.copy(fastGoalHours = h) }
                        Note("${24 - profile.fastGoalHours}-hour eating window")
                    }
                    5 -> { head("AI services", "Used to recognize food from photos and text. You can add the key later in Settings."); AiSettings(store, profile.model) { profile = profile.copy(model = it) } }
                }
            }
        }
        Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
            if (step > 0) RoundButton(Glyph.Back, "Back", size = 56.dp) { step-- }
            PrimaryButton(if (step == STEPS - 1) "Start" else "Continue", Tone.Sun, Modifier.weight(1f)) {
                if (step < STEPS - 1) step++ else {
                    val target = goalKg?.takeIf { kotlin.math.abs(it - kg) >= 0.1 }
                    store.finishSetup(profile.copy(goal = target?.let { WeightGoal(today(), kg, today() + days, it) }), kg, typed)
                }
            }
        }
    }
}
