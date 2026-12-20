package org.phoenicx.akasavani

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Even sound modes, shared by the UI, settings and the player. */
object Leveler {
    const val MODE_OFF = 0
    const val MODE_NORMAL = 1
    const val MODE_STRONG = 2

    fun label(mode: Int) = when (mode) {
        MODE_OFF -> "Off"
        MODE_NORMAL -> "Normal"
        else -> "Strong"
    }
}

/**
 * The app's sound engine. It sits in the player's audio path and sees every
 * sample before it reaches the speaker.
 *
 * Clear voice (AM stations): a gentle high-pass at 80 Hz removes hum and
 * rumble, and a smooth 6.8 kHz low-pass removes the hiss and the crackly
 * "kirukiruppu" artefacts of low-bitrate AM streams, which carry no useful
 * sound above that anyway.
 *
 * Even sound:
 * 1. Measures loudness the way the ITU-R BS.1770 standard does (K-weighting,
 *    400 ms windows, gated 3 s short-term loudness), so the gaps between
 *    words do not count as "quiet".
 * 2. Slowly moves the gain so everything plays at one target loudness:
 *    quiet talk is lifted, loud ads are turned down.
 * 3. Looks 1 second ahead, so it turns an ad down before it is heard.
 *
 * Output: a smooth look-ahead peak limiter (5 ms) that lowers the level just
 * before a peak instead of chopping it, so loud parts stay clean, with a soft
 * clipper as a last safety net.
 */
@OptIn(UnstableApi::class)
class LoudnessProcessor : BaseAudioProcessor() {

    @Volatile var mode: Int = Leveler.MODE_STRONG
    @Volatile var smooth: Boolean = false

    private var channels = 0
    private var sampleRate = 0
    private var blockFrames = 0
    private var frameInBlock = 0
    private var blockEnergy = 0.0

    // K-weighting filter (two biquads) on the mono sidechain.
    private val kb = DoubleArray(6)
    private val ka = DoubleArray(4)
    private val kz = DoubleArray(4)

    // Clear-voice filters: high-pass 80 Hz + 4th-order Butterworth low-pass 6.8 kHz.
    private val cb = DoubleArray(9)
    private val ca = DoubleArray(6)
    private var cz = DoubleArray(0)

    // Loudness history.
    private val blocks = DoubleArray(4)       // last four 100 ms blocks -> 400 ms window
    private var blockCount = 0
    private val windows = DoubleArray(30)     // last 30 windows -> 3 s
    private var windowCount = 0
    private var windowPos = 0

    // Gain.
    private var gainDb = 0.0
    private var gainLin = 1.0
    private var gainStep = 0.0

    // 1 s look-ahead delay line for Even sound.
    private var delay = FloatArray(0)
    private var delayFrames = 0
    private var delayPos = 0

    // 5 ms look-ahead limiter.
    private var limFrames = 1
    private var limBuf = FloatArray(0)
    private var limPos = 0
    private var limFrame = 0L
    private var dqIdx = LongArray(0)
    private var dqVal = DoubleArray(0)
    private var dqHead = 0
    private var dqSize = 0
    private var limEnv = 1.0
    private var limAttack = 0.0
    private var limRelease = 0.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET   // leave other formats untouched
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        val fmt = inputAudioFormat
        if (fmt.sampleRate != sampleRate || fmt.channelCount != channels) {
            sampleRate = fmt.sampleRate
            channels = fmt.channelCount
            blockFrames = maxOf(1, sampleRate / 10)
            delayFrames = sampleRate
            delay = FloatArray(delayFrames * channels)
            limFrames = maxOf(1, sampleRate / 200)
            limBuf = FloatArray(limFrames * channels)
            dqIdx = LongArray(limFrames + 2)
            dqVal = DoubleArray(limFrames + 2)
            cz = DoubleArray(channels * 6)
            limAttack = 1 - exp(-1.0 / (0.0015 * sampleRate))
            limRelease = 1 - exp(-1.0 / (0.15 * sampleRate))
            designKWeighting(sampleRate.toDouble())
            designClearVoice(sampleRate.toDouble())
        } else {
            delay.fill(0f)
            limBuf.fill(0f)
            cz.fill(0.0)
        }
        delayPos = 0
        limPos = 0
        limFrame = 0
        dqHead = 0
        dqSize = 0
        limEnv = 1.0
        kz.fill(0.0)
        frameInBlock = 0
        blockEnergy = 0.0
        blockCount = 0
        windowCount = 0
        windowPos = 0
        gainLin = 10.0.pow(gainDb / 20)
        gainStep = 0.0
    }

    override fun onReset() {
        sampleRate = 0
        channels = 0
        gainDb = 0.0
        gainLin = 1.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val start = inputBuffer.position()
        val end = inputBuffer.limit()
        val size = end - start
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val ch = channels
        val frames = size / (2 * ch)
        val bypass = mode == Leveler.MODE_OFF
        val clean = smooth
        val x = DoubleArray(ch)
        var pos = start
        for (f in 0 until frames) {
            // --- read input, optional clear-voice filtering -------------------
            var mono = 0.0
            for (c in 0 until ch) {
                var v = inputBuffer.getShort(pos + 2 * c) / 32768.0
                if (clean) v = clearVoice(v, c)
                x[c] = v
                mono += v
            }
            mono /= ch

            // --- sidechain: K-weighted loudness ---------------------------------
            var y = kb[0] * mono + kz[0]
            kz[0] = kb[1] * mono - ka[0] * y + kz[1]
            kz[1] = kb[2] * mono - ka[1] * y
            val k1 = y
            y = kb[3] * k1 + kz[2]
            kz[2] = kb[4] * k1 - ka[2] * y + kz[3]
            kz[3] = kb[5] * k1 - ka[3] * y
            blockEnergy += y * y

            // --- Even sound gain on the 1 s delayed signal -------------------
            val g = if (bypass) 1.0 else gainLin
            val dBase = delayPos * ch
            val lBase = limPos * ch
            var peak = 0.0
            for (c in 0 until ch) {
                val v = delay[dBase + c] * g
                delay[dBase + c] = x[c].toFloat()
                if (abs(v) > peak) peak = abs(v)
                // swap into the limiter's 5 ms look-ahead line
                val oldest = limBuf[lBase + c]
                limBuf[lBase + c] = v.toFloat()
                x[c] = oldest.toDouble()      // reuse x[] for the sample leaving the limiter
            }
            delayPos++
            if (delayPos == delayFrames) delayPos = 0

            // --- look-ahead limiter: sliding minimum of the gain needed --------
            val need = if (peak > CEILING) CEILING / peak else 1.0
            while (dqSize > 0 && dqVal[(dqHead + dqSize - 1) % dqVal.size] >= need) dqSize--
            dqIdx[(dqHead + dqSize) % dqIdx.size] = limFrame
            dqVal[(dqHead + dqSize) % dqVal.size] = need
            dqSize++
            while (dqIdx[dqHead] < limFrame - limFrames) { dqHead = (dqHead + 1) % dqIdx.size; dqSize-- }
            val target = dqVal[dqHead]
            limEnv += (target - limEnv) * (if (target < limEnv) limAttack else limRelease)
            limFrame++
            limPos++
            if (limPos == limFrames) limPos = 0

            for (c in 0 until ch) {
                val o = softClip(x[c] * limEnv)
                out.putShort((o * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
            }

            gainLin += gainStep
            frameInBlock++
            if (frameInBlock == blockFrames) endOfBlock()
            pos += 2 * ch
        }
        inputBuffer.position(end)
        out.flip()
    }

    private fun clearVoice(input: Double, c: Int): Double {
        var v = input
        val z = c * 6
        for (s in 0 until 3) {
            val b = s * 3
            val a = s * 2
            val zi = z + s * 2
            val o = cb[b] * v + cz[zi]
            cz[zi] = cb[b + 1] * v - ca[a] * o + cz[zi + 1]
            cz[zi + 1] = cb[b + 2] * v - ca[a + 1] * o
            v = o
        }
        return v
    }

    private fun softClip(v: Double): Double {
        val a = abs(v)
        if (a <= CEILING) return v
        val r = CEILING + (1 - CEILING) * tanh((a - CEILING) / (1 - CEILING))
        return if (v < 0) -r else r
    }

    private fun endOfBlock() {
        val blk = blockEnergy / blockFrames
        blockEnergy = 0.0
        frameInBlock = 0

        blocks[blockCount % 4] = blk
        blockCount++
        val n = minOf(blockCount, 4)
        var win = 0.0
        for (i in 0 until n) win += blocks[i]
        win /= n
        windows[windowPos] = win
        windowPos = (windowPos + 1) % windows.size
        if (windowCount < windows.size) windowCount++

        val m = mode
        if (m != Leveler.MODE_OFF) {
            val mom = lufs(win)
            if (mom > GATE_LUFS) {            // hold the gain during silence
                // Gated short-term loudness: absolute gate, then -10 LU relative gate.
                var sum = 0.0
                var cnt = 0
                for (i in 0 until windowCount) if (windows[i] > GATE_ENERGY) { sum += windows[i]; cnt++ }
                val rel = (sum / cnt) * 0.1
                sum = 0.0
                cnt = 0
                for (i in 0 until windowCount) if (windows[i] > GATE_ENERGY && windows[i] > rel) { sum += windows[i]; cnt++ }
                val st = lufs(sum / cnt)

                val strong = m == Leveler.MODE_STRONG
                val boost = if (strong) 15.0 else 9.0
                val cut = if (strong) 24.0 else 14.0
                val up = (if (strong) 10.0 else 4.0) * 0.1     // dB per 100 ms
                val down = (if (strong) 60.0 else 40.0) * 0.1
                val eff = maxOf(st, mom - MARGIN, lufs(blk) - MARGIN - 3.0)
                val desired = (TARGET - eff).coerceIn(-cut, boost)
                val step = desired - gainDb
                gainDb += if (step > 0) minOf(step, up) else maxOf(step, -down)
            }
        }
        val next = if (m == Leveler.MODE_OFF) 1.0 else 10.0.pow(gainDb / 20)
        gainStep = (next - gainLin) / blockFrames
    }

    private fun lufs(energy: Double) = -0.691 + 10 * log10(energy + 1e-12)

    /** ITU-R BS.1770 K-weighting for any sample rate (high shelf + high pass). */
    private fun designKWeighting(fs: Double) {
        val a = 10.0.pow(4.0 / 40)
        var w0 = 2 * Math.PI * 1500.0 / fs
        var al = sin(w0) / (2 * (1 / sqrt(2.0)))
        var c = cos(w0)
        val sa = sqrt(a)
        var a0 = (a + 1) - (a - 1) * c + 2 * sa * al
        kb[0] = a * ((a + 1) + (a - 1) * c + 2 * sa * al) / a0
        kb[1] = -2 * a * ((a - 1) + (a + 1) * c) / a0
        kb[2] = a * ((a + 1) + (a - 1) * c - 2 * sa * al) / a0
        ka[0] = 2 * ((a - 1) - (a + 1) * c) / a0
        ka[1] = ((a + 1) - (a - 1) * c - 2 * sa * al) / a0
        w0 = 2 * Math.PI * 38.0 / fs
        al = sin(w0) / (2 * 0.5)
        c = cos(w0)
        a0 = 1 + al
        kb[3] = (1 + c) / 2 / a0
        kb[4] = -(1 + c) / a0
        kb[5] = (1 + c) / 2 / a0
        ka[2] = -2 * c / a0
        ka[3] = (1 - al) / a0
    }

    /** High-pass 80 Hz (Q 0.707) + two low-pass stages making a 4th-order Butterworth at 6.8 kHz. */
    private fun designClearVoice(fs: Double) {
        fun set(stage: Int, hp: Boolean, f: Double, q: Double) {
            val fc = minOf(f, fs * 0.45)
            val w0 = 2 * Math.PI * fc / fs
            val al = sin(w0) / (2 * q)
            val c = cos(w0)
            val a0 = 1 + al
            val b = stage * 3
            val a = stage * 2
            if (hp) {
                cb[b] = (1 + c) / 2 / a0; cb[b + 1] = -(1 + c) / a0; cb[b + 2] = (1 + c) / 2 / a0
            } else {
                cb[b] = (1 - c) / 2 / a0; cb[b + 1] = (1 - c) / a0; cb[b + 2] = (1 - c) / 2 / a0
            }
            ca[a] = -2 * c / a0
            ca[a + 1] = (1 - al) / a0
        }
        set(0, true, 80.0, 0.7071)
        set(1, false, 6800.0, 0.5412)
        set(2, false, 6800.0, 1.3066)
    }

    private companion object {
        const val TARGET = -20.0         // LUFS: leaves headroom so the limiter rarely works
        const val MARGIN = 6.0
        const val GATE_LUFS = -50.0
        val GATE_ENERGY = 10.0.pow((GATE_LUFS + 0.691) / 10)
        const val CEILING = 0.89         // -1 dBFS
    }
}
