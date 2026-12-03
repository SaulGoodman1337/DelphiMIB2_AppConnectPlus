package de.mib2mods.aafahrzeug.tools

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import de.mib2mods.aafahrzeug.RadioFiles
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.link.DongleLink
import de.mib2mods.aafahrzeug.link.RadioPaths
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Wartungsfunktionen auf der SD-Karte im Radio (alle blockierend, ueber den Tunnel). */
object RadioTools {
    private fun f(c: Context): RadioFiles = DongleLink.get(c).files()

    fun readText(c: Context, path: String): String = f(c).readText(path)

    /** Schreibt eine cfg-Datei; die alte Fassung bleibt als <datei>.bak. */
    fun writeCfg(c: Context, path: String, text: String) {
        val files = f(c)
        try {
            files.write("$path.bak", files.read(path, null))
        } catch (_: FileNotFoundException) {
        }
        files.write(path, text.toByteArray(Charsets.UTF_8))
        AppLog.log("Einstellung gespeichert: $path (${text.length} Zeichen)")
    }

    /** Schalterdateien (leere Dateien, Namen in Grossbuchstaben, ohne Punkt). */
    fun switches(c: Context): List<String> = try {
        f(c).list(RadioPaths.switchDir).filter { it == it.uppercase(Locale.ROOT) && !it.contains('.') && it.any { ch -> ch.isLetter() } }.sorted()
    } catch (_: FileNotFoundException) {
        emptyList()
    }

    fun setSwitch(c: Context, name: String, on: Boolean): Boolean {
        val n = name.trim().uppercase(Locale.ROOT)
        if (!Regex("[A-Z0-9_]{2,40}").matches(n)) throw IOException("Ungültiger Schaltername: $name")
        val p = "${RadioPaths.switchDir}/$n"
        return if (on) { f(c).write(p, ByteArray(0)); true } else f(c).remove(p)
    }

    fun flashState(c: Context): String = f(c).flashState()
    fun confirm(c: Context) = f(c).confirm()
    fun rollback(c: Context) = f(c).requestRollback()
    fun reboot(c: Context, why: String): Boolean = f(c).reboot(why)

    private fun collect(files: RadioFiles, dir: String, cores: Boolean, out: MutableList<String>, depth: Int) {
        for (n in files.list(dir)) {
            val p = "$dir/$n"
            if (!cores && (n == "core" || n.endsWith(".core"))) continue
            if (n.contains("..") || n.contains(" ")) continue
            if (!n.contains(".") && depth < 3) {
                try {
                    collect(files, p, cores, out, depth + 1); continue
                } catch (_: IOException) {
                }
            }
            out += p
        }
    }

    /**
     * Logs als ZIP in Downloads. Ohne Radio-Verbindung ([radio] = false) nur die
     * Handy-Logs (debug.log, handy-gps.log), damit der Export nie gesperrt ist.
     */
    fun exportLogs(c: Context, cores: Boolean, radio: Boolean = true, progress: (String) -> Unit): Pair<Uri?, String> {
        val files = if (radio) f(c) else null
        val names = ArrayList<String>()
        val radioErr = StringBuilder()
        if (files != null) try {
            collect(files, RadioPaths.logDir, cores, names, 0)
        } catch (e: IOException) {
            radioErr.append("Radio-Logs nicht lesbar: ").append(e.message).append('\n')
        }
        val name = "mib2-logs-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(Date()) + ".zip"
        val uri: Uri?
        val os = if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues()
            v.put(MediaStore.Downloads.DISPLAY_NAME, name)
            v.put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IOException("Downloads nicht beschreibbar")
            c.contentResolver.openOutputStream(uri)!!
        } else {
            uri = null
            File(c.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), name).outputStream()
        }
        var total = 0L
        val errors = StringBuilder(radioErr)
        ZipOutputStream(os).use { z ->
            for ((k, n) in names.withIndex()) {
                val d = try {
                    files!!.read(n) { done, _ -> progress("Datei ${k + 1} von ${names.size}: $n (${(total + done) / 1024} KB)") }
                } catch (e: IOException) {
                    errors.append(n).append(": ").append(e.message).append('\n'); continue
                }
                z.putNextEntry(ZipEntry(n.removePrefix("mods/")))
                z.write(d); z.closeEntry()
                total += d.size
            }
            for (pf in AppLog.files(c)) {
                z.putNextEntry(ZipEntry("handy/${pf.name}"))
                z.write(pf.readBytes()); z.closeEntry()
            }
            if (errors.isNotEmpty()) {
                z.putNextEntry(ZipEntry("export-fehler.txt"))
                z.write(errors.toString().toByteArray()); z.closeEntry()
            }
        }
        return uri to "${names.size} Logs (${total / 1024} KB) gespeichert: Downloads/$name" + if (errors.isNotEmpty()) "\nNicht lesbar:\n$errors" else ""
    }
}
