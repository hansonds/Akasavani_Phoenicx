package org.phoenicx.akasavani;

import android.media.audiofx.DynamicsProcessing;
import android.os.Build;
import android.util.Log;

/**
 * Keeps the sound at one steady level, so loud ads and quiet talk come out
 * about equally loud.
 *
 * It uses Android's own DynamicsProcessing effect on the player's audio session:
 *  1. a slow full-band "leveler" (compressor with a low threshold and a slow
 *     release) pulls loud parts such as ads down towards the programme level,
 *  2. make-up gain lifts the whole result back up, so quiet speech gets louder,
 *  3. a fast peak limiter at -1 dBFS stops any clipping.
 *
 * Example with STRONG: a programme at -24 dBFS and an ad at -12 dBFS (12 dB
 * apart) come out about 2 dB apart.
 */
public final class Leveler {
    public static final int MODE_OFF = 0;
    public static final int MODE_NORMAL = 1;
    public static final int MODE_STRONG = 2;

    private static final String TAG = "Leveler";
    private DynamicsProcessing dp;
    private int session = -1;

    public static boolean supported() {
        return Build.VERSION.SDK_INT >= 28;
    }

    public static String label(int mode) {
        switch (mode) {
            case MODE_OFF: return "Off";
            case MODE_NORMAL: return "Normal";
            default: return "Strong";
        }
    }

    public static int next(int mode) {
        return (mode + 1) % 3;
    }

    /** (Re)attach to an audio session with the given mode. Safe to call often. */
    public void apply(int audioSession, int mode) {
        if (!supported() || audioSession <= 0) return;
        try {
            if (dp == null || session != audioSession) {
                release();
                dp = create(audioSession, mode);
                session = audioSession;
            } else {
                configure(dp, mode);
            }
            dp.setEnabled(mode != MODE_OFF);
        } catch (Throwable t) {
            Log.w(TAG, "DynamicsProcessing failed", t);
            release();
        }
    }

    public void release() {
        if (dp != null) {
            try {
                dp.setEnabled(false);
                dp.release();
            } catch (Throwable ignored) { }
        }
        dp = null;
        session = -1;
    }

    // --- parameters ---------------------------------------------------------
    // {threshold dB, ratio, attack ms, release ms, knee dB, makeup dB}
    private static final float[] NORMAL = {-26f, 3f, 25f, 1200f, 6f, 9f};
    private static final float[] STRONG = {-34f, 8f, 10f, 1600f, 8f, 17f};

    private static DynamicsProcessing create(int session, int mode) {
        DynamicsProcessing.Config.Builder b = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
                2,          // channels
                false, 0,   // pre-EQ
                true, 1,    // multi-band compressor with one full-range band
                false, 0,   // post-EQ
                true);      // limiter
        b.setPreferredFrameDuration(10f);
        DynamicsProcessing.Config cfg = b.build();
        fill(cfg, mode);
        return new DynamicsProcessing(0, session, cfg);
    }

    private static void configure(DynamicsProcessing dp, int mode) {
        DynamicsProcessing.MbcBand band = band(mode);
        DynamicsProcessing.Limiter lim = limiter();
        for (int ch = 0; ch < dp.getChannelCount(); ch++) {
            dp.setMbcBandByChannelIndex(ch, 0, band);
            dp.setLimiterByChannelIndex(ch, lim);
        }
    }

    private static void fill(DynamicsProcessing.Config cfg, int mode) {
        cfg.setInputGainAllChannelsTo(0f);
        cfg.setMbcBandAllChannelsTo(0, band(mode));
        cfg.setLimiterAllChannelsTo(limiter());
    }

    private static DynamicsProcessing.MbcBand band(int mode) {
        float[] p = mode == MODE_NORMAL ? NORMAL : STRONG;
        return new DynamicsProcessing.MbcBand(
                true,       // enabled
                20000f,     // cutoff: whole audio range
                p[2],       // attack ms
                p[3],       // release ms
                p[1],       // ratio
                p[0],       // threshold dB
                p[4],       // knee dB
                -90f,       // noise gate threshold (off)
                1f,         // expander ratio (off)
                0f,         // pre-gain dB
                p[5]);      // post-gain (make-up) dB
    }

    private static DynamicsProcessing.Limiter limiter() {
        return new DynamicsProcessing.Limiter(
                true, true, 0,
                1f,     // attack ms
                80f,    // release ms
                20f,    // ratio
                -1f,    // threshold dBFS
                0f);    // post-gain
    }
}
