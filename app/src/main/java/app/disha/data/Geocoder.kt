package app.disha.data

import org.json.JSONObject

/**
 * Search. Subway stations from the local schedule come first. A query that starts with a house number
 * is a street address, and NYC Planning's GeoSearch has every one in the five boroughs; OpenStreetMap
 * misses many, and Photon reads "330 Hudson" as Hudson County, NJ. Everything else, and any address
 * the city doesn't know (Hoboken, a typo, "5 Napkin Burger"), goes to OpenStreetMap through Photon.
 */
object Geocoder {
    private const val NYC_BBOX = "-74.27,40.48,-73.68,40.93"

    /** "330 Hudson St", "330 W 36th St", "45-17 Vernon Blvd", "12A Main St": a house number, then a street. */
    private val HOUSE_NUMBER = Regex("""^\d+[a-z]?(-\d+)?(?=\s+\p{L})""", RegexOption.IGNORE_CASE)

    suspend fun search(query: String, near: LatLon?, subway: SubwayData?): List<Place> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val stations = subway?.let { searchStations(q, it, near) }.orEmpty()
        val number = HOUSE_NUMBER.find(q)?.value
        val addresses = if (number == null) emptyList() else runCatching { nycAddresses(q, number, near) }.getOrDefault(emptyList())
        if (addresses.isNotEmpty()) return stations.take(3) + addresses

        val bias = near ?: LatLon(40.7549, -73.9840)
        val url = "https://photon.komoot.io/api/?q=${Net.enc(q)}&limit=30&lang=en&bbox=$NYC_BBOX&lat=${bias.lat}&lon=${bias.lon}"
        val all = subway?.stations.orEmpty()
        val places = runCatching { parse(Net.getJson(url)) }.getOrElse { if (stations.isEmpty()) throw it else emptyList() }
            // OpenStreetMap lists stations and entrances too; the app's own station entries are better.
            .filter { (p, transit) -> !transit || all.none { Geo.distance(LatLon(it.lat, it.lon), p.pos) < 250 } }
            .map { it.first }
            .let { if (near != null) nearestBranchFirst(it, near) else it }
        return (stations.take(3) + places).distinctBy { it.name + it.address }.take(12)
    }

    /**
     * The addresses in NYC Planning's GeoSearch with exactly the typed house number, in GeoSearch's
     * order (best match first, nudged toward [near]). The city lists some buildings under several
     * spellings ("100 B'WAY", "100 BROADWAY"): show each building once, spelled the way you typed it.
     */
    private suspend fun nycAddresses(q: String, number: String, near: LatLon?): List<Place> {
        val focus = near?.let { "&focus.point.lat=${it.lat}&focus.point.lon=${it.lon}" }.orEmpty()
        val feats = Net.getJson("https://geosearch.planninglabs.nyc/v2/autocomplete?text=${Net.enc(q)}$focus", timeoutMs = 5_000)
            .optJSONArray("features") ?: return emptyList()
        val found = (0 until feats.length()).mapNotNull { i ->
            val f = feats.getJSONObject(i)
            val p = f.getJSONObject("properties")
            val house = p.optString("housenumber"); val street = p.optString("street")
            if (!house.equals(number, ignoreCase = true) || street.isEmpty()) return@mapNotNull null
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val area = listOf(p.optString("neighbourhood"), p.optString("borough")).filter { it.isNotEmpty() }.distinct().joinToString(", ")
            Place("${house.uppercase()} ${streetName(street)}", area, LatLon(c.getDouble(1), c.getDouble(0)))
        }
        val typed = q.substring(number.length).lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        fun likeTyped(p: Place) = p.name.lowercase().replace("'", "").split(' ').count { w -> typed.any { w.startsWith(it) } }
        val one = ArrayList<Place>()
        for (p in found) {
            val i = one.indexOfFirst { Geo.distance(it.pos, p.pos) < 30 }
            if (i < 0) one += p else if (likeTyped(p) > likeTyped(one[i])) one[i] = p
        }
        return one.take(5)
    }

    /** "WEST 36 STREET" -> "West 36th Street", "B'WAY" -> "B'way". */
    private fun streetName(s: String): String {
        val words = s.lowercase().split(' ').filter { it.isNotEmpty() }.map { w -> w.replaceFirstChar { it.titlecase() } }
        return words.mapIndexed { i, w ->
            val next = words.getOrNull(i + 1)
            if (w.all { it.isDigit() } && next != null && next in STREET_TYPES) ordinal(w.toInt()) else w
        }.joinToString(" ")
    }

    private val STREET_TYPES = setOf("Street", "Avenue", "Road", "Place", "Drive", "Terrace", "Lane", "Court", "Walk", "Boulevard", "Way")
    private fun ordinal(n: Int) = "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

    private fun searchStations(q: String, data: SubwayData, near: LatLon?): List<Place> {
        val norm = normalize(q)
        return data.stations.withIndex()
            .filter { it.value.routes.isNotEmpty() && normalize(it.value.name).contains(norm) }
            .sortedWith(compareBy({ !normalize(it.value.name).startsWith(norm) }, { near?.let { n -> Geo.distance(n, LatLon(it.value.lat, it.value.lon)) } ?: 0.0 }))
            .map { (i, s) -> Place(s.name, "Subway station", LatLon(s.lat, s.lon), Place.Kind.STATION, i, s.routes) }
            .let(::mergeComplexes)
    }

    /** MTA lists some complexes as several same-named stations (e.g. 161 St for B/D and 4): show one row with every line. */
    private fun mergeComplexes(list: List<Place>): List<Place> {
        val out = ArrayList<Place>()
        for (p in list) {
            val i = out.indexOfFirst { it.name == p.name && Geo.distance(it.pos, p.pos) < 400 }
            if (i < 0) out += p else out[i] = out[i].copy(routes = (out[i].routes + p.routes).distinct())
        }
        return out
    }

    private fun normalize(s: String) = s.lowercase().replace(Regex("(st|street|av|ave|avenue)\\b"), "").replace(Regex("[^a-z0-9]"), "")

    /**
     * Photon ranks same-named places (every "Brooklyn Public Library" branch, every Starbucks)
     * by its own notion of importance, not by distance. Keep Photon's order between different
     * names, but within one name put the nearest first.
     */
    private fun nearestBranchFirst(places: List<Place>, near: LatLon): List<Place> {
        val firstIndex = HashMap<String, Int>()
        places.forEachIndexed { i, p -> firstIndex.putIfAbsent(p.name.lowercase(), i) }
        return places.sortedWith(compareBy({ firstIndex.getValue(it.name.lowercase()) }, { Geo.distance(near, it.pos) }))
    }

    private fun parse(json: JSONObject): List<Pair<Place, Boolean>> {
        val feats = json.optJSONArray("features") ?: return emptyList()
        return (0 until feats.length()).mapNotNull { i ->
            val f = feats.getJSONObject(i)
            val p = f.getJSONObject("properties")
            if (p.optString("osm_value") == "construction") return@mapNotNull null
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val house = p.optString("housenumber")
            val street = p.optString("street")
            val line1 = listOf(house, street).filter { it.isNotEmpty() }.joinToString(" ")
            val name = p.optString("name").ifEmpty { line1 }.ifEmpty { return@mapNotNull null }
            val area = p.optString("district").ifEmpty { p.optString("city") }
            val hood = p.optString("locality")
            val address = listOf(if (name != line1) line1 else "", hood, area).filter { it.isNotEmpty() }.distinct().joinToString(", ")
            val transit = p.optString("osm_key") in setOf("railway", "public_transport") ||
                p.optString("osm_value") in setOf("subway_entrance", "station", "stop", "platform", "stop_position", "halt")
            Place(name, address, LatLon(c.getDouble(1), c.getDouble(0))) to transit
        }
    }
}
