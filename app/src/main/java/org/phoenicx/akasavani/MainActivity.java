package org.phoenicx.akasavani;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity implements RadioService.Listener {
    // Palette: deep navy with saffron-gold accent.
    private static final int BG = 0xFF0B1020, SURFACE = 0xFF141A2E, SURFACE2 = 0xFF1C2340,
            STROKE = 0xFF263056, ACCENT = 0xFFFFB020, ACCENT2 = 0xFFFF8A00,
            TEXT = 0xFFF4F6FB, SUB = 0xFF8E97B5, LIVE = 0xFFFF4D5E, PLAYING_BG = 0xFF2A2412;
    private static final int[] AVATAR = {0xFF3B5BDB, 0xFF0CA678, 0xFFE8590C, 0xFFAE3EC9,
            0xFF1098AD, 0xFFD6336C, 0xFF5C940D, 0xFF7048E8, 0xFFF08C00, 0xFF2F9E44};

    private static final String[] TABS = {"Favourites", "Malayalam", "FM", "National", "All"};
    private int tab = 0;
    private String query = "";

    private final List<Station> shown = new ArrayList<>();
    private final List<TextView> tabViews = new ArrayList<>();
    private Adapter adapter;
    private EditText search;
    private ImageView clearSearch;
    private LinearLayout emptyBox;
    private TextView emptyTitle, emptySub;
    private TextView barTitle, barSub, barAvatar, volPct;
    private ImageView playIcon, volIcon;
    private ProgressBar barProgress;
    private SeekBar volume;
    private final TextView[] levelSeg = new TextView[3];
    private AudioManager audio;
    private boolean volReceiverOn = false;

    private final BroadcastReceiver volReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { syncVolume(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        List<Station> all = StationRepo.get(this);
        Prefs.seedFavourites(this, all);
        setContentView(buildUi());
        selectTab(Prefs.favourites(this).isEmpty() ? 1 : 0);
        askNotificationPermission();
        refreshListInBackground(false);
    }

    @Override protected void onResume() {
        super.onResume();
        RadioService.setListener(this);
        if (!volReceiverOn) {
            IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(volReceiver, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(volReceiver, f);
            volReceiverOn = true;
        }
        syncVolume();
        updateLevelSeg();
        onRadioState();
    }

    @Override protected void onPause() {
        RadioService.setListener(null);
        if (volReceiverOn) {
            try { unregisterReceiver(volReceiver); } catch (Exception ignored) { }
            volReceiverOn = false;
        }
        super.onPause();
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            syncVolume();
        }
        return super.onKeyUp(keyCode, event);
    }

    // ------------------------------------------------------------ helpers ----
    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private TextView text(CharSequence s, float sp, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif" + (style == 2 ? "-medium" : ""),
                style == 1 ? Typeface.BOLD : Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private GradientDrawable stroked(int color, int stroke, float r) {
        GradientDrawable g = round(color, r);
        g.setStroke(dp(1), stroke);
        return g;
    }

    private Drawable ripple(Drawable content, float r) {
        GradientDrawable mask = round(Color.WHITE, r);
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, mask);
    }

    private ImageView icon(int res, int tint, int sizeDp) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setColorFilter(tint);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    private ImageView iconButton(int res) {
        ImageView v = icon(res, TEXT, 40);
        v.setPadding(dp(9), dp(9), dp(9), dp(9));
        v.setBackground(ripple(round(SURFACE, 20), 20));
        return v;
    }

    private static int avatarColor(Station s) {
        return AVATAR[Math.abs((s.state + s.name).hashCode()) % AVATAR.length];
    }

    private static String initials(String name) {
        String[] skip = {"akashvani", "air", "fm", "rainbow", "gold", "the"};
        List<String> words = new ArrayList<>();
        for (String w : name.split("[\\s\\-]+")) {
            String lw = w.toLowerCase(Locale.ROOT);
            boolean drop = false;
            for (String s : skip) if (s.equals(lw)) drop = true;
            if (!drop && !w.isEmpty() && Character.isLetterOrDigit(w.charAt(0))) words.add(w);
        }
        if (words.isEmpty()) {
            for (String w : name.split("\\s+")) if (!w.isEmpty()) words.add(w);
        }
        if (words.isEmpty()) return "?";
        String a = words.get(0);
        String r = a.substring(0, 1);
        if (words.size() > 1) r += words.get(1).substring(0, 1);
        else if (a.length() > 1) r += a.substring(1, 2);
        return r.toUpperCase(Locale.ROOT);
    }

    private TextView avatar(int sizeDp) {
        TextView t = text("", sizeDp / 2.9f, Color.WHITE, 1);
        t.setGravity(Gravity.CENTER);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return t;
    }

    private void paintAvatar(TextView t, Station s, int sizeDp) {
        t.setText(s == null ? "♪" : initials(s.name));
        int c = s == null ? ACCENT2 : avatarColor(s);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{lighten(c), c});
        g.setCornerRadius(dp(sizeDp * 0.32f));
        t.setBackground(g);
    }

    private static int lighten(int c) {
        int r = Math.min(255, Color.red(c) + 50), g = Math.min(255, Color.green(c) + 50),
                b = Math.min(255, Color.blue(c) + 50);
        return Color.rgb(r, g, b);
    }

    // ---------------------------------------------------------------- UI -----
    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        // Header
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(20), dp(16), dp(14), dp(12));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        SpannableString title = new SpannableString("AKASAVANI PHOENICX");
        title.setSpan(new ForegroundColorSpan(ACCENT), 0, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView tv = text(title, 21, TEXT, 1);
        tv.setLetterSpacing(0.06f);
        titles.addView(tv);
        TextView st = text("All India Radio • live & steady volume", 12.5f, SUB, 0);
        st.setPadding(0, dp(5), 0, 0);
        titles.addView(st);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView refresh = iconButton(R.drawable.ic_refresh);
        refresh.setContentDescription("Update station list");
        refresh.setOnClickListener(v -> refreshListInBackground(true));
        top.addView(refresh);
        ImageView about = iconButton(R.drawable.ic_info);
        about.setContentDescription("About");
        ((LinearLayout.LayoutParams) about.getLayoutParams()).leftMargin = dp(8);
        about.setOnClickListener(v -> showAbout());
        top.addView(about);
        root.addView(top);

        // Search box
        LinearLayout sbox = new LinearLayout(this);
        sbox.setGravity(Gravity.CENTER_VERTICAL);
        sbox.setBackground(stroked(SURFACE, STROKE, 14));
        sbox.setPadding(dp(14), 0, dp(6), 0);
        sbox.addView(icon(R.drawable.ic_search, SUB, 20));
        search = new EditText(this);
        search.setHint("Search stations, states, languages");
        search.setHintTextColor(SUB);
        search.setTextColor(TEXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(dp(10), dp(12), dp(6), dp(12));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) {
                query = e.toString().trim().toLowerCase(Locale.ROOT);
                clearSearch.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                rebuild();
            }
        });
        sbox.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        clearSearch = icon(R.drawable.ic_close, SUB, 36);
        clearSearch.setPadding(dp(8), dp(8), dp(8), dp(8));
        clearSearch.setVisibility(View.GONE);
        clearSearch.setOnClickListener(v -> {
            search.setText("");
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(search.getWindowToken(), 0);
        });
        sbox.addView(clearSearch);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(dp(16), 0, dp(16), dp(10));
        root.addView(sbox, slp);

        // Tabs
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(16), 0, dp(16), dp(8));
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = text(TABS[i], 14, TEXT, 2);
            t.setPadding(dp(16), dp(9), dp(16), dp(9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(8);
            t.setOnClickListener(v -> selectTab(idx));
            tabs.addView(t, lp);
            tabViews.add(t);
        }
        hs.addView(tabs);
        root.addView(hs);

        // List area with empty state on top
        FrameLayout listArea = new FrameLayout(this);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setPadding(dp(12), dp(2), dp(12), dp(12));
        list.setClipToPadding(false);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setVerticalScrollBarEnabled(false);
        adapter = new Adapter();
        list.setAdapter(adapter);
        listArea.addView(list, new FrameLayout.LayoutParams(-1, -1));
        emptyBox = new LinearLayout(this);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyBox.setPadding(dp(32), dp(56), dp(32), dp(32));
        ImageView ei = icon(R.drawable.ic_star_border, STROKE, 56);
        emptyBox.addView(ei);
        emptyTitle = text("", 17, TEXT, 2);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyTitle.setPadding(0, dp(14), 0, dp(6));
        emptySub = text("", 14, SUB, 0);
        emptySub.setGravity(Gravity.CENTER);
        emptySub.setLineSpacing(dp(3), 1f);
        emptyBox.addView(emptyTitle);
        emptyBox.addView(emptySub);
        emptyBox.setVisibility(View.GONE);
        listArea.addView(emptyBox, new FrameLayout.LayoutParams(-1, -2));
        root.addView(listArea, new LinearLayout.LayoutParams(-1, 0, 1));

        root.addView(buildPlayer());
        return root;
    }

    private View buildPlayer() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{SURFACE2, SURFACE});
        float r = dp(26);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(dp(1), STROKE);
        card.setBackground(bg);
        card.setElevation(dp(16));
        card.setPadding(dp(18), dp(16), dp(18), dp(14));

        // Row 1: avatar, station, play button
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        barAvatar = avatar(52);
        paintAvatar(barAvatar, null, 52);
        row.addView(barAvatar);
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(14), 0, dp(8), 0);
        barTitle = text("Pick a station", 17, TEXT, 1);
        barTitle.setSingleLine(true);
        barTitle.setEllipsize(TextUtils.TruncateAt.END);
        barSub = text("Tap any station to start listening", 13, SUB, 0);
        barSub.setSingleLine(true);
        barSub.setEllipsize(TextUtils.TruncateAt.END);
        barSub.setPadding(0, dp(6), 0, 0);
        info.addView(barTitle);
        info.addView(barSub);
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

        FrameLayout playWrap = new FrameLayout(this);
        View playBg = new View(this);
        GradientDrawable pg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFFC54D, ACCENT2});
        pg.setShape(GradientDrawable.OVAL);
        playBg.setBackground(ripple(pg, 30));
        playWrap.addView(playBg, new FrameLayout.LayoutParams(dp(60), dp(60)));
        playIcon = new ImageView(this);
        playIcon.setImageResource(R.drawable.ic_play);
        playIcon.setColorFilter(0xFF1A1206);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER);
        playWrap.addView(playIcon, ilp);
        barProgress = new ProgressBar(this);
        barProgress.setIndeterminate(true);
        barProgress.setIndeterminateTintList(ColorStateList.valueOf(0xFF1A1206));
        barProgress.setVisibility(View.GONE);
        playWrap.addView(barProgress, new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER));
        playBg.setContentDescription("Play or stop");
        playBg.setOnClickListener(v -> togglePlay());
        row.addView(playWrap, new LinearLayout.LayoutParams(dp(60), dp(60)));
        card.addView(row);

        // Row 2: volume
        LinearLayout vrow = new LinearLayout(this);
        vrow.setGravity(Gravity.CENTER_VERTICAL);
        vrow.setPadding(0, dp(16), 0, 0);
        volIcon = icon(R.drawable.ic_volume_up, SUB, 36);
        volIcon.setPadding(dp(6), dp(6), dp(6), dp(6));
        volIcon.setContentDescription("Mute");
        volIcon.setOnClickListener(v -> toggleMute());
        vrow.addView(volIcon);
        volume = new SeekBar(this);
        volume.setMax(Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)));
        volume.setProgressTintList(ColorStateList.valueOf(ACCENT));
        volume.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF3A4470));
        volume.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        volume.setSplitTrack(false);
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) {
                    try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0); }
                    catch (SecurityException ignored) { }
                }
                showVolume(p);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        vrow.addView(volume, new LinearLayout.LayoutParams(0, -2, 1));
        volPct = text("", 13, TEXT, 2);
        volPct.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        vrow.addView(volPct, new LinearLayout.LayoutParams(dp(44), -2));
        card.addView(vrow);

        // Row 3: Even sound segmented control
        LinearLayout lrow = new LinearLayout(this);
        lrow.setGravity(Gravity.CENTER_VERTICAL);
        lrow.setPadding(dp(4), dp(10), 0, 0);
        lrow.addView(icon(R.drawable.ic_tune, SUB, 20));
        TextView ll = text("Even sound", 13.5f, TEXT, 2);
        ll.setPadding(dp(10), 0, dp(8), 0);
        lrow.addView(ll, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(round(0xFF0E1428, 12));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        String[] labels = {"Off", "Normal", "Strong"};
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView t = text(labels[i], 13, SUB, 2);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(13), dp(7), dp(13), dp(7));
            t.setOnClickListener(v -> setLevel(mode));
            levelSeg[i] = t;
            seg.addView(t);
        }
        lrow.addView(seg);
        card.addView(lrow);
        return card;
    }

    // -------------------------------------------------------------- tabs -----
    private void selectTab(int i) {
        tab = i;
        rebuild();
    }

    private int countFor(int t, List<Station> all) {
        if (t == 0) {
            int n = 0;
            List<String> f = Prefs.favourites(this);
            for (Station s : all) if (f.contains(s.key())) n++;
            return n;
        }
        int n = 0;
        for (Station s : all) if (inTab(t, s)) n++;
        return n;
    }

    private static boolean inTab(int t, Station s) {
        switch (t) {
            case 1: return s.isMalayalam();
            case 2: return s.isFm();
            case 3: return s.isNational();
            default: return true;
        }
    }

    private void paintTabs(List<Station> all) {
        for (int k = 0; k < tabViews.size(); k++) {
            TextView t = tabViews.get(k);
            boolean on = k == tab;
            String label = (k == 0 ? "★ " : "") + TABS[k] + "  " + countFor(k, all);
            SpannableString sp = new SpannableString(label);
            int cut = label.lastIndexOf("  ");
            sp.setSpan(new ForegroundColorSpan(on ? 0x991A1206 : SUB), cut, label.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setText(sp);
            if (on) {
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{0xFFFFC54D, ACCENT2});
                g.setCornerRadius(dp(20));
                t.setBackground(g);
                t.setTextColor(0xFF1A1206);
            } else {
                t.setBackground(ripple(stroked(SURFACE, STROKE, 20), 20));
                t.setTextColor(TEXT);
            }
        }
    }

    private void rebuild() {
        shown.clear();
        List<Station> all = StationRepo.get(this);
        if (tab == 0) {
            Map<String, Station> byKey = new HashMap<>();
            for (Station s : all) byKey.put(s.key(), s);
            for (String k : Prefs.favourites(this)) {
                Station s = byKey.get(k);
                if (s != null && matches(s)) shown.add(s);
            }
        } else {
            for (Station s : all) if (inTab(tab, s) && matches(s)) shown.add(s);
        }
        paintTabs(all);
        adapter.notifyDataSetChanged();
        if (shown.isEmpty()) {
            if (tab == 0 && query.isEmpty()) {
                emptyTitle.setText("No favourites yet");
                emptySub.setText("Tap the ☆ next to any station and it will appear here.");
            } else {
                emptyTitle.setText("No stations found");
                emptySub.setText("Try another name, state or language.");
            }
            emptyBox.setVisibility(View.VISIBLE);
        } else {
            emptyBox.setVisibility(View.GONE);
        }
    }

    private boolean matches(Station s) {
        if (query.isEmpty()) return true;
        return (s.name + " " + s.state + " " + s.lang).toLowerCase(Locale.ROOT).contains(query);
    }

    // ------------------------------------------------------------ actions ----
    private void play(Station s) {
        Intent i = new Intent(this, RadioService.class).setAction(RadioService.ACTION_PLAY)
                .putExtra(RadioService.EXTRA_NAME, s.name)
                .putExtra(RadioService.EXTRA_SUB, s.subtitle())
                .putExtra(RadioService.EXTRA_KEY, s.key())
                .putExtra(RadioService.EXTRA_URL, s.url);
        startServiceCompat(i);
    }

    private void togglePlay() {
        int st = RadioService.state;
        if (st == RadioService.ST_PLAYING || st == RadioService.ST_BUFFERING) {
            startServiceCompat(new Intent(this, RadioService.class).setAction(RadioService.ACTION_STOP));
            return;
        }
        Station s = findByKey(RadioService.curKey.isEmpty() ? Prefs.lastStation(this) : RadioService.curKey);
        if (s == null && !shown.isEmpty()) s = shown.get(0);
        if (s != null) play(s);
    }

    private Station findByKey(String key) {
        if (key == null || key.isEmpty()) return null;
        for (Station s : StationRepo.get(this)) if (s.key().equals(key)) return s;
        return null;
    }

    private void startServiceCompat(Intent i) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    // -------------------------------------------------------------- volume ---
    private int lastVolBeforeMute = -1;

    private void syncVolume() {
        if (volume == null) return;
        int v = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        volume.setProgress(v);
        showVolume(v);
    }

    private void showVolume(int v) {
        int max = Math.max(1, volume.getMax());
        int pct = Math.round(v * 100f / max);
        volPct.setText(pct + "%");
        volIcon.setImageResource(v == 0 ? R.drawable.ic_volume_off
                : pct < 50 ? R.drawable.ic_volume_down : R.drawable.ic_volume_up);
        volIcon.setColorFilter(v == 0 ? LIVE : SUB);
    }

    private void toggleMute() {
        int v = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        try {
            if (v > 0) {
                lastVolBeforeMute = v;
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
            } else {
                int back = lastVolBeforeMute > 0 ? lastVolBeforeMute
                        : Math.max(1, volume.getMax() / 2);
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, back, 0);
            }
        } catch (SecurityException ignored) { }
        syncVolume();
    }

    // ------------------------------------------------------------ leveler ----
    private void setLevel(int m) {
        if (!Leveler.supported()) {
            Toast.makeText(this, "Even sound needs Android 9 or newer", Toast.LENGTH_SHORT).show();
            return;
        }
        if (m == Prefs.levelMode(this)) return;
        Prefs.setLevelMode(this, m);
        updateLevelSeg();
        if (RadioService.state != RadioService.ST_IDLE) {
            startServiceCompat(new Intent(this, RadioService.class).setAction(RadioService.ACTION_LEVEL));
        }
        String msg;
        switch (m) {
            case Leveler.MODE_OFF: msg = "Even sound off: original stream volume"; break;
            case Leveler.MODE_NORMAL: msg = "Normal: gentle levelling"; break;
            default: msg = "Strong: ads and programmes at the same level";
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void updateLevelSeg() {
        int m = Leveler.supported() ? Prefs.levelMode(this) : Leveler.MODE_OFF;
        for (int i = 0; i < 3; i++) {
            boolean on = i == m;
            levelSeg[i].setBackground(on ? round(ACCENT, 9) : null);
            levelSeg[i].setTextColor(on ? 0xFF1A1206 : SUB);
        }
    }

    // -------------------------------------------------------------- misc -----
    private void refreshListInBackground(final boolean manual) {
        if (manual) Toast.makeText(this, "Updating station list…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final int n = StationRepo.refresh(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing()) return;
                rebuild();
                if (manual) {
                    Toast.makeText(MainActivity.this, n > 0
                            ? "Station list updated: " + n + " stations"
                            : "Could not update now. Using the saved list.", Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void showAbout() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("AKASAVANI PHOENICX " + versionName())
                .setMessage("Live Akashvani (All India Radio) stations in one place, with "
                        + "favourites, an in-app volume control and Even sound, which keeps ads "
                        + "and programmes at the same loudness.\n\n"
                        + "Unofficial app. Streams and the station list come from the public "
                        + "Akashvani live page (akashvani.gov.in).\n\n"
                        + "Made by Phoenicx · phoenicx.org")
                .setPositiveButton("OK", null)
                .setNeutralButton("Visit phoenicx.org", (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://phoenicx.org")));
                    } catch (Exception ignored) { }
                })
                .show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    public void onRadioState() {
        if (barTitle == null) return;
        int st = RadioService.state;
        Station cur = findByKey(RadioService.curKey.isEmpty() ? Prefs.lastStation(this) : RadioService.curKey);
        barTitle.setText(cur != null ? cur.name
                : RadioService.curName.isEmpty() ? "Pick a station" : RadioService.curName);
        paintAvatar(barAvatar, cur, 52);
        boolean active = st == RadioService.ST_PLAYING || st == RadioService.ST_BUFFERING;
        String place = cur != null ? cur.subtitle() : "";
        switch (st) {
            case RadioService.ST_PLAYING: {
                SpannableString s = new SpannableString("● LIVE" + (place.isEmpty() ? "" : "   " + place));
                s.setSpan(new ForegroundColorSpan(LIVE), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                barSub.setText(s);
                break;
            }
            case RadioService.ST_BUFFERING:
                barSub.setText(RadioService.errorText.isEmpty() ? "Connecting…" : RadioService.errorText);
                break;
            case RadioService.ST_ERROR:
                barSub.setText(RadioService.errorText);
                break;
            default:
                barSub.setText(cur == null ? "Tap any station to start listening" : "Stopped • tap play to listen");
        }
        barProgress.setVisibility(st == RadioService.ST_BUFFERING ? View.VISIBLE : View.GONE);
        playIcon.setVisibility(st == RadioService.ST_BUFFERING ? View.INVISIBLE : View.VISIBLE);
        playIcon.setImageResource(active ? R.drawable.ic_stop : R.drawable.ic_play);
        adapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------ adapter ----
    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                h = new Holder();
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(4), dp(10));
                h.avatar = avatar(46);
                row.addView(h.avatar);
                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(14), 0, dp(6), 0);
                h.name = text("", 15.5f, TEXT, 2);
                h.name.setSingleLine(true);
                h.name.setEllipsize(TextUtils.TruncateAt.END);
                h.sub = text("", 12.5f, SUB, 0);
                h.sub.setSingleLine(true);
                h.sub.setEllipsize(TextUtils.TruncateAt.END);
                h.sub.setPadding(0, dp(5), 0, 0);
                col.addView(h.name);
                col.addView(h.sub);
                row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                h.eq = new EqView(MainActivity.this);
                row.addView(h.eq, new LinearLayout.LayoutParams(dp(20), dp(18)));
                h.star = icon(R.drawable.ic_star_border, SUB, 44);
                h.star.setPadding(dp(11), dp(11), dp(11), dp(11));
                row.addView(h.star);
                row.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
                h.row = row;
                row.setTag(h);
                convert = row;
            } else {
                h = (Holder) convert.getTag();
            }
            final Station s = shown.get(pos);
            boolean current = s.key().equals(RadioService.curKey)
                    && RadioService.state != RadioService.ST_IDLE;
            boolean playing = current && RadioService.state == RadioService.ST_PLAYING;
            paintAvatar(h.avatar, s, 46);
            h.name.setText(s.name);
            h.name.setTextColor(current ? ACCENT : TEXT);
            h.sub.setText(s.subtitle());
            h.eq.setVisibility(current ? View.VISIBLE : View.GONE);
            h.eq.setRunning(playing);
            boolean fav = Prefs.isFavourite(MainActivity.this, s);
            h.star.setImageResource(fav ? R.drawable.ic_star : R.drawable.ic_star_border);
            h.star.setColorFilter(fav ? ACCENT : SUB);
            h.star.setContentDescription(fav ? "Remove from favourites" : "Add to favourites");
            GradientDrawable bg = current ? stroked(PLAYING_BG, 0x66FFB020, 16) : round(SURFACE, 16);
            h.row.setBackground(new InsetDrawable(ripple(bg, 16), 0, dp(4), 0, dp(4)));
            h.row.setOnClickListener(v -> play(s));
            h.star.setOnClickListener(v -> {
                boolean nowFav = Prefs.toggleFavourite(MainActivity.this, s);
                Toast.makeText(MainActivity.this, nowFav ? "Added to favourites" : "Removed from favourites",
                        Toast.LENGTH_SHORT).show();
                rebuild();
            });
            return convert;
        }
    }

    private static final class Holder {
        LinearLayout row;
        TextView avatar, name, sub;
        ImageView star;
        EqView eq;
    }

    /** Small animated equaliser shown next to the station that is playing. */
    private static final class EqView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private ValueAnimator anim;
        private float t = 0f;
        private boolean running;

        EqView(Context c) {
            super(c);
            p.setColor(ACCENT);
        }

        void setRunning(boolean on) {
            if (on == running) return;
            running = on;
            if (on) {
                anim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
                anim.setDuration(1100);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setInterpolator(new LinearInterpolator());
                anim.addUpdateListener(a -> { t = (float) a.getAnimatedValue(); invalidate(); });
                anim.start();
            } else if (anim != null) {
                anim.cancel();
                anim = null;
                t = 0f;
                invalidate();
            }
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            anim = null;
            running = false;
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float bw = w / 5f;
            float[] phase = {0f, 1.9f, 3.7f};
            for (int i = 0; i < 3; i++) {
                float lvl = running ? 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(t * (1 + i * 0.35f) + phase[i])) : 0.35f;
                float left = i * 2 * bw;
                r.set(left, h - h * lvl, left + bw, h);
                c.drawRoundRect(r, bw / 2, bw / 2, p);
            }
        }
    }
}
