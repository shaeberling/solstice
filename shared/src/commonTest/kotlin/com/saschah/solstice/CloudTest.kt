package com.saschah.solstice

import com.saschah.solstice.data.*
import com.saschah.solstice.model.*
import com.saschah.solstice.net.*
import kotlin.test.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest

/** Just the parts of the database that sync uses, in memory. */
class FakeDao : AppDao {
    var profile: ProfileRow? = null
    val fasts = linkedMapOf<Long, Fast>(); val meals = linkedMapOf<Long, Meal>(); val weights = linkedMapOf<String, WeightRow>()
    val exercises = linkedMapOf<Long, Exercise>(); val sets = linkedMapOf<Long, SetLog>()
    val items = linkedMapOf<String, CloudItem>(); var state: CloudState? = null
    /** Phones number their rows differently. */
    var next = 1L
    private fun id(old: Long) = if (old == 0L) next++ else old

    override fun profile(): Flow<ProfileRow?> = emptyFlow()
    override fun fasts(): Flow<List<Fast>> = emptyFlow()
    override fun meals(from: Day): Flow<List<Meal>> = emptyFlow()
    override fun weights(): Flow<List<WeightRow>> = emptyFlow()
    override fun active(from: Day): Flow<List<ActiveRow>> = emptyFlow()
    override fun exercises(): Flow<List<Exercise>> = emptyFlow()
    override fun sets(from: Day): Flow<List<SetLog>> = emptyFlow()
    override fun syncedMs(): Flow<Long?> = emptyFlow()
    override suspend fun clearSynced(fromMs: Long) = Unit
    override suspend fun saveActive(rows: List<ActiveRow>) = Unit
    override suspend fun deleteActive(days: List<Day>) = Unit
    override fun rides(from: Day): Flow<List<Ride>> = emptyFlow()
    override suspend fun clearRides(from: Day) = Unit
    override suspend fun saveRides(rides: List<Ride>) = Unit

    override suspend fun save(row: ProfileRow) { profile = row }
    override suspend fun save(fast: Fast): Long { val i = id(fast.id); fasts[i] = fast.copy(id = i); return i }
    override suspend fun deleteFast(id: Long) { fasts -= id }
    override suspend fun save(meal: Meal): Long { val i = id(meal.id); meals[i] = meal.copy(id = i); return i }
    override suspend fun deleteMeal(id: Long) { meals -= id }
    override suspend fun save(rows: List<WeightRow>) { rows.forEach { weights[it.id] = it } }
    override suspend fun deleteWeight(id: String) { weights -= id }
    override suspend fun save(exercise: Exercise): Long { val i = id(exercise.id); exercises[i] = exercise.copy(id = i); return i }
    override suspend fun save(set: SetLog): Long = saveSet(set)
    override suspend fun saveSet(set: SetLog): Long { val i = id(set.id); sets[i] = set.copy(id = i); return i }
    override suspend fun deleteSet(id: Long) { sets -= id }

    override suspend fun profileRow() = profile
    override suspend fun allFasts() = fasts.values.toList()
    override suspend fun allMeals() = meals.values.toList()
    override suspend fun typedWeights() = weights.values.filter { it.origin.isEmpty() }
    override suspend fun allExercises() = exercises.values.toList()
    override suspend fun allSets() = sets.values.toList()
    override suspend fun cloudItems() = items.values.toList()
    override suspend fun saveCloudItems(items: List<CloudItem>) { items.forEach { this.items[it.id] = it } }
    override suspend fun deleteCloudItem(id: String) { items -= id }
    override suspend fun clearCloudItems() { items.clear() }
    override suspend fun cloudState() = state
    override suspend fun save(state: CloudState) { this.state = state }
    override suspend fun clearCloudState() { state = null }
}

class FakeCloud : Cloud {
    val docs = linkedMapOf<String, CloudDoc>()
    var writes = 0
    /** The write arrives but the answer doesn't. */
    var loseAnswer = false
    private var clock = 100
    override suspend fun changes(since: String) = docs.values.filter { it.at >= since }.sortedBy { it.at }
    override suspend fun write(docs: List<CloudDoc>) {
        writes += docs.size; clock++
        docs.forEach { this.docs[it.id] = it.copy(at = "$clock") }
        if (loseAnswer) { loseAnswer = false; error("connection lost") }
    }
}

private const val NEXT = CloudSync.FORMAT + 1

class CloudTest {
    private val cloud = FakeCloud()
    private val a = FakeDao()
    private val b = FakeDao().apply { next = 50 }
    private suspend fun FakeDao.sync(uid: String = "u") = CloudSync(this, cloud).sync(uid)
    private val egg = FoodItem("Egg", 60.0, Per100(150.0, 12.0, 1.0, 10.0))

    private suspend fun fill(d: FakeDao) {
        d.save(ProfileRow(profile = Profile(heightCm = 181.0)))
        d.save(Fast(startMs = 1000, goalHours = 16))
        d.save(Meal(timeMs = 5, day = 1, title = "Eggs", items = listOf(egg), photo = "p.jpg"))
        d.save(listOf(WeightRow("me-1", 7, 80.0, ""), WeightRow("hc", 8, 82.5, WITHINGS)))
        val e = d.save(Exercise(name = "Squats", icon = "squat", unit = "reps", dailyGoal = 50, createdDay = 1))
        d.save(SetLog(exerciseId = e, timeMs = 9, day = 1, amount = 12.5))
    }

    @Test fun aNewPhoneGetsEverythingButHealthDataAndPhotos() = runTest {
        fill(a); a.sync()
        assertTrue(b.sync())
        assertEquals(181.0, b.profile!!.profile.heightCm)
        assertEquals(1000, b.fasts.values.single().startMs)
        assertEquals(listOf(egg), b.meals.values.single().items); assertNull(b.meals.values.single().photo)
        assertEquals(80.0, b.weights.values.single().kg)
        assertEquals(b.exercises.keys.single(), b.sets.values.single().exerciseId)
        assertTrue(cloud.docs.values.none { "p.jpg" in it.data || "82.5" in it.data })
        val writes = cloud.writes
        a.sync(); b.sync(); a.sync()
        assertEquals(writes, cloud.writes)
        assertFalse(CloudSync(a, cloud).pending())
    }

    @Test fun editsAndDeletionsTravelBothWays() = runTest {
        fill(a); a.sync(); b.sync()
        val f = b.fasts.values.single(); b.save(f.copy(endMs = 2000))
        b.deleteSet(b.sets.keys.single())
        assertTrue(CloudSync(b, cloud).pending())
        b.sync(); assertTrue(a.sync())
        assertEquals(2000, a.fasts.values.single().endMs); assertTrue(a.sets.isEmpty())
        // A change from elsewhere keeps the photo that only this phone has.
        val m = b.meals.values.single(); b.save(m.copy(title = "Two eggs")); b.sync(); a.sync()
        assertEquals("Two eggs", a.meals.values.single().title); assertEquals("p.jpg", a.meals.values.single().photo)
    }

    @Test fun conflictsEndTheSameOnBothPhones() = runTest {
        fill(a); a.sync(); b.sync()
        a.save(a.fasts.values.single().copy(startMs = 1111)); b.save(b.fasts.values.single().copy(startMs = 2222))
        a.sync(); b.sync(); a.sync()
        assertEquals(2222, a.fasts.values.single().startMs); assertEquals(2222, b.fasts.values.single().startMs)
        // Deleted there, edited here: the edit survives.
        a.deleteMeal(a.meals.keys.single()); b.save(b.meals.values.single().copy(title = "Kept"))
        a.sync(); b.sync(); a.sync()
        assertEquals("Kept", a.meals.values.single().title); assertEquals("Kept", b.meals.values.single().title)
    }

    @Test fun nothingIsDoubled() = runTest {
        fill(a)
        cloud.loseAnswer = true
        assertFails { a.sync() }
        a.sync(); a.sync()
        assertEquals(6, cloud.docs.size); assertEquals(1, a.fasts.size); assertEquals(1, a.sets.size)
        // The same data already on another phone, for example from a backup.
        fill(b); b.sync()
        assertEquals(1, b.meals.size); assertEquals(6, cloud.docs.size)
    }

    @Test fun anOlderAppStopsAndCatchesUpOnceUpdated() = runTest {
        fill(a); a.sync(); b.sync()
        val before = b.state
        // The first phone is updated and stores something the second can't read yet.
        val fast = cloud.docs.values.first { it.kind == "fast" }
        val newer = fast.data.dropLast(1).replace("1000", "3000") + ",\"note\":\"x\"}"
        cloud.write(listOf(fast.copy(data = newer, format = NEXT)))
        b.deleteMeal(b.meals.keys.single())
        val writes = cloud.writes
        assertContains(assertFailsWith<ServiceException> { b.sync() }.message!!, "Update")
        assertEquals(writes, cloud.writes); assertEquals(1000, b.fasts.values.single().startMs); assertEquals(before, b.state)
        // After its own update it takes the new content, sends its own change and overwrites nothing.
        CloudSync(b, cloud, format = NEXT).sync("u")
        assertEquals(3000, b.fasts.values.single().startMs); assertEquals(newer, cloud.docs[fast.id]!!.data)
        assertEquals(writes + 1, cloud.writes); assertEquals("", cloud.docs.values.first { it.kind == "meal" }.data)
    }

    @Test fun anUpdatedAppReadsWhatItSkippedBefore() = runTest {
        fill(a); a.sync()
        b.state = CloudState(uid = "u", cursor = "999", syncedMs = 1, format = CloudSync.FORMAT)
        b.sync(); assertTrue(b.fasts.isEmpty())
        CloudSync(b, cloud, format = NEXT).sync("u")
        assertEquals(1, b.fasts.size); assertEquals(1, b.sets.size); assertEquals(NEXT, b.state!!.format)
    }

    @Test fun wholeAmountsFromFormat1StillCount() = runTest {
        a.save(Exercise(name = "Squats", icon = "squat", unit = "reps", dailyGoal = 50, createdDay = 1)).let { a.save(SetLog(exerciseId = it, timeMs = 9, day = 1, amount = 10.0)) }
        a.sync()
        val set = cloud.docs.values.first { it.kind == "set" }
        val old = set.data.replace("10.0", "10")
        assertNotEquals(set.data, old)
        cloud.write(listOf(set.copy(data = old, format = 1)))
        val writes = cloud.writes
        b.sync(); a.sync()
        assertEquals(10.0, b.sets.values.single().amount); assertEquals(10.0, a.sets.values.single().amount)
        assertEquals(writes, cloud.writes)
    }

    @Test fun anotherAccountStartsOver() = runTest {
        fill(a); a.sync()
        val other = FakeCloud()
        CloudSync(a, other).sync("someone else")
        assertEquals(6, other.docs.size); assertEquals(1, a.fasts.size)
        assertTrue(other.docs.values.none { it.data.isEmpty() })
    }
}
