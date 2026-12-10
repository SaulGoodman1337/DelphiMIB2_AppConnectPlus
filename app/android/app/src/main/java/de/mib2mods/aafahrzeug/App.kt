package de.mib2mods.aafahrzeug

import android.app.Application
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Net
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.data.PhoneSensors
import de.mib2mods.aafahrzeug.flash.FlashService
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.obd.ObdSource

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        AppLog.init(this)
        // Abstuerze landen mit Stack in debug.log (geht beim Log-Export als handy/debug.log mit)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val st = e.stackTrace.take(18).joinToString("\n    at ")
                AppLog.log("ABSTURZ in ${t.name}: $e\n    at $st" + (e.cause?.let { "\n  Ursache: $it" } ?: ""))
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
        Net.app = this
        // Letzter Stand von Sound/Fahrzeug/Radio (ab 1.0.52), damit die Seiten sofort Werte zeigen
        de.mib2mods.aafahrzeug.data.DataHub.loadCache(java.io.File(filesDir, "radio_cache.txt"))
        LimitService.appCtx = this
        PhoneSensors.init(this)
        ObdSource.init(this)
        de.mib2mods.aafahrzeug.vze.VzeMx.init(this)
        FlashService.channel(this)
        de.mib2mods.aafahrzeug.update.UpdateCheck.channel(this)
        de.mib2mods.aafahrzeug.car.CarOpen.init(this)
        LinkManager.onOpen = { de.mib2mods.aafahrzeug.car.CarOpen.open(it) }
        LinkManager.init(this)
        // Navi-Vorschlagskarte (LSPosed): Werte vom Radio lesen, solange AA verbunden ist
        if (de.mib2mods.aafahrzeug.navkarte.NavCardProvider.enabled) LinkManager.acquire()
        de.mib2mods.aafahrzeug.widget.KompaktWidget.start(this)
        ReverseBridge.get()   // Port 9998 sofort oeffnen: der Dongle verbindet sich von sich aus zum Handy
        ReverseBridge.onHttpSession = Runnable { de.mib2mods.aafahrzeug.link.DongleBootDiag.onSession(this) }
        ReverseBridge.http()  // Port 9999: HTTP-API des Dongles (Tools -> Dongle), ab 1.0.49
        ReverseBridge.swupdate() // Port 9997: swupdate des Dongles (Pakete -> Dongle-Firmware), ab 1.0.49
        AppLog.log("AppConnect+ ${BuildConfig.VERSION_NAME} gestartet")
    }
}
