package org.phoenicx.akasavani

import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.util.Log

/**
 * "Even sound": keeps the sound at one steady level, so loud ads and quiet
 * talk come out about equally loud.
 *
 * Uses Android's DynamicsProcessing effect on the player's audio session:
 *  1. a slow full-band leveler (compressor with a low threshold and slow
 *     release) pulls loud parts such as ads down towards the programme level,
 *  2. make-up gain lifts the whole result back up, so quiet speech gets louder,
 *  3. a fast peak limiter at -1 dBFS stops clipping.
 *
 * With STRONG, a programme at -24 dBFS and an ad at -12 dBFS (12 dB apart)
 * come out about 2 dB apart.
 */
class Leveler {
    private var dp: DynamicsProcessing? = null
    private var session = -1

    /** (Re)attach to an audio session with the given mode. Safe to call often. */
    fun apply(audioSession: Int, mode: Int) {
        if (!supported || audioSession <= 0) return
        try {
            val cur = dp
            if (cur == null || session != audioSession) {
                release()
                dp = create(audioSession, mode)
                session = audioSession
            } else {
                configure(cur, mode)
            }
            dp?.enabled = mode != MODE_OFF
        } catch (t: Throwable) {
            Log.w("Leveler", "DynamicsProcessing failed", t)
            release()
        }
    }

    fun release() {
        dp?.let {
            runCatching { it.enabled = false; it.release() }
        }
        dp = null
        session = -1
    }

    companion object {
        const val MODE_OFF = 0
        const val MODE_NORMAL = 1
        const val MODE_STRONG = 2

        val supported: Boolean get() = Build.VERSION.SDK_INT >= 28

        fun label(mode: Int) = when (mode) {
            MODE_OFF -> "Off"
            MODE_NORMAL -> "Normal"
            else -> "Strong"
        }

        // threshold dB, ratio, attack ms, release ms, knee dB, make-up dB
        private val NORMAL = floatArrayOf(-26f, 3f, 25f, 1200f, 6f, 9f)
        private val STRONG = floatArrayOf(-34f, 8f, 10f, 1600f, 8f, 17f)

        private fun create(session: Int, mode: Int): DynamicsProcessing {
            val b = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
                2,          // channels
                false, 0,   // pre-EQ
                true, 1,    // one full-range compressor band
                false, 0,   // post-EQ
                true        // limiter
            )
            b.setPreferredFrameDuration(10f)
            val cfg = b.build()
            cfg.setInputGainAllChannelsTo(0f)
            cfg.setMbcBandAllChannelsTo(0, band(mode))
            cfg.setLimiterAllChannelsTo(limiter())
            return DynamicsProcessing(0, session, cfg)
        }

        private fun configure(dp: DynamicsProcessing, mode: Int) {
            val band = band(mode)
            val lim = limiter()
            for (ch in 0 until dp.channelCount) {
                dp.setMbcBandByChannelIndex(ch, 0, band)
                dp.setLimiterByChannelIndex(ch, lim)
            }
        }

        private fun band(mode: Int): DynamicsProcessing.MbcBand {
            val p = if (mode == MODE_NORMAL) NORMAL else STRONG
            return DynamicsProcessing.MbcBand(
                true,     // enabled
                20000f,   // cutoff: whole audio range
                p[2],     // attack ms
                p[3],     // release ms
                p[1],     // ratio
                p[0],     // threshold dB
                p[4],     // knee dB
                -90f,     // noise gate (off)
                1f,       // expander ratio (off)
                0f,       // pre-gain dB
                p[5]      // post-gain (make-up) dB
            )
        }

        private fun limiter() = DynamicsProcessing.Limiter(
            true, true, 0,
            1f,    // attack ms
            80f,   // release ms
            20f,   // ratio
            -1f,   // threshold dBFS
            0f     // post-gain
        )
    }
}
