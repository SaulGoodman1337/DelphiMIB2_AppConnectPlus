package de.mib2mods.aafahrzeug.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.RemoteViews
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.dash.DashConfig
import de.mib2mods.aafahrzeug.dash.DashRenderer
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Homescreen-Widget "Fahrzeugwerte kompakt". Android Auto uebernimmt laut Google
 * (I/O 2026, "Car widgets", Codename Earth) normale Handy-Widgets in die
 * Widget-Spalte neben der Karte; sobald das Feature freigeschaltet ist, kann man
 * dieses Widget dort auswaehlen. Bis dahin laeuft es auf dem Handy-Homescreen.
 *
 * Inhalt = dieselbe Kompaktansicht wie im AA-Dashboard (DashRenderer.drawCompact,
 * Auswahl aus DashConfig.compact, Handy-App > Dashboard > Kompaktansicht). Das
 * Widget wird als Bild gezeichnet, damit es exakt gleich aussieht und keine
 * eigene Layout-Logik braucht.
 */
class CompactWidgetProvider : AppWidgetProvider() {
    override fun onEnabled(context: Context) = WidgetUpdater.start(context.applicationContext)

    override fun onDisabled(context: Context) = WidgetUpdater.stop()

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetUpdater.start(context.applicationContext)
        WidgetUpdater.render(context.applicationContext)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        WidgetUpdater.render(context.applicationContext)
    }
}

/**
 * Aktualisiert alle Widgets alle [PERIOD_MS] ms, solange mindestens eines auf dem
 * Homescreen liegt (und der Prozess lebt). Haelt dafuer einen Werte-Abruf
 * ([LinkManager.acquire]), damit das Radio gelesen wird, sobald Android Auto
 * verbunden ist; ohne AA bleibt LinkManager ruhig.
 */
object WidgetUpdater {
    const val PERIOD_MS = 2000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var acquired = false
    private var renderer: DashRenderer? = null

    @Synchronized
    fun start(ctx: Context) {
        if (job?.isActive == true) return
        if (!acquired) { LinkManager.acquire(); acquired = true }
        AppLog.log("Widget Kompaktwerte: Aktualisierung an")
        job = scope.launch {
            while (isActive) {
                render(ctx)
                delay(PERIOD_MS)
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel(); job = null
        if (acquired) { LinkManager.release(); acquired = false }
        AppLog.log("Widget Kompaktwerte: Aktualisierung aus")
    }

    /** Beim Prozessstart: laeuft schon ein Widget, Aktualisierung wieder aufnehmen. */
    fun resumeIfPlaced(ctx: Context) {
        if (ids(ctx).isNotEmpty()) start(ctx.applicationContext)
    }

    private fun ids(ctx: Context): IntArray =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, CompactWidgetProvider::class.java))

    @Synchronized
    fun render(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = ids(ctx)
        if (ids.isEmpty()) { stop(); return }
        val r = renderer ?: DashRenderer(1.4f).also { renderer = it }
        val keys = DashConfig.compact.value
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        for (id in ids) {
            val o = mgr.getAppWidgetOptions(id)
            val wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 300).coerceAtLeast(120)
            val hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 130).coerceAtLeast(60)
            // Bild hoechstens 640 px breit (RemoteViews-Speichergrenze), Seitenverhaeltnis des Widgets
            val bw = 640
            val bh = (bw * hDp / wDp.toFloat()).toInt().coerceIn(120, 480)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            r.drawCompact(Canvas(bmp), 0f, 0f, bw.toFloat(), bh.toFloat(), keys)
            val rv = RemoteViews(ctx.packageName, R.layout.widget_compact)
            rv.setImageViewBitmap(R.id.widget_img, bmp)
            rv.setOnClickPendingIntent(R.id.widget_img, open)
            mgr.updateAppWidget(id, rv)
        }
    }
}
