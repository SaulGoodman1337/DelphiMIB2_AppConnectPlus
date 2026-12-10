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
import androidx.car.app.ScreenManager
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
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
 */
object CarOpen {
    const val EXTRA = "acp_page"
    private const val CHANNEL = "acp_open"
    private const val NOTE_ID = 4711
    private lateinit var app: Context

    /** Laufende Sitzung von FahrzeugService (gesetzt/geloescht in onCreateSession). */
    @Volatile var carContext: CarContext? = null
    @Volatile var lifecycle: Lifecycle? = null

    fun init(c: Context) {
        app = c.applicationContext
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Seiten in Android Auto öffnen", NotificationManager.IMPORTANCE_HIGH))
    }

    /** "setup" (CAR-Taste) startet die eigene AA-App "Fahrzeug-Einstellungen", alles andere AppConnect+. */
    fun intent(c: Context, page: String): Intent =
        Intent().setComponent(ComponentName(c, if (page == "setup" || page == "setupradio") SetupCarService::class.java else FahrzeugService::class.java)).putExtra(EXTRA, page)

    fun open(page: String) {
        Handler(Looper.getMainLooper()).post {
            val cc = carContext
            val lc = lifecycle
            if (cc != null && lc != null && lc.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                try {
                    cc.startCarApp(intent(cc, page))
                    AppLog.log("AA: Seite '$page' per startCarApp geöffnet")
                    return@post
                } catch (e: Exception) {
                    AppLog.log("AA: startCarApp fehlgeschlagen (${e.javaClass.simpleName} ${e.message}), Benachrichtigung")
                }
            }
            notifyOpen(page)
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
