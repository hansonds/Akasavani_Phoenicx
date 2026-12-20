package org.phoenicx.akasavani

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One Akashvani station. */
data class Station(
    val id: String,
    val name: String,
    val url: String,
    val state: String,
    val lang: String,
) {
    /** Stable key for favourites: stream links change, names rarely do. */
    val key: String = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

    val isMalayalam: Boolean
        get() = lang.lowercase(Locale.ROOT).contains("malayalam") || state.equals("KERALA", true)

    val isFm: Boolean
        get() {
            val n = " ${name.lowercase(Locale.ROOT)} "
            return n.contains(" fm ") || n.contains("rainbow") || n.contains("fm gold")
        }

    val isNational: Boolean
        get() = state.equals("NATIONAL", true) || name.lowercase(Locale.ROOT).contains("news")

    /** True for FM stations; everything else is treated as AM (medium wave). */
    val isFmBand: Boolean
        get() = key in MALAYALAM_FM || (key !in MALAYALAM_AM && isFm)

    /** Band shown in the Malayalam tab. */
    val malayalamBand: String
        get() = when {
            key in MALAYALAM_FM -> "FM"
            key in MALAYALAM_AM -> "AM"
            !state.equals("KERALA", true) && !state.equals("LAKSHADWEEP", true) -> "National"
            isFm -> "FM"
            else -> "AM"
        }

    val subtitle: String
        get() {
            val st = titleCase(state)
            return when {
                lang.isEmpty() -> st
                st.isEmpty() -> lang
                else -> "$st • $lang"
            }
        }

    val initials: String
        get() {
            val skip = setOf("akashvani", "air", "fm", "rainbow", "gold", "the")
            var words = name.split(Regex("[\\s\\-]+"))
                .filter { it.isNotEmpty() && it[0].isLetterOrDigit() && it.lowercase(Locale.ROOT) !in skip }
            if (words.isEmpty()) words = name.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return "?"
            val a = words[0]
            val second = when {
                words.size > 1 -> words[1].take(1)
                a.length > 1 -> a.substring(1, 2)
                else -> ""
            }
            return (a.take(1) + second).uppercase(Locale.ROOT)
        }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("url", url).put("state", state).put("lang", lang)

    companion object {
        private val MALAYALAM_FM = setOf(
            "fmrainbowkochi", "akashvanikozhikoderealfm", "vbmalayalam", "akashvanikochi",
            "akashvanidevikulam", "akashvanikannur", "akashvanimanjeri",
        )
        private val MALAYALAM_AM = setOf(
            "akashvanikerala", "akashvanicalicut", "akashvanithrissur", "akashvanikavaratti",
        )

        private fun titleCase(s: String): String {
            val b = StringBuilder()
            var up = true
            for (c in s.lowercase(Locale.ROOT)) {
                b.append(if (up) c.uppercaseChar() else c)
                up = c == ' ' || c == '&' || c == '-'
            }
            return b.toString()
        }

        fun listFromJson(json: String): List<Station> {
            val a = JSONArray(json)
            val out = ArrayList<Station>(a.length())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                // Accept both our own format and codito/akashvani's format.
                val s = Station(
                    id = o.optString("id", o.optString("epg_id", "")),
                    name = o.optString("name", "").replace("\u200b", "").trim(),
                    url = o.optString("url", o.optString("stream_url", "")).trim(),
                    state = o.optString("state", "").trim(),
                    lang = o.optString("lang", o.optString("language", "")).replace("\u200b", "").trim(),
                )
                if (s.name.isNotEmpty() && s.url.startsWith("http")) out.add(s)
            }
            return out
        }

        fun listToJson(list: List<Station>): String {
            val a = JSONArray()
            list.forEach { a.put(it.toJson()) }
            return a.toString()
        }
    }
}
