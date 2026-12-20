package org.phoenicx.akasavani;

import android.content.Context;
import android.text.Html;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Station list: bundled copy in assets, a cached copy in app storage, and a
 * refresh that reads the official Akashvani live page (with a GitHub mirror
 * of the same list as a fallback), so stream links stay current.
 */
public final class StationRepo {
    public static final String OFFICIAL_URL = "https://akashvani.gov.in/radio/live.php";
    public static final String MIRROR_URL =
            "https://raw.githubusercontent.com/codito/akashvani/main/stations.json";
    private static final String CACHE = "stations_cache.json";
    private static final int MIN_VALID = 50;

    private static List<Station> stations;

    private StationRepo() {}

    public static synchronized List<Station> get(Context c) {
        if (stations == null) stations = load(c);
        return stations;
    }

    private static List<Station> load(Context c) {
        File f = new File(c.getFilesDir(), CACHE);
        if (f.exists()) {
            try {
                List<Station> l = Station.listFromJson(readStream(new java.io.FileInputStream(f)));
                if (l.size() >= MIN_VALID) return l;
            } catch (Exception ignored) { }
        }
        try {
            return Station.listFromJson(readStream(c.getAssets().open("stations.json")));
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** Blocking; call off the main thread. Returns number of stations or -1. */
    public static int refresh(Context c) {
        List<Station> fresh = null;
        try {
            fresh = parseOfficial(httpGet(OFFICIAL_URL));
        } catch (Exception ignored) { }
        if (fresh == null || fresh.size() < MIN_VALID) {
            try {
                fresh = Station.listFromJson(httpGet(MIRROR_URL));
            } catch (Exception ignored) { }
        }
        if (fresh == null || fresh.size() < MIN_VALID) return -1;
        try {
            FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), CACHE));
            out.write(Station.listToJson(fresh).getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Exception ignored) { }
        synchronized (StationRepo.class) {
            stations = fresh;
        }
        return fresh.size();
    }

    // ---- official page parser -------------------------------------------------

    private static final Pattern CHANNELS_BLOCK =
            Pattern.compile("var\\s+channels\\s*=\\s*(\\{[\\s\\S]*?\\});");
    private static final Pattern CHANNEL_URL =
            Pattern.compile("['\"]?(\\d+)['\"]?\\s*:\\s*\\{[^}]*?live_url\\s*:\\s*['\"]([^'\"]+)['\"]");
    private static final Pattern LI =
            Pattern.compile("<li[^>]*data-channel=[\"'](\\d+)[\"'][^>]*>([\\s\\S]*?)</li>");

    static List<Station> parseOfficial(String html) {
        Map<String, String> urls = new HashMap<>();
        Matcher block = CHANNELS_BLOCK.matcher(html);
        if (block.find()) {
            Matcher m = CHANNEL_URL.matcher(block.group(1));
            while (m.find()) urls.put(m.group(1), m.group(2));
        }
        List<Station> out = new ArrayList<>();
        if (urls.isEmpty()) return out;
        Matcher li = LI.matcher(html);
        while (li.find()) {
            String id = li.group(1);
            String body = li.group(2);
            String url = urls.get(id);
            if (url == null) continue;
            String name = classText(body, "channel-name");
            if (name.isEmpty()) continue;
            out.add(new Station(id, name, url,
                    classText(body, "channel-state"),
                    classText(body, "channel-language")));
        }
        return out;
    }

    private static String classText(String body, String cls) {
        Matcher m = Pattern.compile("class=[\"'][^\"']*\\b" + cls
                + "\\b[^\"']*[\"'][^>]*>([\\s\\S]*?)</").matcher(body);
        if (!m.find()) return "";
        String t = Html.fromHtml(m.group(1)).toString();
        return t.replace("\u200b", "").replaceAll("\\s+", " ").trim();
    }

    // ---- io -------------------------------------------------------------------

    static String httpGet(String u) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(u).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(20000);
        con.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Mobile Safari/537.36");
        try {
            if (con.getResponseCode() != 200) throw new Exception("HTTP " + con.getResponseCode());
            return readStream(con.getInputStream());
        } finally {
            con.disconnect();
        }
    }

    static String readStream(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
