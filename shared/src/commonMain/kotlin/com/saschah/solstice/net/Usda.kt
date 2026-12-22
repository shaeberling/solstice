package com.saschah.solstice.net

import com.saschah.solstice.model.FoodItem
import com.saschah.solstice.model.Per100
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlin.math.abs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

data class FoodMatch(val name: String, val detail: String, val per100: Per100, val servingGrams: Double?)

/** USDA FoodData Central: free, about 400,000 branded products plus lab-measured basics. */
class Usda(private val http: HttpClient, private val key: () -> String?) {

    @Serializable private data class Query(val query: String, val pageSize: Int, val dataType: List<String>)
    @Serializable private data class Result(val foods: List<Food> = emptyList())
    @Serializable private data class Food(
        val description: String = "", val dataType: String = "",
        val brandName: String? = null, val brandOwner: String? = null,
        val servingSize: Double? = null, val servingSizeUnit: String? = null,
        val foodNutrients: List<Nutrient> = emptyList(),
    )
    @Serializable private data class Nutrient(val nutrientId: Int = 0, val value: Double? = null)

    // Only touched from the UI's coroutines.
    private val cache = mutableMapOf<Query, List<FoodMatch>>()

    suspend fun search(query: String, branded: Boolean, limit: Int = 25): List<FoodMatch> {
        val ask = Query(query, limit, if (branded) BASIC + "Branded" else BASIC)
        cache[ask]?.let { return it }
        var r = post(ask)
        // The service answers a share of good requests with 400 or 5xx; the same request then works.
        repeat(2) { if (r.status.value == 400 || r.status.value >= 500) { delay(400); r = post(ask) } }
        if (!r.status.isSuccess()) throw ServiceException(
            when (r.status.value) {
                429 -> "USDA hourly limit reached. Add your own free key in Settings."
                403 -> "Invalid USDA key"
                else -> "USDA food database error (${r.status.value})"
            }
        )
        return r.body<Result>().foods.mapNotNull { it.match() }.also { cache[ask] = it }
    }

    /** POST, because the same search as a GET is refused about half the time. */
    private suspend fun post(ask: Query) = http.post("https://api.nal.usda.gov/fdc/v1/foods/search") {
        header("X-Api-Key", key() ?: "DEMO_KEY")
        contentType(ContentType.Application.Json)
        setBody(ask)
    }

    private fun Food.match(): FoodMatch? {
        fun n(vararg ids: Int) = ids.toList().firstNotNullOfOrNull { id -> foodNutrients.firstOrNull { it.nutrientId == id }?.value }
        // Foundation foods list energy only as Atwater factors.
        val kcal = n(1008, 2048, 2047) ?: return null
        val brand = brandName ?: brandOwner
        return FoodMatch(
            description.lowercase().replaceFirstChar { it.uppercase() },
            if (dataType == "Branded") brand ?: "Branded" else "USDA",
            Per100(kcal, n(1003) ?: 0.0, n(1005) ?: 0.0, n(1004) ?: 0.0),
            servingSize?.takeIf { servingSizeUnit?.lowercase() in setOf("g", "grm", "ml", "mlt") && it > 0 },
        )
    }

    /**
     * Swaps the AI's per-100 g numbers for USDA's where a match agrees with them. The AI is good at
     * telling what a food is; a match far off its estimate is a different food, not a better number.
     */
    suspend fun ground(meal: AiMeal): List<FoodItem> = coroutineScope {
        meal.items.map { ai ->
            async {
                val match = runCatching { search(ai.query, branded = false, limit = 10) }.getOrNull()?.let { best(ai, it) }
                FoodItem(ai.name, ai.grams, match?.per100 ?: Per100(ai.kcal, ai.protein, ai.carbs, ai.fat), match?.name.orEmpty())
            }
        }.awaitAll()
    }

    companion object {
        private val BASIC = listOf("Foundation", "SR Legacy", "Survey (FNDDS)")

        fun best(ai: AiFood, matches: List<FoodMatch>): FoodMatch? = matches.firstOrNull {
            abs(it.per100.kcal - ai.kcal) <= maxOf(12.0, ai.kcal * 0.25)
        }
    }
}
