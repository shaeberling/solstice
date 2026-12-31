package com.saschah.solstice.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.saschah.solstice.model.Day
import com.saschah.solstice.model.FoodItem
import com.saschah.solstice.model.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

val AppJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

@Entity
data class ProfileRow(@PrimaryKey val id: Int = 1, val profile: Profile)

@Entity
data class Fast(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startMs: Long,
    val endMs: Long? = null,
    val goalHours: Int,
)

@Entity(indices = [Index("day")])
data class Meal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long,
    val day: Day,
    val title: String,
    val items: List<FoodItem>,
    /** File name in the photos folder, or null. */
    val photo: String? = null,
)

/** [origin] is empty for weights typed in here, else the package that wrote them to Health Connect. */
@Entity(indices = [Index("timeMs")])
data class WeightRow(@PrimaryKey val id: String, val timeMs: Long, val kg: Double, val origin: String)

/** Active calories outside of bike rides. */
@Entity
data class ActiveRow(@PrimaryKey val day: Day, val kcal: Double)

@Entity
data class Exercise(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String,
    /** "reps", "sec", "min" or "km". */
    val unit: String,
    val dailyGoal: Int,
    /** Only a record: pace and goals don't depend on it. */
    val createdDay: Day,
    val archived: Boolean = false,
)

@Entity(indices = [Index("day")])
data class SetLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseId: Long,
    val timeMs: Long,
    val day: Day,
    val amount: Double,
)

/** A bike ride from Health Connect. Never sent to the cloud. */
@Entity(indices = [Index("day")])
data class Ride(
    @PrimaryKey val id: String,
    val startMs: Long,
    val endMs: Long,
    val day: Day,
    val km: Double,
    /** Active calories. The day's [ActiveRow] leaves them out. */
    val kcal: Double?,
    val origin: String,
)

/** What this phone and the cloud last agreed on for one row. [id] is its id in the cloud, [localId] its id here. */
@Entity
data class CloudItem(@PrimaryKey val id: String, val kind: String, val localId: String, val data: String)

/** Which account [CloudItem] belongs to, and the time of the newest change read from it. */
@Entity
data class CloudState(
    @PrimaryKey val id: Int = 1, val uid: String, val cursor: String, val syncedMs: Long,
    /** The [CloudSync] format this phone last synced with. */
    @ColumnInfo(defaultValue = "0") val format: Int = 0,
)

class Converters {
    @TypeConverter fun items(v: List<FoodItem>): String = AppJson.encodeToString(v)
    @TypeConverter fun items(v: String): List<FoodItem> = AppJson.decodeFromString(v)
    @TypeConverter fun profile(v: Profile): String = AppJson.encodeToString(v)
    @TypeConverter fun profile(v: String): Profile = AppJson.decodeFromString(v)
}

@Dao
interface AppDao {
    @Query("SELECT * FROM ProfileRow WHERE id = 1") fun profile(): Flow<ProfileRow?>
    @Upsert suspend fun save(row: ProfileRow)

    @Query("SELECT * FROM Fast ORDER BY startMs DESC") fun fasts(): Flow<List<Fast>>
    @Upsert suspend fun save(fast: Fast): Long
    @Query("DELETE FROM Fast WHERE id = :id") suspend fun deleteFast(id: Long)

    @Query("SELECT * FROM Meal WHERE day >= :from ORDER BY timeMs DESC") fun meals(from: Day): Flow<List<Meal>>
    @Upsert suspend fun save(meal: Meal): Long
    @Query("DELETE FROM Meal WHERE id = :id") suspend fun deleteMeal(id: Long)

    @Query("SELECT * FROM WeightRow ORDER BY timeMs") fun weights(): Flow<List<WeightRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(rows: List<WeightRow>)
    @Query("DELETE FROM WeightRow WHERE id = :id") suspend fun deleteWeight(id: String)
    @Query("DELETE FROM WeightRow WHERE origin != '' AND timeMs >= :fromMs") suspend fun clearSynced(fromMs: Long)

    /** Health Connect is the truth from its oldest reading on; older rows stay, since it may only show 30 days. */
    @Transaction
    suspend fun replaceSynced(rows: List<WeightRow>) {
        if (rows.isEmpty()) return
        clearSynced(rows.minOf { it.timeMs })
        save(rows)
    }

    @Query("SELECT * FROM ActiveRow WHERE day >= :from") fun active(from: Day): Flow<List<ActiveRow>>
    @Upsert suspend fun saveActive(rows: List<ActiveRow>)
    @Query("DELETE FROM ActiveRow WHERE day IN (:days)") suspend fun deleteActive(days: List<Day>)
    @Query("SELECT * FROM Ride WHERE day >= :from ORDER BY startMs") fun rides(from: Day): Flow<List<Ride>>
    @Query("DELETE FROM Ride WHERE day >= :from") suspend fun clearRides(from: Day)
    @Upsert suspend fun saveRides(rides: List<Ride>)

    /** Rides and the activity around them change together, or a ride would count twice or not at all. */
    @Transaction
    suspend fun replaceActivity(from: Day, rides: List<Ride>, active: List<ActiveRow>, untracked: List<Day>) {
        clearRides(from)
        saveRides(rides)
        deleteActive(untracked)
        saveActive(active)
    }

    @Query("SELECT * FROM Exercise WHERE archived = 0 ORDER BY id") fun exercises(): Flow<List<Exercise>>
    @Upsert suspend fun save(exercise: Exercise): Long
    @Query("SELECT * FROM SetLog WHERE day >= :from ORDER BY timeMs") fun sets(from: Day): Flow<List<SetLog>>
    @Insert suspend fun save(set: SetLog): Long
    @Query("DELETE FROM SetLog WHERE id = :id") suspend fun deleteSet(id: Long)

    // For the cloud: everything, without watching it.
    @Transaction suspend fun atomically(block: suspend () -> Unit) { block() }
    @Query("SELECT * FROM ProfileRow WHERE id = 1") suspend fun profileRow(): ProfileRow?
    @Query("SELECT * FROM Fast") suspend fun allFasts(): List<Fast>
    @Query("SELECT * FROM Meal") suspend fun allMeals(): List<Meal>
    @Query("SELECT * FROM WeightRow WHERE origin = ''") suspend fun typedWeights(): List<WeightRow>
    @Query("SELECT * FROM Exercise") suspend fun allExercises(): List<Exercise>
    @Query("SELECT * FROM SetLog") suspend fun allSets(): List<SetLog>
    @Upsert suspend fun saveSet(set: SetLog): Long
    @Query("SELECT * FROM CloudItem") suspend fun cloudItems(): List<CloudItem>
    @Upsert suspend fun saveCloudItems(items: List<CloudItem>)
    @Query("DELETE FROM CloudItem WHERE id = :id") suspend fun deleteCloudItem(id: String)
    @Query("DELETE FROM CloudItem") suspend fun clearCloudItems()
    @Query("SELECT * FROM CloudState WHERE id = 1") suspend fun cloudState(): CloudState?
    @Query("SELECT syncedMs FROM CloudState WHERE id = 1") fun syncedMs(): Flow<Long?>
    @Upsert suspend fun save(state: CloudState)
    @Query("DELETE FROM CloudState") suspend fun clearCloudState()
}

@Database(
    entities = [ProfileRow::class, Fast::class, Meal::class, WeightRow::class, ActiveRow::class, Exercise::class, SetLog::class, Ride::class, CloudItem::class, CloudState::class],
    version = 4,
    autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4)],
)
@TypeConverters(Converters::class)
@ConstructedBy(AppDbConstructor::class)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
}

@Suppress("KotlinNoActualForExpect")
expect object AppDbConstructor : RoomDatabaseConstructor<AppDb> {
    override fun initialize(): AppDb
}

fun RoomDatabase.Builder<AppDb>.open(): AppDb =
    setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
