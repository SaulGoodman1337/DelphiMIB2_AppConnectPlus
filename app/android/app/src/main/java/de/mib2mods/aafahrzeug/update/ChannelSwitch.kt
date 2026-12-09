package de.mib2mods.aafahrzeug.update

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import de.mib2mods.aafahrzeug.BuildConfig
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Net
import de.mib2mods.aafahrzeug.core.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Rueckwechsel der App vom Dev- auf den stabilen Kanal (Daniel, 09.12.2026).
 *
 * Warum eine Neuinstallation noetig ist: versionCode = a*10000+b*100+c (build.gradle).
 * Ein Dev-Bau 1.0.44 (10044) ist groesser als die neueste stabile 1.0.41 (10041). Android
 * installiert ueber den PackageInstaller keine kleinere versionCode ueber eine groessere
 * (INSTALL_FAILED_VERSION_DOWNGRADE; setRequestDowngrade wirkt nur fuer System-/Debug-Apps).
 * Also: Einstellungen sichern, stabile APK in Downloads legen, App deinstallieren lassen,
 * APK aus Downloads installieren, Einstellungen wieder einlesen.
 *
 * Alternative ohne Neuinstallation: im Kanal stabil bleiben und warten. Sobald Daniel eine
 * Version >= der installierten als stabil freigibt, kommt sie als normales Update.
 */
object ChannelSwitch {
    private const val DIR = "AppConnectPlus"

    /** Alle Einstellungen als JSON (Typ je Schluessel, damit der Import sie gleich zurueckschreibt). */
    fun exportJson(): String {
        val p = JSONObject()
        for ((k, v) in Prefs.sp.all) {
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            p.put(k, e)
        }
        return JSONObject().put("app", "AppConnectPlus").put("version", BuildConfig.VERSION_NAME)
            .put("prefs", p).toString(2)
    }

    /** Schreibt die Einstellungen aus [exportJson] zurueck; liefert die Zahl der Schluessel. */
    fun importJson(text: String): Int {
        val root = JSONObject(text)
        require(root.optString("app") == "AppConnectPlus") { "keine AppConnect+-Einstellungsdatei" }
        val p = root.getJSONObject("prefs")
        val ed = Prefs.sp.edit()
        var n = 0
        for (k in p.keys()) {
            val e = p.getJSONObject(k)
            when (e.optString("t")) {
                "b" -> ed.putBoolean(k, e.getBoolean("v"))
                "i" -> ed.putInt(k, e.getInt("v"))
                "l" -> ed.putLong(k, e.getLong("v"))
                "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                "s" -> ed.putString(k, e.getString("v"))
                "ss" -> { val a = e.getJSONArray("v"); ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                else -> continue
            }
            n++
        }
        ed.apply()
        AppLog.log("Einstellungen importiert: $n Schlüssel (aus ${root.optString("version")})")
        return n
    }

    fun importFrom(c: Context, u: Uri): Int =
        importJson(c.contentResolver.openInputStream(u)!!.use { it.readBytes().toString(Charsets.UTF_8) })

    fun exportTo(c: Context, u: Uri) {
        c.contentResolver.openOutputStream(u, "wt")!!.use { it.write(exportJson().toByteArray()) }
        AppLog.log("Einstellungen exportiert")
    }

    /** Legt eine Datei unter Download/AppConnectPlus an (MediaStore, ab Android 10 ohne Berechtigung). */
    private fun download(c: Context, name: String, mime: String): Uri {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "Rückwechsel braucht Android 10 oder neuer" }
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + DIR)
        }
        return c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            ?: error("Datei in Downloads nicht anlegbar")
    }

    /**
     * Schritt 1+2 des Rueckwechsels: Einstellungen und die stabile APK nach
     * Download/AppConnectPlus legen. Liefert die Dateinamen fuer die Anzeige.
     */
    fun prepareDowngrade(c: Context, stable: Release, progress: (Int) -> Unit): Pair<String, String> {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date())
        val js = "AppConnectPlus-Einstellungen-$stamp.json"
        c.contentResolver.openOutputStream(download(c, js, "application/json"))!!.use { it.write(exportJson().toByteArray()) }
        val apk = "AppConnectPlus-${stable.version}.apk"
        val target = download(c, apk, "application/vnd.android.package-archive")
        val conn = Net.open(stable.downloadUrl)
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("Accept", "application/octet-stream")
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: stable.size
        var done = 0L
        conn.inputStream.use { inp ->
            c.contentResolver.openOutputStream(target)!!.use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) progress((done * 100 / total).toInt())
                }
            }
        }
        AppLog.log("Rückwechsel stabil: $js und $apk ($done B) in Download/$DIR gelegt")
        return js to apk
    }

    /** Schritt 3: Android-Dialog "App deinstallieren" (REQUEST_DELETE_PACKAGES). */
    fun uninstallSelf(c: Context) {
        AppLog.log("Rückwechsel stabil: Deinstallation angefordert")
        @Suppress("DEPRECATION")
        c.startActivity(Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:${c.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
