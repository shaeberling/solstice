package com.saschah.solstice.model

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

@Serializable
data class WeightGoal(val startDay: Day, val startKg: Double, val goalDay: Day, val goalKg: Double) {
    val losing get() = goalKg < startKg

    /** The straight line from start to goal, flat outside it. */
    fun planned(day: Double): Double {
        val f = ((day - startDay) / (goalDay - startDay).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        return startKg + (goalKg - startKg) * f
    }
}

data class WeighIn(val timeMs: Long, val kg: Double, val source: String = "") {
    val day: Day get() = dayOf(timeMs)
}

/** Weight in calories to gain or lose per remaining day to land on the goal. */
fun dailyGap(goal: WeightGoal, currentKg: Double, day: Day): Double {
    val days = goal.goalDay - day
    val reached = if (goal.losing) currentKg <= goal.goalKg else currentKg >= goal.goalKg
    if (days <= 0 || reached) return 0.0
    return (goal.goalKg - currentKg) * KCAL_PER_KG / days
}

/**
 * Weigh-ins smoothed so a salty dinner doesn't read as a setback. A straight line is fitted through
 * the days before each point, recent ones counting more, and read at that point. A running average
 * would trail a steady loss by days and always report it as behind plan.
 */
fun trend(points: List<WeighIn>, halfLifeDays: Double = 5.0): List<WeighIn> {
    val sorted = points.sortedBy { it.timeMs }
    return sorted.mapIndexed { i, p ->
        var w = 0.0; var wx = 0.0; var wy = 0.0; var wxx = 0.0; var wxy = 0.0
        for (j in i downTo 0) {
            val x = (sorted[j].timeMs - p.timeMs) / 86_400_000.0
            val k = 0.5.pow(-x / halfLifeDays)
            if (k < 0.01) break
            val y = sorted[j].kg
            w += k; wx += k * x; wy += k * y; wxx += k * x * x; wxy += k * x * y
        }
        val mx = wx / w; val my = wy / w
        // The constant holds the slope near zero until a few days of readings support one.
        val slope = (wxy - w * mx * my) / (wxx - w * mx * mx + 4.0)
        p.copy(kg = my - slope * mx)
    }
}

/** Where the trend stands against the plan. Positive [aheadKg] is good, whichever way the goal points. */
data class PlanDiff(val currentKg: Double, val plannedKg: Double, val aheadKg: Double)

fun planDiff(goal: WeightGoal, currentKg: Double, day: Day): PlanDiff {
    val planned = goal.planned(day.toDouble())
    return PlanDiff(currentKg, planned, if (goal.losing) planned - currentKg else currentKg - planned)
}

const val LB_PER_KG = 2.2046226218

fun Double.fixed(digits: Int = 1): String {
    val scale = 10.0.pow(digits)
    val r = kotlin.math.round(abs(this) * scale).toLong()
    val sign = if (this < 0 && r != 0L) "−" else ""
    val s = scale.toLong()
    return if (digits == 0) "$sign$r" else "$sign${r / s}.${(r % s).toString().padStart(digits, '0')}"
}

class Units(val imperial: Boolean) {
    val weight get() = if (imperial) "lb" else "kg"
    fun fromKg(kg: Double) = if (imperial) kg * LB_PER_KG else kg
    fun toKg(v: Double) = if (imperial) v / LB_PER_KG else v
    fun weight(kg: Double, unit: Boolean = true) = fromKg(kg).fixed(1) + if (unit) " $weight" else ""
    fun height(cm: Double): String {
        if (!imperial) return "${cm.roundToInt()} cm"
        val inches = (cm / 2.54).roundToInt()
        return "${inches / 12}′ ${inches % 12}″"
    }
}

fun Int.grouped(): String {
    val s = abs(this).toString()
    val g = s.reversed().chunked(3).joinToString(",").reversed()
    return if (this < 0) "−$g" else g
}
