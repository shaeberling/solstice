package com.saschah.solstice.model

import kotlin.math.max
import kotlin.math.min

const val STRAVA = "com.strava"

/** A bike ride as one app recorded it. */
data class RideRecord(val id: String, val origin: String, val startMs: Long, val endMs: Long, val km: Double)

/** When a ride took place and its active calories, if known. */
data class RideBurn(val startMs: Long, val endMs: Long, val kcal: Double?)

/**
 * Leaves each ride once. Rides that overlap are the same one seen by several apps, or by one app in parts,
 * so a single app is kept for them: one that knows the distance, Strava first.
 */
fun pickRides(records: List<RideRecord>): List<RideRecord> {
    val groups = mutableListOf<MutableList<RideRecord>>()
    var end = Long.MIN_VALUE
    for (r in records.sortedBy { it.startMs }) {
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
private fun BurnRecord.net(restPerDay: Double) = kcal - restPerDay * length / 86_400_000.0

/**
 * Active calories between [from] and [to], from [origin]'s own records or else the busiest other app.
 * [restPerDay] is taken off, so pass 0 for records of active calories.
 */
fun burnDuring(records: List<BurnRecord>, origin: String, from: Long, to: Long, restPerDay: Double): Double? {
    val apps = records.filter { overlap(it, from, to) > 0 }.groupBy { it.origin }
        .mapValues { (_, rs) -> rs.sumOf { it.net(restPerDay) * overlap(it, from, to) / it.length }.coerceAtLeast(0.0) }
    return apps[origin] ?: apps.values.maxOrNull()
}

private const val MIN_TRACKED_MS = 5 * 60_000L

/**
 * A day's active calories outside of [rides], which are counted on their own. The busiest app wins: adding
 * apps up would count the same walk twice. Resting burn, [restPerDay], is taken off for exactly the time
 * the records cover; pass 0 for records of active calories. An app that recorded nothing but the rides
 * says nothing about the rest of the day.
 */
fun burnOutsideRides(records: List<BurnRecord>, rides: List<RideBurn>, restPerDay: Double): Double? =
    records.groupBy { it.origin }.values.mapNotNull { rs ->
        var kcal = 0.0
        var riding = 0L
        for (r in rs) {
            val net = r.net(restPerDay)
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
