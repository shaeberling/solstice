package com.saschah.solstice.model

import kotlin.math.max
import kotlin.math.min

const val STRAVA = "com.strava"

/** A bike ride as one app recorded it. */
data class RideRecord(val id: String, val origin: String, val startMs: Long, val endMs: Long, val km: Double)

/** When a ride took place and its active calories, if known. */
data class RideBurn(val startMs: Long, val endMs: Long, val kcal: Double?)

private const val SLOWEST_KMH = 4.0

/** Trackers without GPS turn a ride's few steps into a distance, which comes out far too short. Strava measures. */
private fun RideRecord.checked(): RideRecord =
    if (origin == STRAVA || km >= SLOWEST_KMH * (endMs - startMs) / 3_600_000.0) this else copy(km = 0.0)

/**
 * Leaves each ride once. Rides that overlap are the same one seen by several apps, or by one app in parts,
 * so a single app is kept for them: one that knows the distance, Strava first. Without one, km is 0.
 */
fun pickRides(records: List<RideRecord>): List<RideRecord> {
    val groups = mutableListOf<MutableList<RideRecord>>()
    var end = Long.MIN_VALUE
    for (r in records.map { it.checked() }.sortedBy { it.startMs }) {
        if (r.startMs < end) groups.last() += r else groups += mutableListOf(r)
        end = max(end, r.endMs)
    }
    return groups.flatMap { g ->
        g.groupBy { it.origin }.values.maxWith(
            compareBy({ rs -> rs.any { it.km > 0 } }, { rs -> rs[0].origin == STRAVA }, { rs -> rs.sumOf { it.km } })
        )
    }
}

private fun overlap(r: BurnRecord, from: Long, to: Long) = (min(r.endMs, to) - max(r.startMs, from)).coerceAtLeast(0)

/**
 * Active calories by app, as one list for each app and kind of record. [restPerDay] is taken off the
 * [totals] for exactly the time they cover, so both kinds can be compared.
 */
fun burnSources(active: List<BurnRecord>, totals: List<BurnRecord>, restPerDay: Double): List<List<BurnRecord>> =
    active.groupBy { it.origin }.values +
        totals.map { it.copy(kcal = it.kcal - restPerDay * it.length / 86_400_000.0) }.groupBy { it.origin }.values

/** Active calories between [from] and [to], as [origin] recorded them or else the busiest other source. */
fun burnDuring(sources: List<List<BurnRecord>>, origin: String, from: Long, to: Long): Double? {
    val seen = sources.map { s -> s.filter { overlap(it, from, to) > 0 } }.filter { it.isNotEmpty() }
    return seen.filter { it[0].origin == origin }.ifEmpty { seen }
        .maxOfOrNull { s -> s.sumOf { it.kcal * overlap(it, from, to) / it.length }.coerceAtLeast(0.0) }
}

private const val MIN_TRACKED_MS = 5 * 60_000L

/**
 * A day's active calories outside of [rides], which are counted on their own. The busiest source wins: adding
 * them up would count the same walk twice, and the phone's own step counter misses most of what a watch sees.
 * A source that recorded nothing but the rides says nothing about the rest of the day.
 */
fun burnOutsideRides(sources: List<List<BurnRecord>>, rides: List<RideBurn>): Double? =
    sources.mapNotNull { rs ->
        var kcal = 0.0
        var riding = 0L
        for (r in rs) {
            val net = r.kcal
            var inside = 0.0
            for (ride in rides) {
                val shared = overlap(r, ride.startMs, ride.endMs)
                if (shared == 0L) continue
                riding += shared
                val even = net * shared / r.length
                // A record much longer than the ride holds the ride's calories, not just its share of the time.
                val known = (ride.kcal ?: 0.0) * shared / (ride.endMs - ride.startMs)
                inside += if (net > 0) max(even, min(net, known)) else even
            }
            kcal += if (net > 0) max(0.0, net - inside) else net - inside
        }
        if (riding > 0 && rs.sumOf { it.length } - riding < MIN_TRACKED_MS) null else kcal.coerceAtLeast(0.0)
    }.maxOrNull()
