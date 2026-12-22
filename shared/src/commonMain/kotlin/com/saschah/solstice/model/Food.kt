package com.saschah.solstice.model

import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/** Nutrition per 100 g. */
@Serializable
data class Per100(val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)

@Serializable
data class FoodItem(
    val name: String,
    val grams: Double,
    val per100: Per100,
    /** Where the numbers come from: the matched USDA entry, or empty for the AI's own estimate. */
    val reference: String = "",
    val manual: Boolean = false,
) {
    val kcal get() = per100.kcal * grams / 100
    val protein get() = per100.protein * grams / 100
    val carbs get() = per100.carbs * grams / 100
    val fat get() = per100.fat * grams / 100

    /** Sets the calories directly, keeping the weight. */
    fun withKcal(kcal: Double) = if (grams <= 0) this else copy(per100 = per100.copy(kcal = kcal * 100 / grams), manual = true)
}

data class Totals(val kcal: Double, val protein: Double, val carbs: Double, val fat: Double) {
    val kcalInt get() = kcal.roundToInt()
}

fun List<FoodItem>.totals() = Totals(sumOf { it.kcal }, sumOf { it.protein }, sumOf { it.carbs }, sumOf { it.fat })
