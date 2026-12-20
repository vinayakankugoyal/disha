package app.disha.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Net {
    private val UA = "Disha/${app.disha.BuildConfig.VERSION_NAME} (Android navigation app)"

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    suspend fun bytes(url: String, timeoutMs: Int = 15_000): ByteArray = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", UA)
        try {
            if (c.responseCode !in 200..299) throw HttpException(c.responseCode)
            c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    suspend fun getJson(url: String, timeoutMs: Int = 15_000): JSONObject = JSONObject(String(bytes(url, timeoutMs)))

    suspend fun postJson(url: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 20_000
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Content-Type", "application/json")
        try {
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { String(it.readBytes()) } ?: ""
            if (code !in 200..299) throw HttpException(code, text)
            JSONObject(text)
        } finally { c.disconnect() }
    }
}

class HttpException(val code: Int, val body: String = "") : Exception("HTTP $code")
