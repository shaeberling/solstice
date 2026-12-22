package com.saschah.solstice

import com.saschah.solstice.data.AppJson
import com.saschah.solstice.net.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.*
import io.ktor.http.content.TextContent
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*

class NetTest {
    private val jsonHeader = headersOf(HttpHeaders.ContentType, "application/json")
    private fun client(handler: MockRequestHandler) = HttpClient(MockEngine(handler)) { install(ContentNegotiation) { json(AppJson) } }
    private val rice = AiFood("Reis", 200.0, 130.0, 2.7, 28.0, 0.3, "rice, white, cooked")

    @Test fun sendsPhotoAndSchemaAndReadsTheMeal() = runTest {
        var sent: JsonObject? = null
        val http = client { req ->
            assertEquals("Bearer k", req.headers["Authorization"])
            sent = Json.parseToJsonElement((req.body as TextContent).text).jsonObject
            val answer = "```json\n" + AppJson.encodeToString(AiMeal("Bowl", listOf(rice, rice.copy(grams = 0.0)))) + "\n```"
            respond(buildJsonObject {
                putJsonArray("choices") { add(buildJsonObject { putJsonObject("message") { put("content", answer) } }) }
            }.toString(), headers = jsonHeader)
        }
        val meal = OpenRouter(http) { "k" }.analyze("m", byteArrayOf(1, 2, 3), "")
        assertEquals("Bowl", meal.title); assertEquals(1, meal.items.size)
        val content = sent!!["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray
        assertEquals("data:image/jpeg;base64,AQID", content[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)
        assertEquals("json_schema", sent["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun explainsFailures() = runTest {
        val broke = OpenRouter(client { respond("""{"error":{"message":"x"}}""", HttpStatusCode.PaymentRequired, jsonHeader) }) { "k" }
        assertContains(assertFailsWith<ServiceException> { broke.analyze("m", null, "egg") }.message!!, "credit")
        val noKey = OpenRouter(client { error("must not be called") }) { null }
        assertContains(assertFailsWith<ServiceException> { noKey.analyze("m", null, "egg") }.message!!, "Settings")
        assertFailsWith<ServiceException> { OpenRouter.parseMeal("sorry, no") }
    }

    @Test fun usdaReplacesOnlyAgreeingNumbers() = runTest {
        val body = """{"foods":[
          {"description":"RICE, DRY","dataType":"SR Legacy","foodNutrients":[{"nutrientId":1008,"value":360}]},
          {"description":"RICE, COOKED","dataType":"Foundation","foodNutrients":[{"nutrientId":2047,"value":128},{"nutrientId":1003,"value":2.5}]}]}"""
        val usda = Usda(client { respond(body, headers = jsonHeader) }) { null }
        val items = usda.ground(AiMeal("", listOf(rice, rice.copy(name = "Oil", kcal = 880.0))))
        assertEquals("Rice, cooked", items[0].reference); assertEquals(256.0, items[0].kcal)
        assertEquals("", items[1].reference); assertEquals(880.0, items[1].per100.kcal)
    }

    @Test fun usdaIsAskedAgainAfterItsRandomErrorsAndThenRemembered() = runTest {
        var calls = 0
        val usda = Usda(client { if (++calls == 1) respond("", HttpStatusCode.BadRequest) else respond("""{"foods":[]}""", headers = jsonHeader) }) { null }
        assertEquals(0, usda.search("egg", true).size); usda.search("egg", true)
        assertEquals(2, calls)
    }

    @Test fun usdaDownStillGivesTheEstimate() = runTest {
        val usda = Usda(client { respond("", HttpStatusCode.TooManyRequests) }) { null }
        assertEquals(260.0, usda.ground(AiMeal("", listOf(rice))).single().kcal, 0.01)
    }
}
