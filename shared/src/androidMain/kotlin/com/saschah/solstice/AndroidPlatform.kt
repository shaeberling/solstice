package com.saschah.solstice

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.room.Room
import com.saschah.solstice.data.AppDb
import com.saschah.solstice.data.WeightRow
import com.saschah.solstice.data.open
import com.saschah.solstice.model.BurnRecord
import com.saschah.solstice.model.RideRecord
import com.saschah.solstice.net.FirebaseConfig
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.security.KeyStore
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.reflect.KClass

/** [demo] keeps its data in a separate, throwaway database. */
class AndroidPlatform(private val context: Context, demo: Boolean = false, override val firebase: FirebaseConfig? = null) : Platform {
    override val db: AppDb = (
        if (demo) Room.inMemoryDatabaseBuilder<AppDb>(context) else Room.databaseBuilder<AppDb>(context, "solstice.db")
    ).open()
    override val health: Health = HealthConnect(context)
    override val secrets: Secrets = KeystoreSecrets(context)
    override val photosDir: String = File(context.filesDir, "photos").path
    override fun openApp(id: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(id) ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id"))
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { }
    }
    override fun httpClient(config: HttpClientConfig<*>.() -> Unit) = HttpClient(OkHttp) { config() }
    override fun scheduleFastGoal(atMs: Long?, goalHours: Int) = FastGoalWorker.schedule(context, atMs, goalHours)
}

class HealthConnect(private val context: Context) : Health {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    override suspend fun status(): HealthStatus = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE ->
            // Any grant is worth syncing: weight alone or calories alone still helps.
            if (client.permissionController.getGrantedPermissions().any { it in REQUIRED }) HealthStatus.Connected
            else HealthStatus.Disconnected
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthStatus.NeedsUpdate
        else -> HealthStatus.Unavailable
    }

    private suspend fun granted(vararg p: String) = client.permissionController.getGrantedPermissions().containsAll(p.toList())

    private suspend fun <T : Record> readAll(type: KClass<T>, from: Long, to: Long, origins: Set<DataOrigin> = emptySet()): List<T> = buildList {
        var token: String? = null
        do {
            val r = client.readRecords(
                ReadRecordsRequest(type, TimeRangeFilter.between(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to)), origins, pageToken = token)
            )
            addAll(r.records)
            token = r.pageToken
        } while (!token.isNullOrEmpty())
    }

    override suspend fun weights(sinceMs: Long): List<WeightRow> {
        if (!granted(WEIGHT)) return emptyList()
        return readAll(WeightRecord::class, sinceMs, System.currentTimeMillis()).map {
            WeightRow(it.metadata.id, it.time.toEpochMilli(), it.weight.inKilograms, it.metadata.dataOrigin.packageName)
        }
    }

    override suspend fun activeBurn(fromMs: Long, toMs: Long): List<BurnRecord> {
        if (!granted(ACTIVE)) return emptyList()
        return readAll(ActiveCaloriesBurnedRecord::class, fromMs, toMs).map {
            BurnRecord(it.metadata.dataOrigin.packageName, it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.energy.inKilocalories)
        }
    }

    /** Records, not the aggregate: Health Connect pads that with a resting burn of its own guess. */
    override suspend fun totalBurn(fromMs: Long, toMs: Long): List<BurnRecord> {
        if (!granted(TOTAL)) return emptyList()
        return readAll(TotalCaloriesBurnedRecord::class, fromMs, toMs).map {
            BurnRecord(it.metadata.dataOrigin.packageName, it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.energy.inKilocalories)
        }
    }

    override suspend fun rides(fromMs: Long, toMs: Long): List<RideRecord>? {
        if (!granted(EXERCISE, DISTANCE)) return null
        return readAll(ExerciseSessionRecord::class, fromMs, toMs).filter { it.exerciseType in BIKING }.map {
            // Only distance from the app that recorded the ride: others may have counted steps meanwhile. Records again,
            // since the aggregate leaves out apps that aren't in Health Connect's priority list.
            val from = it.startTime.toEpochMilli()
            val to = it.endTime.toEpochMilli()
            val km = readAll(DistanceRecord::class, from, to, setOf(it.metadata.dataOrigin)).sumOf { d ->
                val start = d.startTime.toEpochMilli()
                val end = d.endTime.toEpochMilli()
                d.distance.inKilometers * (minOf(end, to) - maxOf(start, from)).coerceAtLeast(0) / (end - start)
            }
            RideRecord(it.metadata.id, it.metadata.dataOrigin.packageName, from, to, km)
        }
    }

    companion object {
        private val WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)
        private val ACTIVE = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
        private val TOTAL = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
        private val EXERCISE = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
        private val DISTANCE = HealthPermission.getReadPermission(DistanceRecord::class)
        private val BIKING = setOf(ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY)
        val REQUIRED = setOf(WEIGHT, ACTIVE, TOTAL, EXERCISE, DISTANCE)

        /** Plus readings older than 30 days, where the phone's Health Connect can grant that. */
        fun toRequest(context: Context): Set<String> {
            val history = HealthConnectClient.getOrCreate(context).features
                .getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)
            return if (history == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE)
                REQUIRED + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY else REQUIRED
        }
    }
}

/** API keys encrypted with a key that never leaves the phone's Keystore. */
class KeystoreSecrets(context: Context) : Secrets {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }

    override fun get(name: String): String? = runCatching {
        val raw = Base64.decode(prefs.getString(name, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12)) }
        String(cipher.doFinal(raw, 12, raw.size - 12))
    }.getOrNull()

    override fun set(name: String, value: String?) = prefs.edit {
        if (value == null) remove(name) else {
            val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
            putString(name, Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP))
        }
    }

    private companion object { const val ALIAS = "solstice"; const val MODE = "AES/GCM/NoPadding" }
}
