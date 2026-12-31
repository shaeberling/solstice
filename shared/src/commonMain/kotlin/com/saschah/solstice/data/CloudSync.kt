package com.saschah.solstice.data

import com.saschah.solstice.model.Day
import com.saschah.solstice.model.FoodItem
import com.saschah.solstice.model.nowMs
import com.saschah.solstice.net.Cloud
import com.saschah.solstice.net.CloudDoc
import com.saschah.solstice.net.ServiceException
import kotlin.uuid.Uuid
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/**
 * Keeps the database and the cloud alike. [CloudItem] remembers what both last agreed on, so a difference
 * on either side is a change made there, and a missing row is a deletion. If both sides changed the same
 * thing, this phone wins.
 *
 * Every item carries the format it was written in. A phone that meets a newer one stops before changing
 * anything on either side, because it would drop what it doesn't know. Once updated, it reads everything again.
 *
 * Left out: anything read from Health Connect, meal photos and API keys.
 */
class CloudSync(private val dao: AppDao, private val cloud: Cloud, private val format: Int = FORMAT) {

    @Serializable private data class FastDoc(val startMs: Long, val endMs: Long? = null, val goalHours: Int)
    @Serializable private data class MealDoc(val timeMs: Long, val day: Day, val title: String, val items: List<FoodItem>)
    @Serializable private data class WeightDoc(val timeMs: Long, val kg: Double)
    @Serializable private data class ExerciseDoc(val name: String, val icon: String, val unit: String, val dailyGoal: Int, val createdDay: Day, val archived: Boolean = false)
    /** [exercise] is the exercise's id in the cloud, since row numbers differ between phones. */
    @Serializable private data class SetDoc(val exercise: String, val timeMs: Long, val day: Day, val amount: Double)

    /** A row here: its id and its content, or null content if it can't be sent yet. */
    private class Row(val localId: String, val data: String?)

    /** Sets come after the exercises they belong to. */
    private enum class Kind(val serializer: KSerializer<*>) {
        profile(com.saschah.solstice.model.Profile.serializer()),
        fast(FastDoc.serializer()), meal(MealDoc.serializer()), weight(WeightDoc.serializer()),
        exercise(ExerciseDoc.serializer()), set(SetDoc.serializer()),
    }

    /** Returns true if a fast changed here because of the cloud. */
    suspend fun sync(uid: String): Boolean {
        var state = CloudState(uid = uid, cursor = "", syncedMs = 0)
        dao.atomically {
            val known = dao.cloudState()
            if (known?.uid == uid) state = if (known.format == format) known else known.copy(cursor = "") else { dao.clearCloudItems(); dao.save(state) }
        }
        val remote = cloud.changes(state.cursor)
        if (remote.any { it.format > format }) throw ServiceException("Update Solstice to sync")
        var fasts = false
        val out = mutableListOf<CloudItem>()
        val gone = mutableListOf<CloudItem>()
        dao.atomically {
            fasts = receive(remote)
            compare(out, gone)
        }
        if (out.isNotEmpty() || gone.isNotEmpty()) {
            cloud.write(out.map { CloudDoc(it.id, it.kind, it.data, format) } + gone.map { CloudDoc(it.id, it.kind, "", format) })
        }
        dao.atomically {
            dao.saveCloudItems(out)
            gone.forEach { dao.deleteCloudItem(it.id) }
            dao.save(state.copy(cursor = remote.lastOrNull()?.at ?: state.cursor, syncedMs = nowMs(), format = format))
        }
        return fasts
    }

    /** Whether anything here differs from what was last synced. */
    suspend fun pending(): Boolean {
        val out = mutableListOf<CloudItem>()
        val gone = mutableListOf<CloudItem>()
        dao.atomically { compare(out, gone) }
        return out.isNotEmpty() || gone.isNotEmpty()
    }

    private suspend fun compare(out: MutableList<CloudItem>, gone: MutableList<CloudItem>) {
        val items = dao.cloudItems().groupBy { it.kind }
        val exercises = items[Kind.exercise.name].orEmpty().associate { it.localId to it.id }.toMutableMap()
        for (kind in Kind.entries) {
            val known = items[kind.name].orEmpty().associateBy { it.localId }
            val rows = rows(kind, exercises)
            for (row in rows) {
                val before = known[row.localId]
                if (row.data == null || before != null && same(kind, before.data, row.data)) continue
                val item = CloudItem(before?.id ?: if (kind == Kind.profile) kind.name else Uuid.random().toString(), kind.name, row.localId, row.data)
                if (kind == Kind.exercise) exercises[row.localId] = item.id
                out += item
            }
            val here = rows.mapTo(HashSet()) { it.localId }
            gone += known.values.filter { it.localId !in here }
        }
    }

    private suspend fun receive(remote: List<CloudDoc>): Boolean {
        if (remote.isEmpty()) return false
        val known = dao.cloudItems().associateBy { it.id }.toMutableMap()
        val exercises = known.values.filter { it.kind == Kind.exercise.name }.associate { it.localId to it.id }.toMutableMap()
        var fasts = false
        for (kind in Kind.entries) {
            val docs = remote.filter { it.kind == kind.name }
            if (docs.isEmpty()) continue
            val rows = rows(kind, exercises).associateBy { it.localId }
            val linked = known.values.filter { it.kind == kind.name }.mapTo(HashSet()) { it.localId }
            // What was logged here before the first sync, or sent without hearing back.
            val loose = rows.values.filter { it.localId !in linked }.toMutableList()
            suspend fun agree(doc: CloudDoc, localId: String) {
                val item = CloudItem(doc.id, kind.name, localId, doc.data)
                known[doc.id] = item
                dao.saveCloudItems(listOf(item))
                if (kind == Kind.exercise) exercises[localId] = doc.id
            }
            suspend fun put(doc: CloudDoc, localId: String?) {
                val id = runCatching { write(kind, localId, doc.data, exercises) }.getOrNull() ?: return
                agree(doc, id)
                if (kind == Kind.fast) fasts = true
            }
            for (doc in docs) {
                val before = known[doc.id]
                if (before == null) {
                    if (doc.data.isEmpty()) continue
                    val twin = loose.firstOrNull { it.data != null && (kind == Kind.profile || same(kind, doc.data, it.data)) }
                    if (twin == null) put(doc, null) else {
                        loose -= twin
                        if (kind == Kind.profile) put(doc, twin.localId) else agree(doc, twin.localId)
                    }
                    continue
                }
                if (doc.data == before.data) continue
                val here = rows[before.localId]
                val changedHere = here == null || here.data != null && !same(kind, before.data, here.data)
                when {
                    doc.data.isEmpty() -> {
                        // Edited here after it was deleted elsewhere: it goes up again as new.
                        known -= doc.id
                        dao.deleteCloudItem(doc.id)
                        if (here != null && !changedHere) { remove(kind, before.localId); if (kind == Kind.fast) fasts = true }
                    }
                    changedHere -> agree(doc, before.localId)
                    else -> put(doc, before.localId)
                }
            }
        }
        return fasts
    }

    /** Compares content, so that a field added in a newer version doesn't count as a change. */
    private fun same(kind: Kind, a: String, b: String): Boolean =
        a == b || runCatching { AppJson.decodeFromString(kind.serializer, a) == AppJson.decodeFromString(kind.serializer, b) }.getOrDefault(false)

    private suspend fun rows(kind: Kind, exercises: Map<String, String>): List<Row> = when (kind) {
        Kind.profile -> listOfNotNull(dao.profileRow()).map { Row("1", AppJson.encodeToString(it.profile)) }
        Kind.fast -> dao.allFasts().map { Row("${it.id}", AppJson.encodeToString(FastDoc(it.startMs, it.endMs, it.goalHours))) }
        Kind.meal -> dao.allMeals().map { Row("${it.id}", AppJson.encodeToString(MealDoc(it.timeMs, it.day, it.title, it.items))) }
        Kind.weight -> dao.typedWeights().map { Row(it.id, AppJson.encodeToString(WeightDoc(it.timeMs, it.kg))) }
        Kind.exercise -> dao.allExercises().map { Row("${it.id}", AppJson.encodeToString(ExerciseDoc(it.name, it.icon, it.unit, it.dailyGoal, it.createdDay, it.archived))) }
        Kind.set -> dao.allSets().map { s -> Row("${s.id}", exercises["${s.exerciseId}"]?.let { AppJson.encodeToString(SetDoc(it, s.timeMs, s.day, s.amount)) }) }
    }

    /** Stores [data] in the row [localId], or in a new one. Returns the row's id. */
    private suspend fun write(kind: Kind, localId: String?, data: String, exercises: Map<String, String>): String? {
        val id = localId?.toLongOrNull() ?: 0
        fun saved(newId: Long) = localId ?: "$newId"
        return when (kind) {
            Kind.profile -> { dao.save(ProfileRow(profile = AppJson.decodeFromString(data))); "1" }
            Kind.fast -> { val d = AppJson.decodeFromString<FastDoc>(data); saved(dao.save(Fast(id, d.startMs, d.endMs, d.goalHours))) }
            Kind.meal -> {
                val d = AppJson.decodeFromString<MealDoc>(data)
                val photo = if (localId == null) null else dao.allMeals().firstOrNull { it.id == id }?.photo
                saved(dao.save(Meal(id, d.timeMs, d.day, d.title, d.items, photo)))
            }
            Kind.weight -> {
                val d = AppJson.decodeFromString<WeightDoc>(data)
                (localId ?: "me-${Uuid.random()}").also { dao.save(listOf(WeightRow(it, d.timeMs, d.kg, ""))) }
            }
            Kind.exercise -> { val d = AppJson.decodeFromString<ExerciseDoc>(data); saved(dao.save(Exercise(id, d.name, d.icon, d.unit, d.dailyGoal, d.createdDay, d.archived))) }
            Kind.set -> {
                val d = AppJson.decodeFromString<SetDoc>(data)
                val exercise = exercises.entries.firstOrNull { it.value == d.exercise }?.key?.toLong() ?: return null
                saved(dao.saveSet(SetLog(id, exercise, d.timeMs, d.day, d.amount)))
            }
        }
    }

    private suspend fun remove(kind: Kind, localId: String) = when (kind) {
        Kind.fast -> dao.deleteFast(localId.toLong())
        Kind.meal -> dao.deleteMeal(localId.toLong())
        Kind.weight -> dao.deleteWeight(localId)
        Kind.set -> dao.deleteSet(localId.toLong())
        // Neither can be deleted in the app.
        Kind.profile, Kind.exercise -> Unit
    }

    companion object {
        /** Raise this with every change to what is stored: a new field, a new kind or a new meaning. 2: amounts have decimals. */
        const val FORMAT = 2
    }
}
