package de.mib2mods.aafahrzeug.tools

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import de.mib2mods.aafahrzeug.BackupState
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.link.DongleLink
import java.io.File
import java.io.FileNotFoundException

/**
 * fs0-Backup des Radios aus der App (Daniel, 09.12.2026): Status lesen, Auftrag geben,
 * Dateien aufs Handy holen. Radio-Seite: mods/bin/backup/backup.sh (watch aus boot.sh,
 * nur lesend auf dem Radio, schreibt nur auf die Karte nach backup/<datum>-fs0/).
 *  - Status:  ram/aaapp/backup.state (BackupState), alle 5 s aktualisiert
 *  - Auftrag: ram/aaapp/backup.req = "start" (nur wenn noch kein gepruefter Dump liegt),
 *             "start neu" (trotzdem neuer Dump), "verify" (Teile von der Karte zuruecklesen)
 *  - Download: FlashService.backupDownload (Vordergrund-Dienst, streamt jede Datei mit
 *             RadioFiles.readTo nach Download/AppConnectPlus/<ordner>/ und prueft SHA-256
 *             gegen SHA256SUMS.txt des Dumps)
 */
object BackupTool {
    const val STATE = "ram/aaapp/backup.state"
    const val REQ = "ram/aaapp/backup.req"

    /** Zustand vom Radio; FileNotFoundException = Radio-Seite fehlt (SD-Paket ohne backup.sh watch). */
    fun state(c: Context): BackupState {
        val f = DongleLink.get(c).files()
        return BackupState.parse(f.readText(STATE))
    }

    fun stateOrNull(c: Context): Pair<BackupState?, String?> = try {
        state(c) to null
    } catch (e: FileNotFoundException) {
        null to "Radio meldet keinen Backup-Zustand (ram/aaapp/backup.state fehlt). Das SD-Paket braucht backup.sh mit „watch“ (ab dem nächsten SD-Paket nach SD-72) und mods/bin/backup/mibdump."
    } catch (e: Exception) {
        null to "Backup-Zustand nicht lesbar: ${e.message}"
    }

    /** Auftrag an backup.sh watch (wird innerhalb von 5 s abgeholt). */
    fun request(c: Context, what: String) {
        require(what == "start" || what == "start neu" || what == "verify")
        DongleLink.get(c).files().write(REQ, (what + "\n").toByteArray())
        AppLog.log("Backup: Auftrag '$what' ans Radio")
    }

    /** Neue Datei unter Download/AppConnectPlus/<ordner>/ (ab Android 10 MediaStore, sonst App-Ordner). */
    fun newDownload(c: Context, folder: String, name: String): Uri {
        val mime = if (name.endsWith(".txt")) "text/plain" else "application/octet-stream"
        return if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AppConnectPlus/" + folder)
            }
            c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("Downloads nicht beschreibbar")
        } else {
            val d = File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "AppConnectPlus/$folder").apply { mkdirs() }
            Uri.fromFile(File(d, name))
        }
    }
}
