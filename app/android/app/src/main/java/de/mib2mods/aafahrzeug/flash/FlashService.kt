package de.mib2mods.aafahrzeug.flash

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.RadioFiles
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Net
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.link.DongleLink
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.ui.MainActivity
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Bringt ein SD-Paket (ZIP im Kartenformat) aufs Radio, als Vordergrund-Dienst
 * (Typ dataSync): laeuft weiter, wenn man die App wechselt oder das Display
 * ausgeht. Fortschritt in Prozent als Benachrichtigung oben und in der App.
 *
 * Ablauf: (1) ZIP holen, entweder aus einem GitHub-Release (Download ueber
 * Mobilfunk, siehe Net) oder aus einer Datei am Handy (in den App-Cache
 * kopiert, damit die Lese-Berechtigung nicht mit der Activity verfaellt);
 * (2) RadioFiles.flash: Pruefen, Hochladen nach aaflash/up_<id>/, jede Datei
 * nachpruefen, READY setzen; delphi.sh v2 aktiviert beim naechsten Start und
 * faellt nach 3 Starts ohne 150 s Laufzeit automatisch zurueck;
 * (3) auf Wunsch Neustart ueber aareboot.
 * Abbrechen ist jederzeit sicher: ohne READY wird nichts aktiviert.
 */
class FlashService : Service() {
    companion object {
        const val CHANNEL = "flash"
        const val ID = 42
        const val ACTION_CANCEL = "cancel"
        private const val EX_URL = "url"
        private const val EX_URI = "uri"
        private const val EX_NAME = "name"

        fun fromRelease(c: Context, url: String, name: String) =
            start(c, Intent(c, FlashService::class.java).putExtra(EX_URL, url).putExtra(EX_NAME, name))

        fun fromFile(c: Context, uri: Uri, name: String) =
            start(c, Intent(c, FlashService::class.java).putExtra(EX_URI, uri.toString()).putExtra(EX_NAME, name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))

        private fun start(c: Context, i: Intent) {
            if (FlashState.busy) return
            c.startForegroundService(i)
        }

        fun cancel(c: Context) {
            FlashState.cancel = true
        }

        fun channel(c: Context) {
            c.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, "SD-Paket übertragen", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private var lastNote = 0L
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == ACTION_CANCEL) {
            FlashState.cancel = true
            return START_NOT_STICKY
        }
        if (i == null || FlashState.busy) return START_NOT_STICKY
        channel(this)
        val name = i.getStringExtra(EX_NAME) ?: "Paket"
        FlashState.cancel = false
        FlashState.set(FlashProgress(running = true, title = name, phase = "Start", startedAt = System.currentTimeMillis()))
        ServiceCompat.startForeground(this, ID, note(FlashState.progress.value),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "appconnect:flash").apply { acquire(3 * 60 * 60 * 1000L) }
        val url = i.getStringExtra(EX_URL)
        val uri = i.getStringExtra(EX_URI)?.let { Uri.parse(it) }
        thread(name = "flash") { work(name, url, uri) }
        return START_NOT_STICKY
    }

    private fun phase(phase: String, percent: Int, detail: String) {
        if (FlashState.cancel) throw FlashCancelled()
        FlashState.update { it.copy(phase = phase, percent = percent, detail = detail) }
        val now = System.currentTimeMillis()
        if (now - lastNote > 1000) {
            lastNote = now
            getSystemService(NotificationManager::class.java).notify(ID, note(FlashState.progress.value))
        }
    }

    private fun mb(b: Long) = String.format(Locale.GERMANY, "%.1f MB", b / 1048576.0)

    private fun progress(what: String): RadioFiles.Progress {
        val t0 = System.currentTimeMillis()
        return RadioFiles.Progress { done, total ->
            val s = maxOf(1L, System.currentTimeMillis() - t0) / 1000.0
            val rate = done / 1024.0 / s
            if (total > 0) {
                val eta = ((total - done) / maxOf(1.0, done / s)).toLong()
                phase(what, (done * 100 / total).toInt(), String.format(Locale.GERMANY, "%s von %s · %.0f KB/s · noch %d:%02d min", mb(done), mb(total), rate, eta / 60, eta % 60))
            } else phase(what, -1, mb(done))
        }
    }

    private fun work(name: String, url: String?, uri: Uri?) {
        val zip = File(cacheDir, "flash.zip")
        try {
            if (url != null) download(url, zip)
            else if (uri != null) {
                phase("Datei lesen", -1, "")
                contentResolver.openInputStream(uri)!!.use { inp -> zip.outputStream().use { inp.copyTo(it) } }
            }
            if (!LinkManager.aaConnected) throw IllegalStateException("Android Auto ist nicht verbunden. Bitte AA über den Dongle starten und erneut versuchen.")
            phase("Prüfen", -1, "ZIP und Verbindung")
            val files = DongleLink.get(this).files()
            files.info()
            val stamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.GERMANY).format(Date())
            AppLog.log("Flash $name startet (${mb(zip.length())})")
            val dir = files.flash({ FileInputStream(zip) }, stamp, progress("Hochladen"))
            val checked = files.lastVerified
            var msg = "$checked Dateien geprüft, liegt in $dir. Wird beim nächsten Radiostart aktiviert (automatischer Rückfall nach 3 Fehlstarts)."
            if (Prefs.autoReboot) {
                phase("Neustart", -1, "Radio wird neu gestartet")
                msg += if (files.reboot("flash $name")) " Radio startet neu." else " Neustart nicht angenommen, bitte Zündung aus/an."
            }
            AppLog.log("Flash $name fertig: $msg")
            FlashState.update { it.copy(running = false, done = true, phase = "Fertig", percent = 100, detail = msg) }
        } catch (e: FlashCancelled) {
            AppLog.log("Flash $name abgebrochen")
            FlashState.update { it.copy(running = false, phase = "Abgebrochen", error = "Abgebrochen. Auf der Karte wurde nichts aktiviert.") }
        } catch (e: Throwable) {
            AppLog.log("Flash $name Fehler: ${e.message}")
            FlashState.update { it.copy(running = false, phase = "Fehler", error = e.message ?: e.toString()) }
        } finally {
            zip.delete()
            try { wake?.release() } catch (_: Exception) { }
            val end = FlashState.progress.value
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            getSystemService(NotificationManager::class.java).notify(ID, note(end))
            stopSelf()
        }
    }

    private fun download(url: String, dst: File) {
        phase("Download", -1, "GitHub")
        val c = Net.open(url)
        c.instanceFollowRedirects = true
        c.setRequestProperty("Accept", "application/octet-stream")
        if (c.responseCode != 200) throw java.io.IOException("Download HTTP ${c.responseCode}")
        val total = c.contentLengthLong
        var done = 0L
        c.inputStream.use { inp ->
            dst.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    phase("Download", if (total > 0) (done * 100 / total).toInt() else -1, mb(done) + if (total > 0) " von ${mb(total)}" else "")
                }
            }
        }
    }

    private fun note(p: FlashProgress) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_flash)
        .setContentTitle(
            when {
                p.running -> "${p.title}: ${p.phase}" + if (p.percent >= 0) " ${p.percent} %" else ""
                p.error != null -> "${p.title}: ${p.phase}"
                else -> "${p.title}: fertig"
            }
        )
        .setContentText(p.error ?: p.detail)
        .setStyle(NotificationCompat.BigTextStyle().bigText(p.error ?: p.detail))
        .setOnlyAlertOnce(true)
        .setOngoing(p.running)
        .setProgress(if (p.running) 100 else 0, maxOf(0, p.percent), p.running && p.percent < 0)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("tab", 1), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .apply {
            if (p.running) addAction(0, "Abbrechen", PendingIntent.getService(this@FlashService, 1,
                Intent(this@FlashService, FlashService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE))
        }
        .build()
}
