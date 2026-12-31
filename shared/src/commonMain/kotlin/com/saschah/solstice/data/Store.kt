package com.saschah.solstice.data

import com.saschah.solstice.HealthStatus
import com.saschah.solstice.Platform
import com.saschah.solstice.model.*
import com.saschah.solstice.net.Account
import com.saschah.solstice.net.Firebase
import com.saschah.solstice.net.OpenRouter
import com.saschah.solstice.net.ServiceException
import com.saschah.solstice.net.Usda
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM

const val WITHINGS = "com.withings.wiscale2"
const val KEY_OPENROUTER = "openrouter"
const val KEY_USDA = "usda"

/** The app a weigh-in or ride came from, by the name people know it. */
fun sourceName(origin: String) = when (origin) {
    WITHINGS -> "Withings"
    STRAVA -> "Strava"
    "com.fitbit.FitbitMobile" -> "Google Health"
    "com.google.android.apps.fitness" -> "Google Fit"
    "" -> "Manual"
    else -> "Health Connect"
}

data class AppState(
    val profile: Profile,
    val fasts: List<Fast>,
    val meals: List<Meal>,
    /** Weigh-ins, oldest first, from the scale if it has any. */
    val weights: List<WeighIn>,
    val weightRows: List<WeightRow>,
    val active: Map<Day, Double>,
    val exercises: List<Exercise>,
    val sets: List<SetLog>,
    val rides: List<Ride>,
) {
    val units = Units(profile.imperial)
    val trend: List<WeighIn> = trend(weights)
    /** The last weigh-in as it was, for showing. */
    val latestKg: Double get() = weights.lastOrNull()?.kg ?: currentKg
    /** The trend, which the plan and the calorie target go by. Before the first weigh-in the setup's goal still knows a weight. */
    val currentKg: Double get() = trend.lastOrNull()?.kg ?: profile.goal?.startKg ?: 75.0
    val running: Fast? get() = fasts.firstOrNull { it.endMs == null }
    val finished: List<Fast> get() = fasts.filter { it.endMs != null }

    /** The exercise that rides count for. */
    val biking: Exercise? = exercises.filter { it.icon == "bike" }.let { bikes -> bikes.firstOrNull { it.unit == "km" } ?: bikes.firstOrNull { it.unit == "min" } }

    /** All calories burned during a ride, rest included, as trackers show it. */
    fun totalKcal(r: Ride): Double? = r.kcal?.let { it + bmr(profile, currentKg, r.day.date().year) * (r.endMs - r.startMs) / 86_400_000.0 }

    /** What was done per day, typed in or ridden. */
    fun amounts(e: Exercise): Map<Day, Double> {
        val typed = sets.filter { it.exerciseId == e.id }.map { it.day to it.amount }
        val ridden = if (e.id == biking?.id) rides.map { it.day to if (e.unit == "km") it.km else (it.endMs - it.startMs) / 60_000.0 } else emptyList()
        return (typed + ridden).groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
    }

    fun mealsOn(day: Day) = meals.filter { it.day == day }
    fun budget(day: Day): DayBudget = dayBudget(
        profile, currentKg, day.date().year, day, active[day],
        mealsOn(day).sumOf { m -> m.items.sumOf { it.kcal } },
        rides.filter { it.day == day }.sumOf { it.kcal ?: 0.0 },
    )
}

/** Null [state] means still loading; a null [AppState] inside [Loaded] means setup hasn't been done. */
data class Loaded(val state: AppState?)

class Store(private val platform: Platform, private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)) {
    private val dao = platform.db.dao()
    private val http = platform.httpClient {
        install(ContentNegotiation) { json(AppJson) }
        install(HttpTimeout) { requestTimeoutMillis = 90_000; connectTimeoutMillis = 15_000; socketTimeoutMillis = 90_000 }
    }
    val openRouter = OpenRouter(http) { key(KEY_OPENROUTER) }
    val usda = Usda(http) { key(KEY_USDA) }

    private val firebase = platform.firebase?.let { Firebase(http, it, platform.secrets) }
    private val cloud = firebase?.let { CloudSync(dao, it) }
    /** Null if this build has no Firebase project. */
    val cloudClientId: String? = platform.firebase?.webClientId
    val account: StateFlow<Account?> = firebase?.account ?: MutableStateFlow(null)
    val cloudSyncedMs: Flow<Long?> = dao.syncedMs()
    val cloudError = MutableStateFlow<String?>(null)
    val cloudBusy = MutableStateFlow(false)
    private val cloudLock = Mutex()

    val healthStatus = MutableStateFlow(HealthStatus.Disconnected)
    /** Connected, but without permission to read bike rides. */
    val ridesOff = MutableStateFlow(false)
    val syncError = MutableStateFlow<String?>(null)
    val hasAiKey = MutableStateFlow(key(KEY_OPENROUTER) != null)
    private val syncing = Mutex()

    private class Logs(val meals: List<Meal>, val exercises: List<Exercise>, val sets: List<SetLog>, val rides: List<Ride>)
    private val logs: Flow<Logs> =
        combine(dao.meals(today() - 400), dao.exercises(), dao.sets(today() - 400), dao.rides(today() - 400), ::Logs)

    val loaded: StateFlow<Loaded?> = combine(
        dao.profile(), dao.fasts(), logs, dao.weights(), dao.active(today() - 400),
    ) { profile, fasts, log, weights, active ->
        Loaded(profile?.let {
            AppState(it.profile, fasts, log.meals, preferScale(weights), weights, active.associate { a -> a.day to a.kcal }, log.exercises, log.sets, log.rides)
        })
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** The newest weigh-in, also before setup is done. */
    val latestWeight: Flow<WeighIn?> = dao.weights().map { rows -> preferScale(rows).lastOrNull() }

    init {
        // Send changes once they have settled.
        if (cloud != null) scope.launch {
            loaded.collectLatest {
                delay(3000)
                if (account.value != null && cloud.pending()) syncCloud()
            }
        }
    }

    private val state get() = loaded.value?.state

    fun key(name: String): String? = platform.secrets.get(name)
    fun setKey(name: String, value: String?) {
        platform.secrets.set(name, value?.trim()?.ifEmpty { null })
        hasAiKey.value = key(KEY_OPENROUTER) != null
    }

    fun saveProfile(p: Profile) = scope.launch { dao.save(ProfileRow(profile = p)) }
    fun update(change: (Profile) -> Profile) = scope.launch { dao.profile().first()?.let { dao.save(ProfileRow(profile = change(it.profile))) } }

    /** [byHand] is true when the person set the weight themselves instead of keeping a synced one. */
    fun finishSetup(p: Profile, weightKg: Double, byHand: Boolean) = scope.launch {
        if (byHand || dao.weights().first().isEmpty()) dao.save(listOf(WeightRow("me-${Uuid.random()}", nowMs(), weightKg, "")))
        dao.save(ProfileRow(profile = p))
    }

    // Fasting ---------------------------------------------------------------

    fun startFast(goalHours: Int) = scope.launch {
        if (state?.running != null) return@launch
        dao.save(Fast(startMs = nowMs(), goalHours = goalHours))
        schedule()
    }

    /** Corrects a fast's times. An [endMs] ends it if it was still running. */
    fun saveFast(f: Fast, startMs: Long, endMs: Long?) = scope.launch {
        // Re-read, since the goal may have changed while the times were being edited.
        val current = dao.fasts().first().firstOrNull { it.id == f.id } ?: return@launch
        dao.save(current.copy(startMs = startMs, endMs = endMs))
        if (endMs == null) schedule() else if (current.endMs == null) platform.scheduleFastGoal(null, 0)
    }

    fun setFastGoal(hours: Int) = scope.launch {
        update { it.copy(fastGoalHours = hours) }.join()
        state?.running?.let { dao.save(it.copy(goalHours = hours)); schedule() }
    }

    fun deleteFast(f: Fast) = scope.launch {
        dao.deleteFast(f.id)
        if (f.endMs == null) platform.scheduleFastGoal(null, 0)
    }

    private suspend fun schedule() {
        val f = dao.fasts().first().firstOrNull { it.endMs == null } ?: return
        val at = f.startMs + f.goalHours * HOUR_MS
        platform.scheduleFastGoal(at.takeIf { it > nowMs() }, f.goalHours)
    }

    // Food ------------------------------------------------------------------

    fun saveMeal(meal: Meal, newPhoto: ByteArray?) = scope.launch {
        val name = newPhoto?.let { bytes ->
            "${Uuid.random()}.jpg".also { name ->
                withContext(Dispatchers.IO) {
                    val dir = platform.photosDir.toPath()
                    FileSystem.SYSTEM.createDirectories(dir)
                    FileSystem.SYSTEM.write(dir / name) { write(bytes) }
                }
            }
        }
        dao.save(meal.copy(photo = name ?: meal.photo))
    }

    fun deleteMeal(meal: Meal) = scope.launch {
        dao.deleteMeal(meal.id)
        meal.photo?.let { withContext(Dispatchers.IO) { FileSystem.SYSTEM.delete(platform.photosDir.toPath() / it) } }
    }

    suspend fun photo(name: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { FileSystem.SYSTEM.read(platform.photosDir.toPath() / name) { readByteArray() } }.getOrNull()
    }

    // Weight ----------------------------------------------------------------

    fun openWithings() = platform.openApp(WITHINGS)

    fun addWeight(kg: Double) = scope.launch { dao.save(listOf(WeightRow("me-${Uuid.random()}", nowMs(), kg, ""))) }
    fun deleteWeight(id: String) = scope.launch { dao.deleteWeight(id) }

    // Moves -----------------------------------------------------------------

    fun saveExercise(e: Exercise) = scope.launch { dao.save(e) }
    fun addSet(e: Exercise, amount: Double) = scope.launch {
        val now = nowMs()
        dao.save(SetLog(exerciseId = e.id, timeMs = now, day = dayOf(now), amount = amount))
    }
    fun deleteSet(s: SetLog) = scope.launch { dao.deleteSet(s.id) }

    // Health ----------------------------------------------------------------

    fun sync() = scope.launch {
        if (!syncing.tryLock()) return@launch
        try {
            val status = platform.health.status()
            healthStatus.value = status
            if (status != HealthStatus.Connected) return@launch
            val today = today()
            dao.replaceSynced(platform.health.weights((today - 730).startMs()))
            val profile = dao.profile().first()?.profile ?: Profile()
            val kg = preferScale(dao.weights().first()).lastOrNull()?.kg ?: 75.0
            val rest = bmr(profile, kg, today.date().year)
            // Recent days first, since a watch's month of records takes a while to read. The month reaches back to its start.
            syncActivity(today - 2, today, rest)
            if (monthRead != today) { syncActivity(today - 30, today, rest); monthRead = today }
            syncError.value = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            syncError.value = e.message ?: "Health data didn't load."
        } finally {
            syncing.unlock()
        }
    }

    /** The day on which the whole month was last read. */
    private var monthRead: Day? = null

    private suspend fun syncActivity(from: Day, today: Day, rest: Double) {
        suspend fun sources(start: Long, end: Long) = burnSources(platform.health.activeBurn(start, end), platform.health.totalBurn(start, end), rest)
        val found = platform.health.rides(from.startMs(), nowMs())
        ridesOff.value = found == null
        val rides = found?.let(::pickRides)?.map { r ->
            Ride(r.id, r.startMs, r.endMs, dayOf(r.startMs), r.km, burnDuring(sources(r.startMs, r.endMs), r.origin, r.startMs, r.endMs), r.origin)
        } ?: dao.rides(from).first()
        val burns = rides.map { RideBurn(it.startMs, it.endMs, it.kcal) }
        val active = (from..today).associateWith { day -> burnOutsideRides(sources(day.startMs(), (day + 1).startMs()), burns) }
        dao.replaceActivity(
            from, rides, active.mapNotNull { (day, kcal) -> kcal?.let { ActiveRow(day, it) } },
            untracked = rides.map { it.day }.filter { active[it] == null },
        )
    }

    // Cloud -----------------------------------------------------------------

    /** Runs one cloud action at a time and shows what went wrong. */
    private fun cloudAction(wait: Boolean, action: suspend (Firebase, CloudSync) -> Unit) = scope.launch {
        if (firebase == null || cloud == null) return@launch
        if (wait) cloudLock.lock() else if (!cloudLock.tryLock()) return@launch
        try {
            cloudBusy.value = true
            action(firebase, cloud)
            cloudError.value = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ServiceException) {
            cloudError.value = e.message
        } catch (e: Exception) {
            cloudError.value = "No connection"
        } finally {
            cloudBusy.value = false
            cloudLock.unlock()
        }
    }

    private suspend fun exchange(uid: String, cloud: CloudSync) {
        if (cloud.sync(uid)) if (dao.allFasts().any { it.endMs == null }) schedule() else platform.scheduleFastGoal(null, 0)
    }

    fun syncCloud() = cloudAction(wait = false) { f, c -> f.account.value?.let { exchange(it.uid, c) } }

    fun signIn(googleToken: String) = cloudAction(wait = true) { f, c -> exchange(f.signIn(googleToken).uid, c) }

    /** What is on the phone stays there. */
    fun signOut() = cloudAction(wait = true) { f, _ -> f.signOut() }

    /** Deletes the cloud copy only. Firebase asks for a fresh sign-in first, hence [googleToken]. */
    fun deleteCloud(googleToken: String) = cloudAction(wait = true) { f, _ ->
        val before = f.account.value ?: return@cloudAction
        if (f.signIn(googleToken).uid != before.uid) { f.signOut(); throw ServiceException("Different account. Nothing was deleted.") }
        f.deleteAccount()
        dao.atomically { dao.clearCloudItems(); dao.clearCloudState() }
    }

    companion object {
        /**
         * Other apps copy the scale's readings into Health Connect under their own name, so once
         * Withings has any, only Withings and hand-typed ones count.
         */
        fun preferScale(rows: List<WeightRow>): List<WeighIn> {
            val scale = rows.any { it.origin == WITHINGS }
            return rows.filter { !scale || it.origin == WITHINGS || it.origin.isEmpty() }
                .sortedBy { it.timeMs }.map { WeighIn(it.timeMs, it.kg, it.origin) }
        }
    }
}
