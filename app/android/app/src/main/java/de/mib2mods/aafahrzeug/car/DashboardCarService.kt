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
import de.mib2mods.aafahrzeug.dash.DashDebug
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
 * Zeichnen: eigener Render-Thread, 30 Bilder/s (60 waehrend Animationen), Hardware-Canvas der Surface.
 * Bedienung: Wischen nach links/rechts (onScroll/onFling, ab 1.0.2), Pfeile in
 * der Aktionsleiste oder Tippen auf die Flaeche = naechste Seite. Die Seiten
 * stellt man in der Handy-App ein (Tab Dashboard).
 *
 * Ab 1.0.52 (modern): Seiten gleiten beim Blaettern, Werte zaehlen weich mit,
 * Kopfzeile mit Zusatzwerten, Fusszeile mit Linkzustand und Seiten-Pillen,
 * optionale Diagnose-Seite als letzte Seite (DashConfig.debugPage, DashDebug).
 *
 * Kompaktansicht (ab 1.0.2): Ist die sichtbare Flaeche klein (geteilter
 * Bildschirm, Karte als Kachel: Hoehe unter 400 dp oder Breite unter 520 dp),
 * zeichnet der Renderer statt der Instrumente bis zu 8 Zahlenkacheln
 * (DashConfig.compact, in der Handy-App waehlbar).
 */
class DashboardCarService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = CarOpen.track("dash", object : Session() {
        override fun onCreateScreen(intent: Intent): Screen {
            CarOpen.started("dash", carContext, intent)
            return DashCarScreen(carContext)
        }
    })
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
    @Volatile private var dens = c.resources.displayMetrics.density
    @Volatile private var compactShown: Boolean? = null
    private var scrollX = 0f
    private var lastScroll = 0L
    private var lastFlip = 0L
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
        dens = c.dpi / 160f
        renderer = DashRenderer(dens)
        DashDebug.surface = "${c.width}x${c.height} @${c.dpi}dpi"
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

    /** Wischen: Strecke sammeln, ab 18 % der Breite eine Seite weiter (links = naechste). */
    override fun onScroll(distanceX: Float, distanceY: Float) {
        val now = System.currentTimeMillis()
        if (now - lastScroll > 300) scrollX = 0f
        lastScroll = now
        scrollX += distanceX
        val w = (if (area.isEmpty) width else area.width()).coerceAtLeast(1)
        if (kotlin.math.abs(scrollX) > w * 0.18f && now - lastFlip > 400) {
            flip(if (scrollX > 0) 1 else -1)
            scrollX = 0f
        }
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        val now = System.currentTimeMillis()
        if (kotlin.math.abs(velocityX) > 600 && kotlin.math.abs(velocityX) > kotlin.math.abs(velocityY) && now - lastFlip > 400)
            flip(if (velocityX < 0) 1 else -1)
    }

    /** Seite weiter/zurueck; der Renderer laesst alte und neue Seite gleiten (kein restart mehr, ab 1.0.52). */
    private fun flip(d: Int) {
        lastFlip = System.currentTimeMillis()
        val n = DashConfig.pageCount()
        if (n == 0) return
        page = ((page + d) % n + n) % n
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
                        val compact = a.height() / dens < 400f || a.width() / dens < 520f
                        if (compact != compactShown) {
                            compactShown = compact
                            AppLog.log("Dashboard: ${if (compact) "Kompaktansicht" else "Instrumente"} (Flaeche ${a.width()}x${a.height()})")
                            renderer.restart()
                        }
                        if (compact) {
                            renderer.drawCompact(canvas, a.left.toFloat(), a.top.toFloat(), a.width().toFloat(), a.height().toFloat(), DashConfig.compact.value)
                        } else {
                            val debug = DashConfig.debugPage.value
                            val total = pages.size + if (debug) 1 else 0
                            if (page >= total) page = 0
                            renderer.drawDeck(canvas, a.left.toFloat(), a.top.toFloat(), a.width().toFloat(), a.height().toFloat(), pages, debug, page,
                                if (DashConfig.headerValues.value) DashConfig.compact.value else null)
                        }
                    } finally {
                        s.unlockCanvasAndPost(canvas)
                    }
                } catch (e: Exception) {
                    AppLog.log("Dashboard: Zeichnen fehlgeschlagen: ${e.message}")
                }
            }
            // 60 Bilder/s nur waehrend Seitenwechsel/Startanimation, sonst 30 (ab 1.0.52)
            h.postDelayed(this, if (renderer.animating()) 16 else 33)
        }
    }

    private fun icon(res: Int) = CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()

    override fun onGetTemplate(): Template {
        val strip = ActionStrip.Builder()
            .addAction(Action.Builder().setIcon(icon(R.drawable.ic_prev)).setOnClickListener { flip(-1) }.build())
            .addAction(Action.Builder().setIcon(icon(R.drawable.ic_next)).setOnClickListener { flip(1) }.build())
            .build()
        // PAN in der Kartenleiste: Hosts, die Wischgesten nur im Verschiebemodus
        // melden, schicken onScroll/onFling dann nach Druck auf diese Taste.
        return try {
            val mapStrip = ActionStrip.Builder().addAction(Action.PAN).build()
            NavigationTemplate.Builder().setActionStrip(strip).setMapActionStrip(mapStrip)
                .setPanModeListener { on -> AppLog.log("Dashboard: Verschiebemodus ${if (on) "an" else "aus"}") }
                .build()
        } catch (e: Exception) {
            AppLog.log("Dashboard: Kartenleiste mit PAN abgelehnt (${e.message}), ohne")
            NavigationTemplate.Builder().setActionStrip(strip).build()
        }
    }
}
