package com.saschah.solstice.net

import com.saschah.solstice.data.AppJson
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlin.io.encoding.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A failure with a message meant for the user. */
class ServiceException(message: String) : Exception(message)

@Serializable
data class AiFood(
    val name: String,
    val grams: Double,
    @SerialName("kcal_per_100g") val kcal: Double,
    @SerialName("protein_per_100g") val protein: Double,
    @SerialName("carbs_per_100g") val carbs: Double,
    @SerialName("fat_per_100g") val fat: Double,
    @SerialName("usda_query") val query: String,
)

@Serializable
data class AiMeal(val title: String, val items: List<AiFood>)

@Serializable
data class ModelInfo(
    val id: String,
    val name: String,
    val architecture: Architecture = Architecture(),
    @SerialName("supported_parameters") val parameters: List<String> = emptyList(),
    val pricing: Pricing = Pricing(),
) {
    @Serializable data class Architecture(@SerialName("input_modalities") val inputs: List<String> = emptyList())
    @Serializable data class Pricing(val prompt: String = "0", val completion: String = "0")

    /** Rough US cents for one photo: about 1,800 tokens in and 500 out. */
    val centsPerPhoto: Double
        get() = ((pricing.prompt.toDoubleOrNull() ?: 0.0) * 1800 + (pricing.completion.toDoubleOrNull() ?: 0.0) * 500) * 100
}

class OpenRouter(private val http: HttpClient, private val key: () -> String?) {

    @Serializable private data class Models(val data: List<ModelInfo>)
    @Serializable private data class Completion(val choices: List<Choice> = emptyList(), val error: ApiError? = null)
    @Serializable private data class Choice(val message: Message)
    @Serializable private data class Message(val content: String? = null)
    @Serializable private data class ApiError(val message: String = "")

    /** Models that can look at a photo and answer in a fixed format. */
    suspend fun models(): List<ModelInfo> {
        val r = http.get("$BASE/models")
        if (!r.status.isSuccess()) throw ServiceException("Couldn't load models (${r.status.value})")
        return r.body<Models>().data
            .filter { "image" in it.architecture.inputs && "structured_outputs" in it.parameters && ":" !in it.id }
            .sortedBy { it.name.lowercase() }
    }

    /** Throws if [candidate] isn't a working key. */
    suspend fun check(candidate: String) {
        check(http.get("$BASE/key") { header("Authorization", "Bearer $candidate") })
    }

    /**
     * Breaks a meal down into foods. [previous] with [text] as a correction refines an earlier answer.
     */
    suspend fun analyze(model: String, photo: ByteArray?, text: String, previous: AiMeal? = null): AiMeal {
        val token = key() ?: throw ServiceException("Add an OpenRouter key in Settings.")
        val ask = when {
            previous != null -> "Your earlier estimate:\n${AppJson.encodeToString(previous)}\n\nThe person corrects it: $text\n\nReturn the full corrected meal."
            text.isNotBlank() -> "What I ate: $text"
            else -> "This is what I ate."
        }
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 4000)
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", SYSTEM) })
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", ask) })
                        if (photo != null) add(buildJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + Base64.encode(photo)) }
                        })
                    }
                })
            }
            putJsonObject("response_format") {
                put("type", "json_schema")
                putJsonObject("json_schema") { put("name", "meal"); put("strict", true); put("schema", SCHEMA) }
            }
            // Only providers that honour the schema.
            putJsonObject("provider") { put("require_parameters", true) }
        }
        val r = http.post("$BASE/chat/completions") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        check(r)
        val done = r.body<Completion>()
        done.error?.let { throw ServiceException("OpenRouter: ${it.message}") }
        val content = done.choices.firstOrNull()?.message?.content
            ?: throw ServiceException("Empty response. Try again or pick another model.")
        return parseMeal(content)
    }

    private suspend fun check(r: HttpResponse) {
        if (r.status.isSuccess()) return
        val detail = runCatching {
            AppJson.parseToJsonElement(r.bodyAsText()).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.contentOrNull
        }.getOrNull()
        throw ServiceException(
            when (r.status.value) {
                401 -> "Invalid OpenRouter key"
                402 -> "Out of OpenRouter credit"
                429 -> "Too many requests. Try again in a minute."
                else -> "OpenRouter: ${detail ?: "error ${r.status.value}"}"
            }
        )
    }

    companion object {
        private const val BASE = "https://openrouter.ai/api/v1"

        fun parseMeal(content: String): AiMeal {
            // Some models wrap JSON in a code fence whatever the schema says.
            val json = content.substring(content.indexOf('{').coerceAtLeast(0), (content.lastIndexOf('}') + 1).coerceAtLeast(0).let { if (it == 0) content.length else it })
            val meal = runCatching { AppJson.decodeFromString<AiMeal>(json) }.getOrNull()
                ?: throw ServiceException("Unreadable response. Try again or pick another model.")
            return meal.copy(items = meal.items.filter { it.grams > 0 && it.kcal >= 0 })
        }

        private const val SYSTEM = """You estimate what a person ate, from a photo, a description, or both.
List each distinct food or drink separately. Split a dish into components only when their amounts can be judged; otherwise keep it as one item.
Judge grams as eaten (cooked weight, without bones, peel or packaging). In photos, use plates, cutlery and hands for scale. Include cooking oil, butter, dressing and sugar when they are likely.
If the person states an amount, use it exactly.
Give nutrition per 100 g for the food as prepared. usda_query is a short, plain English search phrase for USDA FoodData Central, such as "rice, white, cooked".
Write name and title in the language the person uses, or in English for a photo alone. The title is at most four words.
If there is no food or drink, return an empty items list."""

        private val SCHEMA: JsonObject = buildJsonObject {
            fun type(t: String) = buildJsonObject { put("type", t) }
            put("type", "object")
            put("additionalProperties", false)
            putJsonArray("required") { add("title"); add("items") }
            putJsonObject("properties") {
                put("title", type("string"))
                putJsonObject("items") {
                    put("type", "array")
                    putJsonObject("items") {
                        val numbers = listOf("grams", "kcal_per_100g", "protein_per_100g", "carbs_per_100g", "fat_per_100g")
                        put("type", "object")
                        put("additionalProperties", false)
                        putJsonArray("required") { (listOf("name") + numbers + "usda_query").forEach { add(JsonPrimitive(it)) } }
                        putJsonObject("properties") {
                            put("name", type("string"))
                            numbers.forEach { put(it, type("number")) }
                            put("usda_query", type("string"))
                        }
                    }
                }
            }
        }
    }
}
