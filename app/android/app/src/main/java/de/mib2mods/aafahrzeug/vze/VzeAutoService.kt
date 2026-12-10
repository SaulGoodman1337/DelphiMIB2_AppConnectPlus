package de.mib2mods.aafahrzeug.vze

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import de.mib2mods.aafahrzeug.CarGate
import de.mib2mods.aafahrzeug.LimitService
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.ui.MainActivity

/**
 * VZE automatisch (ab 1.0.24): spielt im Hintergrund die Kamera über den MX+
 * und zeigt das Tempolimit aus OpenStreetMap ([LimitService]: GPS + Overpass
 * maxspeed) als Schild in der MFA. Gestartet von [VzeAutoReceiver], sobald sich
 * ein Bluetooth-Gerät verbindet (Auto-Radio beim Einsteigen), vom App-Start und
 * von Android Auto. Läuft als Vordergrunddienst (Typ connectedDevice +
 * location); ohne Zündung ist der MX+ nicht erreichbar, dann versucht
 * [VzeMx.startCamera] mit wachsendem Abstand neu. Ende: Bluetooth des Autos
 * getrennt bzw. 10 min ohne MX+-Verbindung.
 *
 * Voraussetzung, damit Android den Start aus dem Hintergrund erlaubt:
 * Akku-Optimierung für die App aus, Standort "immer erlauben".
 */
class VzeAutoService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var idleSince = 0L
    private var noCarSince = 0L

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "VZE automatisch", NotificationManager.IMPORTANCE_LOW))
        val n = note("startet ...")
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } catch (e: RuntimeException) {
                // Standort im Hintergrund nicht erlaubt -> nur Gerätedienst (OSM braucht dann "Standort immer erlauben")
                AppLog.log("VZE auto: Standort-Typ verweigert (${e.javaClass.simpleName}), nur connectedDevice")
                try {
                    startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                } catch (e2: RuntimeException) {
                    AppLog.log("VZE auto: Start nicht erlaubt (${e2.javaClass.simpleName}) – Dienst beendet")
                    running = false
                    stopSelf()
                    return
                }
            }
        } else startForeground(2, n)
        AppLog.log("VZE auto: Dienst gestartet")
        // OSM-Tempolimit (eigener Vordergrunddienst; aus unserem Vordergrund heraus erlaubt)
        Prefs.limitOn = true
        LimitService.start(this)
        VzeMx.init(this)
        val tpl = Prefs.vzeTemplate.takeUnless { it.isBlank() || !it.contains("GETALL") } ?: BapSign.DEFAULT_TEMPLATE
        VzeMx.startCamera(tpl, "OSM", auto = true) { speedFromOsm() }
        main.postDelayed(tick, 5000)
    }

    private val tick = object : Runnable {
        override fun run() {
            val st = VzeMx.status.value
            val lim = LimitService.current ?: "--"
            // Auto nicht mehr wach (Radio-Bluetooth und Android Auto weg): nach 2 min beenden, MX+ trennen, GPS aus
            val awake = carAwake()
            val now = System.currentTimeMillis()
            if (awake) noCarSince = 0L else if (noCarSince == 0L) noCarSince = now
            if (CarGate.shouldStop(Prefs.vzeCarGate, de.mib2mods.aafahrzeug.link.LinkManager.aaConnected, awake, noCarSince, now)) {
                AppLog.log("VZE auto: Auto nicht mehr wach (Radio-Bluetooth und Android Auto weg), Ende")
                stopSelf()
                return
            }
            ensureLimit(this@VzeAutoService, "Wachhund")
            getSystemService(NotificationManager::class.java).notify(2, note("Limit $lim · $st"))
            // ohne Kamera-Verbindung lange Zeit -> beenden (Auto steht aus)
            if (st.startsWith("Kamera wartet")) {
                if (idleSince == 0L) idleSince = System.currentTimeMillis()
                if (System.currentTimeMillis() - idleSince > 10 * 60_000L) { AppLog.log("VZE auto: 10 min kein MX+, Ende"); stopSelf(); return }
            } else idleSince = 0L
            if (!VzeMx.cameraRunning && !VzeMx.busy.value) { AppLog.log("VZE auto: Kamera beendet, Ende"); stopSelf(); return }
            main.postDelayed(this, 5000)
        }
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacks(tick)
        VzeMx.stopCamera()
        // Tempolimit endet mit VZE automatisch, ausser Android Auto ist noch verbunden (dann endet es mit der AA-Sitzung)
        if (!de.mib2mods.aafahrzeug.link.LinkManager.aaConnected) de.mib2mods.aafahrzeug.LimitService.stop(this)
        AppLog.log("VZE auto: Dienst beendet")
        super.onDestroy()
    }

    private fun note(text: String): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_speed)
            .setContentTitle("VZE-Schild im Kombi").setContentText(text).setContentIntent(pi).setOngoing(true).build()
    }

    companion object {
        private const val CHANNEL = "vze_auto"
        @Volatile var running = false

        const val KEY_CAR_BT = "vze_car_bt"

        /** Auto wach = Radio per Bluetooth verbunden (nur bei Zuendung/Zubehoer) oder Android Auto verbunden. */
        fun carAwake(): Boolean = CarGate.awake(de.mib2mods.aafahrzeug.link.LinkManager.aaConnected,
            Prefs.sp.getBoolean(KEY_CAR_BT, false))

        /** OSM-Wert in km/h; "frei"/unbekannt = 0 (kein Schild). */
        fun speedFromOsm(): Int = LimitService.current?.toIntOrNull()?.takeIf { it in 5..250 } ?: 0

        const val KEY_RADIO = "vze_radio"

        /** Android Auto läuft: das Bluetooth-Gerät, das in den letzten 10 min auslöste, ist das Radio. */
        fun learnRadio() {
            val t = Prefs.sp.getString("vze_auto_trigger", "") ?: ""
            val at = Prefs.sp.getLong("vze_auto_trigger_at", 0)
            val known = Prefs.sp.getString(KEY_RADIO, "") ?: ""
            if (t.isNotEmpty() && System.currentTimeMillis() - at < 10 * 60_000 && !t.equals(known, true)) {
                Prefs.sp.edit().putString(KEY_RADIO, t).apply()
                AppLog.log("VZE auto: Radio gelernt = $t (Android Auto lief nach diesem Bluetooth-Gerät)")
            }
        }

        /**
         * Fahrt 07.12.: nach kurzem Stopp (Zuendung aus/an) lief der MX+-Teil wieder, das Tempolimit aber erst nach
         * "Jetzt starten". Das Tempolimit gehoert diesem Dienst; war es durch ein spaetes Stopp einer alten Sitzung
         * (stopService noch nicht fertig, running=true) weg, startete der neue Start es nicht. Jetzt prueft der Dienst es
         * bei jedem Start-Ereignis und alle 5 s und startet es nach. Nicht bei der eigenen Ruhe-Abschaltung (15 min).
         */
        fun ensureLimit(c: Context, why: String) {
            if (!Prefs.limitOn) Prefs.limitOn = true
            if (LimitService.isRunning() || LimitService.status.startsWith("aus (15 min")) return
            AppLog.log("VZE auto: Tempolimit lief nicht ($why), starte es neu")
            LimitService.start(c)
        }

        fun start(c: Context, why: String, force: Boolean = false) {
            if (running) { ensureLimit(c, why); return }
            if (!CarGate.allowStart(Prefs.vzeCarGate, force, de.mib2mods.aafahrzeug.link.LinkManager.aaConnected,
                    Prefs.sp.getBoolean(KEY_CAR_BT, false))) {
                AppLog.log("VZE auto: kein Start ($why) - Auto nicht wach (Radio-Bluetooth/Android Auto fehlt), kein MX+-Suchen")
                return
            }
            val why2 = when {
                !Prefs.vzeAuto -> "Schalter „VZE automatisch“ aus"
                !Prefs.vzeArmed -> "VZE nicht scharf geschaltet"
                Prefs.obdDevice.isEmpty() -> "kein MX+ gewählt"
                else -> null
            }
            if (why2 != null) { AppLog.log("VZE auto: kein Start ($why) – $why2"); return }
            try {
                c.startForegroundService(Intent(c, VzeAutoService::class.java))
                AppLog.log("VZE auto: Start ($why)")
            } catch (e: Exception) {
                AppLog.log("VZE auto: Start aus dem Hintergrund verweigert (${e.javaClass.simpleName}) – Akku-Optimierung für die App ausschalten")
            }
        }

        fun stop(c: Context, why: String) {
            if (!running) return
            AppLog.log("VZE auto: Stopp ($why)")
            c.stopService(Intent(c, VzeAutoService::class.java))
        }
    }
}

/** Startet/stoppt [VzeAutoService] bei Bluetooth-Verbindungen und nach dem Neustart. */
class VzeAutoReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(c: Context, i: Intent) {
        val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        val addr = dev?.address ?: ""
        val isMx = addr.equals(Prefs.obdDevice, true)
        when (i.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> if (!isMx) {
                // Nur das Auto-Radio löst aus: gelernte Adresse (Gerät, mit dem danach Android Auto lief),
                // solange keine gelernt ist jedes Gerät mit Klasse "Car Audio" oder ohne Klasse.
                val radio = Prefs.sp.getString(VzeAutoService.KEY_RADIO, "") ?: ""
                val cls = try { dev?.bluetoothClass?.deviceClass } catch (e: SecurityException) { null }
                val carClass = cls == null || cls == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO
                    || cls == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
                val ok = if (radio.isNotEmpty()) addr.equals(radio, true) else carClass
                val clsTxt = cls?.let { "Klasse 0x" + Integer.toHexString(it) } ?: "Klasse ?"
                if (!ok) {
                    AppLog.log("VZE auto: Bluetooth $addr ($clsTxt) ignoriert – " +
                        if (radio.isNotEmpty()) "nicht das Radio $radio" else "kein Auto-Radio")
                } else {
                    // Gerät merken, das den Start ausgelöst hat (Auto-Radio); dessen Trennung beendet den Dienst
                    Prefs.sp.edit().putString("vze_auto_trigger", addr)
                        .putLong("vze_auto_trigger_at", System.currentTimeMillis()).apply()
                    Prefs.sp.edit().putBoolean(VzeAutoService.KEY_CAR_BT, true).apply()
                    // ab 1.0.52: Radio per Bluetooth da -> Verbindung zum Radio sofort pruefen (Android Auto folgt gleich)
                    de.mib2mods.aafahrzeug.link.LinkManager.wake("Bluetooth zum Radio")
                    if (!VzeAutoService.running) VzeAutoService.start(c, "Bluetooth $addr verbunden, $clsTxt", force = true)
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                if (!isMx && addr.isNotEmpty() && addr == Prefs.sp.getString("vze_auto_trigger", "")) {
                    Prefs.sp.edit().putBoolean(VzeAutoService.KEY_CAR_BT, false).apply()
                    VzeAutoService.stop(c, "Bluetooth $addr getrennt (Zündung/Radio aus)")
                }
            Intent.ACTION_BOOT_COMPLETED -> {}
        }
    }
}
