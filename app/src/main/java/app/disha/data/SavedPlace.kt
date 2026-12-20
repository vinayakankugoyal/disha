package app.disha.data

import org.json.JSONArray
import org.json.JSONObject

/** A place the user starred, under the name they gave it. */
data class SavedPlace(val nickname: String, val place: Place)

/** The same place, even if a later search puts it a few metres away. */
fun Place.sameAs(o: Place) = name == o.name && address == o.address && Geo.distance(pos, o.pos) < 100

/** Home first, then Work, then the rest in the order they were saved. */
fun List<SavedPlace>.ordered() = sortedBy { when (it.nickname.trim().lowercase()) { "home" -> 0; "work" -> 1; else -> 2 } }

/** How places are kept in SharedPreferences. */
object PlaceJson {
    fun of(p: Place): JSONObject = JSONObject().put("n", p.name).put("a", p.address).put("lat", p.pos.lat).put("lon", p.pos.lon)
        .put("k", p.kind.name).put("s", p.stationIndex).put("r", p.routes.joinToString(" "))

    fun place(o: JSONObject) = Place(
        o.getString("n"), o.getString("a"), LatLon(o.getDouble("lat"), o.getDouble("lon")),
        Place.Kind.valueOf(o.getString("k")), o.getInt("s"), o.getString("r").split(' ').filter { it.isNotEmpty() },
    )

    fun places(list: List<Place>): String = JSONArray().also { a -> list.forEach { a.put(of(it)) } }.toString()
    fun places(s: String?): List<Place> = parse(s) { place(it) }

    fun saved(list: List<SavedPlace>): String = JSONArray().also { a -> list.forEach { a.put(of(it.place).put("nick", it.nickname)) } }.toString()
    fun saved(s: String?): List<SavedPlace> = parse(s) { SavedPlace(it.getString("nick"), place(it)) }

    private fun <T> parse(s: String?, item: (JSONObject) -> T): List<T> = runCatching {
        val arr = JSONArray(s ?: "[]")
        (0 until arr.length()).map { item(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())
}
