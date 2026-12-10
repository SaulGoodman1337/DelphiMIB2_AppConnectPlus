package de.mib2mods.aafahrzeug.dash

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OilBarrel
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import java.util.concurrent.ConcurrentHashMap

/**
 * Material-Icons (dieselben wie in der Handy-App) auf ein android.graphics.Canvas
 * zeichnen. Die Surface von Android Auto ist ein normales Canvas, Compose laeuft
 * dort nicht; die ImageVector-Pfade werden darum einmal in android.graphics.Path
 * umgewandelt (je Teilpfad mit eigener Fuellregel) und zwischengespeichert.
 * Renderthread (Auto) und UI-Thread (Vorschau) greifen gleichzeitig zu, darum
 * ConcurrentHashMap; die Pfade selbst werden nur gelesen.
 */
object DashIcons {
    private val cache = ConcurrentHashMap<ImageVector, List<android.graphics.Path>>()

    private fun paths(v: ImageVector): List<android.graphics.Path> = cache.getOrPut(v) {
        val out = ArrayList<android.graphics.Path>()
        fun walk(g: VectorGroup) {
            for (n in g) when (n) {
                is VectorPath -> out += PathParser().addPathNodes(n.pathData).toPath().asAndroidPath().also {
                    it.fillType = if (n.pathFillType == PathFillType.EvenOdd) android.graphics.Path.FillType.EVEN_ODD else android.graphics.Path.FillType.WINDING
                }
                is VectorGroup -> walk(n)
            }
        }
        walk(v.root)
        out
    }

    /** Icon mit linker oberer Ecke ([x], [y]) und Kantenlaenge [size] in Farbe [color]. */
    fun draw(c: Canvas, v: ImageVector, x: Float, y: Float, size: Float, color: Int, p: Paint) {
        val ps = paths(v)
        c.save()
        c.translate(x, y)
        c.scale(size / v.viewportWidth, size / v.viewportHeight)
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = color
        for (path in ps) c.drawPath(path, p)
        c.restore()
    }

    /** Passendes Icon je Signal (Schluessel aus Signals bzw. obd.*). */
    fun forSignal(key: String): ImageVector = when {
        key == "v.oil" -> Icons.Rounded.OilBarrel
        key == "v.cool" || key == "obd.coolant" -> Icons.Rounded.WaterDrop
        key == "v.gbx" -> Icons.Rounded.Settings
        key == "v.out" || key == "car.temp" || key == "obd.iat" -> Icons.Rounded.Thermostat
        key == "v.volt" -> Icons.Rounded.Bolt
        key == "v.brake" -> Icons.Rounded.Adjust
        key == "v.cons" -> Icons.Rounded.LocalGasStation
        key == "v.range" || key == "car.range_km" -> Icons.Rounded.Map
        key.endsWith("rpm") -> Icons.Rounded.Speed
        key == "v.boost" || key == "obd.map" -> Icons.Rounded.Air
        key == "v.kw" -> Icons.Rounded.FlashOn
        key == "v.nm" -> Icons.Rounded.Build
        key == "v.latg" -> Icons.Rounded.SwapHoriz
        key == "v.longg" -> Icons.Rounded.SwapVert
        key == "car.odo_km" -> Icons.Rounded.Timeline
        key == "phone.batt" -> Icons.Rounded.BatteryFull
        key == "gps.speed" -> Icons.Rounded.Speed
        key == "gps.alt" -> Icons.Rounded.Terrain
        key == "limit" -> Icons.Rounded.Traffic
        key.startsWith("obd.") -> Icons.Rounded.Memory
        else -> Icons.Rounded.ShowChart
    }
}
