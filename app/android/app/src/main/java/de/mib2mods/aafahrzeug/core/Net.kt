package de.mib2mods.aafahrzeug.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Internetzugang waehrend Wireless Android Auto: das WLAN des Handys ist dann
 * der Access Point des Dongles (ohne Internet). Downloads (GitHub, Overpass)
 * gehen deshalb ausdruecklich ueber ein Netz mit bestaetigtem Internet, das
 * kein WLAN ist (normal: Mobilfunk), sonst ueber das Standardnetz.
 */
object Net {
    lateinit var app: Context

    fun internet(): Network? {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return null
        // Standardnetz mit bestätigtem Internet (Heim-WLAN, Mobilfunk) -> gar nicht binden.
        // Nur wenn das Standardnetz kein Internet hat (Dongle-WLAN bei Wireless AA),
        // gezielt ein anderes Netz nehmen. (1.0.25: Bindung an Mobilfunk trotz Heim-WLAN
        // -> "Unable to resolve host", weil Android der App Mobilfunk verweigerte.)
        cm.activeNetwork?.let { a ->
            val c = cm.getNetworkCapabilities(a)
            if (c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return null
        }
        var fallback: Network? = null
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val c = cm.getNetworkCapabilities(n) ?: continue
            if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) continue
            if (!c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return n
            fallback = n
        }
        return fallback
    }

    /**
     * Gesperrt seit 1.0.24-Test (04.12. 22:49): Bindung an das Mobilfunknetz
     * scheitert mit "Binding socket to network ... EPERM", wenn Android der App
     * im Hintergrund Mobilfunk verweigert (Datensparmodus / Hintergrunddaten
     * aus). Dann für [BIND_OFF_MS] ohne Bindung über das Standardnetz.
     */
    @Volatile private var bindOffUntil = 0L
    private const val BIND_OFF_MS = 5 * 60_000L

    @JvmStatic
    fun bindFailed(e: Throwable): Boolean {
        val m = e.message ?: return false
        if (e is java.net.UnknownHostException || m.contains("Binding socket to network") || m.contains("EPERM")) {
            if (System.currentTimeMillis() > bindOffUntil)
                AppLog.log("Netz: Bindung ans Mobilfunknetz verweigert (${m.take(80)}) – nutze Standardnetz")
            bindOffUntil = System.currentTimeMillis() + BIND_OFF_MS
            return true
        }
        return false
    }

    @JvmStatic
    fun open(url: String): HttpURLConnection {
        val u = URL(url)
        val n = if (System.currentTimeMillis() < bindOffUntil) null else internet()
        val c = (n?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "AppConnectPlus-Android")
        val tok = Prefs.githubToken
        if (tok.isNotEmpty() && (u.host == "api.github.com")) c.setRequestProperty("Authorization", "Bearer $tok")
        return c
    }

    fun get(url: String, accept: String = "application/vnd.github+json"): String {
        val c = open(url)
        c.setRequestProperty("Accept", accept)
        val code = c.responseCode
        if (code != 200) throw IOException("HTTP $code bei $url")
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
