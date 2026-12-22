package com.saschah.solstice.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.data.AppState
import com.saschah.solstice.data.Fast
import com.saschah.solstice.data.Store
import com.saschah.solstice.model.*
import com.saschah.solstice.rememberNotificationAsk

@Composable
fun FastPage(store: Store, state: AppState) {
    val now by LocalNow.current
    val fast = state.running
    val goal = fast?.goalHours ?: state.profile.fastGoalHours
    val progress = fast?.let { fastProgress(it.startMs, it.goalHours, now) }
    val lastEnd = state.finished.maxOfOrNull { it.endMs!! }
    // Between fasts the ring shows the eating window: the rest of the day after the goal.
    val window = lastEnd?.let { FastProgress((now - it).coerceAtLeast(0), (24 - goal) * HOUR_MS) }?.takeIf { fast == null && it.elapsedMs < 24 * HOUR_MS }
    val askNotifications = rememberNotificationAsk()
    val haptics = LocalHapticFeedback.current
    val calm = LocalCalm.current

    val burst = remember { Animatable(0f) }
    suspend fun spark() {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (!calm) { burst.snapTo(0.001f); burst.animateTo(1f, tween(1500, easing = LinearOutSlowInEasing)); burst.snapTo(0f) }
    }
    // Sparks on lighting a fast and on reaching the goal while watching, not on merely opening the page.
    var was by remember { mutableStateOf(Pair(fast?.id, progress?.reached == true)) }
    LaunchedEffect(fast?.id, progress?.reached) {
        val before = was
        was = Pair(fast?.id, progress?.reached == true)
        val lit = fast != null && before.first != fast.id
        val reached = progress?.reached == true && !before.second && before.first == fast?.id
        if (lit || reached) spark()
    }

    val tone by animateColorAsState(if (fast != null) Tone.Sun else Tone.Leaf, tween(700))
    val sheets = LocalSheets.current

    Page("Fasting") {
        SunRing(
            progress?.fraction ?: window?.fraction?.coerceAtMost(1f) ?: 0f, tone, Modifier.fillMaxWidth().rise(0), stroke = 20.dp,
            ticks = if (fast != null) goal else 24 - goal, live = fast != null, burst = { burst.value },
            description = when {
                progress != null -> "Fasting for ${progress.elapsedMs.hoursMinutes()}, " + if (progress.reached) "goal reached" else "${progress.remainingMs.hoursMinutes()} left of $goal hours"
                window != null -> "Eating window, ${window.remainingMs.hoursMinutes()} left"
                else -> "Not fasting"
            },
        ) {
            AnimatedContent(fast != null) { on ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (on && progress != null) {
                        Note(if (progress.reached) "Goal reached" else "Fasting for")
                        Rolling(progress.elapsedMs.hms(), 50.sp)
                        Spacer(Modifier.height(2.dp))
                        Rolling(if (progress.reached) "+${progress.overMs.hoursMinutes()}" else progress.remainingMs.hoursMinutes(), 24.sp, weight = FontWeight.Medium, color = tone)
                        Note(if (progress.reached) "past $goal hours" else "left of $goal hours")
                    } else {
                        val open = window != null && !window.reached
                        Note(if (open) "Eating window" else "Not fasting")
                        if (open) { Rolling(window!!.remainingMs.hoursMinutes(), 46.sp); Note("left") }
                        else { Label("$goal hours", size = 44.sp, weight = FontWeight.Light); lastEnd?.let { Note("Last fast ended ${it.whenLabel()}") } }
                    }
                }
            }
        }

        Segments(FAST_GOALS, goal, { "$it h" }, Modifier.fillMaxWidth().rise(1), Tone.Sun) { store.setFastGoal(it) }

        PrimaryButton(if (fast != null) "End fast" else "Start fast", if (fast != null) Tone.Ink else Tone.Sun, Modifier.fillMaxWidth().rise(2)) {
            if (fast != null) sheets.open { EditFast(store, state, fast, ending = true) } else { askNotifications(); store.startFast(goal) }
        }

        if (fast != null) Card(order = 3, onClick = { sheets.open { EditFast(store, state, fast, ending = false) } }, label = "Change start time") {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Note("Started"); Icon(Glyph.Pencil, size = 14.dp, color = Tone.Soft) }
                    Label(fast.startMs.whenLabel(), size = 17.sp, weight = FontWeight.Medium)
                }
                Column(horizontalAlignment = Alignment.End) { Note("Goal"); Label((fast.startMs + goal * HOUR_MS).let { if (dayOf(it) == today() + 1) "Tomorrow ${it.clock()}" else it.whenLabel() }, size = 17.sp, weight = FontWeight.Medium) }
            }
        }

        if (state.finished.isNotEmpty()) History(store, state, goal)
    }
}

@Composable
private fun History(store: Store, state: AppState, goal: Int) {
    val today = today()
    val byDay = state.finished.groupBy { dayOf(it.endMs!!) }.mapValues { (_, f) -> f.maxOf { it.endMs!! - it.startMs } / HOUR_MS.toDouble() }
    val reached = state.finished.filter { it.endMs!! - it.startMs >= it.goalHours * HOUR_MS }.map { dayOf(it.endMs!!) }.toSet()
    val days = (today - 6..today).toList()
    Card(order = 4) {
        val streak = streak(reached, today)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading("Last 7 days")
            if (streak > 1) Note("$streak-day streak")
        }
        Bars(
            days.map { byDay[it] ?: 0.0 }, goal.toDouble(), days.map { it.weekday() }, Tone.Sun,
            { i -> "${days[i].weekday()} ${(byDay[days[i]] ?: 0.0).fixed()} h" }, goalLabel = "Goal $goal h",
        )
    }
    val sheets = LocalSheets.current
    var all by remember { mutableStateOf(false) }
    Card(order = 5) {
        Heading("History")
        state.finished.take(if (all) 60 else 4).forEach { f -> FastRow(f) { sheets.open { EditFast(store, state, f, ending = false) } } }
        if (state.finished.size > 4) GlassButton(if (all) "Show fewer" else "Show more", Modifier.fillMaxWidth()) { all = !all }
    }
}

@Composable
private fun FastRow(f: Fast, onClick: () -> Unit) {
    val length = f.endMs!! - f.startMs
    Row(Modifier.fillMaxWidth().tappable("Edit fast, ${length.hoursMinutes()}", squeeze = 0.98f, onClick = onClick).heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        SunRing(length / (f.goalHours * HOUR_MS).toFloat(), Tone.Sun, Modifier.size(38.dp), 4.dp)
        Column(Modifier.weight(1f)) {
            Label(length.hoursMinutes(), weight = FontWeight.Medium)
            Note("${f.startMs.whenLabel()} – ${f.endMs.whenLabel()}")
        }
        Icon(Glyph.Pencil, size = 18.dp, color = Tone.Soft)
    }
}

/** Start and end of a fast. [ending] adds an end to a running one; otherwise a running fast has only a start. */
@Composable
private fun ColumnScope.EditFast(store: Store, state: AppState, f: Fast, ending: Boolean) {
    val sheets = LocalSheets.current
    val opened = remember(f.id) { nowMs() }
    var start by remember(f.id) { mutableStateOf(f.startMs) }
    var end by remember(f.id) { mutableStateOf(f.endMs ?: if (ending) opened else null) }
    val now by LocalNow.current
    val until = end ?: now
    val problem = fastProblem(start, until, state.fasts.filter { it.id != f.id }.map { it.startMs to (it.endMs ?: now) }, maxOf(now, opened))
    val first = remember(f.id) { dayOf(f.startMs) - 3 }
    val last = remember(f.id) { minOf(opened, (dayOf(f.endMs ?: opened) + 4).startMs()) }

    Heading(if (ending) "End fast" else "Edit fast")
    Rolling((until - start).coerceAtLeast(0).hoursMinutes(), 44.sp, Modifier.align(Alignment.CenterHorizontally))
    TimePicker("Start", start, first, last, Tone.Sun) { start = it }
    end?.let { e -> TimePicker("End", e, first, last, Tone.Leaf) { end = it } }
    if (problem != null) Label(problem, Modifier.align(Alignment.CenterHorizontally), weight = FontWeight.Medium, color = Tone.Ember)
    PrimaryButton(if (ending) "End fast" else "Save", if (ending) Tone.Ink else Tone.Sun, Modifier.fillMaxWidth(), enabled = problem == null) {
        store.saveFast(f, start, end); sheets.close()
    }
    var sure by remember(f.id) { mutableStateOf(false) }
    if (!ending) GlassButton(if (sure) "Tap again to delete" else "Delete fast", Modifier.fillMaxWidth(), Glyph.Trash) {
        if (sure) { store.deleteFast(f); sheets.close() } else sure = true
    }
}

/** A date and time: arrows change the day, the ruler the time in steps of five minutes. */
@Composable
private fun TimePicker(name: String, ms: Long, firstDay: Day, lastMs: Long, color: Color, onChange: (Long) -> Unit) {
    val base = remember(firstDay) { firstDay.startMs() }
    // The top of the ruler is the last full step, so it can't reach into the future.
    val steps = ((lastMs - base) / STEP_MS).toDouble()
    fun shift(days: Int) { val d = dayOf(ms) + days; val t = ms.localDateTime(); onChange(d.atMs(t.hour, t.minute).coerceIn(base, lastMs)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            RoundButton(Glyph.Back, "$name one day earlier", size = 44.dp) { shift(-1) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Note(name); Rolling(ms.whenLabel(), 24.sp, weight = FontWeight.Medium) }
            RoundButton(Glyph.Forward, "$name one day later", size = 44.dp, color = if (dayOf(ms) < dayOf(lastMs)) Tone.Ink else Tone.Faint) { shift(1) }
        }
        Ruler((ms - base) / STEP_MS.toDouble(), { onChange(base + it.toLong() * STEP_MS) }, 0.0, steps, 1.0, color, "$name time", { (base + it.toLong() * STEP_MS).whenLabel() }, major = 12)
    }
}

private const val STEP_MS = 5 * 60_000L
