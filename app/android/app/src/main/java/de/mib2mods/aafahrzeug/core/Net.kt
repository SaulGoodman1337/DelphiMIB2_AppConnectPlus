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

    @JvmStatic
    fun open(url: String): HttpURLConnection {
        val u = URL(url)
        val n = internet()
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
