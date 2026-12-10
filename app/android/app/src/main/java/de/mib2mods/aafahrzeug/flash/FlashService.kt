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
        /** Abschlussmeldung: eigene ID, verschwindet von selbst (1.0.52, Daniel 10.12.). */
        const val ID_DONE = 43
        private const val DONE_OK_MS = 60_000L
        private const val DONE_ERR_MS = 15 * 60_000L
        const val ACTION_CANCEL = "cancel"
        private const val EX_URL = "url"
        private const val EX_URI = "uri"
        private const val EX_NAME = "name"
        private const val EX_BACKUP = "backup"
        private const val EX_DONGLE = "dongle"
        private const val EX_SHA = "sha"
        private const val EX_FILE = "file"

        fun fromRelease(c: Context, url: String, name: String) =
            start(c, Intent(c, FlashService::class.java).putExtra(EX_URL, url).putExtra(EX_NAME, name))

        /** fs0-Dump des Radios aufs Handy holen (BackupTool, Download/AppConnectPlus/<ordner>/). */
        fun backupDownload(c: Context) =
            start(c, Intent(c, FlashService::class.java).putExtra(EX_BACKUP, true).putExtra(EX_NAME, "fs0-Backup"))

        /**
         * Dongle-Firmware (Release dongle-*, .swu) laden, SHA-256 gegen die Kopfzeile pruefen und an
         * swupdate des Dongles hochladen (Bruecke 9997, sonst direkt 10.0.0.1:8080). Ab 1.0.49.
         */
        fun dongleFromRelease(c: Context, url: String, name: String, tag: String, sha: String?, file: String) =
            start(c, Intent(c, FlashService::class.java).putExtra(EX_URL, url).putExtra(EX_NAME, name)
                .putExtra(EX_DONGLE, tag).putExtra(EX_SHA, sha).putExtra(EX_FILE, file))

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
        getSystemService(NotificationManager::class.java).cancel(ID_DONE)
        FlashState.set(FlashProgress(running = true, title = name, phase = "Start", startedAt = System.currentTimeMillis()))
        ServiceCompat.startForeground(this, ID, note(FlashState.progress.value),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "appconnect:flash").apply { acquire(3 * 60 * 60 * 1000L) }
        val url = i.getStringExtra(EX_URL)
        val uri = i.getStringExtra(EX_URI)?.let { Uri.parse(it) }
        val dongleTag = i.getStringExtra(EX_DONGLE)
        if (dongleTag != null) thread(name = "dongle") { dongle(name, url!!, dongleTag, i.getStringExtra(EX_SHA), i.getStringExtra(EX_FILE) ?: "update.swu") }
        else if (i.getBooleanExtra(EX_BACKUP, false)) thread(name = "backup") { backup(name) }
        else thread(name = "flash") { work(name, url, uri) }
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
            var msg = "$checked Dateien geprüft, liegt in $dir. Wird beim nächsten Radiostart aktiviert. Vorheriger Stand danach in aaflash/old; zurück geht es durch Einspielen eines älteren Pakets."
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
            finish()
        }
    }

    /**
     * fs0-Dump vom Radio holen: jede Datei aus backup.state gestreamt (RadioFiles.readTo, nur
     * READ_WINDOW x 4000 Byte im Speicher) nach Download/AppConnectPlus/<ordner>/, dabei SHA-256
     * gerechnet und mit SHA256SUMS.txt des Dumps verglichen. Abbruch/Fehler loescht die halbe Datei.
     */
    private fun backup(name: String) {
        var partial: Uri? = null
        try {
            if (!LinkManager.aaConnected) throw IllegalStateException("Android Auto ist nicht verbunden. Bitte AA über den Dongle starten und erneut versuchen.")
            phase("Prüfen", -1, "Backup-Zustand vom Radio")
            val files = DongleLink.get(this).files()
            val st = de.mib2mods.aafahrzeug.BackupState.parse(files.readText(de.mib2mods.aafahrzeug.tools.BackupTool.STATE))
            if (st.running) throw IllegalStateException("Auf dem Radio läuft gerade ein Backup (${st.status}). Bitte warten, bis es fertig ist.")
            val dump = st.dump ?: throw IllegalStateException("Kein geprüfter fs0-Dump auf der Karte. Erst „Backup auf dem Radio starten“.")
            if (st.files.isEmpty()) throw IllegalStateException("Dump backup/$dump meldet keine Dateien.")
            val extras = LinkedHashMap<String, ByteArray>()
            for (p in st.extras()) try { extras[p] = files.read(p, null) } catch (_: java.io.IOException) { }
            val sums = de.mib2mods.aafahrzeug.BackupState.sums(extras["backup/$dump/SHA256SUMS.txt"]?.toString(Charsets.UTF_8))
            val total = st.totalBytes()
            var base = 0L
            val ok = ArrayList<String>(); val bad = ArrayList<String>(); val unchecked = ArrayList<String>()
            AppLog.log("Backup-Download $dump startet (${st.files.size} Dateien, ${mb(total)})")
            val t0 = System.currentTimeMillis()
            for ((k, p) in st.files.withIndex()) {
                val fn = p.substringAfterLast('/')
                val what = "Datei ${k + 1}/${st.files.size}: $fn"
                val uri = de.mib2mods.aafahrzeug.tools.BackupTool.newDownload(this, dump, fn)
                partial = uri
                val md = java.security.MessageDigest.getInstance("SHA-256")
                val b0 = base
                contentResolver.openOutputStream(uri)!!.use { os ->
                    java.security.DigestOutputStream(java.io.BufferedOutputStream(os, 1 shl 16), md).use { out ->
                        files.readTo(p, out) { done, _ ->
                            val s = maxOf(1L, System.currentTimeMillis() - t0) / 1000.0
                            val all = b0 + done
                            val rate = all / 1024.0 / s
                            if (total > 0) {
                                val eta = ((total - all) / maxOf(1.0, all / s)).toLong()
                                phase(what, (all * 100 / total).toInt().coerceIn(0, 100), String.format(Locale.GERMANY, "%s von %s · %.0f KB/s · noch %d:%02d min", mb(all), mb(total), rate, eta / 60, eta % 60))
                            } else phase(what, -1, mb(all))
                        }
                    }
                }
                partial = null
                val hex = md.digest().joinToString("") { "%02x".format(it) }
                when (sums[fn]) { null -> unchecked += fn; hex -> ok += fn; else -> bad += fn }
                base += st.sizes[p]?.takeIf { it > 0 } ?: 0L
            }
            for ((p, d) in extras) {
                val u = de.mib2mods.aafahrzeug.tools.BackupTool.newDownload(this, dump, p.substringAfterLast('/'))
                contentResolver.openOutputStream(u)!!.use { it.write(d) }
            }
            var msg = "${st.files.size} Dateien (${mb(total)}) in Download/AppConnectPlus/$dump. SHA-256: ${ok.size} stimmen"
            if (unchecked.isNotEmpty()) msg += ", ${unchecked.size} ohne Prüfsumme (${unchecked.joinToString()})"
            if (bad.isNotEmpty()) msg += ", ABWEICHUNG bei ${bad.joinToString()} (bitte erneut laden)"
            msg += "."
            AppLog.log("Backup-Download $dump fertig: $msg")
            if (bad.isNotEmpty()) FlashState.update { it.copy(running = false, phase = "Prüfsumme falsch", error = msg) }
            else FlashState.update { it.copy(running = false, done = true, phase = "Fertig", percent = 100, detail = msg) }
        } catch (e: FlashCancelled) {
            partial?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) { } }
            AppLog.log("Backup-Download abgebrochen")
            FlashState.update { it.copy(running = false, phase = "Abgebrochen", error = "Abgebrochen. Halb geladene Datei gelöscht.") }
        } catch (e: Throwable) {
            partial?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) { } }
            AppLog.log("Backup-Download Fehler: ${e.message}")
            FlashState.update { it.copy(running = false, phase = "Fehler", error = e.message ?: e.toString()) }
        } finally {
            finish()
        }
    }

    /**
     * Dongle-Update: (1) .swu aus dem GitHub-Release laden, (2) SHA-256 gegen "SWU-SHA-256:" im
     * Release-Text pruefen (ohne Zeile: Abbruch, damit nie eine kaputte Datei auf den Dongle geht),
     * (3) multipart POST /upload an swupdate: erst ueber die Rueckwaerts-Bruecke 9997 (der Dongle
     * verbindet sich waehrend einer AA-Sitzung selbst zum Handy, aa-proxy-rs tcp_bridge SWUPDATE),
     * sonst direkt http://10.0.0.1:8080 (Handy im Dongle-WLAN ohne AA). swupdate schreibt die
     * inaktive Partition (-e stable,part<n>) und startet danach neu (postupdatecmd). Faellt das neue
     * System aus, bootet U-Boot ueber altbootcmd die alte Partition.
     */
    private fun dongle(name: String, url: String, tag: String, sha: String?, file: String) {
        val swu = File(cacheDir, "dongle.swu")
        try {
            if (sha == null) throw IllegalStateException("Release ohne Zeile SWU-SHA-256, Datei kann nicht geprüft werden.")
            download(url, swu)
            phase("Prüfen", -1, "SHA-256")
            val md = java.security.MessageDigest.getInstance("SHA-256")
            FileInputStream(swu).use { inp -> val b = ByteArray(1 shl 16); while (true) { val n = inp.read(b); if (n < 0) break; md.update(b, 0, n) } }
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (hex != sha.lowercase()) throw IllegalStateException("SHA-256 stimmt nicht (geladen ${hex.take(12)}…, Release ${sha.take(12)}…). Nichts auf den Dongle gespielt.")
            phase("Verbinden", -1, "Dongle über Port ${de.mib2mods.aafahrzeug.ReverseBridge.SWU_PORT} (AA-Sitzung) oder 10.0.0.1:8080")
            var via = "Brücke ${de.mib2mods.aafahrzeug.ReverseBridge.SWU_PORT}"
            val sock = de.mib2mods.aafahrzeug.ReverseBridge.swupdate().take(15_000) ?: run {
                via = "10.0.0.1:8080"
                try { java.net.Socket().apply { connect(java.net.InetSocketAddress("10.0.0.1", 8080), 4000) } }
                catch (e: java.io.IOException) {
                    throw IllegalStateException("Dongle nicht erreichbar: weder über die Brücke (Android Auto über den Dongle starten, aa-proxy Companion-App beenden; ${de.mib2mods.aafahrzeug.ReverseBridge.swupdate().status()}) noch direkt unter 10.0.0.1:8080 (${e.message}).")
                }
            }
            AppLog.log("Dongle-Update $tag startet über $via (${mb(swu.length())})")
            val t0 = System.currentTimeMillis()
            val total = swu.length()
            val r = FileInputStream(swu).use { inp ->
                de.mib2mods.aafahrzeug.DongleHttp.upload(sock, inp, total, file, 180_000) { done, all ->
                    val s = maxOf(1L, System.currentTimeMillis() - t0) / 1000.0
                    val eta = ((all - done) / maxOf(1.0, done / s)).toLong()
                    phase(if (done < all) "Hochladen ($via)" else "Dongle installiert", (done * 100 / maxOf(1L, all)).toInt(),
                        String.format(Locale.GERMANY, "%s von %s · %.0f KB/s · noch %d:%02d min", mb(done), mb(all), done / 1024.0 / s, eta / 60, eta % 60))
                }
            }
            AppLog.log("Dongle-Update $tag Antwort HTTP ${r.status}: ${r.body.trim().take(120)}")
            if (!r.ok()) throw IllegalStateException("swupdate hat das Paket abgelehnt (HTTP ${r.status}: ${r.body.trim().take(160)}). Der Dongle bleibt auf dem alten Stand.")
            Prefs.dongleFlashed = tag
            val msg = "$name installiert (${r.body.trim().take(80)}). Der Dongle startet in wenigen Sekunden von der neuen Partition neu, Android Auto verbindet danach von selbst wieder (ca. 1 min). Einstellungen des Dongles bleiben."
            AppLog.log("Dongle-Update $tag fertig")
            FlashState.update { it.copy(running = false, done = true, phase = "Fertig", percent = 100, detail = msg) }
        } catch (e: FlashCancelled) {
            AppLog.log("Dongle-Update $tag abgebrochen")
            FlashState.update { it.copy(running = false, phase = "Abgebrochen", error = "Abgebrochen. Ein abgebrochener Upload wird von swupdate verworfen, der Dongle bleibt auf dem alten Stand.") }
        } catch (e: Throwable) {
            AppLog.log("Dongle-Update $tag Fehler: ${e.message}")
            FlashState.update { it.copy(running = false, phase = "Fehler", error = e.message ?: e.toString()) }
        } finally {
            swu.delete()
            finish()
        }
    }

    /**
     * Ende eines Laufs (Erfolg, Fehler, Abbruch). Bis 1.0.51 blieb die Fortschrittsmeldung nach
     * stopForeground(DETACH) stehen: Die letzte notify() mit dem Endstand kam direkt nach der
     * Fortschritts-Aktualisierung und wurde vom Android-Ratenlimit fuer Benachrichtigungen verworfen,
     * also blieb "Hochladen 99 % / Abbrechen" stundenlang (Screenshot Daniel 10.12., SD-76).
     * Jetzt: Fortschrittsmeldung mit STOP_FOREGROUND_REMOVE + cancel() sicher entfernen und den
     * Endstand als eigene Meldung (ID_DONE) zeigen, die nach 60 s (Fehler: 15 min) von selbst
     * verschwindet und beim Antippen geschlossen wird. In der App zeigt die Karte den Endstand weiter.
     */
    private fun finish() {
        try { wake?.release() } catch (_: Exception) { }
        val end = FlashState.progress.value
        val nm = getSystemService(NotificationManager::class.java)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        nm.cancel(ID)
        nm.notify(ID_DONE, NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_flash)
            .setContentTitle(if (end.error != null) "${end.title}: ${end.phase}" else "${end.title}: fertig")
            .setContentText(end.error ?: end.detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(end.error ?: end.detail))
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(if (end.error != null) DONE_ERR_MS else DONE_OK_MS)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("tab", 1), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build())
        stopSelf()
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
