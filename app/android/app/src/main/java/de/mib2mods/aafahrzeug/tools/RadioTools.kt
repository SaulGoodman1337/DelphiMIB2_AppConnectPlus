package de.mib2mods.aafahrzeug.tools

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import de.mib2mods.aafahrzeug.RadioFiles
import de.mib2mods.aafahrzeug.TarGz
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
    fun reboot(c: Context, why: String): Boolean = f(c).reboot(why)

    private fun collect(files: RadioFiles, dir: String, cores: Boolean, priv: Boolean, out: MutableList<String>, depth: Int) {
        for (n in files.list(dir)) {
            val p = "$dir/$n"
            if (!cores && (n == "core" || n.endsWith(".core"))) continue
            if (!priv && (n == "btdts" || n.startsWith("pers-"))) continue   // SCO-Traces, Persistenz-DBs (BT-Kopplung)
            if (n.contains("..") || n.contains(" ")) continue
            if (!n.contains(".") && depth < 3) {
                try {
                    collect(files, p, cores, priv, out, depth + 1); continue
                } catch (_: IOException) {
                }
            }
            out += p
        }
    }

    /** Zustand von logpack.sh (ram/aaapp/logpack.state, Zeilen key=value). */
    private fun packState(files: RadioFiles): Map<String, String> =
        files.readText(PACK_STATE).lines().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1).trim() } }.toMap()

    const val PACK_STATE = "ram/aaapp/logpack.state"
    const val PACK_REQ = "ram/aaapp/logpack.req"
    private const val PACK_TIMEOUT_MS = 600_000L   // Radio packt auf Prio 2: bei voller AA-Last darf es dauern

    /**
     * Radio packt mods/log selbst (logpack.sh: GNU tar | gzip -> mods/export/mib2-logs.tar.gz),
     * die App holt nur das eine komprimierte Archiv und packt es in [z] unter log/... um.
     * Rueckgabe: Anzahl Dateien und Byte (unkomprimiert) oder null, wenn der Weg nicht geht
     * (aelteres SD-Paket ohne Waechter, tar/gzip fehlt, Zeitueberschreitung); Grund in [why].
     */
    private fun packedExport(c: Context, files: RadioFiles, cores: Boolean, priv: Boolean, z: ZipOutputStream, why: StringBuilder, progress: (String) -> Unit): TarGz.Result? {
        val st0 = try {
            packState(files)
        } catch (_: FileNotFoundException) {
            why.append("Radio packt nicht selbst (ram/aaapp/logpack.state fehlt, SD-Paket ohne logpack.sh): Einzeldateien.\n"); return null
        }
        if (st0["lauf"] == "ja") {
            why.append("logpack läuft schon (id ${st0["id"]}), warte darauf nicht: Einzeldateien.\n"); return null
        }
        val id = (System.currentTimeMillis() % 1_000_000_000L).toString()
        files.write(PACK_REQ, ("pack $id" + (if (cores) " cores" else "") + (if (priv) " privat" else "") + "\n").toByteArray())
        AppLog.log("Log-Export: Auftrag an logpack (id $id, cores=$cores, privat=$priv)")
        val t0 = System.currentTimeMillis()
        var st: Map<String, String>
        while (true) {
            Thread.sleep(1000)
            val s = (System.currentTimeMillis() - t0) / 1000
            st = try { packState(files) } catch (e: IOException) { emptyMap() }
            if (st["id"] == id && st["lauf"] == "nein") break
            progress("Radio packt die Logs (tar + gzip) … $s s")
            if (System.currentTimeMillis() - t0 > PACK_TIMEOUT_MS) {
                why.append("logpack: keine Antwort nach ${s} s (Zustand: ${st["status"] ?: "?"}): Einzeldateien.\n"); return null
            }
        }
        if (st["status"] != "ok") {
            why.append("logpack meldet Fehler: ${st["fehler"] ?: st["status"]}: Einzeldateien.\n"); return null
        }
        val datei = st["datei"]?.split(' ') ?: emptyList()
        val path = datei.getOrNull(0) ?: run { why.append("logpack: kein Archivpfad im Zustand: Einzeldateien.\n"); return null }
        val total = datei.getOrNull(1)?.toLongOrNull() ?: 0L
        val roh = st["roh"]?.toLongOrNull() ?: 0L
        AppLog.log("Log-Export: Radio hat gepackt: $total Byte (roh $roh) in ${st["sek"]} s")
        st["warnung"]?.takeIf { it.isNotBlank() }?.let { why.append("logpack-Warnung (Archiv trotzdem vollständig bis auf diese Einträge): ").append(it).append('\n') }
        val tmp = File(c.cacheDir, "radio-logs.tar.gz")
        try {
            tmp.outputStream().buffered().use { o ->
                files.readTo(path, o) { done, _ ->
                    progress("Archiv vom Radio laden: ${done / 1024} von ${total / 1024} KB (unkomprimiert ${roh / 1024} KB)")
                }
            }
            val r = tmp.inputStream().buffered().use { i ->
                TarGz.toZip(i, z, "") { n, name, _ -> progress("Umpacken in ZIP: Datei $n ($name)") }
            }
            try { files.write(PACK_REQ, "clean\n".toByteArray()) } catch (_: IOException) {}
            AppLog.log("Log-Export: ${r.files} Dateien aus tar.gz (${tmp.length()} Byte geladen, ${r.bytes} Byte entpackt)")
            return r
        } finally {
            tmp.delete()
        }
    }

    /** Neue ZIP unter Download/AppConnectPlus/ (ab Android 10 MediaStore, IS_PENDING bis fertig). */
    private fun newZip(c: Context, name: String): Pair<Uri, java.io.OutputStream> =
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/AppConnectPlus")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val u = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IOException("Downloads nicht beschreibbar")
            u to (c.contentResolver.openOutputStream(u) ?: throw IOException("Downloads nicht beschreibbar"))
        } else {
            val d = File(c.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "AppConnectPlus").apply { mkdirs() }
            val f = File(d, name)
            Uri.fromFile(f) to f.outputStream()
        }

    /**
     * Logs als ZIP nach Download/AppConnectPlus/ (Daniel 10.12.: speichern statt teilen).
     * Radio-Teil zuerst ueber logpack (ein tar.gz, Radio komprimiert), sonst wie bisher Datei fuer
     * Datei. btdts/ (SCO-Traces) und pers-* (Persistenz-DBs mit BT-Kopplungsdaten) nur mit [priv]
     * (10.12.: zusammen 55 % des Exports, private Daten). Ohne Radio-Verbindung ([radio] = false) nur die Handy-Logs, damit der Export nie gesperrt ist.
     */
    fun exportLogs(c: Context, cores: Boolean, priv: Boolean = false, radio: Boolean = true, progress: (String) -> Unit): Pair<Uri?, String> {
        val files = if (radio) f(c) else null
        val name = "mib2-logs-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(Date()) + ".zip"
        val (uri, os) = newZip(c, name)
        var count = 0
        var total = 0L
        var way = "ohne Radio"
        val errors = StringBuilder()
        val notes = StringBuilder()
        try {
            ZipOutputStream(os.buffered(65536)).use { z ->
                val packed = if (files != null) try {
                    packedExport(c, files, cores, priv, z, notes, progress)
                } catch (e: IOException) {
                    notes.append("logpack-Weg abgebrochen: ").append(e.message).append(": Einzeldateien.\n"); null
                } else null
                if (packed != null) {
                    count = packed.files; total = packed.bytes; way = "vom Radio gepackt"
                } else if (files != null) {
                    way = "einzeln"
                    val names = ArrayList<String>()
                    try {
                        collect(files, RadioPaths.logDir, cores, priv, names, 0)
                    } catch (e: IOException) {
                        errors.append("Radio-Logs nicht lesbar: ").append(e.message).append('\n')
                    }
                    for ((k, n) in names.withIndex()) {
                        val d = try {
                            files.read(n) { done, _ -> progress("Datei ${k + 1} von ${names.size}: $n (${(total + done) / 1024} KB)") }
                        } catch (e: IOException) {
                            errors.append(n).append(": ").append(e.message).append('\n'); continue
                        }
                        z.putNextEntry(ZipEntry(n.removePrefix("mods/")))
                        z.write(d); z.closeEntry()
                        total += d.size; count++
                    }
                }
                for (pf in AppLog.files(c)) {
                    z.putNextEntry(ZipEntry("handy/${pf.name}"))
                    z.write(pf.readBytes()); z.closeEntry()
                }
                // Dongle-Bootberichte (in AA-Sitzungen abgeholt, liegen auf dem Handy)
                for (df in de.mib2mods.aafahrzeug.link.DongleBootDiag.files(c)) {
                    z.putNextEntry(ZipEntry("dongle/${df.name}"))
                    z.write(df.readBytes()); z.closeEntry()
                }
                if (errors.isNotEmpty() || notes.isNotEmpty()) {
                    z.putNextEntry(ZipEntry("export-fehler.txt"))
                    z.write((notes.toString() + errors).toByteArray()); z.closeEntry()
                }
            }
            if (Build.VERSION.SDK_INT >= 29) c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= 29) try { c.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
            throw e
        }
        if (notes.isNotEmpty()) AppLog.log("Log-Export: " + notes.toString().trim())
        return uri to "$count Radio-Logs ($way, ${total / 1024} KB entpackt) gespeichert: Download/AppConnectPlus/$name" +
            (if (notes.isNotEmpty()) "\n" + notes.toString().trim() else "") + if (errors.isNotEmpty()) "\nNicht lesbar:\n$errors" else ""
    }
}
