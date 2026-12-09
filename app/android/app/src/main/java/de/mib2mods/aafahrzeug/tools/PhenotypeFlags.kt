package de.mib2mods.aafahrzeug.tools

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Ein Flag-Wunsch: Name und Wert ("true"/"false", Ganzzahl oder Text). */
data class FlagEntry(val name: String, val value: String) {
    val isBool get() = value == "true" || value == "false"
    val isInt get() = value.toLongOrNull() != null
}

/**
 * Android-Auto-Flags (Phenotype) per Root setzen. Hintergrund und Grenzen:
 * docs/analysis/aa-wetterkachel-flags.md im Repo Mib2DelphiAppconnect60fpsmod.
 *
 * Ablauf (nur auf ausdruecklichen Knopfdruck, nie automatisch):
 *  1. su: GMS und Android Auto beenden, phenotype.db (+ -wal/-shm) sichern
 *     (files/aaflags/backup/<zeit>/) und in files/aaflags/work kopieren.
 *  2. In der App an der Arbeitskopie: Tabelle FlagOverrides aendern (SQLite
 *     unserer App, kein sqlite3-Binary noetig), WAL zusammenfuehren.
 *  3. su: Arbeitskopie zurueck nach phenotype.db, -wal/-shm entfernen, Besitzer und
 *     SELinux-Kontext wie vorher, GMS und AA nochmals beenden.
 * Flag-Namen kommen nie in eine Shell-Zeile, nur als SQL-Parameter.
 */
object PhenotypeFlags {
    const val GMS_DB_DIR = "/data/data/com.google.android.gms/databases"
    const val DB = "phenotype.db"
    const val AA_PKG = "com.google.android.projection.gearhead"
    private const val PREF_LIST = "aa_flags_list"
    private const val PREF_APPLIED = "aa_flags_applied"

    private val NAME = Regex("[A-Za-z0-9_.:\\-]{3,160}")

    /**
     * Vorbelegung: Earth-Widget-Flags laut Analyse von Android Auto 18.3.165004
     * (docs/analysis/aa-wetterkachel-flags.md, Abschnitt 3a). Earth gilt nur mit
     * earth_enabled=true, earth_status=CAR.SYS und Android 17 (API 37).
     */
    const val DEFAULT_LIST = "CieloFeature__earth_enabled=true\nCieloFeature__earth_status=CAR.SYS\n" +
        "# CieloFeature__earth_dashboard_widget_combo_enabled=true\n# CieloFeature__earth_mini_dashboard_card_enabled=true\n"

    var listText: String
        get() = Prefs.sp.getString(PREF_LIST, null) ?: DEFAULT_LIST
        set(v) = Prefs.sp.edit().putString(PREF_LIST, v).apply()

    /** Zuletzt angewendete Namen (fuer "Zuruecksetzen"). */
    private var applied: List<String>
        get() = (Prefs.sp.getString(PREF_APPLIED, "") ?: "").split('\n').filter { it.isNotBlank() }
        set(v) = Prefs.sp.edit().putString(PREF_APPLIED, v.joinToString("\n")).apply()

    /** "name" = true, "name=wert", Zeilen mit # und Leerzeilen ignorieren; ungueltige Namen werden verworfen. */
    fun parse(text: String): List<FlagEntry> = text.lineSequence()
        .map { it.substringBefore('#').trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { l ->
            val e = l.indexOf('=')
            val n = (if (e < 0) l else l.substring(0, e)).trim()
            val v = (if (e < 0) "true" else l.substring(e + 1).trim()).ifEmpty { "true" }
            if (NAME.matches(n)) FlagEntry(n, v) else null
        }.distinctBy { it.name }.toList()

    // ---- Root-Shell ----

    private class Res(val code: Int, val out: String)

    private fun su(cmd: String, timeoutS: Long = 20): Res {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = StringBuilder()
        val t = Thread { p.inputStream.bufferedReader().forEachLine { out.append(it).append('\n') } }.also { it.start() }
        if (!p.waitFor(timeoutS, TimeUnit.SECONDS)) { p.destroyForcibly(); t.join(500); return Res(-1, "Zeitüberschreitung: $cmd") }
        t.join(1000)
        return Res(p.exitValue(), out.toString().trim())
    }

    fun hasRoot(): Boolean = try { su("id -u").let { it.code == 0 && it.out.trim() == "0" } } catch (_: Exception) { false }

    private fun dirs(c: Context): Triple<File, File, File> {
        val base = File(c.filesDir, "aaflags")
        return Triple(base, File(base, "work"), File(base, "backup"))
    }

    private fun stopApps() = su("am force-stop com.google.android.gms; am force-stop $AA_PKG")

    /** Kopiert die DB samt -wal/-shm nach [to] (leert [to] vorher) und macht sie fuer die App lesbar. */
    private fun copyOut(c: Context, to: File): String? {
        to.deleteRecursively(); to.mkdirs()
        val uid = Process.myUid()
        val r = su("cd '$GMS_DB_DIR' || exit 3; for f in $DB $DB-wal $DB-shm; do [ -f \"\$f\" ] && cp \"\$f\" '${to.absolutePath}/'; done; chown -R $uid:$uid '${to.absolutePath}'; chmod -R u+rw '${to.absolutePath}'")
        if (r.code != 0 || !File(to, DB).exists()) return "Kopie der phenotype.db fehlgeschlagen (Code ${r.code}): ${r.out}"
        return null
    }

    private fun open(work: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(File(work, DB).absolutePath, null, SQLiteDatabase.OPEN_READWRITE)

    private fun cols(db: SQLiteDatabase, table: String): Set<String> {
        val s = HashSet<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { while (it.moveToNext()) s += it.getString(1) }
        return s
    }

    /** Nur lesen: Flag-Namen von Android Auto, die [terms] enthalten (alle Begriffe ODER-verknuepft). */
    fun search(c: Context, terms: List<String>): String {
        if (!hasRoot()) return "Kein Root (su nicht verfügbar)."
        val (_, work, _) = dirs(c)
        copyOut(c, work)?.let { return it }
        val db = open(work)
        try {
            val t = terms.map { it.trim() }.filter { it.length >= 2 }.ifEmpty { listOf("widget", "earth", "weather", "cielo") }
            val like = t.joinToString(" OR ") { "name LIKE ?" }
            val args = arrayOf("$AA_PKG%") + t.map { "%$it%" }
            val sb = StringBuilder()
            var n = 0
            db.rawQuery("SELECT packageName, name, flagType FROM Flags WHERE packageName LIKE ? AND ($like) ORDER BY name LIMIT 200", args).use {
                while (it.moveToNext()) { sb.append(it.getString(1)).append("  [Typ ").append(it.getInt(2)).append("]\n"); n++ }
            }
            val ov = db.rawQuery("SELECT COUNT(*) FROM FlagOverrides WHERE packageName LIKE ?", arrayOf("$AA_PKG%")).use { if (it.moveToFirst()) it.getInt(0) else 0 }
            return "$n Treffer für ${t.joinToString(", ")} (vorhandene Overrides für AA: $ov)\n$sb".trim()
        } finally {
            db.close()
            work.deleteRecursively()
        }
    }

    /** Setzt [entries] als Overrides. Gibt das Ergebnis als Text zurueck. */
    fun apply(c: Context, entries: List<FlagEntry>): String {
        if (entries.isEmpty()) return "Keine gültigen Flags in der Liste."
        return change(c, "setzen") { db, fo ->
            val msgs = ArrayList<String>()
            for (e in entries) {
                var pkg = AA_PKG; var user = ""; var type: Int? = null
                db.rawQuery("SELECT packageName, \"user\", flagType FROM Flags WHERE name=? AND packageName LIKE ? LIMIT 1", arrayOf(e.name, "$AA_PKG%")).use {
                    if (it.moveToFirst()) { pkg = it.getString(0); user = it.getString(1) ?: ""; type = it.getInt(2) }
                }
                db.delete("FlagOverrides", "name=? AND packageName=?", arrayOf(e.name, pkg))
                val v = ContentValues()
                fun put(k: String, x: Any?) { if (k in fo) when (x) { is Long -> v.put(k, x); is Int -> v.put(k, x); is String -> v.put(k, x); else -> {} } }
                put("packageName", pkg); put("user", user); put("name", e.name)
                // flagType aus der Server-Zeile (massgeblich); sonst nach Wert raten (0 = Zahl, 1 = Bool, 3 = Text, wie Phenotype sie nutzt)
                put("flagType", type ?: when { e.isBool -> 1; e.isInt -> 0; else -> 3 })
                when {
                    e.isBool -> put("boolVal", if (e.value == "true") 1 else 0)
                    e.isInt -> put("intVal", e.value.toLong())
                    else -> put("stringVal", e.value)
                }
                put("committed", 0)
                db.insertWithOnConflict("FlagOverrides", null, v, SQLiteDatabase.CONFLICT_REPLACE)
                msgs += "${e.name}=${e.value}" + (if (type == null) " (Name nicht in Flags gefunden, Typ geraten)" else "")
            }
            applied = (applied + entries.map { it.name }).distinct()
            msgs.joinToString("\n")
        }
    }

    /** Entfernt die zuletzt von uns gesetzten Overrides. */
    fun reset(c: Context): String {
        val names = applied
        if (names.isEmpty()) return "Es sind keine eigenen Overrides gemerkt."
        return change(c, "zurücksetzen") { db, _ ->
            var n = 0
            for (name in names) n += db.delete("FlagOverrides", "name=? AND packageName LIKE ?", arrayOf(name, "$AA_PKG%"))
            applied = emptyList()
            "$n Override(s) entfernt: ${names.joinToString(", ")}"
        }
    }

    /** Spielt die neueste Sicherung der phenotype.db zurueck (Notausstieg). */
    fun restoreBackup(c: Context): String {
        if (!hasRoot()) return "Kein Root (su nicht verfügbar)."
        val (_, _, bak) = dirs(c)
        val last = bak.listFiles()?.filter { File(it, DB).exists() }?.maxByOrNull { it.name } ?: return "Keine Sicherung vorhanden."
        stopApps()
        val err = writeBack(last, restoring = true)
        stopApps()
        return err ?: "Sicherung ${last.name} zurückgespielt."
    }

    private fun writeBack(from: File, restoring: Boolean): String? {
        val d = "'$GMS_DB_DIR'"
        val r = su(
            "cd $d || exit 3; REF=\$(stat -c %u:%g $d); " +
                "cp '${from.absolutePath}/$DB' $d/$DB.neu && " +
                "rm -f $d/$DB-wal $d/$DB-shm && " +
                (if (restoring) "[ -f '${from.absolutePath}/$DB-wal' ] && cp '${from.absolutePath}/$DB-wal' $d/$DB-wal; " else "") +
                "mv $d/$DB.neu $d/$DB && chown \$REF $d/$DB* && chmod 660 $d/$DB* ; restorecon $d/$DB* 2>/dev/null; true"
        )
        return if (r.out.contains("denied", true) || r.code == 3) "Zurückschreiben fehlgeschlagen: ${r.out}" else null
    }

    private fun change(c: Context, what: String, edit: (SQLiteDatabase, Set<String>) -> String): String {
        if (!hasRoot()) return "Kein Root (su nicht verfügbar). Magisk/KernelSU für AppConnect+ freigeben?"
        val (_, work, bak) = dirs(c)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        stopApps()
        copyOut(c, File(bak, stamp))?.let { return it }
        copyOut(c, work)?.let { return it }
        val msg: String
        try {
            val db = open(work)
            try {
                val fo = cols(db, "FlagOverrides")
                if (fo.isEmpty()) return "Tabelle FlagOverrides fehlt: andere GMS-Version? Nichts geändert."
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
                db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
                db.beginTransaction()
                try { msg = edit(db, fo); db.setTransactionSuccessful() } finally { db.endTransaction() }
            } finally { db.close() }
        } catch (e: Exception) {
            work.deleteRecursively()
            return "Fehler beim Bearbeiten (nichts zurückgeschrieben): ${e.message}"
        }
        File(work, "$DB-wal").delete(); File(work, "$DB-shm").delete()
        val err = writeBack(work, restoring = false)
        work.deleteRecursively()
        stopApps()
        AppLog.log("AA-Flags $what: $msg (Sicherung $stamp)")
        return err ?: "Fertig ($what), Sicherung $stamp.\n$msg\nAndroid Auto auf dem Handy neu öffnen bzw. Auto neu verbinden."
    }
}
