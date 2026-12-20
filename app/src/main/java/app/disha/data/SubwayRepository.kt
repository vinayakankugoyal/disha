package app.disha.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

sealed interface SubwayState {
    data class Loading(val message: String, val progress: Float?) : SubwayState
    class Ready(val data: SubwayData, val linesGeoJson: String, val stationsGeoJson: String) : SubwayState
    data class Failed(val message: String) : SubwayState
}

/**
 * Keeps the MTA subway schedule on the phone. Downloads it on first launch, then refreshes it
 * in the background once it is a week old (the old copy stays usable meanwhile).
 */
class SubwayRepository(context: Context) {
    private val dir = File(context.filesDir, "subway").apply { mkdirs() }
    private val tmp = File(context.cacheDir, "gtfs")
    private val dataFile = File(dir, "subway.bin")
    private val linesFile = File(dir, "lines.geojson")
    private val stationsFile = File(dir, "stations.geojson")

    private val _state = MutableStateFlow<SubwayState>(SubwayState.Loading("Loading subway map", null))
    val state: StateFlow<SubwayState> = _state

    suspend fun load() = withContext(Dispatchers.IO) {
        val cached = runCatching { readCache() }.getOrNull()
        if (cached != null) {
            _state.value = cached
            if (System.currentTimeMillis() - cached.data.importedAt < REFRESH_MS) return@withContext
        }
        try {
            _state.value = download(showProgress = cached == null)
        } catch (e: Exception) {
            if (cached == null) _state.value = SubwayState.Failed("Couldn't download the subway schedule. Check your connection.")
        }
    }

    private fun readCache(): SubwayState.Ready? {
        if (!dataFile.exists() || !linesFile.exists() || !stationsFile.exists()) return null
        val data = DataInputStream(dataFile.inputStream().buffered()).use { SubwayData.read(it) }
        return SubwayState.Ready(data, linesFile.readText(), stationsFile.readText())
    }

    private fun download(showProgress: Boolean): SubwayState.Ready {
        fun report(msg: String, p: Float) { if (showProgress) _state.value = SubwayState.Loading(msg, p) }
        tmp.deleteRecursively(); tmp.mkdirs()
        val conn = URL(FEED_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: 6_000_000L
            var read = 0L
            ZipInputStream(conn.inputStream.buffered()).use { zip ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    File(tmp, entry.name.substringAfterLast('/')).outputStream().use { out ->
                        while (true) {
                            val k = zip.read(buf); if (k < 0) break
                            out.write(buf, 0, k)
                        }
                    }
                    read = entry.compressedSize.takeIf { it > 0 }?.let { read + it } ?: read
                    report("Downloading subway schedule", 0.4f * (read.toFloat() / total).coerceAtMost(1f))
                }
            }
        } finally {
            conn.disconnect()
        }
        val result = GtfsImporter.import(tmp) { report("Preparing subway map", 0.4f + 0.6f * it) }
        writeAtomically(dataFile) { f -> DataOutputStream(f.outputStream().buffered()).use { result.data.write(it) } }
        writeAtomically(linesFile) { it.writeText(result.linesGeoJson) }
        writeAtomically(stationsFile) { it.writeText(result.stationsGeoJson) }
        tmp.deleteRecursively()
        return SubwayState.Ready(result.data, result.linesGeoJson, result.stationsGeoJson)
    }

    private fun writeAtomically(target: File, write: (File) -> Unit) {
        val t = File(target.parentFile, target.name + ".tmp")
        write(t)
        if (!t.renameTo(target)) { target.delete(); t.renameTo(target) }
    }

    companion object {
        const val FEED_URL = "https://rrgtfsfeeds.s3.amazonaws.com/gtfs_subway.zip"
        private const val REFRESH_MS = 7L * 24 * 3600 * 1000
    }
}
