package app.disha.data

import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToLong

/** Converts an unpacked MTA subway GTFS folder into [SubwayData] plus GeoJSON for the map. */
object GtfsImporter {

    class Result(val data: SubwayData, val linesGeoJson: String, val stationsGeoJson: String)

    fun import(dir: File, progress: (Float) -> Unit): Result {
        // Stations are the parent stops; platforms (e.g. 101N / 101S) map to them.
        val stations = ArrayList<Station>()
        val stationIdx = HashMap<String, Int>()
        val parentOf = HashMap<String, String>()
        val childRows = ArrayList<Pair<String, String>>()
        Csv(File(dir, "stops.txt")).forEach { r ->
            if (r["location_type"] == "1") {
                stationIdx[r["stop_id"]] = stations.size
                stations += Station(r["stop_id"], r["stop_name"], r["stop_lat"].toDouble(), r["stop_lon"].toDouble(), emptyList())
            } else childRows += r["stop_id"] to r["parent_station"].ifEmpty { r["stop_id"] }
        }
        childRows.forEach { (c, p) -> parentOf[c] = p }

        val routes = ArrayList<Route>()
        Csv(File(dir, "routes.txt")).forEach { r ->
            routes += Route(
                r["route_id"], r["route_short_name"].ifEmpty { r["route_id"] }, r["route_long_name"],
                parseColor(r["route_color"], "808183"), parseColor(r["route_text_color"], "FFFFFF"),
                r["route_sort_order"].toIntOrNull() ?: 0,
            )
        }
        val routeIdx = routes.withIndex().associate { it.value.id to it.index }

        val services = ArrayList<Service>()
        val dayCols = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
        Csv(File(dir, "calendar.txt")).forEach { r ->
            services += Service(r["service_id"], BooleanArray(7) { r[dayCols[it]] == "1" }, r["start_date"].toInt(), r["end_date"].toInt())
        }
        val serviceIdx = HashMap(services.withIndex().associate { it.value.id to it.index })
        val exceptions = ArrayList<ServiceException>()
        File(dir, "calendar_dates.txt").takeIf { it.exists() }?.let { f ->
            Csv(f).forEach { r ->
                val idx = serviceIdx.getOrPut(r["service_id"]) {
                    services += Service(r["service_id"], BooleanArray(7), 0, 0); services.size - 1
                }
                exceptions += ServiceException(idx, r["date"].toInt(), r["exception_type"] == "1")
            }
        }
        progress(0.05f)

        class TripInfo(val route: Int, val service: Int, val dir: Int, val headsign: String, val shape: String)
        val trips = ArrayList<TripInfo>()
        val tripIdx = HashMap<String, Int>()
        Csv(File(dir, "trips.txt")).forEach { r ->
            val ri = routeIdx[r["route_id"]] ?: return@forEach
            val si = serviceIdx[r["service_id"]] ?: return@forEach
            tripIdx[r["trip_id"]] = trips.size
            trips += TripInfo(ri, si, r["direction_id"].toIntOrNull() ?: 0, r["trip_headsign"], r["shape_id"])
        }
        progress(0.1f)

        // stop_times: collect rows into flat arrays, then bucket them by trip.
        val stFile = File(dir, "stop_times.txt")
        val total = stFile.length().toFloat()
        var cap = 1 shl 16
        var tTrip = IntArray(cap); var tSeq = IntArray(cap); var tStation = IntArray(cap); var tTime = IntArray(cap)
        var n = 0
        Csv(stFile).forEach { r ->
            val ti = tripIdx[r["trip_id"]] ?: return@forEach
            val st = stationIdx[parentOf[r["stop_id"]] ?: r["stop_id"]] ?: return@forEach
            if (n == cap) {
                cap *= 2
                tTrip = tTrip.copyOf(cap); tSeq = tSeq.copyOf(cap); tStation = tStation.copyOf(cap); tTime = tTime.copyOf(cap)
            }
            tTrip[n] = ti; tSeq[n] = r["stop_sequence"].toInt(); tStation[n] = st
            tTime[n] = parseTime(r["arrival_time"].ifEmpty { r["departure_time"] })
            n++
            if (n % 50000 == 0) progress(0.1f + 0.6f * (r.bytesRead / total))
        }
        val count = IntArray(trips.size + 1)
        for (i in 0 until n) count[tTrip[i] + 1]++
        for (i in 1..trips.size) count[i] += count[i - 1]
        val order = IntArray(n); val fill = count.copyOf()
        for (i in 0 until n) order[fill[tTrip[i]]++] = i
        progress(0.75f)

        class PatternBuilder(val route: Int, val dir: Int, val stops: IntArray) {
            val heads = HashMap<String, Int>()
            val profiles = LinkedHashMap<List<Int>, Int>()
            val trips = ArrayList<IntArray>() // [service, start, profile]
        }
        val patterns = LinkedHashMap<String, PatternBuilder>()
        val stationRoutes = Array(stations.size) { HashSet<String>() }
        val routeShapes = HashMap<Int, LinkedHashSet<String>>()
        for (t in trips.indices) {
            val from = count[t]; val to = count[t + 1]
            if (to - from < 2) continue
            val rows = (from until to).map { order[it] }.sortedBy { tSeq[it] }
            val stops = IntArray(rows.size) { tStation[rows[it]] }
            val info = trips[t]
            val key = "${info.route}|${info.dir}|${stops.joinToString(",")}"
            val pb = patterns.getOrPut(key) { PatternBuilder(info.route, info.dir, stops) }
            pb.heads.merge(info.headsign, 1, Int::plus)
            val start = tTime[rows[0]]
            val prof = rows.map { tTime[it] - start }
            val pi = pb.profiles.getOrPut(prof) { pb.profiles.size }
            pb.trips += intArrayOf(info.service, start, pi)
            stops.forEach { stationRoutes[it] += routes[info.route].id }
            if (info.shape.isNotEmpty()) routeShapes.getOrPut(info.route) { LinkedHashSet() } += info.shape
        }
        val outPatterns = patterns.values.map { pb ->
            val sorted = pb.trips.sortedBy { it[1] }
            Pattern(
                pb.route, pb.dir, pb.heads.maxBy { it.value }.key, pb.stops,
                pb.profiles.keys.map { it.toIntArray() }.toTypedArray(),
                IntArray(sorted.size) { sorted[it][0] }, IntArray(sorted.size) { sorted[it][1] }, IntArray(sorted.size) { sorted[it][2] },
            )
        }
        progress(0.85f)

        val transfers = ArrayList<Transfer>()
        File(dir, "transfers.txt").takeIf { it.exists() }?.let { f ->
            Csv(f).forEach { r ->
                val a = stationIdx[parentOf[r["from_stop_id"]] ?: r["from_stop_id"]] ?: return@forEach
                val b = stationIdx[parentOf[r["to_stop_id"]] ?: r["to_stop_id"]] ?: return@forEach
                transfers += Transfer(a, b, r["min_transfer_time"].toIntOrNull() ?: 0)
            }
        }

        val routeOrder = routes.associate { it.id to it.sortOrder }
        val finalStations = stations.mapIndexed { i, s ->
            Station(s.id, s.name, s.lat, s.lon, stationRoutes[i].sortedBy { routeOrder[it] ?: 0 })
        }

        val lines = buildLines(File(dir, "shapes.txt"), routes, routeShapes)
        progress(0.97f)

        val stationsJson = JSONArray()
        finalStations.forEachIndexed { i, s ->
            if (s.routes.isEmpty()) return@forEachIndexed
            stationsJson.put(feature(JSONObject().put("type", "Point").put("coordinates", JSONArray().put(round5(s.lon)).put(round5(s.lat))))
                .put("properties", JSONObject().put("id", i).put("name", s.name).put("routes", s.routes.joinToString(" "))))
        }

        val version = File(dir, "feed_info.txt").takeIf { it.exists() }?.let { f ->
            var v = ""; Csv(f).forEach { v = it["feed_version"] }; v
        } ?: ""
        val data = SubwayData(version, System.currentTimeMillis(), routes, finalStations, services, exceptions, outPatterns, transfers)
        return Result(data, collection(lines), collection(stationsJson))
    }

    private fun buildLines(shapesFile: File, routes: List<Route>, routeShapes: Map<Int, Set<String>>): JSONArray {
        val wanted = routeShapes.values.flatten().toHashSet()
        val pts = HashMap<String, ArrayList<DoubleArray>>()
        Csv(shapesFile).forEach { r ->
            val id = r["shape_id"]
            if (id in wanted) pts.getOrPut(id) { ArrayList() } +=
                doubleArrayOf(r["shape_pt_sequence"].toDouble(), r["shape_pt_lon"].toDouble(), r["shape_pt_lat"].toDouble())
        }
        val out = JSONArray()
        val seen = HashSet<String>()
        for ((ri, ids) in routeShapes) for (id in ids) {
            val p = pts[id] ?: continue
            p.sortBy { it[0] }
            val coords = simplify(p.map { doubleArrayOf(it[1], it[2]) }, 0.00004)
            val sig = "$ri ${coords.size} ${coords.first().toList()} ${coords.last().toList()}"
            if (!seen.add(sig)) continue
            val arr = JSONArray()
            coords.forEach { arr.put(JSONArray().put(round5(it[0])).put(round5(it[1]))) }
            val r = routes[ri]
            out.put(feature(JSONObject().put("type", "LineString").put("coordinates", arr))
                .put("properties", JSONObject().put("route", r.id).put("color", hex(r.color)).put("order", -r.sortOrder)))
        }
        return out
    }

    private fun simplify(pts: List<DoubleArray>, tol: Double): List<DoubleArray> {
        if (pts.size < 3) return pts
        val keep = BooleanArray(pts.size); keep[0] = true; keep[pts.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>(); stack += 0 to pts.size - 1
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            val (ax, ay) = pts[a].let { it[0] to it[1] }; val (bx, by) = pts[b].let { it[0] to it[1] }
            val dx = bx - ax; val dy = by - ay; val len = hypot(dx, dy).coerceAtLeast(1e-12)
            var max = 0.0; var idx = -1
            for (i in a + 1 until b) {
                val d = abs(dy * pts[i][0] - dx * pts[i][1] + bx * ay - by * ax) / len
                if (d > max) { max = d; idx = i }
            }
            if (max > tol) { keep[idx] = true; stack += a to idx; stack += idx to b }
        }
        return pts.filterIndexed { i, _ -> keep[i] }
    }

    private fun feature(geometry: JSONObject) = JSONObject().put("type", "Feature").put("geometry", geometry)
    private fun collection(features: JSONArray) = JSONObject().put("type", "FeatureCollection").put("features", features).toString()
    private fun round5(x: Double) = (x * 1e5).roundToLong() / 1e5
    private fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)
    private fun parseColor(s: String, fallback: String) = Color.parseColor("#" + s.ifEmpty { fallback })
    private fun parseTime(t: String): Int {
        val a = t.trim().split(':')
        return a[0].toInt() * 3600 + a[1].toInt() * 60 + a[2].toInt()
    }
}

/** Streaming CSV reader for GTFS files (handles quoted fields, no embedded newlines). */
class Csv(private val file: File) {
    class Row(private val cols: Map<String, Int>) {
        var values: List<String> = emptyList()
        var bytesRead = 0L
        operator fun get(name: String): String = cols[name]?.let { values.getOrNull(it) } ?: ""
    }

    fun forEach(block: (Row) -> Unit) {
        file.bufferedReader().use { reader ->
            val header = split(reader.readLine()?.removePrefix("﻿") ?: return)
            val row = Row(header.withIndex().associate { it.value.trim() to it.index })
            var bytes = 0L
            while (true) {
                val line = reader.readLine() ?: break
                bytes += line.length + 1
                if (line.isBlank()) continue
                row.values = split(line); row.bytesRead = bytes
                block(row)
            }
        }
    }

    private fun split(line: String): List<String> {
        if ('"' !in line) return line.split(',')
        val out = ArrayList<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                q && c == '"' && line.getOrNull(i + 1) == '"' -> { sb.append('"'); i++ }
                c == '"' -> q = !q
                c == ',' && !q -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }
}
