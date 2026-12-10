package de.mib2mods.aafahrzeug.car

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.ScreenManager
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.core.AppLog

/**
 * Seite der AA-App von aussen oeffnen (SOUND-Taste am Radio, aakeys v4.2 -> ram/aaapp/open.txt ->
 * LinkManager.checkOpen -> [open]).
 *
 * Weg 1: Es gibt eine App-Sitzung (die App war in dieser AA-Verbindung schon einmal offen; AA behaelt
 * sie im Hintergrund): CarContext.startCarApp(Intent mit der Komponente unseres FahrzeugService).
 * Laut androidx-Quelle (CarContext.startCarApp) ist das erlaubt, solange die Komponente der eigene
 * CarAppService ist; das Intent kommt in Session.onNewIntent an (-> [route]), AA holt die App nach vorne.
 * Weg 2: Keine Sitzung: Benachrichtigung mit CarAppExtender (Heads-up in AA, "Sound öffnen"); ein Tipp
 * startet die App ueber CarPendingIntent.getCarApp direkt auf der Seite (Session.onCreateScreen).
 *
 * Ab 1.0.52 (Daniel 10.12.: "einmal pro Fahrt die App oeffnen ... inakzeptabel"): Jede Sitzung der drei
 * AA-Dienste zaehlt (vorher nur FahrzeugService). Die App meldet dem Radio ihren Sitzungsstand
 * ("sess 1 launcher setup", "sess 0" ueber aaapp v9). Ohne Sitzung tippt aakeys v4.5 im Radio selbst auf
 * Launcher-Knopf und App-Symbol (DSIAndroidAuto2.postTouchEvent, Positionen gelernt aus dem letzten
 * Handstart). Deshalb wartet [open] ohne Sitzung bis zu [WAIT_MS] auf eine neue Sitzung und leitet die
 * Seite dann per startCarApp weiter; erst danach kommt die Benachrichtigung.
 */
object CarOpen {
    const val EXTRA = "acp_page"
    private const val CHANNEL = "acp_open"
    private const val NOTE_ID = 4711
    private lateinit var app: Context

    /** Laufende Sitzung von FahrzeugService (gesetzt/geloescht in onCreateSession). */
    @Volatile var carContext: CarContext? = null
    @Volatile var lifecycle: Lifecycle? = null

    /** Sitzungen aller eigenen AA-Dienste ("acp", "setup", "dash"). */
    private class Live(val name: String, val cc: CarContext, val lc: Lifecycle)
    private val live = java.util.concurrent.CopyOnWriteArrayList<Live>()
    private const val WAIT_MS = 7000L
    @Volatile private var pending: String? = null
    @Volatile private var pendingAt = 0L
    /** Meldung ans Radio, die noch raus muss (null = nichts offen). */
    @Volatile private var report: String? = null

    /** In onCreateSession jedes Dienstes: Sitzung mitzaehlen. */
    fun <S : Session> track(name: String, s: S): S {
        s.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                live.add(Live(name, s.carContext, s.lifecycle))
            }

            override fun onDestroy(owner: LifecycleOwner) {
                live.removeAll { it.lc === s.lifecycle }
                if (live.isEmpty()) { report = "0"; AppLog.log("AA: keine App-Sitzung mehr") }
            }
        })
        return s
    }

    /**
     * In onCreateScreen: Sitzung ist da. Start ohne Seitenwunsch = aus dem AA-Launcher (von Hand oder vom
     * Radio angetippt; das Radio lernt nur aus Handstarts). Wartet eine Tasten-Seite, wird sie jetzt geoeffnet.
     */
    fun started(name: String, cc: CarContext, intent: Intent?) {
        val how = if (intent?.getStringExtra(EXTRA) != null) "intent" else "launcher"
        report = "1 $how $name"
        AppLog.log("AA: App-Sitzung '$name' gestartet ($how)")
        val p = pending
        if (p != null && System.currentTimeMillis() - pendingAt < WAIT_MS && how == "launcher") {
            pending = null
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    cc.startCarApp(intent(cc, p))
                    AppLog.log("AA: Seite '$p' nach Autostart geöffnet")
                } catch (e: Exception) {
                    AppLog.log("AA: Seite '$p' nach Autostart fehlgeschlagen (${e.javaClass.simpleName} ${e.message})")
                }
            }, 400)
        }
    }

    /** LinkManager-Schleife (Tunnel steht, eigener Thread): offene Meldung ans Radio schicken. */
    fun tick() {
        val r = report ?: return
        val res = de.mib2mods.aafahrzeug.link.LinkManager.command("sess $r")
        if (res.startsWith("OK") || res.startsWith("ERR aakeys") || res.startsWith("ERR unbekannt")) {
            // erledigt (altes HMI-Jar kennt "sess" nicht: nicht endlos wiederholen)
            if (report == r) report = null
            AppLog.log("AA: Sitzungsstand an Radio: sess $r -> $res")
        } else if (report == r && r.contains(" launcher ")) {
            // Wiederholung ohne "launcher": sonst lernt das Radio spaeter aus fremden Tipps
            report = r.replace(" launcher ", " intent ")
        }
    }

    fun init(c: Context) {
        app = c.applicationContext
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Seiten in Android Auto öffnen", NotificationManager.IMPORTANCE_HIGH))
    }

    /** "setup" (CAR-Taste) startet die eigene AA-App "Fahrzeug-Einstellungen", alles andere AppConnect+. */
    fun intent(c: Context, page: String): Intent =
        Intent().setComponent(ComponentName(c, if (page == "setup" || page == "setupradio") SetupCarService::class.java else FahrzeugService::class.java)).putExtra(EXTRA, page)

    fun open(page: String) {
        val h = Handler(Looper.getMainLooper())
        h.post {
            val l = live.firstOrNull { it.lc.currentState.isAtLeast(Lifecycle.State.CREATED) }
            if (l != null) {
                try {
                    l.cc.startCarApp(intent(l.cc, page))
                    AppLog.log("AA: Seite '$page' per startCarApp geöffnet (Sitzung ${l.name})")
                    return@post
                } catch (e: Exception) {
                    AppLog.log("AA: startCarApp fehlgeschlagen (${e.javaClass.simpleName} ${e.message}), Benachrichtigung")
                }
                notifyOpen(page)
                return@post
            }
            // Keine Sitzung: das Radio (aakeys v4.5) tippt die App im Launcher an; started() leitet weiter.
            pending = page
            val at = System.currentTimeMillis()
            pendingAt = at
            AppLog.log("AA: keine App-Sitzung, warte bis ${WAIT_MS / 1000} s auf Autostart durch das Radio")
            h.postDelayed({
                if (pending == page && pendingAt == at) {
                    pending = null
                    notifyOpen(page)
                }
            }, WAIT_MS)
        }
    }

    private fun notifyOpen(page: String) {
        if (!::app.isInitialized) return
        val title = when (page) { "sound" -> "Sound öffnen"; "setup" -> "Fahrzeug-Einstellungen öffnen"; "setupradio" -> "Radio-Einstellungen öffnen"; else -> "AppConnect+ öffnen" }
        val pi: PendingIntent = CarPendingIntent.getCarApp(app, page.hashCode(), intent(app, page), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val ext = CarAppExtender.Builder()
            .setContentTitle(title)
            .setContentText(when (page) { "setup" -> "CAR-Taste am Radio"; "setupradio" -> "SETUP-Taste am Radio"; else -> "SOUND-Taste am Radio" })
            .setSmallIcon(if (page.startsWith("setup")) R.drawable.ic_setup else R.drawable.ic_sound)
            .setContentIntent(pi)
            .setImportance(NotificationManager.IMPORTANCE_HIGH)
            .build()
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_sound)
            .setContentTitle(title)
            .setContentText("Tippen öffnet die Seite in Android Auto")
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setAutoCancel(true)
            .setTimeoutAfter(15_000)
            .setOnlyAlertOnce(false)
            .extend(ext)
            .build()
        try {
            app.getSystemService(NotificationManager::class.java).notify(NOTE_ID, n)
            AppLog.log("AA: keine App-Sitzung, Benachrichtigung '$title' gezeigt")
        } catch (e: SecurityException) {
            AppLog.log("AA: Benachrichtigung nicht erlaubt (${e.message})")
        }
    }

    /** Seite zu einem Intent; null = keine bekannte Seite. */
    fun screenFor(c: CarContext, intent: Intent?): Screen? = when (intent?.getStringExtra(EXTRA)) {
        "sound" -> SoundScreen(c)
        "setup" -> SetupScreen(c)
        "setupradio" -> SetupRadioScreen(c)
        else -> null
    }

    /** Session.onNewIntent: auf die Startseite zurueck und die angeforderte Seite darueber. */
    fun route(c: CarContext, sm: ScreenManager, intent: Intent) {
        val s = screenFor(c, intent) ?: return
        if (sm.top is SoundScreen && s is SoundScreen) return
        if (sm.top is SetupScreen && s is SetupScreen) return
        sm.popToRoot()
        sm.push(s)
        try { c.getSystemService(NotificationManager::class.java)?.cancel(NOTE_ID) } catch (_: Exception) {}
    }
}
