package app.disha.routing

import app.disha.data.Geo
import app.disha.data.LatLon
import app.disha.data.LiveSnapshot
import app.disha.data.SubwayData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Subway journey planner (RAPTOR) over the MTA schedule, with live trains merged in when available.
 * Times inside the planner are seconds since midnight (New York time) of the query day.
 */
class SubwayRouter(private val data: SubwayData) {

    private class QTrip(val times: IntArray, val live: Boolean)
    private class QPattern(val route: Int, val headsign: String, val stops: IntArray, val trips: List<QTrip>)

    private val nyc = ZoneId.of("America/New_York")
    private val selfTransfer = IntArray(data.stations.size) { DEFAULT_TRANSFER }.also { a ->
        data.transfers.filter { it.from == it.to }.forEach { a[it.from] = maxOf(it.seconds, 60) }
    }
    private val walkTransfers = data.transfers.filter { it.from != it.to }.groupBy { it.from }
    private val routeIdx = data.routes.withIndex().associate { it.value.id to it.index }

    /**
     * Up to three journeys, best first. Walking legs are straight-line estimates until refined.
     * Searches twice, the second time only from stations close by, so a trip with much less walking
     * is offered even when a far-away station would be a couple of minutes faster.
     */
    fun plan(from: LatLon, to: LatLon, departEpoch: Long, live: LiveSnapshot?): List<Journey> {
        val wide = search(from, to, departEpoch, live, 1100.0)
        val near = search(from, to, departEpoch, live, 550.0)
        return (wide + near)
            .distinctBy { j -> j.legs.filterIsInstance<Leg.Ride>().joinToString { it.route.id + it.from.id + it.to.id } }
            .sortedBy { score(it) }
            .take(3)
    }

    /** Lower is better: arrival time, plus a nudge against transfers and against walking. */
    private fun score(j: Journey) = j.arrive + 360 * (j.legs.count { it is Leg.Ride } - 1) + j.walkMeters / Geo.WALK_SPEED * 0.4

    private fun search(from: LatLon, to: LatLon, departEpoch: Long, live: LiveSnapshot?, radius: Double): List<Journey> {
        val day = Instant.ofEpochSecond(departEpoch).atZone(nyc).toLocalDate()
        val midnight = day.atStartOfDay(nyc).toEpochSecond()
        val t0 = (departEpoch - midnight).toInt()
        val patterns = buildPatterns(day, midnight, t0, live)

        val access = nearbyStations(from, radius)
        val egress = nearbyStations(to, radius)
        if (access.isEmpty() || egress.isEmpty()) return emptyList()

        val n = data.stations.size
        val arr = Array(MAX_ROUNDS + 1) { IntArray(n) { INF } }
        val best = IntArray(n) { INF }
        val lType = Array(MAX_ROUNDS + 1) { ByteArray(n) }
        val lPattern = Array(MAX_ROUNDS + 1) { IntArray(n) }
        val lTrip = Array(MAX_ROUNDS + 1) { IntArray(n) }
        val lBoard = Array(MAX_ROUNDS + 1) { IntArray(n) }
        val lAlight = Array(MAX_ROUNDS + 1) { IntArray(n) }
        val lFrom = Array(MAX_ROUNDS + 1) { IntArray(n) }

        var marked = BooleanArray(n)
        for ((s, walk) in access) {
            val t = t0 + walk + ENTRY
            if (t < arr[0][s]) { arr[0][s] = t; best[s] = t; lType[0][s] = ACCESS; marked[s] = true }
        }
        val patternsAt = HashMap<Int, MutableList<Pair<Int, Int>>>()
        patterns.forEachIndexed { pi, p -> p.stops.forEachIndexed { i, s -> patternsAt.getOrPut(s) { ArrayList() } += pi to i } }

        var destBest = INF
        fun destBound() = destBest
        val egressMap = egress.toMap()

        for (k in 1..MAX_ROUNDS) {
            // Collect patterns touching marked stations, with the earliest marked position.
            val queue = HashMap<Int, Int>()
            for (s in 0 until n) if (marked[s]) patternsAt[s]?.forEach { (pi, i) ->
                val cur = queue[pi]; if (cur == null || i < cur) queue[pi] = i
            }
            val newMarked = BooleanArray(n)
            for ((pi, startIdx) in queue) {
                val p = patterns[pi]
                var trip = -1; var board = -1
                for (i in startIdx until p.stops.size) {
                    val s = p.stops[i]
                    if (trip >= 0) {
                        val t = p.trips[trip].times[i]
                        if (t < best[s] && t < destBound()) {
                            arr[k][s] = t; best[s] = t; newMarked[s] = true
                            lType[k][s] = RIDE; lPattern[k][s] = pi; lTrip[k][s] = trip; lBoard[k][s] = board; lAlight[k][s] = i
                        }
                    }
                    val prev = arr[k - 1][s]
                    if (prev < INF && i < p.stops.size - 1) {
                        val ready = prev + if (lType[k - 1][s] == RIDE) selfTransfer[s] else 0
                        if (trip < 0 || ready <= p.trips[trip].times[i]) {
                            var bestTrip = -1
                            for (j in p.trips.indices) {
                                val tt = p.trips[j].times[i]
                                if (tt >= ready && (bestTrip < 0 || tt < p.trips[bestTrip].times[i])) bestTrip = j
                            }
                            if (bestTrip >= 0 && (trip < 0 || p.trips[bestTrip].times[i] < p.trips[trip].times[i])) { trip = bestTrip; board = i }
                        }
                    }
                }
            }
            // Walking transfers between connected stations (e.g. Times Sq <-> Port Authority).
            for (s in 0 until n) if (newMarked[s] && lType[k][s] == RIDE) walkTransfers[s]?.forEach { tr ->
                val t = arr[k][s] + tr.seconds
                if (t < best[tr.to] && t < destBound()) {
                    arr[k][tr.to] = t; best[tr.to] = t; newMarked[tr.to] = true
                    lType[k][tr.to] = TRANSFER; lFrom[k][tr.to] = s
                }
            }
            for ((s, walk) in egress) if (arr[k][s] < INF) destBest = minOf(destBest, arr[k][s] + EXIT + walk)
            marked = newMarked
            if (newMarked.none { it }) break
        }

        // One candidate per number of trains, kept only if it gets there sooner than with fewer trains.
        val options = ArrayList<Journey>()
        var prevBest = INF
        for (k in 1..MAX_ROUNDS) {
            var bs = -1; var bt = INF
            for ((s, walk) in egress) {
                val a = arr[k][s]
                if (a < INF && (lType[k][s] == RIDE || lType[k][s] == TRANSFER) && a + EXIT + walk < bt) { bt = a + EXIT + walk; bs = s }
            }
            if (bs < 0 || bt >= prevBest - 60) continue
            prevBest = bt
            reconstruct(k, bs, patterns, arr, lType, lPattern, lTrip, lBoard, lAlight, lFrom, access.toMap(), egressMap, from, to, midnight, t0)?.let { options += it }
        }
        return options
    }

    private fun reconstruct(
        kEnd: Int, sEnd: Int, patterns: List<QPattern>, arr: Array<IntArray>, lType: Array<ByteArray>,
        lPattern: Array<IntArray>, lTrip: Array<IntArray>, lBoard: Array<IntArray>, lAlight: Array<IntArray>, lFrom: Array<IntArray>,
        access: Map<Int, Int>, egress: Map<Int, Int>, from: LatLon, to: LatLon, midnight: Long, t0: Int,
    ): Journey? {
        val legs = ArrayList<Leg>()
        var k = kEnd; var s = sEnd
        val st = data.stations
        while (true) {
            when (lType[k][s]) {
                RIDE -> {
                    val p = patterns[lPattern[k][s]]; val trip = p.trips[lTrip[k][s]]
                    val b = lBoard[k][s]; val a = lAlight[k][s]
                    val boardSt = p.stops[b]
                    val path = (b..a).map { LatLon(st[p.stops[it]].lat, st[p.stops[it]].lon) }
                    legs += Leg.Ride(
                        data.routes[p.route], p.headsign, st[boardSt], st[p.stops[a]],
                        midnight + trip.times[b], midnight + trip.times[a], a - b, path, trip.live,
                        alsoRoutes(p.route, boardSt, p.stops[a], patterns),
                        // The first train also lists ones coming before you'd walk there, in case you hurry.
                        trainTimes(p.route, boardSt, p.stops[a], midnight + trip.times[b],
                            if (lType[k - 1][boardSt] == ACCESS) midnight + t0 else midnight + trip.times[b], patterns, midnight),
                    )
                    s = boardSt; k -= 1
                }
                TRANSFER -> {
                    val f = lFrom[k][s]
                    val secs = arr[k][s] - arr[k][f]
                    val a = LatLon(st[f].lat, st[f].lon); val b = LatLon(st[s].lat, st[s].lon)
                    legs += Leg.Walk(listOf(a, b), secs, Geo.distance(a, b) * Geo.GRID_DETOUR, emptyList(), "Transfer to ${st[s].name}", estimated = true)
                    s = f
                }
                ACCESS -> {
                    val walk = access[s] ?: return null
                    legs += Leg.Walk(listOf(from, LatLon(st[s].lat, st[s].lon)), walk, Geo.distance(from, LatLon(st[s].lat, st[s].lon)) * Geo.GRID_DETOUR,
                        emptyList(), st[s].name, estimated = true)
                    break
                }
                else -> return null
            }
        }
        legs.reverse()
        val last = legs.lastOrNull { it is Leg.Ride } as? Leg.Ride ?: return null
        val egressWalk = egress[sEnd] ?: return null
        legs += Leg.Walk(listOf(LatLon(last.to.lat, last.to.lon), to), egressWalk, Geo.distance(LatLon(last.to.lat, last.to.lon), to) * Geo.GRID_DETOUR,
            emptyList(), "Destination", estimated = true)
        return withWaits(legs)
    }

    /** Inserts platform waits and computes leave-by / arrival times from the legs. */
    fun withWaits(rawLegs: List<Leg>): Journey {
        val legs = rawLegs.filter { it !is Leg.Wait }
        val firstRide = legs.first { it is Leg.Ride } as Leg.Ride
        val accessWalk = legs.first() as? Leg.Walk
        val depart = firstRide.depart - ENTRY - (accessWalk?.seconds ?: 0)
        val out = ArrayList<Leg>()
        var clock = depart
        for (leg in legs) {
            if (leg is Leg.Ride) {
                clock += if (out.isEmpty() || out.last() is Leg.Walk && out.size == 1) ENTRY else 0
                val wait = (leg.depart - clock).toInt()
                if (wait > 30) out += Leg.Wait(wait, leg.from)
                out += leg; clock = leg.arrive
            } else {
                if (leg is Leg.Walk && out.isNotEmpty() && leg === legs.last()) clock += EXIT
                out += leg; clock += leg.seconds
            }
        }
        val rides = out.count { it is Leg.Ride }
        val notes = buildList {
            if (out.filterIsInstance<Leg.Ride>().none { it.live }) add("Scheduled times — live data unavailable for this trip")
            if (rides > 1) add("Transfers are free within 2 hours")
        }
        return Journey(Mode.SUBWAY, out, depart, clock, cost = "$3.00", notes = notes)
    }

    /** Other lines running between the same two stations, e.g. "or take the 2 / 3". */
    private fun alsoRoutes(route: Int, from: Int, to: Int, patterns: List<QPattern>) = patterns.asSequence()
        .filter { it.route != route && it.trips.isNotEmpty() }
        .filter { p -> val a = p.stops.indexOf(from); val b = p.stops.indexOf(to); a >= 0 && b > a }
        .map { data.routes[it.route] }.distinctBy { it.id }.sortedBy { it.sortOrder }.toList()

    /**
     * [count] trains of [route] at station [from] heading on to [to], from [since] on: up to two
     * that come before the [planned] one (when [since] is earlier), the planned one, then later
     * ones. Live times win over scheduled ones for the same train.
     */
    private fun trainTimes(route: Int, from: Int, to: Int, planned: Long, since: Long, patterns: List<QPattern>, midnight: Long, count: Int = 3): List<Leg.TrainTime> {
        val times = ArrayList<Leg.TrainTime>()
        for (p in patterns) {
            if (p.route != route) continue
            val a = p.stops.indexOf(from)
            if (a < 0 || (a + 1 until p.stops.size).none { p.stops[it] == to }) continue
            for (t in p.trips) {
                val at = midnight + t.times[a]
                if (at >= since - 30) times += Leg.TrainTime(at, t.live)
            }
        }
        val all = ArrayList<Leg.TrainTime>()
        for (t in times.sortedWith(compareBy({ it.epoch }, { !it.live }))) {
            if (all.none { kotlin.math.abs(it.epoch - t.epoch) < 45 }) all += t
        }
        val p = all.indexOfFirst { kotlin.math.abs(it.epoch - planned) < 45 }
        if (p < 0) return all.take(count)
        val start = maxOf(0, p - 2)
        return all.subList(start, minOf(all.size, maxOf(p + 1, start + count)))
    }

    private fun nearbyStations(p: LatLon, minRadius: Double): List<Pair<Int, Int>> {
        for (radius in listOf(minRadius, 2000.0, 3500.0)) {
            val r = data.stations.withIndex()
                .filter { it.value.routes.isNotEmpty() && Geo.distance(p, LatLon(it.value.lat, it.value.lon)) <= radius }
                .map { it.index to Geo.walkSeconds(p, LatLon(it.value.lat, it.value.lon)) }
            if (r.size >= 2) return r
        }
        return emptyList()
    }

    private fun buildPatterns(day: LocalDate, midnight: Long, t0: Int, live: LiveSnapshot?): List<QPattern> {
        val out = ArrayList<QPattern>()
        val windowStart = t0 - 3 * 3600; val windowEnd = t0 + 4 * 3600
        val useLive = live != null && kotlin.math.abs(midnight + t0 - System.currentTimeMillis() / 1000) < 20 * 60
        for (offsetDays in -1..1) {
            val d = day.plusDays(offsetDays.toLong())
            val active = activeServices(d)
            val offset = offsetDays * 86400
            for (p in data.patterns) {
                val routeId = data.routes[p.route].id
                val horizon = if (useLive && routeId in live!!.coveredRoutes) (live.horizonByRoute[routeId] ?: 0L) - midnight else Long.MIN_VALUE
                val trips = ArrayList<QTrip>()
                for (i in p.tripStart.indices) {
                    if (!active[p.tripService[i]]) continue
                    val start = p.tripStart[i] + offset
                    if (start < windowStart || start > windowEnd) continue
                    if (start <= horizon) continue // live data covers this departure
                    val prof = p.profiles[p.tripProfile[i]]
                    trips += QTrip(IntArray(prof.size) { start + prof[it] }, false)
                }
                if (trips.isNotEmpty()) out += QPattern(p.route, p.headsign, p.stops, trips)
            }
        }
        if (useLive) for (t in live!!.trips) {
            val ri = routeIdx[t.routeId] ?: continue
            out += QPattern(ri, data.stations[t.stations.last()].name, t.stations, listOf(QTrip(IntArray(t.times.size) { (t.times[it] - midnight).toInt() }, true)))
        }
        return out
    }

    private fun activeServices(d: LocalDate): BooleanArray {
        val date = d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
        val dow = d.dayOfWeek.value - 1
        val a = BooleanArray(data.services.size) { i -> data.services[i].let { it.days[dow] && date >= it.start && date <= it.end } }
        data.exceptions.filter { it.date == date }.forEach { a[it.service] = it.added }
        return a
    }

    companion object {
        const val ENTRY = 90 // street to platform
        const val EXIT = 60
        private const val DEFAULT_TRANSFER = 120
        private const val MAX_ROUNDS = 4
        private const val INF = Int.MAX_VALUE / 2
        private const val ACCESS: Byte = 1
        private const val RIDE: Byte = 2
        private const val TRANSFER: Byte = 3
    }
}
