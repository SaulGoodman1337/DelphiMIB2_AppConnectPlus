package de.mib2mods.aafahrzeug.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import java.util.Locale

/** GPS-Geschwindigkeit und Hoehe des Handys fuers Dashboard (nur solange gebraucht). */
object PhoneSensors : LocationListener {
    private var users = 0
    private lateinit var app: Context

    fun init(c: Context) {
        app = c.applicationContext
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun acquire() {
        if (users++ > 0) return
        if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val lm = app.getSystemService(LocationManager::class.java) ?: return
        val p = if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER
        try {
            lm.requestLocationUpdates(p, 500L, 0f, this, Looper.getMainLooper())
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun release() {
        if (users == 0 || --users > 0) return
        try {
            app.getSystemService(LocationManager::class.java)?.removeUpdates(this)
        } catch (_: Exception) {
        }
    }

    override fun onLocationChanged(l: Location) = publish(l)

    /** Auch von LimitService benutzt. */
    @JvmStatic
    fun publish(l: Location) {
        if (l.hasSpeed()) {
            val kmh = l.speed * 3.6
            DataHub.put("gps.speed", kmh, String.format(Locale.GERMANY, "%.0f", kmh))
        }
        if (l.hasAltitude()) DataHub.put("gps.alt", l.altitude, String.format(Locale.GERMANY, "%.0f", l.altitude))
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
}
