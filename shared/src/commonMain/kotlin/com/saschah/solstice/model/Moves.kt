package com.saschah.solstice.model

import kotlin.math.max

data class Pace(
    val done: Int,
    /** The goal for the whole period. */
    val goal: Int,
    /** Ahead (+) or behind (−) the daily goal so far. */
    val diff: Int,
    val days: List<Int>,
)

/**
 * Progress over a week or month. Today isn't held against you until it is over, but anything beyond
 * today's goal already pays off earlier days. Days before the exercise was [created] don't count.
 */
fun pace(byDay: Map<Day, Int>, dailyGoal: Int, start: Day, length: Int, created: Day, today: Day): Pace {
    val days = (0 until length).map { byDay[start + it] ?: 0 }
    val from = max(start, created)
    val end = start + length
    val finished = (minOf(today, end) - from).coerceAtLeast(0).toInt()
    val before = (from until minOf(today, end)).sumOf { byDay[it] ?: 0 }
    val extra = if (today in start until end) max(0, (byDay[today] ?: 0) - dailyGoal) else 0
    return Pace(days.sum(), dailyGoal * (end - from).coerceAtLeast(0).toInt(), before + extra - dailyGoal * finished, days)
}

/** Three handy set sizes for a daily goal, e.g. 100 -> 10, 25, 50. */
fun quickAmounts(goal: Int): List<Int> = when {
    goal <= 6 -> listOf(1, 2, 3)
    goal <= 20 -> listOf(1, 5, 10)
    goal <= 60 -> listOf(5, 10, 20)
    goal <= 150 -> listOf(10, 25, 50)
    else -> listOf(25, 50, 100)
}
