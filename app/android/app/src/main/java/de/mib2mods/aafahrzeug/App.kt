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
        Net.app = this
        LimitService.appCtx = this
        PhoneSensors.init(this)
        ObdSource.init(this)
        FlashService.channel(this)
        LinkManager.init(this)
        AppLog.log("AppConnect+ ${BuildConfig.VERSION_NAME} gestartet")
    }
}
