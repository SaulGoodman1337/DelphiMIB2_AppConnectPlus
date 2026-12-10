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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Wifi
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.Sample
import de.mib2mods.aafahrzeug.data.SignalDef
import de.mib2mods.aafahrzeug.data.Signals
import de.mib2mods.aafahrzeug.link.LinkManager
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Zeichnet das Dashboard auf ein android.graphics.Canvas. Benutzt vom
 * AA-Dashboard (Surface von Android Auto, ca. 30 Bilder/s), von der Vorschau in
 * der Handy-App und (nur [drawCompact]) vom Startbildschirm-Widget, damit alle
 * gleich aussehen.
 *
 * Aufbau einer Seite (ab 1.0.52, "modern"):
 *  - Kopfzeile: Seitenname links, rechts Zusatzwerte als kleine Chips (Icon +
 *    Wert) aus der Kompaktauswahl, ohne die Werte, die die Seite schon zeigt.
 *  - Instrumente als Karten mit Kopf (Icon + Name), Anzeige, und einer
 *    Infozeile (Spitze, Tiefstwert, Trend der letzten 10 s). Das Raster waehlt
 *    die Spaltenzahl, bei der die Karten dem Idealformat des Stils am naechsten
 *    kommen (Ring/Zeiger quadratisch, Balken/Digital breit).
 *  - Fusszeile: links Linkzustand (Tunnel/WLAN direkt, Alter der Radiowerte),
 *    Mitte Seitenanzeige als Pillen.
 *  - Optional die Diagnose-Seite als letzte Seite (DashDebug.rows).
 *
 * Animation:
 *  - Seitenwechsel: beide Seiten gleiten 320 ms (kubisch abbremsend) seitlich,
 *    die aktive Pille waechst mit; die neue Seite fuellt ihre Anzeigen von
 *    der Skalenuntergrenze aus.
 *  - Beim Oeffnen einmal Vollausschlag und zurueck (Startanimation wie beim Kombi).
 *  - Werte: Zeiger/Bogen gedaempft (Zeitkonstante 0,22 s), die Zahl zaehlt
 *    gedaempft mit (0,30 s), Warnfarbe und Abdunkeln veralteter Werte (aelter
 *    als 10 s) blenden weich ueber (0,35 s).
 */
class DashRenderer(private val density: Float = 1f) {
    private class Anim {
        var shown = Double.NaN
        var num = Double.NaN
        var peak = Double.NaN
        var low = Double.NaN
        var warnMix = 0f
        var live = 0f
        val hist = FloatArray(120) { Float.NaN }
        var histPos = 0
        var lastHist = 0L
    }

    /** true = keine Startanimation und keine Daempfung (Schnappschuss fuers Startbildschirm-Widget). */
    var instant = false

    private val anims = HashMap<String, Anim>()
    private var lastFrame = 0L
    private var sweepPending = true
    private var sweepStart = 0L
    private var compactKey = ""

    // Seitenwechsel
    private var curIndex = -1
    private var prevIndex = -1
    private var transStart = 0L
    private var transDir = 1
    private val transMs = 320.0

    // Bildrate fuer die Diagnose-Seite
    private var fpsCount = 0
    private var fpsStart = 0L

    private val bgTop = Color.rgb(11, 16, 26)
    private val bgBottom = Color.rgb(4, 6, 10)
    private val accentA = Color.rgb(56, 220, 255)
    private val accentB = Color.rgb(132, 94, 255)
    private val okC = Color.rgb(74, 222, 128)
    private val amberC = Color.rgb(251, 191, 36)
    private val warnC = Color.rgb(248, 96, 96)
    private val track = Color.argb(38, 255, 255, 255)
    private val textMain = Color.rgb(238, 242, 248)
    private val textDim = Color.argb(150, 200, 210, 225)
    private val textFaint = Color.argb(95, 200, 210, 225)

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val rect = RectF()
    private val path = Path()
    private val m = Matrix()

    // ---------------------------------------------------------------- Seiten

    /**
     * Zeichnet die Seite [index] aus [pages] (+ Diagnose-Seite als letzte, wenn
     * [debug]). Wechselt [index] gegenueber dem letzten Bild, gleiten alte und
     * neue Seite animiert. [headerKeys]: Kandidaten fuer die Zusatzwerte in der
     * Kopfzeile (null = keine).
     */
    fun drawDeck(c: Canvas, x0: Float, y0: Float, w: Float, h: Float, pages: List<DashPage>, debug: Boolean, index: Int,
                 headerKeys: List<String>?, now: Long = System.currentTimeMillis()) {
        val dt = frameDt(now)
        val total = pages.size + if (debug) 1 else 0
        background(c, x0, y0, w, h)
        if (total == 0) {
            center(c, "Keine Seiten (Handy-App, Cockpit)", x0 + w / 2, y0 + h / 2, h * 0.05f, textDim); return
        }
        val idx = ((index % total) + total) % total
        if (idx != curIndex) {
            if (curIndex in 0 until total && !instant) {
                prevIndex = curIndex
                transStart = now
                transDir = when (idx) {
                    (curIndex + 1) % total -> 1
                    (curIndex - 1 + total) % total -> -1
                    else -> if (idx > curIndex) 1 else -1
                }
            } else prevIndex = -1
            curIndex = idx
            resetPage(idx)
        }
        if (sweepPending) { sweepPending = false; sweepStart = if (instant) 0L else now }

        val footH = if (total > 1) max(h * 0.075f, 14f * density) else h * 0.03f
        val bodyH = h - footH
        val tRaw = if (prevIndex >= 0) ((now - transStart) / transMs).coerceIn(0.0, 1.0) else 1.0
        val e = ease(tRaw).toFloat()
        if (tRaw >= 1.0) prevIndex = -1

        c.save()
        c.clipRect(x0, y0, x0 + w, y0 + bodyH)
        if (prevIndex >= 0 && prevIndex < total) {
            c.save(); c.translate(-transDir * e * w, 0f)
            drawPage(c, x0, y0, w, bodyH, pages, prevIndex, headerKeys, now, dt)
            c.restore()
            c.save(); c.translate(transDir * (1 - e) * w, 0f)
            drawPage(c, x0, y0, w, bodyH, pages, idx, headerKeys, now, dt)
            c.restore()
        } else {
            drawPage(c, x0, y0, w, bodyH, pages, idx, headerKeys, now, dt)
        }
        c.restore()
        footer(c, x0, y0 + bodyH, w, footH, idx, total, if (prevIndex >= 0) prevIndex else idx, e)
    }

    private fun frameDt(now: Long): Double {
        val dt = if (lastFrame == 0L) 0.016 else min(0.2, (now - lastFrame) / 1000.0)
        lastFrame = now
        if (fpsStart == 0L) fpsStart = now
        fpsCount++
        if (now - fpsStart >= 1000) {
            DashDebug.fps = fpsCount * 1000f / (now - fpsStart)
            fpsCount = 0; fpsStart = now
        }
        return dt
    }

    /** Neue Seite: Anzeigen starten wieder an der Skalenuntergrenze (Fuellanimation). */
    private fun resetPage(idx: Int) {
        val pre = "p$idx:"
        for ((k, a) in anims) if (k.startsWith(pre)) { a.shown = Double.NaN; a.num = Double.NaN }
    }

    private fun drawPage(c: Canvas, x: Float, y: Float, w: Float, h: Float, pages: List<DashPage>, idx: Int, headerKeys: List<String>?, now: Long, dt: Double) {
        val headH = max(h * 0.12f, 16f * density)
        val isDebug = idx >= pages.size
        val title = if (isDebug) "Diagnose" else pages[idx].name
        val pad = w * 0.022f
        // Titel
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = headH * 0.52f
        tp.color = textMain
        val tx = x + pad * 1.4f
        val ty = y + headH * 0.68f
        val shownTitle = ellipsize(tp, title, w * 0.4f)
        c.drawText(shownTitle, tx, ty, tp)
        val titleEnd = tx + tp.measureText(shownTitle)
        if (isDebug) {
            DashDebug.seen(now)
            debugBody(c, x + pad, y + headH, w - 2 * pad, h - headH - pad * 0.4f, now)
            return
        }
        val page = pages[idx]
        if (headerKeys != null) headerChips(c, titleEnd + pad * 2, x + w - pad, y, headH, headerKeys.filter { k -> page.gauges.none { it.key == k } })
        gaugeGrid(c, page, idx, x + pad * 0.6f, y + headH, w - pad * 1.2f, h - headH, now, dt)
    }

    private fun gaugeGrid(c: Canvas, page: DashPage, idx: Int, x: Float, y: Float, w: Float, h: Float, now: Long, dt: Double) {
        val n = page.gauges.size
        if (n == 0) { center(c, "Keine Instrumente auf dieser Seite", x + w / 2, y + h / 2, h * 0.07f, textDim); return }
        // Idealformat je Stil: Ring/Zeiger ~1:1,1, Balken/Digital ~1,7:1 -> Spaltenzahl mit kleinster Abweichung
        val target = page.gauges.map { if (it.style == GaugeStyle.RING || it.style == GaugeStyle.NEEDLE) 0.95 else 1.7 }.average()
        var cols = 1
        var best = Double.MAX_VALUE
        for (cc in 1..n) {
            val rows = (n + cc - 1) / cc
            if (rows * cc - n >= cc) continue
            val aspect = (w / cc) / (h / rows).toDouble()
            val score = abs(ln(aspect / target)) + (rows * cc - n) * 0.25
            if (score < best) { best = score; cols = cc }
        }
        val rows = (n + cols - 1) / cols
        val cw = w / cols
        val ch = h / rows
        for (i in 0 until n) {
            val r = i / cols
            val inRow = if (r == rows - 1) n - r * cols else cols
            val off = (cols - inRow) * cw / 2
            gauge(c, page.gauges[i], "p$idx:$i:${page.gauges[i].key}", x + off + (i % cols) * cw, y + r * ch, cw, ch, now, dt)
        }
    }

    // ---------------------------------------------------------------- Rahmen

    private fun background(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        // Paint-Alpha zuruecksetzen: mit Shader wirkt die Alpha der letzten Farbe weiter
        // (sonst scheint das vorige Bild durch bzw. Karten werden ungleich hell).
        p.color = Color.BLACK
        p.shader = LinearGradient(x, y, x, y + h, bgTop, bgBottom, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        c.drawRect(x, y, x + w, y + h, p)
        p.shader = RadialGradient(x + w * 0.25f, y, max(w, h) * 0.75f, Color.argb(34, 0, 170, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(x, y, x + w, y + h, p)
        p.shader = RadialGradient(x + w * 0.9f, y + h, max(w, h) * 0.6f, Color.argb(22, 124, 77, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(x, y, x + w, y + h, p)
        p.shader = null
    }

    /** Fusszeile: Linkzustand links, Seiten-Pillen in der Mitte (aktive Pille waechst beim Wechsel mit). */
    private fun footer(c: Canvas, x: Float, y: Float, w: Float, h: Float, idx: Int, total: Int, from: Int, e: Float) {
        if (total > 1) {
            val dot = h * 0.16f
            val long = h * 0.9f
            val gap = h * 0.22f
            fun width(i: Int): Float {
                val f = when { from == idx -> if (i == idx) 1f else 0f; i == idx -> e; i == from -> 1 - e; else -> 0f }
                return dot * 2 + (long - dot * 2) * f
            }
            var tw = 0f
            for (i in 0 until total) tw += width(i) + if (i > 0) gap else 0f
            var px = x + (w - tw) / 2
            val cy = y + h * 0.5f
            for (i in 0 until total) {
                val pw = width(i)
                val f = (pw - dot * 2) / (long - dot * 2)
                p.style = Paint.Style.FILL; p.shader = null
                p.color = blend(track, accentA, f)
                rect.set(px, cy - dot, px + pw, cy + dot)
                c.drawRoundRect(rect, dot, dot, p)
                px += pw + gap
            }
        }
        // Linkzustand
        val st = LinkManager.state.value
        val size = h * 0.5f
        val lx = x + w * 0.03f
        val col = if (st.tunnel) okC else if (st.aa) amberC else textFaint
        val icon = if (st.tunnel && st.way.startsWith("WLAN")) Icons.Rounded.Wifi else if (st.tunnel) Icons.Rounded.Link else Icons.Rounded.LinkOff
        DashIcons.draw(c, icon, lx, y + (h - size) / 2, size, col, ip)
        val age = if (st.lastValues > 0) (System.currentTimeMillis() - st.lastValues) / 1000 else -1
        val t = when {
            st.tunnel -> (if (st.way.startsWith("WLAN")) "WLAN" else "Tunnel") + if (age >= 0) " · ${age}s" else ""
            st.aa -> "sucht Radio"
            else -> "offline"
        }
        lp.textAlign = Paint.Align.LEFT; lp.textSize = h * 0.38f; lp.color = textDim
        c.drawText(t, lx + size * 1.25f, y + h * 0.5f + lp.textSize * 0.36f, lp)
    }

    /** Zusatzwerte als Chips rechtsbuendig zwischen [xl] und [xr], so viele wie Platz haben. */
    private fun headerChips(c: Canvas, xl: Float, xr: Float, y: Float, h: Float, keys: List<String>) {
        if (keys.isEmpty() || xr - xl < h * 2) return
        val chipH = h * 0.56f
        val cy = y + h * 0.56f
        val icon = chipH * 0.62f
        lp.textAlign = Paint.Align.LEFT
        lp.textSize = chipH * 0.52f
        var right = xr
        for (k in keys) {
            val def = Signals.def(k) ?: continue
            val s = DataHub.get(k)
            val txt = valueText(s, s?.value, def, Double.NaN) + if (def.unit.isEmpty() || s?.value == null) "" else " " + def.unit
            val cw = chipH * 0.35f + icon + chipH * 0.22f + lp.measureText(txt) + chipH * 0.45f
            if (right - cw < xl) break
            val left = right - cw
            rect.set(left, cy - chipH / 2, right, cy + chipH / 2)
            p.style = Paint.Style.FILL; p.shader = null
            p.color = Color.argb(22, 255, 255, 255)
            c.drawRoundRect(rect, chipH / 2, chipH / 2, p)
            val warn = def.warn != null && s?.value != null && s.value >= def.warn
            DashIcons.draw(c, DashIcons.forSignal(k), left + chipH * 0.35f, cy - icon / 2, icon, if (warn) warnC else accentA, ip)
            lp.color = if (s == null) textFaint else if (warn) warnC else textMain
            c.drawText(txt, left + chipH * 0.35f + icon + chipH * 0.22f, cy + lp.textSize * 0.36f, lp)
            right = left - chipH * 0.3f
        }
    }

    private fun card(c: Canvas, x: Float, y: Float, w: Float, h: Float, warnMix: Float) {
        rect.set(x, y, x + w, y + h)
        val r = min(min(w, h) * 0.09f, 22f * density * 1.5f)
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        p.shader = LinearGradient(x, y, x, y + h, Color.argb(30, 255, 255, 255), Color.argb(8, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, p)
        if (warnMix > 0.01f) {
            p.shader = RadialGradient(x + w / 2, y + h, max(w, h) * 0.8f, Color.argb((70 * warnMix).toInt(), 248, 96, 96), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, r, r, p)
        }
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1f, 1f * density)
        p.color = blend(Color.argb(26, 255, 255, 255), Color.argb(170, 248, 96, 96), warnMix)
        c.drawRoundRect(rect, r, r, p)
    }

    /** Kartenkopf der Hoehe [hh]: Icon + Name; liefert den Platz, den der Kopf belegt. */
    private fun cardHead(c: Canvas, key: String, def: SignalDef, x: Float, y: Float, w: Float, hh: Float, warnMix: Float): Float {
        // Schmale Kachel: Icon weglassen, damit vom Namen mehr lesbar bleibt
        val icon = if (w >= hh * 6) hh * 0.62f else 0f
        val ix = x + hh * 0.5f
        if (icon > 0) DashIcons.draw(c, DashIcons.forSignal(key), ix, y + (hh - icon) / 2 + hh * 0.2f, icon, blend(accentA, warnC, warnMix), ip)
        lp.textAlign = Paint.Align.LEFT
        lp.textSize = hh * 0.46f
        lp.color = textDim
        val lx = if (icon > 0) ix + icon + hh * 0.3f else ix
        c.drawText(ellipsize(lp, def.label, x + w - hh * 0.4f - lx), lx, y + hh * 0.55f + lp.textSize * 0.55f, lp)
        return hh * 1.15f
    }

    // ---------------------------------------------------------------- Animation

    private fun anim(key: String) = anims.getOrPut(key) { Anim() }

    /** Wert fuer Bogen/Zeiger inkl. Startanimation und Daempfung; aktualisiert Zahl, Spitze, Verlauf, Ueberblendungen. */
    private fun step(a: Anim, target: Double?, lo: Double, hi: Double, warn: Boolean, now: Long, dt: Double): Double {
        if (instant) {
            val g = (target ?: lo).coerceIn(lo, hi)
            a.shown = g; a.num = target ?: Double.NaN
            if (target != null) { a.peak = target; a.low = target }
            a.warnMix = if (warn) 1f else 0f; a.live = if (target != null) 1f else 0f
            return g
        }
        val k = (1 - exp(-dt / 0.35)).toFloat()
        a.warnMix += ((if (warn) 1f else 0f) - a.warnMix) * k
        a.live += ((if (target != null) 1f else 0f) - a.live) * k
        val t = if (sweepStart > 0) (now - sweepStart) / 1000.0 else 9.0
        val sweep = when {
            t < 0.6 -> lo + (hi - lo) * ease(t / 0.6)
            t < 1.2 -> hi - (hi - lo) * ease((t - 0.6) / 0.6) * (1 - ((target ?: lo) - lo) / (hi - lo)).coerceIn(0.0, 1.0)
            else -> Double.NaN
        }
        val goal = (target ?: lo).coerceIn(lo - (hi - lo) * 0.02, hi + (hi - lo) * 0.02)
        if (!sweep.isNaN()) {
            a.shown = sweep
        } else {
            if (a.shown.isNaN()) a.shown = lo
            a.shown += (goal - a.shown) * (1 - exp(-dt / 0.22))
        }
        if (target != null) {
            if (a.num.isNaN()) a.num = if (sweep.isNaN()) lo.coerceAtMost(target) else target
            a.num += (target - a.num) * (1 - exp(-dt / 0.30))
            if (abs(target - a.num) < (hi - lo) * 0.0005) a.num = target
            a.peak = if (a.peak.isNaN() || target > a.peak) target else a.peak
            a.low = if (a.low.isNaN() || target < a.low) target else a.low
        }
        if (target != null && now - a.lastHist > 500) {
            a.lastHist = now
            a.hist[a.histPos] = target.toFloat()
            a.histPos = (a.histPos + 1) % a.hist.size
        }
        return a.shown
    }

    /** Trend ueber die letzten ~10 s: +1 steigt, -1 faellt, 0 gleich (Schwelle 1 % der Skala). */
    private fun trend(a: Anim, lo: Double, hi: Double): Int {
        val n = a.hist.size
        val cur = a.hist[(a.histPos - 1 + n) % n]
        val old = a.hist[(a.histPos - 21 + n) % n]
        if (cur.isNaN() || old.isNaN()) return 0
        val d = cur - old
        return if (abs(d) < (hi - lo) * 0.01) 0 else if (d > 0) 1 else -1
    }

    private fun ease(t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        return 1 - (1 - x) * (1 - x) * (1 - x)
    }

    private fun fmt(v: Double, d: Int) = String.format(Locale.GERMANY, "%.${d}f", v)

    /** "--" ohne Wert; Texte wie "<50" (Oel unter Anzeigegrenze) unveraendert; sonst die mitzaehlende Zahl [num] (NaN = Messwert). */
    private fun valueText(s: Sample?, target: Double?, def: SignalDef, num: Double): String = when {
        target == null -> "--"
        s != null && (s.text.startsWith("<") || s.text.startsWith(">")) -> s.text.trim()
        else -> fmt(if (num.isNaN()) target else num, def.decimals)
    }

    // ---------------------------------------------------------------- Instrumente

    private fun gauge(c: Canvas, g: GaugeCfg, key: String, x: Float, y: Float, w: Float, h: Float, now: Long, dt: Double) {
        val def = Signals.def(g.key) ?: SignalDef(g.key, g.key, "", 0.0, 100.0)
        val lo = g.min ?: def.min
        val hi = (g.max ?: def.max).let { if (it <= lo) lo + 1 else it }
        val s = DataHub.get(g.key)
        val target = s?.value
        val warn = def.warn != null && target != null && target >= def.warn
        val a = anim(key)
        val shown = step(a, target, lo, hi, warn, now, dt)
        val frac = ((shown - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()
        val text = valueText(s, target, def, a.num)
        val pad = min(w, h) * 0.045f
        val ix = x + pad; val iy = y + pad; val iw = w - 2 * pad; val ih = h - 2 * pad
        card(c, ix, iy, iw, ih, a.warnMix)
        val hh = min(ih * 0.17f, iw * 0.16f)
        val head = cardHead(c, g.key, def, ix, iy, iw, hh, a.warnMix)
        val infoH = min(ih * 0.12f, hh * 0.9f)
        val bx = ix; val by = iy + head; val bw = iw; val bh = ih - head - infoH
        val warnFrac = def.warn?.let { ((it - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f) }
        when (g.style) {
            GaugeStyle.RING -> ring(c, bx, by, bw, bh, frac, text, def, a, warnFrac)
            GaugeStyle.NEEDLE -> needle(c, bx, by, bw, bh, frac, text, def, lo, hi, a, warnFrac)
            GaugeStyle.BAR -> bar(c, bx, by, bw, bh, frac, text, def, a, warnFrac)
            GaugeStyle.DIGITAL -> digital(c, bx, by, bw, bh, a, text, def, lo, hi)
        }
        infoLine(c, ix, iy + ih - infoH, iw, infoH, a, def, lo, hi)
    }

    /** Infozeile unten in der Karte: Tiefst- und Hoechstwert seit Seitenaufruf, Trendpfeil. */
    private fun infoLine(c: Canvas, x: Float, y: Float, w: Float, h: Float, a: Anim, def: SignalDef, lo: Double, hi: Double) {
        lp.textSize = h * 0.55f
        lp.color = textFaint
        val cy = y + h * 0.42f + lp.textSize * 0.36f
        if (!a.low.isNaN() && !a.peak.isNaN()) {
            lp.textAlign = Paint.Align.LEFT
            c.drawText("↓ ${fmt(a.low, def.decimals)}", x + w * 0.08f, cy, lp)
            lp.textAlign = Paint.Align.RIGHT
            c.drawText("↑ ${fmt(a.peak, def.decimals)}", x + w * 0.92f, cy, lp)
        }
        // Trend als kleines Dreieck in der Mitte
        val tr = trend(a, lo, hi)
        val sz = h * 0.32f
        val cx = x + w / 2
        val my = y + h * 0.42f
        path.reset()
        when (tr) {
            1 -> { path.moveTo(cx, my - sz); path.lineTo(cx + sz, my + sz * 0.6f); path.lineTo(cx - sz, my + sz * 0.6f) }
            -1 -> { path.moveTo(cx, my + sz); path.lineTo(cx + sz, my - sz * 0.6f); path.lineTo(cx - sz, my - sz * 0.6f) }
            else -> { rect.set(cx - sz, my - sz * 0.22f, cx + sz, my + sz * 0.22f); path.addRoundRect(rect, sz * 0.2f, sz * 0.2f, Path.Direction.CW) }
        }
        path.close()
        p.style = Paint.Style.FILL; p.shader = null
        p.color = when (tr) { 1 -> amberC; -1 -> accentA; else -> textFaint }
        p.alpha = (p.alpha * a.live.coerceIn(0.3f, 1f)).toInt()
        c.drawPath(path, p)
        p.alpha = 255
    }

    private fun accentShader(cx: Float, cy: Float, startDeg: Float, sweepDeg: Float, warnMix: Float): Shader {
        val sg = SweepGradient(cx, cy, intArrayOf(blend(accentA, amberC, warnMix), blend(accentB, warnC, warnMix), blend(accentB, warnC, warnMix), blend(accentA, amberC, warnMix)),
            floatArrayOf(0f, sweepDeg / 360f, (sweepDeg / 360f + 1f) / 2f, 1f))
        m.setRotate(startDeg, cx, cy)
        sg.setLocalMatrix(m)
        return sg
    }

    private fun bigValue(c: Canvas, cx: Float, base: Float, size: Float, maxW: Float, text: String, unit: String, a: Anim, warnMix: Float) {
        tp.textAlign = Paint.Align.CENTER
        tp.textSize = size
        while (tp.textSize > 8f && tp.measureText(text) > maxW) tp.textSize *= 0.92f
        tp.color = blend(blend(textDim, textMain, a.live), warnC, warnMix * 0.85f)
        c.drawText(text, cx, base, tp)
        if (unit.isNotEmpty()) {
            lp.textAlign = Paint.Align.CENTER
            lp.textSize = size * 0.30f
            lp.color = textDim
            c.drawText(unit, cx, base + size * 0.40f, lp)
        }
    }

    private fun ring(c: Canvas, x: Float, y: Float, w: Float, h: Float, frac: Float, text: String, def: SignalDef, a: Anim, warnFrac: Float?) {
        val r = min(w * 0.40f, h * 0.47f)
        val cx = x + w / 2
        val cy = y + h * 0.53f
        val sw = r * 0.13f
        val start = 140f; val sweepDeg = 260f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = sw
        p.shader = null
        p.color = track
        c.drawArc(rect, start, sweepDeg, false, p)
        // Warnbereich auf der Spur (duenn, rot)
        if (warnFrac != null && warnFrac < 1f) {
            p.strokeCap = Paint.Cap.BUTT
            p.strokeWidth = sw * 0.35f
            p.color = Color.argb(110, 248, 96, 96)
            val rr = r + sw * 0.95f
            rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
            c.drawArc(rect, start + sweepDeg * warnFrac, sweepDeg * (1 - warnFrac), false, p)
            rect.set(cx - r, cy - r, cx + r, cy + r)
            p.strokeCap = Paint.Cap.ROUND
        }
        if (frac > 0.002f) {
            p.shader = accentShader(cx, cy, start, sweepDeg, a.warnMix)
            val alive = 0.35f + 0.65f * a.live
            p.strokeWidth = sw * 2.4f
            p.alpha = (40 * alive).toInt()
            c.drawArc(rect, start, sweepDeg * frac, false, p)
            p.strokeWidth = sw
            p.alpha = (255 * alive).toInt()
            c.drawArc(rect, start, sweepDeg * frac, false, p)
            p.shader = null
            // Leuchtpunkt an der Spitze
            val ang = Math.toRadians((start + sweepDeg * frac).toDouble())
            p.style = Paint.Style.FILL
            p.color = Color.WHITE
            p.alpha = (230 * alive).toInt()
            c.drawCircle(cx + (r * cos(ang)).toFloat(), cy + (r * sin(ang)).toFloat(), sw * 0.30f, p)
            p.alpha = 255
        }
        p.strokeCap = Paint.Cap.BUTT
        bigValue(c, cx, cy + r * 0.16f, r * 0.62f, r * 1.4f, text, def.unit, a, a.warnMix)
    }

    private fun needle(c: Canvas, x: Float, y: Float, w: Float, h: Float, frac: Float, text: String, def: SignalDef, lo: Double, hi: Double, a: Anim, warnFrac: Float?) {
        // Breite Karte: Skala links, grosse Zahl rechts daneben (mehr Information, groessere Zahl)
        val wide = w > h * 1.8f
        val r = if (wide) min(w * 0.26f, h * 0.50f) else min(w * 0.42f, h * 0.50f)
        val cx = if (wide) x + w * 0.06f + r else x + w / 2
        val cy = y + h * 0.55f
        val start = 150f; val sweep = 240f
        for (k in 0..40) {
            val f = k / 40f
            val major = k % 5 == 0
            val ang = Math.toRadians((start + sweep * f).toDouble())
            val r1 = r * (if (major) 0.80f else 0.87f); val r2 = r * 0.94f
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = (if (major) 0.022f else 0.011f) * r
            p.shader = null
            val inWarn = warnFrac != null && f >= warnFrac
            p.color = when {
                f <= frac && a.live > 0.5f -> blend(accentA, warnC, a.warnMix)
                inWarn -> Color.argb(120, 248, 96, 96)
                else -> track
            }
            c.drawLine(cx + (r1 * cos(ang)).toFloat(), cy + (r1 * sin(ang)).toFloat(), cx + (r2 * cos(ang)).toFloat(), cy + (r2 * sin(ang)).toFloat(), p)
            if (major && r > 50 * density) {
                lp.textSize = r * 0.10f; lp.color = textFaint; lp.textAlign = Paint.Align.CENTER
                val v = lo + (hi - lo) * f
                val rt = r * 0.68f
                c.drawText(if (hi - lo >= 1000) fmt(v / 1000, 0) else fmt(v, if (hi - lo <= 5) 1 else 0),
                    cx + (rt * cos(ang)).toFloat(), cy + (rt * sin(ang)).toFloat() + lp.textSize * 0.35f, lp)
            }
        }
        p.strokeCap = Paint.Cap.BUTT
        val ang = Math.toRadians((start + sweep * frac).toDouble())
        val tipX = cx + (r * 0.92f * cos(ang)).toFloat(); val tipY = cy + (r * 0.92f * sin(ang)).toFloat()
        val bx = (r * 0.035f * cos(ang + Math.PI / 2)).toFloat(); val by = (r * 0.035f * sin(ang + Math.PI / 2)).toFloat()
        val tx = cx - (r * 0.12f * cos(ang)).toFloat(); val ty = cy - (r * 0.12f * sin(ang)).toFloat()
        path.reset()
        path.moveTo(tipX, tipY); path.lineTo(tx + bx, ty + by); path.lineTo(tx - bx, ty - by); path.close()
        p.style = Paint.Style.FILL
        p.color = blend(Color.rgb(255, 120, 60), warnC, a.warnMix)
        p.alpha = (80 + 175 * a.live).toInt()
        p.setShadowLayer(8f * density, 0f, 0f, if (a.live < 0.5f) Color.TRANSPARENT else p.color)
        c.drawPath(path, p)
        p.clearShadowLayer()
        p.alpha = 255
        p.shader = RadialGradient(cx, cy, r * 0.10f, Color.rgb(64, 70, 86), Color.rgb(20, 22, 28), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 0.08f, p)
        p.shader = null
        if (wide) {
            val vx = cx + r + (x + w - (cx + r)) / 2
            bigValue(c, vx, y + h * 0.58f, h * 0.42f, x + w - (cx + r) - w * 0.04f, text, def.unit, a, a.warnMix)
        } else {
            bigValue(c, cx, cy + r * 0.52f, r * 0.34f, r * 1.0f, text, def.unit + if (hi - lo >= 1000) " ×1000" else "", a, a.warnMix)
        }
    }

    private fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, frac: Float, text: String, def: SignalDef, a: Anim, warnFrac: Float?) {
        val size = min(w * 0.24f, h * 0.42f)
        val tx = x + w * 0.08f
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = size
        tp.color = blend(blend(textDim, textMain, a.live), warnC, a.warnMix * 0.85f)
        val base = y + h * 0.10f + size
        c.drawText(text, tx, base, tp)
        lp.textSize = size * 0.34f; lp.color = textDim; lp.textAlign = Paint.Align.LEFT
        c.drawText(def.unit, tx + tp.measureText(text) + size * 0.12f, base, lp)
        // Segmentbalken
        val segs = 24
        val bx = x + w * 0.08f; val bw = w * 0.84f; val by = y + h * 0.62f; val bh = h * 0.20f
        val gap = bw / segs * 0.25f
        val sw = bw / segs - gap
        val lit = frac * segs
        for (k in 0 until segs) {
            val f = k / (segs - 1f)
            val on = k < lit
            val col = when {
                a.warnMix > 0.5f -> warnC
                warnFrac != null && f >= warnFrac -> warnC
                f < 0.6f -> blend(accentA, accentB, f / 0.6f)
                else -> blend(accentB, amberC, (f - 0.6f) / 0.4f)
            }
            p.style = Paint.Style.FILL
            p.shader = null
            p.color = if (on && a.live > 0.3f) col else track
            val partial = if (k.toFloat() < lit && lit < k + 1) (lit - k) else 1f
            if (on && partial < 1f) p.alpha = (255 * partial).toInt().coerceAtLeast(60)
            rect.set(bx + k * (sw + gap), by, bx + k * (sw + gap) + sw, by + bh)
            c.drawRoundRect(rect, sw * 0.35f, sw * 0.35f, p)
        }
        p.alpha = 255
    }

    private fun digital(c: Canvas, x: Float, y: Float, w: Float, h: Float, a: Anim, text: String, def: SignalDef, lo: Double, hi: Double) {
        val size = min(w * 0.26f, h * 0.40f)
        val tx = x + w * 0.08f
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = size
        tp.color = blend(blend(textDim, textMain, a.live), warnC, a.warnMix * 0.85f)
        val baseY = y + h * 0.06f + size
        c.drawText(text, tx, baseY, tp)
        lp.textSize = size * 0.32f; lp.color = textDim; lp.textAlign = Paint.Align.LEFT
        c.drawText(def.unit, tx + tp.measureText(text) + size * 0.12f, baseY, lp)
        // Verlauf der letzten 60 s
        val gx = x + w * 0.06f; val gw = w * 0.88f; val gy = y + h * 0.56f; val gh = h * 0.40f
        path.reset()
        var started = false
        val n = a.hist.size
        var lastX = 0f; var lastY = 0f
        for (k in 0 until n) {
            val v = a.hist[(a.histPos + k) % n]
            if (v.isNaN()) continue
            val px = gx + gw * k / (n - 1)
            val py = gy + gh * (1 - ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f))
            if (!started) { path.moveTo(px, py); started = true } else path.lineTo(px, py)
            lastX = px; lastY = py
        }
        if (started) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = max(1.5f, h * 0.025f)
            p.strokeJoin = Paint.Join.ROUND
            p.shader = LinearGradient(gx, 0f, gx + gw, 0f, accentB, blend(accentA, warnC, a.warnMix), Shader.TileMode.CLAMP)
            p.alpha = (80 + 175 * a.live).toInt()
            c.drawPath(path, p)
            path.lineTo(lastX, gy + gh)
            path.lineTo(gx, gy + gh)
            path.close()
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, gy, 0f, gy + gh, Color.argb((20 + 50 * a.live).toInt(), 0, 229, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawPath(path, p)
            p.shader = null
            p.alpha = 255
            p.color = Color.WHITE
            c.drawCircle(lastX, lastY, max(2f, h * 0.025f), p)
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = 1f * density; p.color = track; p.shader = null
            c.drawLine(gx, gy + gh, gx + gw, gy + gh, p)
        }
    }

    // ---------------------------------------------------------------- Diagnose-Seite

    private fun debugBody(c: Canvas, x: Float, y: Float, w: Float, h: Float, now: Long) {
        val rows = DashDebug.rows(now)
        val cols = if (w / h > 1.55f) 3 else 2
        val perCol = (rows.size + cols - 1) / cols
        val cw = w / cols
        val rh = h / perCol
        for ((i, r) in rows.withIndex()) {
            val col = i / perCol
            val row = i % perCol
            debugRow(c, r, x + col * cw, y + row * rh, cw, rh)
        }
    }

    private fun debugRow(c: Canvas, r: DebugRow, x: Float, y: Float, w: Float, h: Float) {
        val pad = h * 0.08f
        rect.set(x + pad, y + pad, x + w - pad, y + h - pad)
        p.style = Paint.Style.FILL; p.shader = null
        p.color = Color.argb(16, 255, 255, 255)
        c.drawRoundRect(rect, h * 0.22f, h * 0.22f, p)
        val col = when (r.level) { 1 -> okC; 2 -> amberC; 3 -> warnC; else -> accentA }
        val icon = h * 0.46f
        val ix = x + pad + h * 0.2f
        // weicher Farbkreis hinter dem Icon
        p.color = col; p.alpha = 34
        c.drawCircle(ix + icon / 2, y + h / 2, icon * 0.78f, p)
        p.alpha = 255
        DashIcons.draw(c, r.icon, ix, y + (h - icon) / 2, icon, col, ip)
        val tx = ix + icon + h * 0.3f
        val maxW = x + w - pad - h * 0.15f - tx
        lp.textAlign = Paint.Align.LEFT
        lp.textSize = h * 0.24f
        lp.color = textFaint
        c.drawText(ellipsize(lp, r.label, maxW), tx, y + h * 0.42f, lp)
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = h * 0.32f
        tp.color = textMain
        c.drawText(ellipsize(tp, r.value, maxW), tx, y + h * 0.76f, tp)
    }

    // ---------------------------------------------------------------- Kompaktansicht

    /**
     * Kompaktansicht: Zahlenkacheln fuer kleine Flaechen (geteilter Bildschirm,
     * Startbildschirm-Widget). Jede Kachel: Icon + Name, grosse mitzaehlende Zahl
     * mit Einheit und Trendpfeil, unten ein duenner animierter Balken (Skala des
     * Signals), rot ab Warnschwelle.
     */
    fun drawCompact(c: Canvas, x0: Float, y0: Float, w: Float, h: Float, keys: List<String>, now: Long = System.currentTimeMillis()) {
        val dt = frameDt(now)
        val key = "compact:" + keys.joinToString()
        if (key != compactKey) {
            compactKey = key
            for ((k, a) in anims) if (k.startsWith("c")) { a.shown = Double.NaN; a.num = Double.NaN }
        }
        if (sweepPending) { sweepPending = false; sweepStart = 0L }
        background(c, x0, y0, w, h)
        val n = keys.size
        if (n == 0) { center(c, "Keine Werte gewählt (Handy-App, Cockpit)", x0 + w / 2, y0 + h / 2, h * 0.07f, textDim); return }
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
        val warn = def.warn != null && target != null && target >= def.warn
        val a = anim("c$i:$k")
        val shown = step(a, target, lo, hi, warn, now, dt)
        val frac = ((shown - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()
        val pad = min(w, h) * 0.05f
        val ix = x + pad; val iy = y + pad; val iw = w - 2 * pad; val ih = h - 2 * pad
        card(c, ix, iy, iw, ih, a.warnMix)
        val head = cardHead(c, k, def, ix, iy, iw, min(ih * 0.22f, iw * 0.3f), a.warnMix)
        val lx = ix + iw * 0.08f
        val text = valueText(s, target, def, a.num)
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = (ih - head) * 0.52f
        val arrowW = ih * 0.12f
        var unitSize = ih * 0.15f
        fun unitW(): Float { lp.textSize = unitSize; return if (def.unit.isEmpty()) 0f else lp.measureText(" " + def.unit) }
        // Zahl und Einheit gemeinsam verkleinern (Einheit hoechstens 40 % der Zahl), damit die Zahl gross bleibt
        while (tp.textSize > 8f && tp.measureText(text) + unitW() + arrowW > iw * 0.86f) {
            tp.textSize *= 0.92f
            unitSize = min(unitSize, tp.textSize * 0.40f)
        }
        val unitW = unitW()
        tp.color = blend(blend(textDim, textMain, a.live), warnC, a.warnMix * 0.85f)
        val by = iy + head + (ih - head) * 0.62f
        c.drawText(text, lx, by, tp)
        var ex = lx + tp.measureText(text)
        if (def.unit.isNotEmpty()) {
            lp.textAlign = Paint.Align.LEFT
            lp.color = textDim
            c.drawText(" " + def.unit, ex, by, lp)
            ex += unitW
        }
        // Trendpfeil hinter der Einheit
        val tr = trend(a, lo, hi)
        if (tr != 0 && a.live > 0.5f) {
            val sz = arrowW * 0.32f
            val cx = ex + arrowW * 0.55f
            val my = by - unitSize * 0.45f
            path.reset()
            if (tr > 0) { path.moveTo(cx, my - sz); path.lineTo(cx + sz, my + sz * 0.6f); path.lineTo(cx - sz, my + sz * 0.6f) }
            else { path.moveTo(cx, my + sz); path.lineTo(cx + sz, my - sz * 0.6f); path.lineTo(cx - sz, my - sz * 0.6f) }
            path.close()
            p.style = Paint.Style.FILL; p.shader = null
            p.color = if (tr > 0) amberC else accentA
            c.drawPath(path, p)
        }
        // Balken
        val bh = max(3f * density, ih * 0.05f)
        val bx = lx; val bw = iw * 0.84f; val bt = iy + ih * 0.84f
        rect.set(bx, bt, bx + bw, bt + bh)
        p.style = Paint.Style.FILL
        p.shader = null
        p.color = track
        c.drawRoundRect(rect, bh / 2, bh / 2, p)
        if (a.live > 0.05f) {
            rect.set(bx, bt, bx + max(bh, bw * frac), bt + bh)
            p.shader = if (a.warnMix > 0.5f) null else LinearGradient(bx, 0f, bx + bw, 0f, accentA, accentB, Shader.TileMode.CLAMP)
            p.color = warnC
            p.alpha = (255 * a.live).toInt()
            c.drawRoundRect(rect, bh / 2, bh / 2, p)
            p.shader = null
            p.alpha = 255
        }
    }

    // ---------------------------------------------------------------- Hilfen

    private fun ellipsize(paint: Paint, t: String, maxW: Float): String {
        if (maxW <= 0f) return ""
        if (paint.measureText(t) <= maxW) return t
        var s = t
        while (s.length > 1 && paint.measureText("$s…") > maxW) s = s.dropLast(1)
        return "$s…"
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
        )
    }

    private fun center(c: Canvas, t: String, x: Float, y: Float, size: Float, col: Int) {
        lp.textSize = size; lp.color = col; lp.textAlign = Paint.Align.CENTER
        c.drawText(t, x, y, lp)
    }

    /**
     * true, solange eine Seite gleitet oder die Startanimation laeuft: der
     * AA-Renderthread zeichnet dann mit 60 statt 30 Bildern/s (nur fuer die
     * Bewegung; ruhende Seiten brauchen keine 60 Bilder/s).
     */
    fun animating(now: Long = System.currentTimeMillis()): Boolean =
        sweepPending || prevIndex >= 0 || (sweepStart > 0 && now - sweepStart < 1300)

    /** Neu starten (Startanimation erneut, kein Gleiten), z. B. beim Oeffnen des Dashboards. */
    fun restart() {
        sweepPending = true
        lastFrame = 0L
        curIndex = -1
        prevIndex = -1
        compactKey = ""
        for (a in anims.values) { a.shown = Double.NaN; a.num = Double.NaN }
    }
}
