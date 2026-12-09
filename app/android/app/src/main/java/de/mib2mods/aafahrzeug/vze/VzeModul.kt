package de.mib2mods.aafahrzeug.vze

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import androidx.annotation.RequiresApi
import de.mib2mods.aafahrzeug.BuildConfig
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/**
 * VZE-Modul (WeAct CAN485, Firmware firmware/vze-weact) im eingebauten Zustand bedienen:
 * Status, Log, Einstellungen und Firmware-Update (OTA) ueber den WLAN-AP des Moduls.
 *
 * Verbindung: WifiNetworkSpecifier (Android 10+). Das Handy fragt einmal nach, verbindet sich nur fuer diese
 * App mit dem Modul-WLAN und behaelt Mobilfunk/Internet fuer alles andere. Die Anfragen laufen ueber
 * network.openConnection, also gezielt ueber das Modul-Netz.
 * HTTP-API des Moduls (192.168.4.1): /api/status, /api/log, /api/config (GET/POST), /api/ota (POST
 * Rohdaten, ?reboot=0|1), /api/cmd (POST: reboot | rollback | defaults | sign <typ> <wert> | sign off).
 * Firmware kommt aus den GitHub-Releases fw-vze-weact-<datum>-<sha>, Datei *-app-0x10000.bin.
 */
object VzeModul {
    const val BASE = "http://192.168.4.1"

    class FwRelease(val tag: String, val asset: String, val url: String, val size: Long)

    /** Neueste Modul-Firmware aus den Releases (ohne Vorabversionen, ausser prerelease = true). */
    fun latestFirmware(prerelease: Boolean = false): FwRelease? {
        val j = JSONArray(Net.get("https://api.github.com/repos/${BuildConfig.RELEASE_REPO}/releases?per_page=50"))
        for (i in 0 until j.length()) {
            val r = j.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (!tag.startsWith("fw-vze-weact-") || r.optBoolean("draft")) continue
            if (r.optBoolean("prerelease") && !prerelease) continue
            val a = r.optJSONArray("assets") ?: continue
            for (k in 0 until a.length()) {
                val o = a.getJSONObject(k)
                if (o.optString("name").endsWith("-app-0x10000.bin"))
                    return FwRelease(tag, o.optString("name"), o.optString("browser_download_url"), o.optLong("size"))
            }
        }
        return null
    }

    fun download(fw: FwRelease): ByteArray {
        val c = Net.open(fw.url)
        c.setRequestProperty("Accept", "application/octet-stream")
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} beim Laden von ${fw.asset}")
        val b = c.inputStream.use { it.readBytes() }
        if (fw.size > 0 && b.size.toLong() != fw.size) throw IOException("Download unvollstaendig (${b.size}/${fw.size} Byte)")
        return b
    }

    /** Mit dem Modul-WLAN verbinden, block ausfuehren, Verbindung wieder freigeben. */
    suspend fun <T> withModule(ctx: Context, ssid: String, pass: String, block: (Network) -> T): T {
        val req = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) request(ssid, pass)
            else throw IOException("braucht Android 10 oder neuer")
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        var cb: ConnectivityManager.NetworkCallback? = null
        try {
            val net = withTimeout(45_000) {
                suspendCancellableCoroutine<Network?> { cont ->
                    val c = object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) { if (cont.isActive) cont.resume(network) }
                        override fun onUnavailable() { if (cont.isActive) cont.resume(null) }
                    }
                    cb = c
                    cm.requestNetwork(req, c)
                }
            } ?: throw IOException("Modul-WLAN \"$ssid\" nicht verbunden (abgelehnt oder nicht in Reichweite)")
            AppLog.log("VZE-Modul: mit $ssid verbunden")
            return withContext(Dispatchers.IO) { block(net) }
        } finally {
            cb?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun request(ssid: String, pass: String): NetworkRequest {
        val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(pass).build()
        return NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
    }

    private fun conn(net: Network, path: String, timeoutMs: Int = 10_000): HttpURLConnection =
        (net.openConnection(URL(BASE + path)) as HttpURLConnection).apply {
            connectTimeout = timeoutMs; readTimeout = timeoutMs
        }

    fun get(net: Network, path: String): String {
        val c = conn(net, path)
        val code = c.responseCode
        val s = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        if (code != 200) throw IOException("HTTP $code: $s")
        return s
    }

    fun post(net: Network, path: String, body: ByteArray, type: String, timeoutMs: Int = 10_000): String {
        val c = conn(net, path, timeoutMs)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", type)
        c.setFixedLengthStreamingMode(body.size)
        c.outputStream.use { it.write(body) }
        val code = c.responseCode
        val s = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        if (code != 200) throw IOException("HTTP $code: $s")
        return s
    }

    fun status(net: Network) = get(net, "/api/status")
    fun log(net: Network) = get(net, "/api/log")
    fun cmd(net: Network, c: String) = post(net, "/api/cmd", c.toByteArray(), "text/plain")
    fun setConfig(net: Network, kv: Map<String, String>) = post(net, "/api/config",
        kv.entries.joinToString("&") { java.net.URLEncoder.encode(it.key, "UTF-8") + "=" + java.net.URLEncoder.encode(it.value, "UTF-8") }
            .toByteArray(), "application/x-www-form-urlencoded")

    /** OTA: Image an das Modul; das Modul prueft Image + Projektname und bestaetigt nach 30 s Lauf. */
    fun ota(net: Network, image: ByteArray, reboot: Boolean = true): String {
        if (image.size < 1024 || (image[0].toInt() and 0xFF) != 0xE9) throw IOException("kein ESP32-App-Image")
        return post(net, "/api/ota?reboot=${if (reboot) 1 else 0}", image, "application/octet-stream", 120_000)
    }
}
