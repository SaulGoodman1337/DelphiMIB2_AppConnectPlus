package de.mib2mods.aafahrzeug.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import kotlin.math.max

/**
 * Gezeichnete Bilder fuer die AA-Sound-Seiten (Vorlagen der Car App Library kennen keine Regler).
 * Alles als Bitmap mit transparentem Hintergrund, helle Linien + Akzent Cyan/Violett wie die Handy-App,
 * damit es im dunklen AA-Design gut aussieht. Die Bilder zeigen den aktuellen Zustand
 * (Klangkurve, Hoerposition, Wert als Bogen) und werden bei jeder Aenderung neu gezeichnet.
 */
object SoundArt {
    const val CYAN = 0xFF00E5FF.toInt()
    const val VIOLET = 0xFF7C4DFF.toInt()
    private const val DIM = 0x55FFFFFF
    private const val FAINT = 0x22FFFFFF

    private fun icon(b: Bitmap) = CarIcon.Builder(IconCompat.createWithBitmap(b)).build()

    private fun paint(color: Int, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        if (stroke > 0) { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    }

    /**
     * Klangkurve: 4 Saeulen (Sub, Bass, Mitten, Hoehen, je -9..9) um eine Nulllinie und eine
     * weiche Kurve darueber. [active] = kraeftige Farbe, sonst gedimmt.
     */
    fun eq(v: IntArray, active: Boolean = true, size: Int = 256, labels: Boolean = false): CarIcon {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val pad = size * 0.1f
        val top = pad; val bottom = size - pad - if (labels) size * 0.12f else 0f
        val mid = (top + bottom) / 2
        val h = (bottom - top) / 2
        val w = (size - 2 * pad) / v.size
        c.drawLine(pad, mid, size - pad, mid, paint(DIM, size / 128f))
        val acc = if (active) CYAN else 0x99FFFFFF.toInt()
        val bar = paint(acc)
        val xs = FloatArray(v.size); val ys = FloatArray(v.size)
        for (i in v.indices) {
            val x0 = pad + i * w + w * 0.22f
            val x1 = pad + (i + 1) * w - w * 0.22f
            val y = mid - h * (v[i].coerceIn(-9, 9) / 9f)
            bar.alpha = if (active) 150 else 90
            c.drawRoundRect(RectF(x0, minOf(y, mid) - 1, x1, max(y, mid) + 1), w * 0.12f, w * 0.12f, bar)
            xs[i] = (x0 + x1) / 2; ys[i] = y
        }
        val p = Path().apply {
            moveTo(pad, ys[0])
            lineTo(xs[0], ys[0])
            for (i in 1 until xs.size) {
                val cx = (xs[i - 1] + xs[i]) / 2
                cubicTo(cx, ys[i - 1], cx, ys[i], xs[i], ys[i])
            }
            lineTo(size - pad, ys.last())
        }
        c.drawPath(p, paint(if (active) Color.WHITE else 0xAAFFFFFF.toInt(), size / 40f))
        if (labels) {
            val t = paint(0xCCFFFFFF.toInt()).apply { textSize = size * 0.09f; textAlign = Paint.Align.CENTER }
            listOf("Sub", "Bass", "Mid", "Höh").forEachIndexed { i, s -> if (i < xs.size) c.drawText(s, xs[i], size - pad * 0.5f, t) }
        }
        return icon(b)
    }

    /**
     * Draufsicht Innenraum: 4 Sitze, Hoerposition als leuchtender Punkt.
     * [bal] -9 links .. +9 rechts, [fad] -9 hinten .. +9 vorn.
     */
    fun focus(bal: Int, fad: Int, active: Boolean = true, size: Int = 256): CarIcon {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val body = RectF(size * 0.24f, size * 0.06f, size * 0.76f, size * 0.94f)
        c.drawRoundRect(body, size * 0.16f, size * 0.16f, paint(FAINT))
        c.drawRoundRect(body, size * 0.16f, size * 0.16f, paint(DIM, size / 64f))
        // Frontscheibe
        c.drawLine(size * 0.32f, size * 0.24f, size * 0.68f, size * 0.24f, paint(DIM, size / 48f))
        val seat = paint(0x44FFFFFF)
        for ((cx, cy) in listOf(0.38f to 0.40f, 0.62f to 0.40f, 0.38f to 0.68f, 0.62f to 0.68f)) {
            c.drawRoundRect(RectF(size * (cx - 0.08f), size * (cy - 0.08f), size * (cx + 0.08f), size * (cy + 0.08f)), size * 0.04f, size * 0.04f, seat)
        }
        val x = size * (0.5f + 0.2f * bal.coerceIn(-9, 9) / 9f)
        val y = size * (0.54f - 0.24f * fad.coerceIn(-9, 9) / 9f)
        val acc = if (active) CYAN else 0xAAFFFFFF.toInt()
        val glow = paint(acc)
        for ((r, a) in listOf(0.17f to 30, 0.11f to 60, 0.065f to 255)) {
            glow.alpha = if (active) a else a / 2
            c.drawCircle(x, y, size * r, glow)
        }
        return icon(b)
    }

    /**
     * Wert als Bogen (270 Grad) mit grosser Zahl in der Mitte. Bei Bereichen mit Vorzeichen
     * waechst der Bogen von oben (0) nach links/rechts.
     */
    fun dial(v: Int?, r: IntRange, text: String, size: Int = 400): CarIcon {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val sw = size * 0.075f
        val box = RectF(sw, sw, size - sw, size - sw)
        c.drawArc(box, 135f, 270f, false, paint(0x33FFFFFF, sw))
        if (v != null && r.last > r.first) {
            val f = (v.coerceIn(r.first, r.last) - r.first).toFloat() / (r.last - r.first)
            val arc = paint(CYAN, sw)
            if (r.first < 0) {
                val zero = (0 - r.first).toFloat() / (r.last - r.first)
                val a0 = 135f + 270f * zero
                val a1 = 135f + 270f * f
                c.drawArc(box, minOf(a0, a1), max(1f, kotlin.math.abs(a1 - a0)), false, arc)
            } else c.drawArc(box, 135f, max(1f, 270f * f), false, arc)
        }
        val t = paint(Color.WHITE).apply { textSize = size * 0.3f; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        c.drawText(text, size / 2f, size / 2f + t.textSize * 0.35f, t)
        val s = paint(0x99FFFFFF.toInt()).apply { textSize = size * 0.08f; textAlign = Paint.Align.CENTER }
        c.drawText("${r.first}", size * 0.26f, size * 0.93f, s)
        c.drawText("${r.last}", size * 0.74f, size * 0.93f, s)
        return icon(b)
    }

    /** Pegel als Text-Balken fuer Listenzeilen, z. B. "▰▰▰▰▱▱▱▱▱▱  12". */
    fun bar(v: Int?, r: IntRange, cells: Int = 10): String {
        if (v == null || r.last <= r.first) return "▱".repeat(cells)
        val n = Math.round((v.coerceIn(r.first, r.last) - r.first).toFloat() / (r.last - r.first) * cells)
        return "▰".repeat(n) + "▱".repeat(cells - n)
    }
}
