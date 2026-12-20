package app.disha.data

import java.io.DataInputStream
import java.io.DataOutputStream

class Route(val id: String, val name: String, val longName: String, val color: Int, val textColor: Int, val sortOrder: Int)

class Station(val id: String, val name: String, val lat: Double, val lon: Double, val routes: List<String>)

/** A service calendar: active on [days] (Mon..Sun) between [start] and [end] (yyyymmdd). */
class Service(val id: String, val days: BooleanArray, val start: Int, val end: Int)

/** date is yyyymmdd; added = true for exception_type 1 (service added), false for removed. */
class ServiceException(val service: Int, val date: Int, val added: Boolean)

/**
 * All trips of one route that visit the same stations in the same order.
 * Trip i departs its first station at [tripStart][i] seconds after midnight of its service day
 * (may exceed 24h) and reaches station j at tripStart[i] + profiles[tripProfile[i]][j].
 * Trips are sorted by start time.
 */
class Pattern(
    val route: Int,
    val direction: Int,
    val headsign: String,
    val stops: IntArray,
    val profiles: Array<IntArray>,
    val tripService: IntArray,
    val tripStart: IntArray,
    val tripProfile: IntArray,
)

/** Walking connection between two stations (also station to itself: minimum transfer time). */
class Transfer(val from: Int, val to: Int, val seconds: Int)

class SubwayData(
    val feedVersion: String,
    val importedAt: Long,
    val routes: List<Route>,
    val stations: List<Station>,
    val services: List<Service>,
    val exceptions: List<ServiceException>,
    val patterns: List<Pattern>,
    val transfers: List<Transfer>,
) {
    fun write(out: DataOutputStream) = with(out) {
        writeInt(FORMAT)
        writeUTF(feedVersion); writeLong(importedAt)
        writeInt(routes.size)
        routes.forEach { writeUTF(it.id); writeUTF(it.name); writeUTF(it.longName); writeInt(it.color); writeInt(it.textColor); writeInt(it.sortOrder) }
        writeInt(stations.size)
        stations.forEach { writeUTF(it.id); writeUTF(it.name); writeDouble(it.lat); writeDouble(it.lon); writeUTF(it.routes.joinToString(" ")) }
        writeInt(services.size)
        services.forEach { s -> writeUTF(s.id); s.days.forEach { writeBoolean(it) }; writeInt(s.start); writeInt(s.end) }
        writeInt(exceptions.size)
        exceptions.forEach { writeInt(it.service); writeInt(it.date); writeBoolean(it.added) }
        writeInt(patterns.size)
        patterns.forEach { p ->
            writeInt(p.route); writeInt(p.direction); writeUTF(p.headsign)
            writeInts(p.stops)
            writeInt(p.profiles.size); p.profiles.forEach { writeInts(it) }
            writeInts(p.tripService); writeInts(p.tripStart); writeInts(p.tripProfile)
        }
        writeInt(transfers.size)
        transfers.forEach { writeInt(it.from); writeInt(it.to); writeInt(it.seconds) }
    }

    companion object {
        private const val FORMAT = 1

        fun read(inp: DataInputStream): SubwayData = with(inp) {
            check(readInt() == FORMAT) { "Old subway data format" }
            val version = readUTF(); val at = readLong()
            val routes = List(readInt()) { Route(readUTF(), readUTF(), readUTF(), readInt(), readInt(), readInt()) }
            val stations = List(readInt()) {
                Station(readUTF(), readUTF(), readDouble(), readDouble(), readUTF().split(' ').filter { it.isNotEmpty() })
            }
            val services = List(readInt()) { Service(readUTF(), BooleanArray(7) { readBoolean() }, readInt(), readInt()) }
            val exceptions = List(readInt()) { ServiceException(readInt(), readInt(), readBoolean()) }
            val patterns = List(readInt()) {
                Pattern(
                    readInt(), readInt(), readUTF(), readInts(),
                    Array(readInt()) { readInts() }, readInts(), readInts(), readInts(),
                )
            }
            val transfers = List(readInt()) { Transfer(readInt(), readInt(), readInt()) }
            SubwayData(version, at, routes, stations, services, exceptions, patterns, transfers)
        }

        private fun DataOutputStream.writeInts(a: IntArray) { writeInt(a.size); a.forEach { writeInt(it) } }
        private fun DataInputStream.readInts() = IntArray(readInt()) { readInt() }
    }
}
