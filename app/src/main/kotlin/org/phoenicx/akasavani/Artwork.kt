package org.phoenicx.akasavani

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * Colourful cover picture for the lock screen and notification player.
 * Android colours the whole media player from this picture, so each station
 * gets its own bright colour, its initials and the app name.
 */
object Artwork {
    private const val SIZE = 640
    private val colors = intArrayOf(
        0xFF3B5BDB.toInt(), 0xFF0CA678.toInt(), 0xFFE8590C.toInt(), 0xFFAE3EC9.toInt(), 0xFF1098AD.toInt(),
        0xFFD6336C.toInt(), 0xFF5C940D.toInt(), 0xFF7048E8.toInt(), 0xFFF08C00.toInt(), 0xFF2F9E44.toInt(),
    )
    private var cacheKey = ""
    private var cache: Bitmap? = null

    @Synchronized
    fun forStation(name: String, state: String): Bitmap {
        val key = "$name|$state"
        cache?.let { if (key == cacheKey && !it.isRecycled) return it }
        val bmp = draw(name, state)
        cache = bmp
        cacheKey = key
        return bmp
    }

    private fun mix(c: Int, other: Int, t: Float): Int = Color.rgb(
        (Color.red(c) + (Color.red(other) - Color.red(c)) * t).toInt(),
        (Color.green(c) + (Color.green(other) - Color.green(c)) * t).toInt(),
        (Color.blue(c) + (Color.blue(other) - Color.blue(c)) * t).toInt(),
    )

    private fun draw(name: String, state: String): Bitmap {
        val base = colors[Math.floorMod((state + name).hashCode(), colors.size)]
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = SIZE.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Background: bright diagonal gradient in the station colour.
        p.shader = LinearGradient(0f, 0f, s, s, mix(base, Color.WHITE, 0.25f), mix(base, Color.BLACK, 0.35f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, p)

        // Warm saffron glow in one corner.
        p.shader = RadialGradient(s * 0.95f, s * 0.05f, s * 0.75f, 0x88FFB020.toInt(), 0x00FFB020, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, p)
        p.shader = null

        // Radio waves.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = s * 0.028f
        for (i in 1..3) {
            p.color = Color.argb(150 - i * 35, 255, 255, 255)
            val r = s * (0.12f + i * 0.09f)
            c.drawArc(RectF(s * 0.8f - r, s * 0.2f - r, s * 0.8f + r, s * 0.2f + r), 100f, 70f, false, p)
        }
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(s * 0.8f, s * 0.2f, s * 0.035f, p)

        // Station initials.
        p.color = Color.WHITE
        p.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        p.textAlign = Paint.Align.CENTER
        p.textSize = s * 0.34f
        p.setShadowLayer(s * 0.02f, 0f, s * 0.01f, 0x55000000)
        c.drawText(initials(name), s * 0.5f, s * 0.62f, p)
        p.clearShadowLayer()

        // App name band.
        p.color = 0x33000000
        c.drawRect(0f, s * 0.8f, s, s, p)
        p.color = 0xFFFFC54D.toInt()
        p.textSize = s * 0.058f
        p.letterSpacing = 0.12f
        p.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        c.drawText("AKASAVANI PHOENICX", s * 0.5f, s * 0.915f, p)
        return bmp
    }

    private fun initials(name: String): String = Station("", name, "", "", "").initials
}
