package org.phoenicx.akasavani;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Favourites (kept in the order added), sound leveler mode and last station. */
public final class Prefs {
    private static final String FILE = "akasavani_phoenicx";
    private static final String FAVS = "favs";
    private static final String MODE = "level_mode";
    private static final String LAST = "last_station";
    private static final String SEEDED = "favs_seeded";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static List<String> favourites(Context c) {
        String raw = sp(c).getString(FAVS, "");
        List<String> out = new ArrayList<>();
        if (raw.isEmpty()) return out;
        out.addAll(Arrays.asList(raw.split("\n")));
        return out;
    }

    private static void saveFavs(Context c, List<String> favs) {
        StringBuilder b = new StringBuilder();
        for (String f : favs) {
            if (f.isEmpty()) continue;
            if (b.length() > 0) b.append('\n');
            b.append(f);
        }
        sp(c).edit().putString(FAVS, b.toString()).apply();
    }

    public static boolean isFavourite(Context c, Station s) {
        return favourites(c).contains(s.key());
    }

    /** @return true if the station is now a favourite. */
    public static boolean toggleFavourite(Context c, Station s) {
        List<String> favs = favourites(c);
        boolean now;
        if (favs.remove(s.key())) {
            now = false;
        } else {
            favs.add(s.key());
            now = true;
        }
        saveFavs(c, favs);
        return now;
    }

    /** First launch: put every Malayalam station in favourites. */
    public static void seedFavourites(Context c, List<Station> all) {
        if (sp(c).getBoolean(SEEDED, false)) return;
        List<String> favs = favourites(c);
        for (Station s : all) {
            if (s.isMalayalam() && !favs.contains(s.key())) favs.add(s.key());
        }
        saveFavs(c, favs);
        sp(c).edit().putBoolean(SEEDED, true).apply();
    }

    public static int levelMode(Context c) {
        return sp(c).getInt(MODE, Leveler.MODE_STRONG);
    }

    public static void setLevelMode(Context c, int m) {
        sp(c).edit().putInt(MODE, m).apply();
    }

    public static String lastStation(Context c) {
        return sp(c).getString(LAST, "");
    }

    public static void setLastStation(Context c, String key) {
        sp(c).edit().putString(LAST, key).apply();
    }
}
