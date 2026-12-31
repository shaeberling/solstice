package com.saschah.solstice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ComposeUIViewController
import androidx.room.Room
import com.saschah.solstice.data.AppDb
import com.saschah.solstice.data.Store
import com.saschah.solstice.data.WeightRow
import com.saschah.solstice.data.open
import com.saschah.solstice.model.BurnRecord
import com.saschah.solstice.ui.App
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin
import org.jetbrains.skia.Image
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

// Compiles and runs the shared app. Still to do before iOS ships: HealthKit, the photo picker,
// Google sign-in, Keychain (keys last only until the app closes) and the fasting notification.

private class IosPlatform : Platform {
    private val documents = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String
    override val db: AppDb = Room.databaseBuilder<AppDb>("$documents/solstice.db").open()
    override val photosDir = "$documents/photos"
    override val firebase = null
    override fun openApp(id: String) = Unit
    override val health = object : Health {
        override suspend fun status() = HealthStatus.Unavailable
        override suspend fun weights(sinceMs: Long) = emptyList<WeightRow>()
        override suspend fun activeBurn(fromMs: Long, toMs: Long) = emptyList<BurnRecord>()
        override suspend fun totalBurn(fromMs: Long, toMs: Long) = emptyList<BurnRecord>()
        override suspend fun rides(fromMs: Long, toMs: Long) = null
    }
    override val secrets = object : Secrets {
        private val values = mutableMapOf<String, String>()
        override fun get(name: String) = values[name]
        override fun set(name: String, value: String?) { if (value == null) values.remove(name) else values[name] = value }
    }
    override fun httpClient(config: HttpClientConfig<*>.() -> Unit) = HttpClient(Darwin) { config() }
    override fun scheduleFastGoal(atMs: Long?, goalHours: Int) = Unit
}

private val store by lazy { Store(IosPlatform()) }

fun MainViewController() = ComposeUIViewController { App(store) }

@Composable actual fun rememberPhotoPicker(onPhoto: (ByteArray) -> Unit): PhotoPicker? = null
@Composable actual fun rememberHealthConnector(onDone: () -> Unit): () -> Unit = onDone
@Composable actual fun rememberGoogleSignIn(webClientId: String, onToken: (String) -> Unit, onError: (String) -> Unit): () -> Unit = {}
@Composable actual fun rememberNotificationAsk(): () -> Unit = {}
@Composable actual fun OnBack(enabled: Boolean, onBack: () -> Unit) = Unit
@Composable actual fun OnResume(action: () -> Unit) = LaunchedEffect(Unit) { action() }
@Composable actual fun reduceMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()
actual fun decodeImage(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
