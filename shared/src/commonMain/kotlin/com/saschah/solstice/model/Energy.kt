package com.saschah.solstice.model

import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

enum class Sex { Female, Male }

@Serializable
data class Profile(
    val sex: Sex = Sex.Male,
    val birthYear: Int = 1985,
    val heightCm: Double = 175.0,
    val imperial: Boolean = false,
    val fastGoalHours: Int = 16,
    val goal: WeightGoal? = null,
    /** An OpenRouter model id that takes images. */
    val model: String = DEFAULT_MODEL,
)

const val DEFAULT_MODEL = "google/gemini-helium"

/** Resting burn per day, Mifflin-St Jeor. */
fun bmr(p: Profile, weightKg: Double, year: Int): Double {
    val age = (year - p.birthYear).coerceIn(14, 110)
    return 10 * weightKg + 6.25 * p.heightCm - 5 * age + if (p.sex == Sex.Male) 5 else -161
}

const val KCAL_PER_KG = 7700.0
const val MAX_DAILY_GAP = 1000.0

/** Activity on top of resting burn that is assumed when no tracker reports any. */
const val SEDENTARY_SHARE = 0.2

data class DayBudget(
    val base: Int,
    val active: Int,
    /** True when [active] was measured, false when it is the sedentary assumption. */
    val measured: Boolean,
    /** What the weight goal takes off (negative) or adds (positive) per day. */
    val goalGap: Int,
    /** The goal asks for more than is sensible, so [goalGap] or [target] was limited. */
    val capped: Boolean,
    val target: Int,
    val eaten: Int,
) {
    val burn get() = base + active
    val left get() = target - eaten
}

fun dayBudget(p: Profile, weightKg: Double, year: Int, day: Day, activeKcal: Double?, eatenKcal: Double): DayBudget {
    val base = bmr(p, weightKg, year)
    val active = activeKcal ?: (base * SEDENTARY_SHARE)
    val wanted = p.goal?.let { dailyGap(it, weightKg, day) } ?: 0.0
    val gap = wanted.coerceIn(-MAX_DAILY_GAP, MAX_DAILY_GAP)
    val floor = if (p.sex == Sex.Male) 1500.0 else 1200.0
    val target = max(floor, base + active + gap)
    return DayBudget(
        base.roundToInt(), active.roundToInt(), activeKcal != null, gap.roundToInt(),
        capped = gap != wanted || target > base + active + gap + 0.5,
        target.roundToInt(), eatenKcal.roundToInt(),
    )
}

/** One total-calories record from a tracker; [origin] is the app that wrote it. */
data class BurnRecord(val origin: String, val startMs: Long, val endMs: Long, val kcal: Double)

/**
 * Active calories out of records of *total* calories, for trackers that write only totals.
 * Resting burn is taken off for exactly the time the records cover, and the busiest app wins:
 * adding apps up would count the same walk twice.
 */
fun activeFromTotals(records: List<BurnRecord>, bmrPerDay: Double): Double? =
    records.groupBy { it.origin }.values.maxOfOrNull { rs ->
        rs.sumOf { it.kcal - bmrPerDay * (it.endMs - it.startMs) / 86_400_000.0 }.coerceAtLeast(0.0)
    }
