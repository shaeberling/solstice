package com.saschah.solstice

import com.saschah.solstice.data.*
import com.saschah.solstice.model.*
import kotlin.math.sin
import kotlinx.coroutines.runBlocking

/** Three weeks of plausible days, relative to now. */
fun seedDemo(db: AppDb) = runBlocking {
    val dao = db.dao()
    val today = today()
    dao.save(ProfileRow(profile = Profile(Sex.Male, 1984, 182.0, goal = WeightGoal(today - 24, 86.4, today + 66, 79.0))))
    dao.save((0..24).filter { it % 4 != 3 }.map { i ->
        val day = today - 24 + i
        WeightRow("w$i", day.atMs(7, 12).coerceAtMost(nowMs()), 86.4 - i * 0.098 + 0.45 * sin(i * 1.7), WITHINGS)
    })
    dao.saveActive((0..20).map { ActiveRow(today - it, 380.0 + 170 * sin(it * 1.3)) })
    for (i in 1..12) {
        val goal = if (i % 3 == 0) 18 else 16
        val hours = goal + 0.9 * sin(i * 2.1)
        val end = (today - i + 1).startMs() - 11 * HOUR_MS
        dao.save(Fast(startMs = end - (hours * HOUR_MS).toLong(), endMs = end, goalHours = goal))
    }
    dao.save(Fast(startMs = nowMs() - (11.35 * HOUR_MS).toLong(), goalHours = 16))
    fun item(n: String, g: Double, k: Double, p: Double, c: Double, f: Double) = FoodItem(n, g, Per100(k, p, c, f), "$n, prepared")
    val bowl = listOf(item("Salmon fillet", 140.0, 206.0, 22.0, 0.0, 12.0), item("White rice", 180.0, 130.0, 2.7, 28.0, 0.3), item("Avocado", 60.0, 160.0, 2.0, 8.5, 14.7))
    val eggs = listOf(item("Scrambled eggs", 150.0, 149.0, 10.0, 1.6, 11.0), item("Rye bread", 70.0, 259.0, 8.5, 48.0, 3.3))
    for (d in 0L..6) {
        val t = today - d
        dao.save(Meal(timeMs = t.atMs(12, 40), day = t, title = "Salmon rice bowl", items = bowl))
        dao.save(Meal(timeMs = t.atMs(9, 15), day = t, title = "Eggs on rye", items = eggs))
        if (d > 0) dao.save(Meal(timeMs = t.atMs(18, 30), day = t, title = "Pasta al pomodoro", items = listOf(item("Pasta", 320.0 + 40 * d, 158.0, 5.8, 31.0, 0.9))))
    }
    val goals = listOf(Triple("Push-ups", "pushup", 60), Triple("Squats", "squat", 50), Triple("Curls", "dumbbell", 40))
    goals.forEachIndexed { n, (name, icon, goal) ->
        val id = dao.save(Exercise(name = name, icon = icon, unit = "reps", dailyGoal = goal, createdDay = today - 20))
        for (d in 0L..20) {
            val amount = ((goal * (0.95 + 0.4 * sin(d * 1.1 + n * 2))) / 5).toInt() * 5
            if (amount > 0) dao.save(SetLog(exerciseId = id, timeMs = (today - d).atMs(8), day = today - d, amount = (if (d == 0L) amount / 2 else amount).toDouble()))
        }
    }
    dao.save(Exercise(name = "Biking", icon = "bike", unit = "km", dailyGoal = 6, createdDay = today - 20))
    dao.saveRides(listOf(1L, 3L, 6L, 10L, 15L).map { d ->
        val km = 14.6 + 5 * sin(d * 1.7)
        val start = (today - d).atMs(17, 20)
        Ride("r$d", start, start + (km * 190_000).toLong(), today - d, km, km * 21, STRAVA)
    })
}
