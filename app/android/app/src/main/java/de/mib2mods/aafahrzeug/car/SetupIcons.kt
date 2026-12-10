package de.mib2mods.aafahrzeug.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.car.app.model.CarIcon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.core.graphics.drawable.IconCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * Moderne Symbole fuer die AA-App "Fahrzeug-Einstellungen" (Daniel 10.12. 08:59: "optisch modern mit Icons").
 * Quelle: Material Symbols (material-icons-extended, Apache 2.0), die die Handy-App schon mitbringt. Ein
 * ImageVector wird ohne Compose-Laufzeit in ein Bitmap gezeichnet (Pfade ueber PathParser -> android.graphics.Path)
 * und als CarIcon (IconCompat.createWithBitmap) an AA gegeben; Gruppen bekommen eine farbige runde Kachel.
 */
object SetupIcons {
    data class Look(val icon: ImageVector, val color: Int)

    private const val AMBER = 0xFFFFB300.toInt()
    private const val CYAN = 0xFF00B8D4.toInt()
    private const val GREEN = 0xFF43A047.toInt()
    private const val BLUE = 0xFF1E88E5.toInt()
    private const val RED = 0xFFE53935.toInt()
    private const val VIOLET = 0xFF7C4DFF.toInt()
    private const val TEAL = 0xFF00897B.toInt()
    private const val ORANGE = 0xFFF4511E.toInt()
    private const val INDIGO = 0xFF3949AB.toInt()
    private const val GREY = 0xFF757575.toInt()

    fun group(id: String): Look = when (id) {
        "light" -> Look(Icons.Rounded.Lightbulb, AMBER)
        "sight" -> Look(Icons.Rounded.WaterDrop, CYAN)
        "oc" -> Look(Icons.Rounded.Lock, GREEN)
        "pdc" -> Look(Icons.Rounded.LocalParking, BLUE)
        "as" -> Look(Icons.Rounded.PanTool, RED)
        "mfa" -> Look(Icons.Rounded.Dashboard, VIOLET)
        "disp" -> Look(Icons.Rounded.Brightness6, TEAL)
        "time" -> Look(Icons.Rounded.Schedule, INDIGO)
        "unit" -> Look(Icons.Rounded.Straighten, ORANGE)
        "reset" -> Look(Icons.Rounded.Build, GREY)
        "service" -> Look(Icons.Rounded.Build, GREY)
        "tyre" -> Look(Icons.Rounded.TireRepair, GREY)
        "radio" -> Look(Icons.Rounded.Settings, TEAL)
        else -> Look(Icons.Rounded.Settings, GREY)
    }

    /** Symbol je Menuepunkt (weiss auf dunklem AA-Hintergrund). */
    fun item(key: String): ImageVector = when (key) {
        "light.sens" -> Icons.Rounded.WbTwilight
        "light.rain" -> Icons.Rounded.Umbrella
        "light.drl" -> Icons.Rounded.LightMode
        "light.afs" -> Icons.Rounded.TurnRight
        "light.mdf" -> Icons.Rounded.Highlight
        "light.blink" -> Icons.Rounded.SwapHoriz
        "light.tourist" -> Icons.Rounded.Public
        "light.instr" -> Icons.Rounded.Speed
        "light.foot" -> Icons.Rounded.EventSeat
        "light.chome", "light.lhome" -> Icons.Rounded.Home
        "sight.sync", "sight.lower", "sight.fold" -> Icons.Rounded.CompareArrows
        "sight.heat" -> Icons.Rounded.Whatshot
        "sight.dim" -> Icons.Rounded.DarkMode
        "sight.rain", "sight.rear" -> Icons.Rounded.WaterDrop
        "oc.comfort", "oc.winclose", "oc.rain" -> Icons.Rounded.Window
        "oc.unlock", "oc.autounlock" -> Icons.Rounded.LockOpen
        "oc.autolock" -> Icons.Rounded.Lock
        "oc.interior" -> Icons.Rounded.Sensors
        "pdc.auto" -> Icons.Rounded.LocalParking
        "pdc.volf", "pdc.volr" -> Icons.Rounded.VolumeUp
        "pdc.freqf", "pdc.freqr" -> Icons.Rounded.GraphicEq
        "as.autohold" -> Icons.Rounded.PanTool
        "mfa.cons", "mfa.avg", "mfa.refuel" -> Icons.Rounded.LocalGasStation
        "mfa.eco", "mfa.tips" -> Icons.Rounded.Eco
        "mfa.time" -> Icons.Rounded.Timer
        "mfa.dist" -> Icons.Rounded.Route
        "mfa.speed", "mfa.digital" -> Icons.Rounded.Speed
        "mfa.warn" -> Icons.Rounded.Warning
        "mfa.oil", "mfa.cool" -> Icons.Rounded.Thermostat
        "mfa.tow" -> Icons.Rounded.LocalShipping
        "mfa.sign" -> Icons.Rounded.Traffic
        "bc.reset1", "bc.reset2", "reset.factory" -> Icons.Rounded.RestartAlt
        "reset.oil" -> Icons.Rounded.OilBarrel
        "disp.bright" -> Icons.Rounded.Brightness6
        "disp.daynight" -> Icons.Rounded.DarkMode
        "disp.prox" -> Icons.Rounded.Sensors
        "disp.clock" -> Icons.Rounded.AccessTime
        "time.h", "time.m", "time.fmt" -> Icons.Rounded.AccessTime
        "date.d", "date.mo", "date.y", "date.fmt" -> Icons.Rounded.CalendarMonth
        "time.src" -> Icons.Rounded.GpsFixed
        "time.zone" -> Icons.Rounded.Public
        "time.dst", "time.autodst" -> Icons.Rounded.WbSunny
        "unit.dist" -> Icons.Rounded.Straighten
        "unit.speed" -> Icons.Rounded.Speed
        "unit.temp" -> Icons.Rounded.Thermostat
        "unit.vol", "unit.cons" -> Icons.Rounded.LocalGasStation
        "unit.press" -> Icons.Rounded.TireRepair
        else -> Icons.Rounded.Settings
    }

    private val cache = ConcurrentHashMap<String, CarIcon>()

    /** Weisses Symbol (Zeilen). */
    fun plain(key: String): CarIcon = cache.getOrPut("i:$key") { carIcon(draw(item(key), 0xFFFFFFFF.toInt(), null, 96)) }

    /** Farbige runde Kachel mit weissem Symbol (Gruppen-Kacheln und Gruppen-Zeilen). */
    fun tile(id: String): CarIcon = cache.getOrPut("g:$id") { group(id).let { carIcon(draw(it.icon, 0xFFFFFFFF.toInt(), it.color, 128)) } }

    private fun carIcon(b: Bitmap) = CarIcon.Builder(IconCompat.createWithBitmap(b)).build()

    /** ImageVector -> Bitmap [size] px; [bg] != null: runde Flaeche darunter, Symbol auf 60 % verkleinert. */
    fun draw(v: ImageVector, fg: Int, bg: Int?, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val inner: Float
        if (bg != null) {
            p.color = bg
            c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.3f, size * 0.3f, p)
            inner = size * 0.6f
        } else inner = size.toFloat()
        val s = inner / v.viewportWidth
        c.translate((size - inner) / 2f, (size - inner) / 2f)
        c.scale(s, s)
        p.color = fg
        paint(c, v.root, p)
        return b
    }

    private fun paint(c: Canvas, g: VectorGroup, p: Paint) {
        for (i in 0 until g.size) {
            when (val n: VectorNode = g[i]) {
                is VectorGroup -> paint(c, n, p)
                is VectorPath -> {
                    if (n.fill == null) continue
                    val path = PathParser().addPathNodes(n.pathData).toPath().asAndroidPath()
                    path.fillType = if (n.pathFillType == PathFillType.EvenOdd) android.graphics.Path.FillType.EVEN_ODD else android.graphics.Path.FillType.WINDING
                    val a = p.alpha
                    p.alpha = (n.fillAlpha * 255).toInt().coerceIn(0, 255)
                    c.drawPath(path, p)
                    p.alpha = a
                }
            }
        }
    }
}
