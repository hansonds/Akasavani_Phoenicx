package org.phoenicx.akasavani

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Favourites (in the order added), Even sound mode and last station. */
object Prefs {
    private const val FILE = "akasavani_phoenicx"
    private const val FAVS = "favs"
    private const val MODE = "level_mode"
    private const val LAST = "last_station"
    private const val SEEDED = "favs_seeded"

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

    /** First launch: put every Malayalam station in favourites. */
    fun seedFavourites(c: Context, all: List<Station>) {
        if (sp(c).getBoolean(SEEDED, false)) return
        val favs = favourites(c).toMutableList()
        all.filter { it.isMalayalam && it.key !in favs }.forEach { favs.add(it.key) }
        saveFavs(c, favs)
        sp(c).edit { putBoolean(SEEDED, true) }
    }

    fun levelMode(c: Context): Int = sp(c).getInt(MODE, Leveler.MODE_STRONG)
    fun setLevelMode(c: Context, m: Int) = sp(c).edit { putInt(MODE, m) }

    fun lastStation(c: Context): String = sp(c).getString(LAST, "").orEmpty()
    fun setLastStation(c: Context, key: String) = sp(c).edit { putString(LAST, key) }
}
