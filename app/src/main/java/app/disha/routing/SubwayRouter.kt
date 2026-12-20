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

    /** The schedule for one query: trains running around the departure time, and which ones stop where. */
    private class Query(val patterns: List<QPattern>, val midnight: Long, val t0: Int) {
        val patternsAt = HashMap<Int, MutableList<Pair<Int, Int>>>().also { m ->
            patterns.forEachIndexed { pi, p -> p.stops.forEachIndexed { i, s -> m.getOrPut(s) { ArrayList() } += pi to i } }
        }
    }

    /**
     * Journeys, best first. Walking legs are straight-line estimates until refined.
     *
     * Searches twice for the quickest trips, the second time only from stations close by, so a trip
     * with much less walking is offered even when a far-away station would be a couple of minutes
     * faster. Then, since people have favourite lines, it adds the best trip starting on each line
     * within a [LINE_WALK]-second walk of the start, and the best trip ending on each line within that
     * walk of the destination, however long they take, keeping the best [MAX_OPTIONS].
     */
    fun plan(from: LatLon, to: LatLon, departEpoch: Long, live: LiveSnapshot?): List<Journey> {
        val day = Instant.ofEpochSecond(departEpoch).atZone(nyc).toLocalDate()
        val midnight = day.atStartOfDay(nyc).toEpochSecond()
        val t0 = (departEpoch - midnight).toInt()
        val q = Query(buildPatterns(day, midnight, t0, live), midnight, t0)

        val quickest = search(q, from, to, nearbyStations(from, 1100.0), nearbyStations(to, 1100.0)) + search(q, from, to, nearbyStations(from, 550.0), nearbyStations(to, 550.0))

        val lineWalk = LINE_WALK * Geo.WALK_SPEED / Geo.GRID_DETOUR // straight-line meters
        val access = nearbyStations(from, lineWalk); val egress = nearbyStations(to, lineWalk)
        // One search per line, run side by side: each only reads the shared schedule.
        val lines = if (access.isEmpty() || egress.isEmpty()) emptyList() else
            linesAt(q, access, boarding = true).map { it to true } + linesAt(q, egress, boarding = false).map { it to false }
        val byLine = lines.parallelStream().map { (r, starts) ->
            (if (starts) search(q, from, to, access, egress, first = r) else search(q, from, to, access, egress, last = r)).minByOrNull(::score)
        }.collect(java.util.stream.Collectors.toList()).filterNotNull()

        return (quickest + byLine)
            .sortedBy { score(it) }
            // The same lines in the same order are one option, whichever search found it.
            .distinctBy { j -> j.legs.filterIsInstance<Leg.Ride>().joinToString { it.route.name } }
            .take(MAX_OPTIONS)
    }

    /** Lower is better: arrival time, plus a nudge against transfers and against walking. */
    private fun score(j: Journey) = j.arrive + 360 * (j.legs.count { it is Leg.Ride } - 1) + j.walkMeters / Geo.WALK_SPEED * 0.4

    /** Lines you can board at (or get off at) these stations, going somewhere from there. */
    private fun linesAt(q: Query, stations: List<Pair<Int, Int>>, boarding: Boolean): List<Int> =
        stations.flatMap { (s, _) ->
            q.patternsAt[s].orEmpty().filter { (pi, i) -> if (boarding) i < q.patterns[pi].stops.size - 1 else i > 0 }.map { q.patterns[it.first].route }
        }.distinct()

    /**
     * RAPTOR over [q]: one candidate per number of trains. [first] makes the trip start on that line;
     * [last] makes it end on that line.
     */
    private fun search(
        q: Query, from: LatLon, to: LatLon, access: List<Pair<Int, Int>>, egress: List<Pair<Int, Int>>,
        first: Int? = null, last: Int? = null,
    ): List<Journey> {
        if (access.isEmpty() || egress.isEmpty()) return emptyList()
        val patterns = q.patterns; val t0 = q.t0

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

        var destBest = INF
        fun destBound() = destBest
        val egressMap = egress.toMap()
        // With [last], the trip ends by getting off that line near the destination. That ride is kept
        // here, per round, since another line may reach the same station sooner and take its label.
        val lastAt = IntArray(MAX_ROUNDS + 1) { INF }
        val lastRide = Array(MAX_ROUNDS + 1) { IntArray(4) }

        for (k in 1..MAX_ROUNDS) {
            // Collect patterns touching marked stations, with the earliest marked position.
            val queue = HashMap<Int, Int>()
            for (s in 0 until n) if (marked[s]) q.patternsAt[s]?.forEach { (pi, i) ->
                if (k == 1 && first != null && patterns[pi].route != first) return@forEach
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
                        if (last != null && p.route == last) egressMap[s]?.let { walk ->
                            val at = t + EXIT + walk
                            if (at < lastAt[k]) { lastAt[k] = at; lastRide[k] = intArrayOf(pi, trip, board, i); destBest = minOf(destBest, at) }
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
            if (last == null) for ((s, walk) in egress) if (arr[k][s] < INF) destBest = minOf(destBest, arr[k][s] + EXIT + walk)
            marked = newMarked
            if (newMarked.none { it }) break
        }

        // One candidate per number of trains, kept only if it gets there sooner than with fewer trains.
        val options = ArrayList<Journey>()
        var prevBest = INF
        val accessMap = access.toMap()
        for (k in 1..MAX_ROUNDS) {
            if (last != null) {
                if (lastAt[k] >= prevBest - 60) continue
                prevBest = lastAt[k]
                val (pi, trip, b, a) = lastRide[k].toList()
                reconstruct(k, patterns[pi].stops[a], q, arr, lType, lPattern, lTrip, lBoard, lAlight, lFrom, accessMap, egressMap, from, to, intArrayOf(pi, trip, b, a))
                    ?.let { options += it }
                continue
            }
            var bs = -1; var bt = INF
            for ((s, walk) in egress) {
                val a = arr[k][s]
                if (a < INF && (lType[k][s] == RIDE || lType[k][s] == TRANSFER) && a + EXIT + walk < bt) { bt = a + EXIT + walk; bs = s }
            }
            if (bs < 0 || bt >= prevBest - 60) continue
            prevBest = bt
            reconstruct(k, bs, q, arr, lType, lPattern, lTrip, lBoard, lAlight, lFrom, accessMap, egressMap, from, to)?.let { options += it }
        }
        return options
    }

    /** Walks the labels back from station [sEnd] in round [kEnd]; [lastRide] (pattern, trip, board, alight) is a final ride kept outside them. */
    private fun reconstruct(
        kEnd: Int, sEnd: Int, q: Query, arr: Array<IntArray>, lType: Array<ByteArray>,
        lPattern: Array<IntArray>, lTrip: Array<IntArray>, lBoard: Array<IntArray>, lAlight: Array<IntArray>, lFrom: Array<IntArray>,
        access: Map<Int, Int>, egress: Map<Int, Int>, from: LatLon, to: LatLon, lastRide: IntArray? = null,
    ): Journey? {
        val patterns = q.patterns; val midnight = q.midnight
        val legs = ArrayList<Leg>()
        var k = kEnd; var s = sEnd
        val st = data.stations
        fun ride(pi: Int, tripIdx: Int, b: Int, a: Int) {
            val p = patterns[pi]; val trip = p.trips[tripIdx]
            val boardSt = p.stops[b]
            val path = (b..a).map { LatLon(st[p.stops[it]].lat, st[p.stops[it]].lon) }
            legs += Leg.Ride(
                data.routes[p.route], p.headsign, st[boardSt], st[p.stops[a]],
                midnight + trip.times[b], midnight + trip.times[a], a - b, path, trip.live,
                alsoRoutes(p.route, boardSt, p.stops[a], patterns),
                // The first train also lists ones coming before you'd walk there, in case you hurry.
                trainTimes(p.route, boardSt, p.stops[a], midnight + trip.times[b],
                    if (lType[k - 1][boardSt] == ACCESS) midnight + q.t0 else midnight + trip.times[b], patterns, midnight),
            )
            s = boardSt; k -= 1
        }
        if (lastRide != null) ride(lastRide[0], lastRide[1], lastRide[2], lastRide[3])
        while (true) {
            when (lType[k][s]) {
                RIDE -> ride(lPattern[k][s], lTrip[k][s], lBoard[k][s], lAlight[k][s])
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
        private const val MAX_OPTIONS = 10
        private const val LINE_WALK = 15 * 60 // a walk to a station that is still worth it, for picking a favourite line
        private const val INF = Int.MAX_VALUE / 2
        private const val ACCESS: Byte = 1
        private const val RIDE: Byte = 2
        private const val TRANSFER: Byte = 3
    }
}
