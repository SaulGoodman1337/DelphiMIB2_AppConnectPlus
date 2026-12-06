package de.mib2mods.aafahrzeug.dash

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.SignalDef
import de.mib2mods.aafahrzeug.data.Signals
import java.util.Locale
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Zeichnet eine Dashboard-Seite mit animierten Instrumenten auf ein
 * android.graphics.Canvas. Benutzt vom AA-Dashboard (Surface von Android Auto,
 * ca. 30 Bilder/s) und von der Vorschau in der Handy-App, damit beide gleich
 * aussehen.
 *
 * Animation: jeder Zeiger folgt seinem Messwert gedaempft (Zeitkonstante
 * 0,22 s, kein Ueberschwingen), beim Seitenwechsel faehrt jedes Instrument
 * einmal Vollausschlag und zurueck (Startanimation wie beim Kombi), eine
 * Spitzenmarke merkt sich den Hoechstwert und sinkt langsam ab. Werte ohne
 * aktuelle Daten (aelter als 10 s) werden abgedunkelt und zeigen "--".
 */
class DashRenderer(private val density: Float = 1f) {
    private class Anim {
        var shown = Double.NaN
        var peak = Double.NaN
        val hist = FloatArray(120) { Float.NaN }
        var histPos = 0
        var lastHist = 0L
    }

    /** true = keine Startanimation und keine Daempfung (Schnappschuss fuers Startbildschirm-Widget). */
    var instant = false

    private val anims = HashMap<String, Anim>()
    private var pageKey = ""
    private var pageStart = 0L
    private var lastFrame = 0L

    private val bgTop = Color.rgb(10, 14, 22)
    private val bgBottom = Color.rgb(4, 6, 10)
    private val accentA = Color.rgb(0, 229, 255)
    private val accentB = Color.rgb(124, 77, 255)
    private val warnC = Color.rgb(255, 82, 82)
    private val track = Color.argb(40, 255, 255, 255)
    private val textMain = Color.rgb(236, 241, 247)
    private val textDim = Color.argb(150, 200, 210, 225)

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val rect = RectF()
    private val path = Path()
    private val m = Matrix()

    /** Zeichnet die Seite; [index]/[count] fuer die Seitenpunkte unten. */
    fun draw(c: Canvas, x0: Float, y0: Float, w: Float, h: Float, page: DashPage, index: Int, count: Int, now: Long = System.currentTimeMillis()) {
        val dt = if (lastFrame == 0L) 0.016 else min(0.2, (now - lastFrame) / 1000.0)
        lastFrame = now
        val key = page.name + page.gauges.joinToString { it.key + it.style }
        if (key != pageKey) {
            pageKey = key; pageStart = now
        }
        background(c, x0, y0, w, h)
        val n = page.gauges.size
        val dotsH = if (count > 1) 18f * density else 0f
        val areaH = h - dotsH
        if (n == 0) {
            center(c, "Keine Instrumente auf dieser Seite", x0 + w / 2, y0 + areaH / 2, 18f * density, textDim)
        } else {
            val cols = when (n) { 1 -> 1; 2 -> 2; 3 -> 3; 4 -> 2; else -> 3 }
            val rows = (n + cols - 1) / cols
            val cw = w / cols
            val ch = areaH / rows
            for (i in 0 until n) {
                val r = i / cols
                val inRow = if (r == rows - 1) n - r * cols else cols
                val off = (cols - inRow) * cw / 2
                val gx = x0 + off + (i % cols) * cw
                val gy = y0 + r * ch
                gauge(c, page.gauges[i], i, gx, gy, cw, ch, now, dt)
            }
        }
        if (count > 1) dots(c, x0 + w / 2, y0 + h - dotsH / 2, index, count)
    }

    private fun background(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        p.shader = LinearGradient(x, y, x, y + h, bgTop, bgBottom, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        c.drawRect(x, y, x + w, y + h, p)
        p.shader = RadialGradient(x + w * 0.5f, y + h * 0.15f, max(w, h) * 0.7f, Color.argb(36, 0, 180, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(x, y, x + w, y + h, p)
        p.shader = null
    }

    private fun dots(c: Canvas, cx: Float, cy: Float, index: Int, count: Int) {
        val gap = 14f * density
        val start = cx - gap * (count - 1) / 2
        for (i in 0 until count) {
            p.style = Paint.Style.FILL
            p.color = if (i == index) accentA else track
            c.drawCircle(start + i * gap, cy, if (i == index) 3.5f * density else 2.5f * density, p)
        }
    }

    private fun anim(i: Int, g: GaugeCfg) = anims.getOrPut("$i:${g.key}") { Anim() }

    /** Wert fuer den Zeiger inkl. Startanimation und Daempfung. */
    private fun step(a: Anim, target: Double?, lo: Double, hi: Double, now: Long, dt: Double): Double {
        if (instant) {
            val g = (target ?: lo).coerceIn(lo, hi)
            a.shown = g
            if (target != null) a.peak = target
            return g
        }
        val t = (now - pageStart) / 1000.0
        val sweep = when {
            t < 0.6 -> lo + (hi - lo) * ease(t / 0.6)
            t < 1.2 -> hi - (hi - lo) * ease((t - 0.6) / 0.6) * (1 - ((target ?: lo) - lo) / (hi - lo)).coerceIn(0.0, 1.0)
            else -> Double.NaN
        }
        val goal = (target ?: lo).coerceIn(lo - (hi - lo) * 0.02, hi + (hi - lo) * 0.02)
        if (!sweep.isNaN()) {
            a.shown = sweep
        } else {
            if (a.shown.isNaN()) a.shown = goal
            a.shown += (goal - a.shown) * (1 - exp(-dt / 0.22))
        }
        if (target != null) {
            a.peak = if (a.peak.isNaN() || target > a.peak) target else a.peak - (hi - lo) * 0.01 * dt
            if (a.peak < target) a.peak = target
        }
        if (target != null && now - a.lastHist > 500) {
            a.lastHist = now
            a.hist[a.histPos] = target.toFloat()
            a.histPos = (a.histPos + 1) % a.hist.size
        }
        return a.shown
    }

    private fun ease(t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        return 1 - (1 - x) * (1 - x) * (1 - x)
    }

    private fun fmt(v: Double, d: Int) = String.format(Locale.GERMANY, "%.${d}f", v)

    private fun gauge(c: Canvas, g: GaugeCfg, i: Int, x: Float, y: Float, w: Float, h: Float, now: Long, dt: Double) {
        val def = Signals.def(g.key) ?: SignalDef(g.key, g.key, "", 0.0, 100.0)
        val lo = g.min ?: def.min
        val hi = (g.max ?: def.max).let { if (it <= lo) lo + 1 else it }
        val s = DataHub.get(g.key)
        val target = s?.value
        val a = anim(i, g)
        val shown = step(a, target, lo, hi, now, dt)
        val frac = ((shown - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()
        val warn = def.warn != null && target != null && target >= def.warn
        val text = valueText(s, target, def)
        val pad = min(w, h) * 0.06f
        val ix = x + pad; val iy = y + pad; val iw = w - 2 * pad; val ih = h - 2 * pad
        card(c, ix, iy, iw, ih, warn)
        when (g.style) {
            GaugeStyle.RING -> ring(c, ix, iy, iw, ih, frac, text, def, warn, target == null, ((a.peak - lo) / (hi - lo)).toFloat())
            GaugeStyle.NEEDLE -> needle(c, ix, iy, iw, ih, frac, text, def, lo, hi, warn, target == null)
            GaugeStyle.BAR -> bar(c, ix, iy, iw, ih, frac, text, def, warn, target == null)
            GaugeStyle.DIGITAL -> digital(c, ix, iy, iw, ih, a, text, def, lo, hi, warn, target == null)
        }
    }

    /** "--" ohne Wert; Texte wie "<50" (Oel unter Anzeigegrenze) unveraendert, sonst Zahl. */
    private fun valueText(s: de.mib2mods.aafahrzeug.data.Sample?, target: Double?, def: SignalDef): String = when {
        target == null -> "--"
        s != null && (s.text.startsWith("<") || s.text.startsWith(">")) -> s.text.trim()
        else -> fmt(target, def.decimals)
    }

    /**
     * Kompaktansicht: Zahlenkacheln fuer kleine Flaechen (geteilter Bildschirm).
     * Jede Kachel: Name oben, grosse Zahl mit Einheit, unten ein duenner
     * animierter Balken (Skala des Signals), rot ab Warnschwelle.
     */
    fun drawCompact(c: Canvas, x0: Float, y0: Float, w: Float, h: Float, keys: List<String>, now: Long = System.currentTimeMillis()) {
        val dt = if (lastFrame == 0L) 0.016 else min(0.2, (now - lastFrame) / 1000.0)
        lastFrame = now
        val key = "compact:" + keys.joinToString()
        if (key != pageKey) { pageKey = key; pageStart = now }
        background(c, x0, y0, w, h)
        val n = keys.size
        if (n == 0) { center(c, "Keine Werte gewählt (Handy-App, Dashboard)", x0 + w / 2, y0 + h / 2, 14f * density, textDim); return }
        val wide = w / h > 1.3f
        val cols = when {
            n <= 2 -> n
            n <= 4 -> if (wide) n else 2
            n <= 6 -> 3
            else -> 4
        }
        val rows = (n + cols - 1) / cols
        val cw = w / cols
        val ch = h / rows
        for (i in 0 until n) {
            val r = i / cols
            val inRow = if (r == rows - 1) n - r * cols else cols
            val off = (cols - inRow) * cw / 2
            tile(c, keys[i], i, x0 + off + (i % cols) * cw, y0 + r * ch, cw, ch, now, dt)
        }
    }

    private fun tile(c: Canvas, k: String, i: Int, x: Float, y: Float, w: Float, h: Float, now: Long, dt: Double) {
        val def = Signals.def(k) ?: SignalDef(k, k, "", 0.0, 100.0)
        val lo = def.min
        val hi = if (def.max <= lo) lo + 1 else def.max
        val s = DataHub.get(k)
        val target = s?.value
        val a = anims.getOrPut("c$i:$k") { Anim() }
        val shown = step(a, target, lo, hi, now, dt)
        val frac = ((shown - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()
        val warn = def.warn != null && target != null && target >= def.warn
        val dim = target == null
        val pad = min(w, h) * 0.05f
        val ix = x + pad; val iy = y + pad; val iw = w - 2 * pad; val ih = h - 2 * pad
        card(c, ix, iy, iw, ih, warn)
        // Name
        lp.textAlign = Paint.Align.LEFT
        lp.color = textDim
        lp.textSize = min(ih * 0.17f, 15f * density * 1.4f)
        val lx = ix + iw * 0.08f
        var label = def.label
        while (label.length > 3 && lp.measureText(label) > iw * 0.84f) label = label.dropLast(2) + "…"
        c.drawText(label, lx, iy + ih * 0.24f, lp)
        // Zahl + Einheit
        val text = valueText(s, target, def)
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = ih * 0.44f
        val unitSize = ih * 0.17f
        lp.textSize = unitSize
        val unitW = if (def.unit.isEmpty()) 0f else lp.measureText(" " + def.unit)
        while (tp.textSize > 8f && tp.measureText(text) + unitW > iw * 0.86f) tp.textSize *= 0.92f
        tp.color = if (dim) textDim else if (warn) warnC else textMain
        val by = iy + ih * 0.72f
        c.drawText(text, lx, by, tp)
        if (def.unit.isNotEmpty()) {
            lp.color = textDim
            c.drawText(" " + def.unit, lx + tp.measureText(text), by, lp)
        }
        // Balken
        val bh = max(3f * density, ih * 0.05f)
        val bx = lx; val bw = iw * 0.84f; val bt = iy + ih * 0.84f
        rect.set(bx, bt, bx + bw, bt + bh)
        p.style = Paint.Style.FILL
        p.shader = null
        p.color = track
        c.drawRoundRect(rect, bh / 2, bh / 2, p)
        if (!dim) {
            rect.set(bx, bt, bx + max(bh, bw * frac), bt + bh)
            p.shader = if (warn) null else LinearGradient(bx, 0f, bx + bw, 0f, accentA, accentB, Shader.TileMode.CLAMP)
            p.color = warnC
            c.drawRoundRect(rect, bh / 2, bh / 2, p)
            p.shader = null
        }
    }

    private fun card(c: Canvas, x: Float, y: Float, w: Float, h: Float, warn: Boolean) {
        rect.set(x, y, x + w, y + h)
        val r = 18f * density
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(x, y, x, y + h, Color.argb(34, 255, 255, 255), Color.argb(10, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * density
        p.color = if (warn) Color.argb(160, 255, 82, 82) else Color.argb(28, 255, 255, 255)
        c.drawRoundRect(rect, r, r, p)
    }

    private fun accentShader(cx: Float, cy: Float, startDeg: Float, warn: Boolean): Shader {
        val sg = SweepGradient(cx, cy, if (warn) intArrayOf(Color.rgb(255, 171, 64), warnC, warnC) else intArrayOf(accentA, accentB, accentA),
            floatArrayOf(0f, 0.75f, 1f))
        m.setRotate(startDeg, cx, cy)
        sg.setLocalMatrix(m)
        return sg
    }

    private fun labels(c: Canvas, cx: Float, top: Float, bottom: Float, size: Float, text: String, def: SignalDef, dim: Boolean) {
        tp.textSize = size
        tp.color = if (dim) textDim else textMain
        tp.textAlign = Paint.Align.CENTER
        c.drawText(text, cx, top, tp)
        lp.textSize = size * 0.30f
        lp.color = textDim
        lp.textAlign = Paint.Align.CENTER
        c.drawText(def.unit, cx, top + size * 0.42f, lp)
        lp.textSize = max(10f * density, size * 0.28f)
        c.drawText(def.label, cx, bottom, lp)
    }

    private fun ring(c: Canvas, x: Float, y: Float, w: Float, h: Float, frac: Float, text: String, def: SignalDef, warn: Boolean, dim: Boolean, peak: Float) {
        val labelH = h * 0.16f
        val r = min(w, h - labelH) * 0.40f
        val cx = x + w / 2
        val cy = y + (h - labelH) / 2 + r * 0.08f
        val sw = r * 0.16f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = sw
        p.shader = null
        p.color = track
        c.drawArc(rect, 135f, 270f, false, p)
        if (frac > 0.002f) {
            p.shader = accentShader(cx, cy, 135f, warn)
            p.alpha = if (dim) 90 else 255
            // weicher Schein unter dem Bogen
            p.strokeWidth = sw * 2.2f
            p.alpha = if (dim) 15 else 45
            c.drawArc(rect, 135f, 270f * frac, false, p)
            p.strokeWidth = sw
            p.alpha = if (dim) 90 else 255
            c.drawArc(rect, 135f, 270f * frac, false, p)
            p.shader = null
        }
        // Spitzenmarke
        if (!peak.isNaN() && peak > 0.01f && !dim) {
            val ang = Math.toRadians((135 + 270 * peak.coerceIn(0f, 1f)).toDouble())
            p.strokeWidth = 2f * density
            p.color = Color.argb(200, 255, 255, 255)
            val r1 = r - sw * 0.9f; val r2 = r + sw * 0.9f
            c.drawLine(cx + (r1 * cos(ang)).toFloat(), cy + (r1 * sin(ang)).toFloat(), cx + (r2 * cos(ang)).toFloat(), cy + (r2 * sin(ang)).toFloat(), p)
        }
        p.strokeCap = Paint.Cap.BUTT
        labels(c, cx, cy + r * 0.18f, y + h - labelH * 0.25f, r * 0.62f, text, def, dim)
    }

    private fun needle(c: Canvas, x: Float, y: Float, w: Float, h: Float, frac: Float, text: String, def: SignalDef, lo: Double, hi: Double, warn: Boolean, dim: Boolean) {
        val labelH = h * 0.14f
        val r = min(w, h - labelH) * 0.44f
        val cx = x + w / 2
        val cy = y + (h - labelH) / 2 + r * 0.12f
        val start = 150f; val sweep = 240f
        // Skala mit Haupt- und Nebenstrichen
        for (k in 0..40) {
            val f = k / 40f
            val major = k % 5 == 0
            val ang = Math.toRadians((start + sweep * f).toDouble())
            val r1 = r * (if (major) 0.80f else 0.86f); val r2 = r * 0.93f
            p.style = Paint.Style.STROKE
            p.strokeWidth = (if (major) 2.4f else 1.2f) * density
            p.shader = null
            p.color = if (f <= frac && !dim) (if (warn) warnC else accentA) else track
            c.drawLine(cx + (r1 * cos(ang)).toFloat(), cy + (r1 * sin(ang)).toFloat(), cx + (r2 * cos(ang)).toFloat(), cy + (r2 * sin(ang)).toFloat(), p)
            if (major && r > 60 * density) {
                lp.textSize = r * 0.10f; lp.color = textDim; lp.textAlign = Paint.Align.CENTER
                val v = lo + (hi - lo) * f
                val rt = r * 0.68f
                c.drawText(if (hi - lo >= 1000) fmt(v / 1000, 0) else fmt(v, if (hi - lo <= 5) 1 else 0),
                    cx + (rt * cos(ang)).toFloat(), cy + (rt * sin(ang)).toFloat() + lp.textSize * 0.35f, lp)
            }
        }
        // Zeiger mit Schein
        val ang = Math.toRadians((start + sweep * frac).toDouble())
        val tipX = cx + (r * 0.90f * cos(ang)).toFloat(); val tipY = cy + (r * 0.90f * sin(ang)).toFloat()
        val bx = (r * 0.05f * cos(ang + Math.PI / 2)).toFloat(); val by = (r * 0.05f * sin(ang + Math.PI / 2)).toFloat()
        val tx = cx - (r * 0.15f * cos(ang)).toFloat(); val ty = cy - (r * 0.15f * sin(ang)).toFloat()
        path.reset()
        path.moveTo(tipX, tipY); path.lineTo(tx + bx, ty + by); path.lineTo(tx - bx, ty - by); path.close()
        p.style = Paint.Style.FILL
        p.color = if (warn) warnC else Color.rgb(255, 120, 60)
        p.alpha = if (dim) 80 else 255
        p.setShadowLayer(10f * density, 0f, 0f, if (dim) Color.TRANSPARENT else p.color)
        c.drawPath(path, p)
        p.clearShadowLayer()
        p.alpha = 255
        p.shader = RadialGradient(cx, cy, r * 0.12f, Color.rgb(60, 66, 80), Color.rgb(20, 22, 28), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 0.10f, p)
        p.shader = null
        tp.textSize = r * 0.36f; tp.color = if (dim) textDim else textMain; tp.textAlign = Paint.Align.CENTER
        c.drawText(text, cx, cy + r * 0.50f, tp)
        lp.textSize = r * 0.12f; lp.color = textDim; lp.textAlign = Paint.Align.CENTER
        c.drawText(def.unit + if (hi - lo >= 1000) "  ×1000" else "", cx, cy + r * 0.66f, lp)
        lp.textSize = max(10f * density, labelH * 0.5f)
        c.drawText(def.label, cx, y + h - labelH * 0.3f, lp)
    }

    private fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, frac: Float, text: String, def: SignalDef, warn: Boolean, dim: Boolean) {
        val cx = x + w / 2
        val size = min(w * 0.22f, h * 0.30f)
        tp.textSize = size; tp.color = if (dim) textDim else textMain; tp.textAlign = Paint.Align.LEFT
        val tx = x + w * 0.08f
        c.drawText(text, tx, y + h * 0.42f, tp)
        lp.textSize = size * 0.35f; lp.color = textDim; lp.textAlign = Paint.Align.LEFT
        c.drawText(def.unit, tx + tp.measureText(text) + 6 * density, y + h * 0.42f, lp)
        lp.textSize = max(10f * density, size * 0.32f)
        c.drawText(def.label, tx, y + h * 0.42f - size * 1.0f, lp)
        // LED-Segmente
        val segs = 24
        val bx = x + w * 0.08f; val bw = w * 0.84f; val by = y + h * 0.58f; val bh = h * 0.18f
        val gap = bw / segs * 0.22f
        val sw = bw / segs - gap
        val lit = (frac * segs)
        for (k in 0 until segs) {
            val f = k / (segs - 1f)
            val on = k < lit
            val col = when {
                warn -> warnC
                f < 0.6f -> blend(accentA, accentB, f / 0.6f)
                f < 0.85f -> blend(accentB, Color.rgb(255, 171, 64), (f - 0.6f) / 0.25f)
                else -> warnC
            }
            p.style = Paint.Style.FILL
            p.shader = null
            p.color = if (on && !dim) col else track
            val partial = if (k.toFloat() < lit && lit < k + 1) (lit - k) else 1f
            if (on && partial < 1f) p.alpha = (255 * partial).toInt().coerceAtLeast(60)
            rect.set(bx + k * (sw + gap), by, bx + k * (sw + gap) + sw, by + bh)
            c.drawRoundRect(rect, 3 * density, 3 * density, p)
        }
        p.alpha = 255
    }

    private fun digital(c: Canvas, x: Float, y: Float, w: Float, h: Float, a: Anim, text: String, def: SignalDef, lo: Double, hi: Double, warn: Boolean, dim: Boolean) {
        val size = min(w * 0.26f, h * 0.34f)
        val tx = x + w * 0.08f
        lp.textSize = max(10f * density, size * 0.30f); lp.color = textDim; lp.textAlign = Paint.Align.LEFT
        c.drawText(def.label, tx, y + h * 0.20f, lp)
        tp.textSize = size; tp.textAlign = Paint.Align.LEFT
        tp.color = if (dim) textDim else if (warn) warnC else textMain
        val baseY = y + h * 0.22f + size
        c.drawText(text, tx, baseY, tp)
        lp.textSize = size * 0.32f
        c.drawText(def.unit, tx + tp.measureText(text) + 6 * density, baseY, lp)
        // Verlauf der letzten 60 s
        val gx = x + w * 0.06f; val gw = w * 0.88f; val gy = y + h * 0.62f; val gh = h * 0.28f
        path.reset()
        var started = false
        val n = a.hist.size
        var lastX = 0f
        for (k in 0 until n) {
            val v = a.hist[(a.histPos + k) % n]
            if (v.isNaN()) continue
            val px = gx + gw * k / (n - 1)
            val py = gy + gh * (1 - ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f))
            if (!started) { path.moveTo(px, py); started = true } else path.lineTo(px, py)
            lastX = px
        }
        if (started) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.2f * density
            p.strokeJoin = Paint.Join.ROUND
            p.shader = LinearGradient(gx, 0f, gx + gw, 0f, accentB, accentA, Shader.TileMode.CLAMP)
            p.alpha = if (dim) 80 else 255
            c.drawPath(path, p)
            // Flaeche darunter
            path.lineTo(lastX, gy + gh)
            path.lineTo(gx, gy + gh)
            path.close()
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, gy, 0f, gy + gh, Color.argb(if (dim) 20 else 70, 0, 229, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawPath(path, p)
            p.shader = null
            p.alpha = 255
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = 1f * density; p.color = track; p.shader = null
            c.drawLine(gx, gy + gh, gx + gw, gy + gh, p)
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
        )
    }

    private fun center(c: Canvas, t: String, x: Float, y: Float, size: Float, col: Int) {
        lp.textSize = size; lp.color = col; lp.textAlign = Paint.Align.CENTER
        c.drawText(t, x, y, lp)
    }

    /** Seite neu starten (Startanimation erneut), z. B. beim Oeffnen des Dashboards. */
    fun restart() {
        pageKey = ""
        lastFrame = 0L
    }
}
