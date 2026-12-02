package de.mib2mods.aafahrzeug.car

import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.dash.DashConfig
import de.mib2mods.aafahrzeug.dash.DashRenderer
import de.mib2mods.aafahrzeug.data.PhoneSensors
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.obd.ObdSource

/**
 * Zweite App in Android Auto: "Dashboard". Als Navigations-App angemeldet, weil
 * nur Navigations-Apps eine eigene Zeichenflaeche (Surface) bekommen; alle
 * anderen Kategorien duerfen nur Vorlagen (Listen, Kacheln). Die App startet
 * keine Zielfuehrung (navigationStarted wird nie gerufen), Google Maps fuehrt
 * also weiter, man wechselt nur die Anzeige.
 *
 * Zeichnen: eigener Render-Thread, 30 Bilder/s, Hardware-Canvas der Surface.
 * Bedienung: Pfeile in der Aktionsleiste oder Tippen auf die Flaeche = naechste
 * Seite. Die Seiten stellt man in der Handy-App ein (Tab Dashboard).
 */
class DashboardCarService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = DashCarScreen(carContext)
    }
}

class DashCarScreen(c: CarContext) : Screen(c), SurfaceCallback, DefaultLifecycleObserver {
    private val thread = HandlerThread("dash-render").apply { start() }
    private val h = Handler(thread.looper)
    @Volatile private var surface: Surface? = null
    @Volatile private var area = Rect()
    @Volatile private var width = 0
    @Volatile private var height = 0
    private var renderer = DashRenderer(c.resources.displayMetrics.density)
    @Volatile private var page = 0
    @Volatile private var running = false
    private var hw = true

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        LinkManager.acquire(); ObdSource.acquire(); PhoneSensors.acquire()
        running = true
        renderer.restart()
        h.post(frame)
    }

    override fun onStop(owner: LifecycleOwner) {
        running = false
        LinkManager.release(); ObdSource.release(); PhoneSensors.release()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        running = false
        thread.quitSafely()
    }

    override fun onSurfaceAvailable(c: SurfaceContainer) {
        surface = c.surface
        width = c.width
        height = c.height
        if (area.isEmpty) area = Rect(0, 0, width, height)
        renderer = DashRenderer(c.dpi / 160f)
        AppLog.log("Dashboard: Surface ${c.width}x${c.height} dpi ${c.dpi}")
    }

    override fun onVisibleAreaChanged(r: Rect) {
        area = Rect(r)
    }

    override fun onStableAreaChanged(r: Rect) {
        if (area.isEmpty) area = Rect(r)
    }

    override fun onSurfaceDestroyed(c: SurfaceContainer) {
        surface = null
    }

    override fun onClick(x: Float, y: Float) = flip(1)

    private fun flip(d: Int) {
        val n = DashConfig.pages.value.size
        if (n == 0) return
        page = ((page + d) % n + n) % n
        renderer.restart()
    }

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            val s = surface
            if (s != null && s.isValid) {
                try {
                    val canvas = if (hw) try { s.lockHardwareCanvas() } catch (e: Exception) { hw = false; AppLog.log("Dashboard: kein Hardware-Canvas (${e.message}), Software"); s.lockCanvas(null) } else s.lockCanvas(null)
                    try {
                        val pages = DashConfig.pages.value
                        val a = if (area.isEmpty) Rect(0, 0, width, height) else area
                        canvas.drawColor(android.graphics.Color.BLACK)
                        if (pages.isNotEmpty()) {
                            if (page >= pages.size) page = 0
                            renderer.draw(canvas, a.left.toFloat(), a.top.toFloat(), a.width().toFloat(), a.height().toFloat(), pages[page], page, pages.size)
                        }
                    } finally {
                        s.unlockCanvasAndPost(canvas)
                    }
                } catch (e: Exception) {
                    AppLog.log("Dashboard: Zeichnen fehlgeschlagen: ${e.message}")
                }
            }
            h.postDelayed(this, 33)
        }
    }

    private fun icon(res: Int) = CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()

    override fun onGetTemplate(): Template {
        val strip = ActionStrip.Builder()
            .addAction(Action.Builder().setIcon(icon(R.drawable.ic_prev)).setOnClickListener { flip(-1) }.build())
            .addAction(Action.Builder().setIcon(icon(R.drawable.ic_next)).setOnClickListener { flip(1) }.build())
            .build()
        return NavigationTemplate.Builder().setActionStrip(strip).build()
    }
}
