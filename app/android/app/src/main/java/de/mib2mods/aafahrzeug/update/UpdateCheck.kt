package de.mib2mods.aafahrzeug.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import de.mib2mods.aafahrzeug.BuildConfig
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Ein Update-Angebot, das die App als Dialog zeigt. */
data class UpdateOffer(val sd: Boolean, val release: Release, val current: String)

/**
 * Automatische Update-Pruefung (Daniel, 2026-12-06):
 *  - App: einmal pro App-Start (Kaltstart der Activity) neuesten Tag app-v... pruefen
 *    und per Dialog fragen.
 *  - SD-Image: sobald der Tunnel zum Radio steht (LinkManager.readInfo hat
 *    VERSION.txt gelesen), Tag der Karte mit dem neuesten sd-...-Release vergleichen.
 *    Fragt per Dialog (App offen) bzw. Benachrichtigung (App im Hintergrund).
 * Laeuft immer auf einem eigenen IO-Scope: ohne Netz oder bei Fehlern passiert
 * nichts ausser einer Logzeile, die Verbindung zum Radio wird nie aufgehalten.
 * Schalter: Prefs.updateCheckApp / Prefs.updateCheckSd (Pakete-Seite), Standard an.
 */
object UpdateCheck {
    const val CHANNEL = "update"
    private const val NOTE_ID = 43
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _offer = MutableStateFlow<UpdateOffer?>(null)
    val offer: StateFlow<UpdateOffer?> = _offer

    @Volatile private var cache: List<Release>? = null
    @Volatile private var cacheAt = 0L
    @Volatile private var appChecked = false
    @Volatile private var sdCheckedFor: String? = null
    /** true, solange eine Activity sichtbar ist (MainActivity onStart/onStop). */
    @Volatile var foreground = false

    /** Releases mit 10 min Cache (GitHub erlaubt ohne Anmeldung 60 Abrufe/h). */
    fun releases(force: Boolean = false): List<Release> {
        val c = cache
        if (!force && c != null && System.currentTimeMillis() - cacheAt < 10 * 60_000) return c
        val l = Releases.fetch()
        cache = l; cacheAt = System.currentTimeMillis()
        return l
    }

    fun putCache(l: List<Release>) {
        cache = l; cacheAt = System.currentTimeMillis()
    }

    fun checkApp() {
        if (appChecked || !Prefs.updateCheckApp) return
        appChecked = true
        scope.launch {
            try {
                val apps = releases().filter { it.isApp }
                val v = UpdateLogic.newerApp(apps.map { it.version }, BuildConfig.VERSION_NAME, Prefs.updateSkipApp) ?: return@launch
                val r = apps.first { it.version == v }
                AppLog.log("Update-Prüfung: App $v verfügbar (installiert ${BuildConfig.VERSION_NAME})")
                if (_offer.value == null) _offer.value = UpdateOffer(false, r, BuildConfig.VERSION_NAME)
            } catch (e: Exception) {
                AppLog.log("Update-Prüfung App: offline/Fehler (${e.message})")
            }
        }
    }

    /**
     * SD-Pruefung nach dem Lesen von VERSION.txt. Einmal je AA-Sitzung und Kartenstand
     * ([resetSd] beim Trennen von Android Auto).
     */
    fun checkSd(c: Context, versionTxt: String) {
        if (!Prefs.updateCheckSd) return
        val card = UpdateLogic.cardTag(versionTxt)
        val key = card ?: "?"
        if (sdCheckedFor == key) return
        sdCheckedFor = key
        val app = c.applicationContext
        scope.launch {
            try {
                val sd = releases().filter { it.isSd && (Prefs.showTest || it.channel != "test") }
                // Gerade per App uebertragen, Radio aber noch nicht neu gestartet: 12 h nicht erneut anbieten
                val recent = Prefs.sp.getString("upd_flashed_sd", "") ?: ""
                val recentOk = System.currentTimeMillis() - Prefs.sp.getLong("upd_flashed_at", 0L) < 12 * 3600_000L
                val tag = UpdateLogic.newerSd(sd.map { it.tag }, card, Prefs.updateSkipSd)?.takeUnless { recentOk && it == recent } ?: run {
                    AppLog.log("Update-Prüfung SD: Karte ${card ?: "unbekannt"} ist aktuell")
                    return@launch
                }
                val r = sd.first { it.tag == tag }
                val cur = card ?: "unbekannt (Karte ohne Release-Zeile)"
                AppLog.log("Update-Prüfung SD: $tag verfügbar, Karte $cur")
                _offer.value = UpdateOffer(true, r, cur)
                if (!foreground) notify(app, r, cur)
            } catch (e: Exception) {
                AppLog.log("Update-Prüfung SD: offline/Fehler (${e.message})")
            }
        }
    }

    /** Merkt sich ein per App uebertragenes SD-Release (aktiv erst nach Radio-Neustart). */
    fun markFlashed(tag: String) {
        Prefs.sp.edit().putString("upd_flashed_sd", tag).putLong("upd_flashed_at", System.currentTimeMillis()).apply()
    }

    fun resetSd() {
        sdCheckedFor = null
    }

    /** "Später": Angebot schliessen, beim naechsten Start/naechster AA-Sitzung wieder fragen. */
    fun later(c: Context) {
        _offer.value = null
        c.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
    }

    /** "Überspringen": genau diese Version nie wieder anbieten. */
    fun skip(c: Context, o: UpdateOffer) {
        if (o.sd) Prefs.updateSkipSd = o.release.tag else Prefs.updateSkipApp = o.release.version
        AppLog.log("Update-Prüfung: ${o.release.tag} übersprungen")
        later(c)
    }

    fun channel(c: Context) {
        c.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Updates verfügbar", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun notify(c: Context, r: Release, cur: String) {
        channel(c)
        val open = PendingIntent.getActivity(c, 7, Intent(c, MainActivity::class.java).putExtra("tab", 1)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_flash)
            .setContentTitle("Neues SD-Image: ${r.name}")
            .setContentText("Auf der Karte: $cur. Tippen, um zu entscheiden.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Auf der Karte: $cur\nNeu: ${r.tag} (${r.date})\nTippen, um es aufs Radio zu übertragen oder später zu entscheiden."))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            c.getSystemService(NotificationManager::class.java).notify(NOTE_ID, n)
        } catch (e: SecurityException) {
            AppLog.log("Update-Hinweis: keine Benachrichtigungs-Berechtigung")
        }
    }
}
