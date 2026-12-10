package de.mib2mods.aafahrzeug

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.dash.DashConfig
import de.mib2mods.aafahrzeug.dash.DashRenderer
import de.mib2mods.aafahrzeug.data.DataHub
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Nur mit -PdashPreview (Workflow dash-preview.yml): rendert das AA-Dashboard mit
 * Robolectric (native Grafik = echtes Skia) in PNG-Dateien, damit Layout und
 * Animation ohne Auto/Emulator geprueft werden koennen. Nicht Teil des normalen Baus (app-apk.yml).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class DashPreviewTest {
    private val out = File(System.getProperty("user.dir"), "build/dash-preview").apply { mkdirs() }

    private fun save(name: String, w: Int, h: Int, draw: (Canvas, Long) -> Unit, frames: Int = 120, step: Long = 33, start: Long = 1_000_000L): Long {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        var now = start
        repeat(frames) { c.drawColor(android.graphics.Color.BLACK); draw(c, now); now += step }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return now
    }

    private fun values(oil: Int) {
        DataHub.putAll(mapOf("v.oil" to "$oil", "v.cool" to "90", "v.gbx" to "76", "v.volt" to "14,2", "v.out" to "4,5",
            "v.range" to "512", "gps.speed" to "87", "limit" to "100", "v.cons" to "5,8"))
    }

    @Test
    fun render() {
        Prefs.init(ApplicationProvider.getApplicationContext())
        val pages = DashConfig.DEFAULT
        val keys = DashConfig.COMPACT_DEFAULT
        for ((w, h, tag) in listOf(Triple(800, 400, "aa"), Triple(704, 384, "aa-schmal"))) {
            for (i in 0..pages.size) {
                val r = DashRenderer(0.75f)
                var oil = 80
                save("$tag-seite$i", w, h, { c, now -> if (now % 1000 < 33) values(oil++); r.drawDeck(c, 0f, 0f, w.toFloat(), h.toFloat(), pages, true, i, keys, now) })
            }
            // Mitte eines Seitenwechsels 0 -> 1
            val r = DashRenderer(0.75f)
            values(86)
            var t = save("$tag-wechsel-start", w, h, { c, now -> r.drawDeck(c, 0f, 0f, w.toFloat(), h.toFloat(), pages, true, 0, keys, now) })
            save("$tag-wechsel-mitte", w, h, { c, now -> r.drawDeck(c, 0f, 0f, w.toFloat(), h.toFloat(), pages, true, 1, keys, now) }, frames = 5, start = t)
        }
        // Kompaktansicht (geteilter Bildschirm) und Widget-Format
        for ((w, h, tag) in listOf(Triple(380, 260, "kompakt"), Triple(640, 300, "kompakt-breit"))) {
            val r = DashRenderer(0.75f)
            values(86)
            save(tag, w, h, { c, now -> r.drawCompact(c, 0f, 0f, w.toFloat(), h.toFloat(), keys, now) })
        }
    }
}
