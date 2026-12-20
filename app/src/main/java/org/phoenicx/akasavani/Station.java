package org.phoenicx.akasavani;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One Akashvani station. */
public final class Station {
    public final String id;
    public final String name;
    public final String url;
    public final String state;
    public final String lang;

    public Station(String id, String name, String url, String state, String lang) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name.trim();
        this.url = url == null ? "" : url.trim();
        this.state = state == null ? "" : state.trim();
        this.lang = lang == null ? "" : lang.trim();
    }

    /** Stable key for favourites: stream links change, names rarely do. */
    public String key() {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    public boolean isMalayalam() {
        return lang.toLowerCase(Locale.ROOT).contains("malayalam")
                || state.equalsIgnoreCase("KERALA");
    }

    public boolean isFm() {
        String n = " " + name.toLowerCase(Locale.ROOT) + " ";
        return n.contains(" fm ") || n.contains("rainbow") || n.contains("fm gold");
    }

    public boolean isNational() {
        return state.equalsIgnoreCase("NATIONAL")
                || name.toLowerCase(Locale.ROOT).contains("news");
    }

    public String subtitle() {
        String st = state.isEmpty() ? "" : capitalize(state);
        if (lang.isEmpty()) return st;
        return st.isEmpty() ? lang : st + " • " + lang;
    }

    private static String capitalize(String s) {
        StringBuilder b = new StringBuilder();
        boolean up = true;
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) {
            b.append(up ? Character.toUpperCase(c) : c);
            up = c == ' ' || c == '&' || c == '-';
        }
        return b.toString();
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("url", url);
        o.put("state", state);
        o.put("lang", lang);
        return o;
    }

    public static List<Station> listFromJson(String json) throws JSONException {
        JSONArray a = new JSONArray(json);
        List<Station> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            // Accept both our own format and codito/akashvani's format.
            String url = o.optString("url", o.optString("stream_url", ""));
            String lang = o.optString("lang", o.optString("language", ""));
            String id = o.optString("id", o.optString("epg_id", ""));
            Station s = new Station(id, o.optString("name", ""), url,
                    o.optString("state", ""), lang.replace("\u200b", ""));
            if (!s.name.isEmpty() && s.url.startsWith("http")) out.add(s);
        }
        return out;
    }

    public static String listToJson(List<Station> list) throws JSONException {
        JSONArray a = new JSONArray();
        for (Station s : list) a.put(s.toJson());
        return a.toString();
    }
}
