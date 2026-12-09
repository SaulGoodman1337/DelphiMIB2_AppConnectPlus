package de.mib2mods.aafahrzeug.update

import de.mib2mods.aafahrzeug.BuildConfig
import de.mib2mods.aafahrzeug.core.Net
import de.mib2mods.aafahrzeug.core.Prefs
import org.json.JSONArray

/**
 * Pakete und App-Updates aus den GitHub-Releases des Projekt-Repos
 * (BuildConfig.RELEASE_REPO). Oeffentlich ohne Token; wird das Repo privat,
 * traegt man in Werkzeuge > Verbindung ein GitHub-Token (nur Lesen, Contents)
 * ein, dann gehen Liste und Downloads ueber die API mit Anmeldung.
 * Konvention (abgestimmt mit dem Repo-Umzug, 2026-12-02):
 *  - Tag "sd-<name>-<datum>" + ein .zip im Kartenformat = SD-Paket.
 *    Release-Text mit Zeile "Kanal: stabil" oder "Kanal: dev" (alt: "test" = dev).
 *  - Tag "app-v<version>" + .apk = diese App, ebenfalls mit Zeile "Kanal: ...".
 *  - Neue Baue sind dev (GitHub-Vorabversion); stabil wird ein Release erst durch den
 *    Workflow release-kanal.yml auf Daniels Anweisung (09.12.2026), siehe UpdateLogic.
 *  - Der Release-Text ist zugleich der Changelog, den die App anzeigt.
 *  - fw-* und archive-* (Firmware, Dumps) ignoriert die App.
 * Die GitHub-API erlaubt ohne Anmeldung 60 Abrufe pro Stunde und IP; die App
 * fragt nur auf Knopfdruck bzw. einmal beim Oeffnen der Paket-Seite.
 */
data class Release(
    val tag: String,
    val name: String,
    val body: String,
    val date: String,
    val prerelease: Boolean,
    val assetName: String,
    val assetUrl: String,
    val size: Long,
    /** API-Adresse des Assets (fuer private Repos mit Token). */
    val apiUrl: String = "",
) {
    /** Download-Adresse: mit Token ueber die API (geht auch bei privatem Repo), sonst direkt. */
    val downloadUrl: String get() = if (Prefs.githubToken.isNotEmpty() && apiUrl.isNotEmpty()) apiUrl else assetUrl
    /** "stabil" oder "dev" (UpdateLogic.channel). */
    val channel: String get() = UpdateLogic.channel(body, prerelease)
    val isDev get() = channel == UpdateLogic.DEV
    /** Changelog-Text: Release-Text ohne die Kopfzeilen Kanal/Paket/AA-Variante/ZIP-SHA. */
    val changelog: String
        get() = body.replace("\r", "").lines()
            .filterNot { Regex("^\\s*(Kanal|Paket|AA-Variante|ZIP-SHA-256|APK-SHA-256):").containsMatchIn(it) }
            .joinToString("\n").trim()
    val isSd get() = tag.startsWith("sd-")
    val isApp get() = tag.startsWith("app-v")
    val version get() = if (isApp) tag.removePrefix("app-v") else tag
}

object Releases {
    fun fetch(): List<Release> {
        val j = JSONArray(Net.get("https://api.github.com/repos/${BuildConfig.RELEASE_REPO}/releases?per_page=100"))
        val out = ArrayList<Release>()
        for (i in 0 until j.length()) {
            val r = j.getJSONObject(i)
            if (r.optBoolean("draft")) continue
            val tag = r.optString("tag_name")
            val want = when {
                tag.startsWith("sd-") -> ".zip"
                tag.startsWith("app-v") -> ".apk"
                else -> continue
            }
            val assets = r.optJSONArray("assets") ?: continue
            for (k in 0 until assets.length()) {
                val a = assets.getJSONObject(k)
                val n = a.optString("name")
                if (!n.lowercase().endsWith(want)) continue
                out += Release(tag, r.optString("name").ifBlank { tag }, r.optString("body"), r.optString("published_at").take(10),
                    r.optBoolean("prerelease"), n, a.optString("browser_download_url"), a.optLong("size"), a.optString("url"))
                break
            }
        }
        // Neueste zuerst, unabhaengig von der API-Reihenfolge (created_at = Commit-Zeit des Tags):
        // SD nach Datum+Paketnummer, App nach Versionsnummer. newerSd() und die Paketliste verlassen sich darauf.
        return out.sortedWith { a, b ->
            when {
                a.isSd && b.isSd -> UpdateLogic.compareSdNewestFirst(a.tag, b.tag)
                a.isApp && b.isApp -> compare(b.version, a.version)
                else -> if (a.isSd) -1 else 1
            }
        }
    }

    /** Vergleicht "1.2.3" mit "1.10.0" numerisch; >0 wenn a neuer ist. */
    fun compare(a: String, b: String): Int {
        val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
    }
}
