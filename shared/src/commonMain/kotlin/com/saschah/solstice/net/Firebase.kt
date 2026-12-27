package com.saschah.solstice.net

import com.saschah.solstice.Secrets
import com.saschah.solstice.data.AppJson
import com.saschah.solstice.model.nowMs
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** Which Firebase project to use. The addresses only change for the local emulators. */
data class FirebaseConfig(
    val projectId: String,
    val apiKey: String,
    /** The OAuth web client that Google sign-in issues tokens for. */
    val webClientId: String,
    val auth: String = "https://identitytoolkit.googleapis.com/v1",
    val tokens: String = "https://securetoken.googleapis.com/v1",
    val firestore: String = "https://firestore.googleapis.com/v1",
)

@Serializable data class Account(val uid: String, val email: String, val refresh: String)

/** One synced thing. Empty [data] means it was deleted. */
data class CloudDoc(val id: String, val kind: String, val data: String, val format: Int, val at: String = "")

interface Cloud {
    /** Everything written at or after [since], oldest first; all of it if [since] is empty. */
    suspend fun changes(since: String): List<CloudDoc>
    suspend fun write(docs: List<CloudDoc>)
}

/** Firebase Auth and Firestore over their REST APIs, so that every platform shares this code. */
class Firebase(private val http: HttpClient, val config: FirebaseConfig, private val secrets: Secrets) : Cloud {

    @Serializable private data class SignedIn(val localId: String, val email: String = "", val idToken: String, val refreshToken: String, val expiresIn: String = "3600")
    @Serializable private data class Refreshed(
        @SerialName("id_token") val idToken: String, @SerialName("refresh_token") val refreshToken: String, @SerialName("expires_in") val expiresIn: String = "3600",
    )

    private val current = MutableStateFlow(secrets.get(SECRET)?.let { runCatching { AppJson.decodeFromString<Account>(it) }.getOrNull() })
    val account: StateFlow<Account?> = current

    private var idToken: String? = null
    private var expiresMs = 0L

    private val root = "projects/${config.projectId}/databases/(default)/documents"
    private fun user() = "$root/users/${current.value?.uid ?: throw ServiceException(SIGN_IN)}"

    // Account ---------------------------------------------------------------

    suspend fun signIn(googleToken: String): Account {
        val r = send("${config.auth}/accounts:signInWithIdp", buildJsonObject {
            put("postBody", "id_token=${googleToken.encodeURLParameter()}&providerId=google.com")
            put("requestUri", "http://localhost")
            put("returnSecureToken", true)
        }, authorized = false)
        val s = r.body<SignedIn>()
        return Account(s.localId, s.email, s.refreshToken).also { keep(it, s.idToken, s.expiresIn) }
    }

    fun signOut() {
        secrets.set(SECRET, null)
        current.value = null; idToken = null
    }

    /** Deletes everything in the cloud and the account itself, then signs out. Needs a recent sign-in. */
    suspend fun deleteAccount() {
        while (true) {
            val names = query { putJsonObject("select") { putJsonArray("fields") { addJsonObject { put("fieldPath", "__name__") } } }; put("limit", BATCH) }
                .map { it["name"]!!.jsonPrimitive.content }
            if (names.isEmpty()) break
            commit(names.map { buildJsonObject { put("delete", it) } })
        }
        send("${config.auth}/accounts:delete", buildJsonObject { put("idToken", token()) }, authorized = false)
        signOut()
    }

    private fun keep(a: Account, token: String, expiresIn: String) {
        secrets.set(SECRET, AppJson.encodeToString(a))
        idToken = token
        expiresMs = nowMs() + ((expiresIn.toLongOrNull() ?: 3600) - 120) * 1000
        current.value = a
    }

    private suspend fun token(): String {
        idToken?.takeIf { nowMs() < expiresMs }?.let { return it }
        val a = current.value ?: throw ServiceException(SIGN_IN)
        val r = http.submitForm("${config.tokens}/token", parameters {
            append("grant_type", "refresh_token"); append("refresh_token", a.refresh)
        }) { header("X-Goog-Api-Key", config.apiKey) }
        if (!r.status.isSuccess()) {
            val why = r.reason()
            // The account is gone or access was withdrawn: only a new sign-in helps.
            if (GONE.any { it in why }) { signOut(); throw ServiceException(SIGN_IN) }
            throw ServiceException("Sync failed (${r.status.value})")
        }
        val n = r.body<Refreshed>()
        keep(a.copy(refresh = n.refreshToken), n.idToken, n.expiresIn)
        return n.idToken
    }

    // Data ------------------------------------------------------------------

    override suspend fun changes(since: String): List<CloudDoc> {
        val found = LinkedHashMap<String, CloudDoc>()
        var from = since
        while (true) {
            val page = query {
                if (from.isNotEmpty()) putJsonObject("where") {
                    putJsonObject("fieldFilter") {
                        putJsonObject("field") { put("fieldPath", "at") }
                        put("op", "GREATER_THAN_OR_EQUAL")
                        putJsonObject("value") { put("timestampValue", from) }
                    }
                }
                putJsonArray("orderBy") { addJsonObject { putJsonObject("field") { put("fieldPath", "at") } } }
                put("limit", PAGE)
            }.map { d ->
                val f = d["fields"]!!.jsonObject
                fun text(name: String, type: String = "stringValue") = f[name]?.jsonObject?.get(type)?.jsonPrimitive?.content.orEmpty()
                CloudDoc(d["name"]!!.jsonPrimitive.content.substringAfterLast('/'), text("kind"), text("data"), text("format", "integerValue").toIntOrNull() ?: 1, text("at", "timestampValue"))
            }
            page.forEach { found[it.id] = it }
            // One write shares one time and is smaller than a page, so a full page always moves on.
            if (page.size < PAGE) return found.values.toList()
            from = page.last().at
        }
    }

    override suspend fun write(docs: List<CloudDoc>) {
        val user = user()
        docs.chunked(BATCH).forEach { part ->
            commit(part.map { d ->
                buildJsonObject {
                    putJsonObject("update") {
                        put("name", "$user/items/${d.id}")
                        putJsonObject("fields") {
                            putJsonObject("kind") { put("stringValue", d.kind) }
                            putJsonObject("data") { put("stringValue", d.data) }
                            putJsonObject("format") { put("integerValue", "${d.format}") }
                        }
                    }
                    putJsonArray("updateTransforms") { addJsonObject { put("fieldPath", "at"); put("setToServerValue", "REQUEST_TIME") } }
                }
            })
        }
    }

    private suspend fun commit(writes: List<JsonObject>) {
        send("${config.firestore}/$root:commit", buildJsonObject { put("writes", JsonArray(writes)) })
    }

    private suspend fun query(build: JsonObjectBuilder.() -> Unit): List<JsonObject> {
        val r = send("${config.firestore}/${user()}:runQuery", buildJsonObject {
            putJsonObject("structuredQuery") {
                putJsonArray("from") { addJsonObject { put("collectionId", "items") } }
                build()
            }
        })
        return r.body<JsonArray>().mapNotNull { it.jsonObject["document"]?.jsonObject }
    }

    private suspend fun send(url: String, body: JsonObject, authorized: Boolean = true): HttpResponse {
        val bearer = if (authorized) token() else null
        val r = http.post(url) {
            if (bearer != null) header("Authorization", "Bearer $bearer") else header("X-Goog-Api-Key", config.apiKey)
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        if (r.status.isSuccess()) return r
        if (r.status.value == 401) idToken = null
        throw ServiceException(
            when (r.status.value) {
                429 -> "Daily sync limit reached. Try again tomorrow."
                else -> if (authorized) "Sync failed (${r.status.value})" else "Sign-in failed (${r.status.value})"
            }
        )
    }

    private suspend fun HttpResponse.reason() = runCatching { bodyAsText() }.getOrDefault("")

    private companion object {
        const val SECRET = "firebase"
        const val SIGN_IN = "Sign in again to sync"
        const val PAGE = 1000
        /** Firestore takes at most 500 writes at once. */
        const val BATCH = 400
        val GONE = listOf("TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN")
    }
}
