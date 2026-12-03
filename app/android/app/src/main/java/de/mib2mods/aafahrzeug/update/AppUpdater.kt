package de.mib2mods.aafahrzeug.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Net

/**
 * App-Update aus einem Release app-v<version>: APK ueber Mobilfunk laden und
 * mit dem PackageInstaller installieren. Android fragt einmal nach "Apps aus
 * dieser Quelle installieren" und dann je Update nach Bestaetigung. Gleicher
 * Signaturschluessel (sideload.keystore), also Update ohne Datenverlust.
 */
object AppUpdater {
    fun install(c: Context, r: Release, progress: (Int) -> Unit) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            val conn = Net.open(r.downloadUrl)
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/octet-stream")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.size
            var done = 0L
            conn.inputStream.use { inp ->
                s.openWrite("app.apk", 0, total).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress((done * 100 / total).toInt())
                    }
                    s.fsync(out)
                }
            }
            val intent = Intent(c, InstallReceiver::class.java)
            val p = PendingIntent.getBroadcast(c, id, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            AppLog.log("App-Update ${r.version} geladen (${done} B), Installation startet")
            s.commit(p.intentSender)
        }
    }
}

/** Nimmt das Ergebnis des PackageInstallers an und zeigt ggf. den Bestaetigungsdialog. */
class InstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> AppLog.log("App-Update installiert")
            else -> AppLog.log("App-Update Status $st: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }
}
