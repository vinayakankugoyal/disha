package app.disha.map

import android.content.Context

/** Fills the map style template (assets/map/style.json) with a day or night palette. */
object MapStyle {

    private val day = mapOf(
        "land" to "#EEEBE5",
        "landuse" to "#EAE6DF",
        "park" to "#CDE5C3",
        "pitch" to "#BFDDB3",
        "sand" to "#F1E8D3",
        "water" to "#A3CDEB",
        "waterLabel" to "#4A7699",
        "path" to "#C9C2B6",
        "roadCasing" to "#D5CEC2",
        "roadMinor" to "#FFFFFF",
        "roadMajor" to "#FFFFFF",
        "motorway" to "#FFE9B8",
        "motorwayCasing" to "#E6C784",
        "rail" to "#C4BEB4",
        "buildingLow" to "#D9D3C9",
        "buildingMid" to "#E2DED7",
        "buildingHigh" to "#E4EBF4",
        "subwayCasing" to "#FFFFFF",
        "stationFill" to "#FFFFFF",
        "stationStroke" to "#2B2F36",
        "stationLabel" to "#1E2228",
        "roadLabel" to "#6B7079",
        "poiLabel" to "#7A7F87",
        "placeLabel" to "#4D525A",
        "labelHalo" to "#FFFFFF",
        "accent" to "#3D5AFE",
        "walk" to "#3D5AFE",
        "routeCasing" to "#FFFFFF",
        "destBuilding" to "#FF8A1F",
        "dayBuildings" to "visible",
        "nightBuildings" to "none",
    )

    private val night = mapOf(
        "land" to "#12161E",
        "landuse" to "#181D27",
        "park" to "#1A2E25",
        "pitch" to "#1E3829",
        "sand" to "#1E1D1A",
        "water" to "#0D2238",
        "waterLabel" to "#5A7FA3",
        "path" to "#3A4252",
        "roadCasing" to "#12161E",
        "roadMinor" to "#2C3341",
        "roadMajor" to "#3A4354",
        "motorway" to "#4E4636",
        "motorwayCasing" to "#1A1814",
        "rail" to "#3A4150",
        "buildingLow" to "#4A3585",
        "buildingMid" to "#5E3FA8",
        "buildingHigh" to "#7A52C9",
        "subwayCasing" to "#0E1117",
        "stationFill" to "#F4F5F7",
        "stationStroke" to "#0E1117",
        "stationLabel" to "#E8EBF0",
        "roadLabel" to "#A6ADBA",
        "poiLabel" to "#8F96A3",
        "placeLabel" to "#A3AAB6",
        "labelHalo" to "#0E1117",
        "accent" to "#8296FF",
        "walk" to "#A9B6FF",
        "routeCasing" to "#0E1117",
        "destBuilding" to "#FF8F2E",
        "dayBuildings" to "none",
        "nightBuildings" to "visible",
    )

    /**
     * Picks one of the cartoon variants per building, from its height. (Not its id: overlapping
     * parts of one building usually share a height, and parts that looked different would flicker
     * against each other where their walls and roofs coincide.)
     */
    private fun byBuilding(values: List<String>): String {
        val variant = "[\"%\", [\"round\", [\"coalesce\", [\"get\", \"render_height\"], 0]], ${values.size}]"
        val stops = values.mapIndexed { i, v -> "$i, \"$v\"" }.joinToString(", ")
        return "[\"match\", $variant, $stops, \"${values[0]}\"]"
    }

    private val buildingArt = mapOf(
        "wallColor" to byBuilding(BuildingArt.walls),
        "roofColor" to byBuilding(BuildingArt.roofs),
    )

    private val numbers = mapOf(
        false to mapOf("lightIntensity" to "0.45", "buildingOpacity" to "1", "lightColor" to "\"#FFF8EE\"") + buildingArt,
        true to mapOf("lightIntensity" to "0.55", "buildingOpacity" to "1", "lightColor" to "\"#FFFFFF\"") + buildingArt,
    )

    fun json(context: Context, dark: Boolean): String {
        var s = context.assets.open("map/style.json").bufferedReader().use { it.readText() }
        for ((k, v) in if (dark) night else day) s = s.replace("\"@$k\"", "\"$v\"")
        for ((k, v) in numbers.getValue(dark)) s = s.replace("\"@$k\"", v)
        check(!Regex("\"@[a-zA-Z]+\"").containsMatchIn(s)) { "Unfilled style token" }
        return s
    }
}
