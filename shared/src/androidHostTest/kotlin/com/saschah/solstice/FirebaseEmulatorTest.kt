package com.saschah.solstice

import com.saschah.solstice.data.AppJson
import com.saschah.solstice.net.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.*
import kotlinx.coroutines.runBlocking

/** Runs only inside `firebase emulators:exec`; see AGENTS.md. */
class FirebaseEmulatorTest {
    private val running = System.getenv("FIRESTORE_EMULATOR_HOST") != null
    private val http = HttpClient(OkHttp) { install(ContentNegotiation) { json(AppJson) } }
    private val auth = "http://127.0.0.1:9099"
    private val config = FirebaseConfig(
        System.getenv("GCLOUD_PROJECT") ?: "demo", "key", "web",
        "$auth/identitytoolkit.googleapis.com/v1", "$auth/securetoken.googleapis.com/v1", "http://127.0.0.1:8080/v1",
    )
    private class Memory : Secrets {
        val values = mutableMapOf<String, String>()
        override fun get(name: String) = values[name]
        override fun set(name: String, value: String?) { if (value == null) values.remove(name) else values[name] = value }
    }
    /** The auth emulator takes plain JSON for a Google token. */
    private fun google(name: String) = """{"sub":"$name","email":"$name@example.com","email_verified":true}"""

    @Test fun signsInSyncsAndDeletes() = runBlocking {
        if (!running) { println("skipped: no emulator"); return@runBlocking }
        val secrets = Memory()
        val ann = Firebase(http, config, secrets)
        assertEquals("ann@example.com", ann.signIn(google("ann")).email)
        ann.write((1..1100).map { CloudDoc("d$it", "fast", "{\"n\":$it}", 1) })
        val all = ann.changes("")
        assertEquals(1100, all.size); assertEquals("{\"n\":7}", all.first { it.id == "d7" }.data)
        ann.write(listOf(CloudDoc("d7", "fast", "", 1)))
        assertEquals("", ann.changes(all.last().at).last().data)

        // The rules keep an older app from overwriting a newer one's item.
        ann.write(listOf(CloudDoc("d8", "fast", "new", 2)))
        assertEquals(2, ann.changes(all.last().at).last().format)
        assertContains(assertFailsWith<ServiceException> { ann.write(listOf(CloudDoc("d8", "fast", "old", 1))) }.message!!, "403")

        // The app restarts with only the stored refresh token.
        val again = Firebase(http, config, secrets)
        assertTrue(again.changes(all.last().at).isNotEmpty())

        // Someone else sees nothing of it, even when asking for Ann's data by name.
        val bob = Firebase(http, config, Memory().also { it.set("firebase", null) })
        val bobAccount = bob.signIn(google("bob"))
        assertTrue(bob.changes("").isEmpty())
        val fake = Memory().also { it.set("firebase", AppJson.encodeToString(bobAccount.copy(uid = ann.account.value!!.uid))) }
        val thief = Firebase(http, config, fake)
        assertContains(assertFailsWith<ServiceException> { thief.changes("") }.message!!, "403")
        assertContains(assertFailsWith<ServiceException> { thief.write(listOf(CloudDoc("x", "fast", "{}", 1))) }.message!!, "403")

        ann.deleteAccount()
        assertNull(ann.account.value); assertNull(secrets.get("firebase"))
        assertFailsWith<ServiceException> { Firebase(http, config, secrets).changes("") }
        assertTrue(Firebase(http, config, Memory()).also { it.signIn(google("ann")) }.changes("").isEmpty())
    }
}
