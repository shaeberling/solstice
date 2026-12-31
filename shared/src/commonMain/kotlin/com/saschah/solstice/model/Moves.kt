package com.saschah.solstice.model

import kotlin.math.max
import kotlin.math.roundToInt

data class Pace(
    val done: Double,
    /** The goal for the whole period. */
    val goal: Int,
    /** Ahead (+) or behind (−) the daily goal so far. */
    val diff: Double,
    val days: List<Double>,
)

/**
 * Progress over a week or month. Today isn't held against you until it is over, but anything beyond
 * today's goal already pays off earlier days. Every exercise counts from the [start] of the period, also
 * one that was added halfway through.
 */
fun pace(byDay: Map<Day, Double>, dailyGoal: Int, start: Day, length: Int, today: Day): Pace {
    val days = (0 until length).map { byDay[start + it] ?: 0.0 }
    val end = start + length
    val finished = (minOf(today, end) - start).coerceAtLeast(0).toInt()
    val before = (start until minOf(today, end)).sumOf { byDay[it] ?: 0.0 }
    val extra = if (today in start until end) max(0.0, (byDay[today] ?: 0.0) - dailyGoal) else 0.0
    return Pace(days.sum(), dailyGoal * length, before + extra - dailyGoal * finished, days)
}

/** "12", or "12.5" if it isn't whole. */
fun Double.amount(): String {
    val tenths = (this * 10).roundToInt()
    return (tenths / 10).grouped() + if (tenths % 10 == 0) "" else ".${tenths % 10}"
}

/** Three handy set sizes for a daily goal, e.g. 100 -> 10, 25, 50. */
fun quickAmounts(goal: Int): List<Int> = when {
    goal <= 6 -> listOf(1, 2, 3)
    goal <= 20 -> listOf(1, 5, 10)
    goal <= 60 -> listOf(5, 10, 20)
    goal <= 150 -> listOf(10, 25, 50)
    else -> listOf(25, 50, 100)
}
