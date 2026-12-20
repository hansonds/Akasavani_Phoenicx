package org.phoenicx.akasavani

import android.content.Context
import android.text.Html
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Station list: bundled copy in assets, a cached copy in app storage, and a
 * refresh that reads the official Akashvani live page (with a GitHub mirror of
 * the same list as a fallback), so stream links stay current.
 */
object StationRepo {
    private const val OFFICIAL_URL = "https://akashvani.gov.in/radio/live.php"
    private const val MIRROR_URL = "https://raw.githubusercontent.com/codito/akashvani/main/stations.json"
    private const val CACHE = "stations_cache.json"
    private const val MIN_VALID = 50

    @Volatile private var stations: List<Station>? = null

    @Synchronized
    fun get(c: Context): List<Station> {
        stations?.let { return it }
        val loaded = load(c)
        stations = loaded
        return loaded
    }

    private fun load(c: Context): List<Station> {
        val f = File(c.filesDir, CACHE)
        if (f.exists()) {
            runCatching { Station.listFromJson(f.readText()) }.getOrNull()
                ?.takeIf { it.size >= MIN_VALID }?.let { return it }
        }
        return runCatching {
            Station.listFromJson(c.assets.open("stations.json").bufferedReader().use { it.readText() })
        }.getOrDefault(emptyList())
    }

    /** Blocking; call off the main thread. Returns number of stations or -1. */
    fun refresh(c: Context): Int {
        var fresh: List<Station>? = runCatching { parseOfficial(httpGet(OFFICIAL_URL)) }.getOrNull()
        if (fresh == null || fresh.size < MIN_VALID) {
            fresh = runCatching { Station.listFromJson(httpGet(MIRROR_URL)) }.getOrNull()
        }
        if (fresh == null || fresh.size < MIN_VALID) return -1
        runCatching { File(c.filesDir, CACHE).writeText(Station.listToJson(fresh)) }
        synchronized(this) { stations = fresh }
        return fresh.size
    }

    // ---- official page parser ----------------------------------------------
    private val CHANNELS_BLOCK = Regex("var\\s+channels\\s*=\\s*(\\{[\\s\\S]*?\\});")
    private val CHANNEL_URL =
        Regex("['\"]?(\\d+)['\"]?\\s*:\\s*\\{[^}]*?live_url\\s*:\\s*['\"]([^'\"]+)['\"]")
    private val LI = Regex("<li[^>]*data-channel=[\"'](\\d+)[\"'][^>]*>([\\s\\S]*?)</li>")

    private fun parseOfficial(html: String): List<Station> {
        val block = CHANNELS_BLOCK.find(html) ?: return emptyList()
        val urls = HashMap<String, String>()
        CHANNEL_URL.findAll(block.groupValues[1]).forEach { urls[it.groupValues[1]] = it.groupValues[2] }
        if (urls.isEmpty()) return emptyList()
        val out = ArrayList<Station>()
        LI.findAll(html).forEach { m ->
            val id = m.groupValues[1]
            val body = m.groupValues[2]
            val url = urls[id] ?: return@forEach
            val name = classText(body, "channel-name")
            if (name.isEmpty()) return@forEach
            out.add(Station(id, name, url, classText(body, "channel-state"), classText(body, "channel-language")))
        }
        return out
    }

    private fun classText(body: String, cls: String): String {
        val m = Regex("class=[\"'][^\"']*\\b$cls\\b[^\"']*[\"'][^>]*>([\\s\\S]*?)</").find(body) ?: return ""
        return Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
            .replace("\u200b", "").replace(Regex("\\s+"), " ").trim()
    }

    private fun httpGet(u: String): String {
        val con = URL(u).openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 20000
        con.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Mobile Safari/537.36"
        )
        try {
            if (con.responseCode != 200) throw IllegalStateException("HTTP ${con.responseCode}")
            return con.inputStream.bufferedReader().use { it.readText() }
        } finally {
            con.disconnect()
        }
    }
}
