package org.phoenicx.akasavani

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Favourites (added only by the user, in the order added), Even sound mode and last station. */
object Prefs {
    private const val FILE = "akasavani_phoenicx"
    private const val FAVS = "favs"
    private const val MODE = "level_mode"
    private const val LAST = "last_station"
    private const val SEEDED = "favs_seeded"
    private const val AUTO_UNDONE = "auto_favs_undone"
    private const val CLEAR_AM = "clear_am"

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun favourites(c: Context): List<String> =
        sp(c).getString(FAVS, "").orEmpty().split("\n").filter { it.isNotEmpty() }

    private fun saveFavs(c: Context, favs: List<String>) =
        sp(c).edit { putString(FAVS, favs.joinToString("\n")) }

    /** @return the new favourites list. */
    fun toggleFavourite(c: Context, s: Station): List<String> {
        val favs = favourites(c).toMutableList()
        if (!favs.remove(s.key)) favs.add(s.key)
        saveFavs(c, favs)
        return favs
    }

    /**
     * Earlier versions filled Favourites with every Malayalam station on first
     * launch. Favourites are the user's own choice, so remove that automatic
     * list once, unless the user has changed it since.
     */
    fun undoAutoFavourites(c: Context, all: List<Station>) {
        val p = sp(c)
        if (p.getBoolean(AUTO_UNDONE, false)) return
        if (p.getBoolean(SEEDED, false)) {
            val auto = all.filter { it.isMalayalam }.map { it.key }.toSet()
            val favs = favourites(c)
            if (favs.isNotEmpty() && favs.toSet() == auto) saveFavs(c, emptyList())
        }
        p.edit { putBoolean(AUTO_UNDONE, true) }
    }

    fun levelMode(c: Context): Int = sp(c).getInt(MODE, Leveler.MODE_STRONG)
    fun setLevelMode(c: Context, m: Int) = sp(c).edit { putInt(MODE, m) }

    /** Smooth/clean filter for AM stations (on by default). */
    fun clearAm(c: Context): Boolean = sp(c).getBoolean(CLEAR_AM, true)
    fun setClearAm(c: Context, on: Boolean) = sp(c).edit { putBoolean(CLEAR_AM, on) }

    fun lastStation(c: Context): String = sp(c).getString(LAST, "").orEmpty()
    fun setLastStation(c: Context, key: String) = sp(c).edit { putString(LAST, key) }
}
