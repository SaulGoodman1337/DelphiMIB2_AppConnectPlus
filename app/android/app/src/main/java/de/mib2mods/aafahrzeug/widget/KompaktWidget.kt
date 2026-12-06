package de.mib2mods.aafahrzeug.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.widget.RemoteViews
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.dash.DashConfig
import de.mib2mods.aafahrzeug.dash.DashRenderer
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Kompaktanzeige als Startbildschirm-Widget (nativer Weg fuer den Widget-Bereich von Android Auto,
 * den Google im Mai 2026 angekuendigt hat; Handy-Widgets sollen dort ohne Aenderung erscheinen).
 *
 * Inhalt = die Kompaktansicht des AA-Dashboards: dieselbe Auswahl (DashConfig.compact, im Dashboard-Tab
 * der Handy-App waehlbar) und derselbe Zeichencode (DashRenderer.drawCompact), als Bitmap in eine
 * RemoteViews-ImageView. Aktualisiert wird alle [REFRESH_MS], wenn sich ein angezeigter Wert geaendert
 * hat; ohne Widget auf dem Bildschirm kostet das nichts. Tippen oeffnet die App.
 */
class KompaktWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) push(context, mgr, id, null)
    }

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle) {
        push(context, mgr, id, null)
    }

    override fun onEnabled(context: Context) {
        AppLog.log("Kompakt-Widget: erstes Widget angelegt")
    }

    companion object {
        const val REFRESH_MS = 1500L
        private const val MAX_PX = 640

        private var job: Job? = null
        private var lastKey = ""

        /** Aus App.onCreate: ein Hintergrund-Loop, der die Widgets bei Wertaenderung neu zeichnet. */
        fun start(ctx: Context) {
            if (job != null) return
            val app = ctx.applicationContext
            job = CoroutineScope(Dispatchers.Default).launch {
                while (true) {
                    try {
                        val mgr = AppWidgetManager.getInstance(app)
                        val ids = mgr.getAppWidgetIds(ComponentName(app, KompaktWidget::class.java))
                        if (ids.isNotEmpty()) {
                            val key = snapshotKey()
                            if (key != lastKey) {
                                lastKey = key
                                for (id in ids) push(app, mgr, id, null)
                            }
                        } else lastKey = ""
                    } catch (e: Throwable) {
                        AppLog.log("Kompakt-Widget: $e")
                    }
                    delay(REFRESH_MS)
                }
            }
        }

        /** Texte der gewaehlten Werte; aendert sich nichts, wird nicht neu gezeichnet. */
        fun snapshotKey(): String = DashConfig.compact.value.joinToString("|") { k -> k + "=" + (DataHub.get(k)?.text ?: "-") }

        fun push(ctx: Context, mgr: AppWidgetManager, id: Int, o: Bundle?) {
            val opt = o ?: mgr.getAppWidgetOptions(id)
            val dens = ctx.resources.displayMetrics.density
            // Breite/Hoehe in dp: Hochformat/Querformat des Launchers unterscheiden sich, wir nehmen das Maximum
            val wdp = max(opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250), opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0))
            val hdp = max(opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110), opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0))
            var w = (wdp * dens).toInt().coerceAtLeast(120)
            var h = (hdp * dens).toInt().coerceAtLeast(60)
            val sc = min(1f, MAX_PX.toFloat() / max(w, h))
            w = (w * sc).toInt(); h = (h * sc).toInt()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val r = DashRenderer(dens * sc * 0.75f)
            r.instant = true
            r.drawCompact(Canvas(bmp), 0f, 0f, w.toFloat(), h.toFloat(), DashConfig.compact.value)
            val rv = RemoteViews(ctx.packageName, R.layout.widget_kompakt)
            rv.setImageViewBitmap(R.id.widget_img, bmp)
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            rv.setOnClickPendingIntent(R.id.widget_img, open)
            mgr.updateAppWidget(id, rv)
        }
    }
}
