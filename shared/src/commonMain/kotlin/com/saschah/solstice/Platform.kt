package com.saschah.solstice

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.saschah.solstice.data.AppDb
import com.saschah.solstice.data.WeightRow
import com.saschah.solstice.model.BurnRecord
import com.saschah.solstice.model.Day
import com.saschah.solstice.net.FirebaseConfig
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

enum class HealthStatus { Unavailable, NeedsUpdate, Disconnected, Connected }

/** Health Connect on Android; HealthKit can take its place on iOS. */
interface Health {
    suspend fun status(): HealthStatus
    suspend fun weights(sinceMs: Long): List<WeightRow>
    /** Active calories measured on [day], or null if nothing recorded any. */
    suspend fun activeKcal(day: Day): Double?
    /** Total-calorie records on [day], for trackers that write no active calories. */
    suspend fun totals(day: Day): List<BurnRecord>
}

/** API keys, kept out of the database and out of backups. */
interface Secrets {
    fun get(name: String): String?
    fun set(name: String, value: String?)
}

/** Everything the shared app needs from its host. */
interface Platform {
    val db: AppDb
    val health: Health
    val secrets: Secrets
    /** Null leaves cloud sync out of the app. */
    val firebase: FirebaseConfig?
    val photosDir: String
    /** Opens another app, or its store page if it isn't installed. */
    fun openApp(id: String)
    fun httpClient(config: HttpClientConfig<*>.() -> Unit): HttpClient
    /** Notifies once when the fast reaches its goal; null cancels. */
    fun scheduleFastGoal(atMs: Long?, goalHours: Int)
}

class PhotoPicker(val camera: () -> Unit, val gallery: () -> Unit)

/** Hands over an upright JPEG of at most about 1280 px. Null where the platform has no picker yet. */
@Composable expect fun rememberPhotoPicker(onPhoto: (ByteArray) -> Unit): PhotoPicker?
/** Asks for read access to weight and calories. */
@Composable expect fun rememberHealthConnector(onDone: () -> Unit): () -> Unit
/** Asks for a Google account and hands over its ID token, or a message if that failed. */
@Composable expect fun rememberGoogleSignIn(webClientId: String, onToken: (String) -> Unit, onError: (String) -> Unit): () -> Unit
/** Asks, once, whether the app may post notifications. */
@Composable expect fun rememberNotificationAsk(): () -> Unit
@Composable expect fun OnBack(enabled: Boolean, onBack: () -> Unit)
@Composable expect fun OnResume(action: () -> Unit)
/** True when the system asks for less motion. */
@Composable expect fun reduceMotion(): Boolean
expect fun decodeImage(bytes: ByteArray): ImageBitmap?
