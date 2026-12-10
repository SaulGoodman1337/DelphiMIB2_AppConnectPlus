package de.mib2mods.aafahrzeug.core

import android.content.Context
import android.content.SharedPreferences

/** Einstellungen der App (eine Datei "app"). */
object Prefs {
    lateinit var sp: SharedPreferences

    fun init(c: Context) {
        sp = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    }

    /** Manuelle Dongle-Adresse ("host" oder "host:port"), leer = automatisch suchen. */
    var dongle: String
        get() = sp.getString("dongle", "") ?: ""
        set(v) = sp.edit().putString("dongle", v.trim()).apply()

    /** Zuletzt gefundene Dongle-Adresse (beschleunigt die naechste Suche). */
    var lastDongle: String
        get() = sp.getString("last_dongle", "") ?: ""
        set(v) = sp.edit().putString("last_dongle", v).apply()

    /**
     * Auto > Sound/Fahrzeug: Optionen zeigen, die das Radio als im Auto nicht vorhanden meldet
     * (ab 1.0.52, Daniel 10.12.: "Im Auto nicht verfuegbare Option ausblenden, optional einblenden"). Standard aus.
     */
    var showUnavailable: Boolean
        get() = sp.getBoolean("show_unavailable", false)
        set(v) = sp.edit().putBoolean("show_unavailable", v).apply()

    @JvmStatic
    var limitOn: Boolean
        get() = sp.getBoolean("limit_on", true)
        set(v) = sp.edit().putBoolean("limit_on", v).apply()

    /**
     * Update-Kanal der App bzw. der SD-Pakete: "stabil" (nur freigegebene Releases) oder
     * "dev" (alles, auch neue Baue vor der Freigabe). Standard dev, weil die App bisher
     * auch Test-Pakete gezeigt hat (alter Schalter show_test, Standard an, wird uebernommen).
     */
    var appChannel: String
        get() = de.mib2mods.aafahrzeug.update.UpdateLogic.normSelected(sp.getString("chan_app", null) ?: "dev")
        set(v) = sp.edit().putString("chan_app", de.mib2mods.aafahrzeug.update.UpdateLogic.normSelected(v)).apply()
    var sdChannel: String
        get() = de.mib2mods.aafahrzeug.update.UpdateLogic.normSelected(
            sp.getString("chan_sd", null) ?: if (sp.getBoolean("show_test", true)) "dev" else "stabil")
        set(v) = sp.edit().putString("chan_sd", de.mib2mods.aafahrzeug.update.UpdateLogic.normSelected(v)).apply()
    /** Kanal der Dongle-Firmware (dongle-*), wie SD: Stabil = eigener Bau. Standard dev (ab 1.0.49). */
    var dongleChannel: String
        get() = de.mib2mods.aafahrzeug.update.UpdateLogic.normSelected(sp.getString("chan_dongle", null) ?: "dev")
        set(v) = sp.edit().putString("chan_dongle", de.mib2mods.aafahrzeug.update.UpdateLogic.normSelected(v)).apply()
    /**
     * Zuletzt ueber die App erfolgreich auf den Dongle gespieltes Release (dongle-<n>-<datum>).
     * Das Image traegt die Paketnummer (noch) nicht in sich; GET /version liefert nur die
     * aa-proxy-rs-Version. Darum merkt sich die App den Tag nach einem Upload mit HTTP 200.
     */
    var dongleFlashed: String
        get() = sp.getString("dongle_flashed", "") ?: ""
        set(v) = sp.edit().putString("dongle_flashed", v).apply()

    /** Wunsch 1: Handy-Benachrichtigungen in die MFA (HMI-Komponente aanotif). Standard an (Dev). */
    var notifOn: Boolean
        get() = sp.getBoolean("notif_on", true)
        set(v) = sp.edit().putBoolean("notif_on", v).apply()

    /** F7 (Daniel 09.12.): true = Benachrichtigungen aller Apps, false = nur die in [notifApps] gewaehlten. */
    var notifAll: Boolean
        get() = sp.getBoolean("notif_all", false)
        set(v) = sp.edit().putBoolean("notif_all", v).apply()

    /** F7: Paketnamen der Apps, deren Benachrichtigungen in die MFA gehen. */
    var notifApps: Set<String>
        get() = sp.getStringSet("notif_apps", null)?.toSet() ?: NOTIF_DEFAULT_APPS
        set(v) = sp.edit().putStringSet("notif_apps", HashSet(v)).apply()

    /** Vorauswahl, bis Daniel selbst waehlt: gaengige Messenger, SMS, Telefon. */
    val NOTIF_DEFAULT_APPS = setOf(
        "com.whatsapp", "org.thoughtcrime.securesms", "org.telegram.messenger", "com.google.android.apps.messaging",
        "com.google.android.dialer", "com.facebook.orca", "com.instagram.android", "com.threema.app",
    )

    /** Wunsch 2: Playlist der spielenden Medien-App in die MFA, Titelwahl per Lenkrad. Standard an (Dev). */
    var queueOn: Boolean
        get() = sp.getBoolean("queue_on", true)
        set(v) = sp.edit().putBoolean("queue_on", v).apply()

    /** Nach erfolgreichem Flash das Radio automatisch neu starten. */
    var autoReboot: Boolean
        get() = sp.getBoolean("auto_reboot", false)
        set(v) = sp.edit().putBoolean("auto_reboot", v).apply()

    var obdDevice: String
        get() = sp.getString("obd_device", "") ?: ""
        set(v) = sp.edit().putString("obd_device", v).apply()

    var obdOn: Boolean
        get() = sp.getBoolean("obd_on", false)
        set(v) = sp.edit().putBoolean("obd_on", v).apply()

    var obdCommands: String
        get() = sp.getString("obd_cmds", "") ?: ""
        set(v) = sp.edit().putString("obd_cmds", v).apply()

    /** GitHub-Token (nur Lesen), nur noetig, falls das Release-Repo privat ist. */
    var githubToken: String
        get() = sp.getString("gh_token", "") ?: ""
        set(v) = sp.edit().putString("gh_token", v.trim()).apply()

    /**
     * WLAN-Direktverbindung zum Radio (aaappd v3), wenn das Radio im aa-proxy-WLAN
     * ist. Standard an; ohne erreichbares Radio-WLAN bleibt alles beim Tunnel.
     */
    /** Zuletzt per WLAN direkt erreichte Radio-Adresse (ab 1.0.41, Fund ohne Tunnel). */
    var lastRadio: String
        get() = sp.getString("last_radio", "") ?: ""
        set(v) = sp.edit().putString("last_radio", v).apply()

    /**
     * WLAN automatisch aushandeln (ab 1.0.42): App startet einen Local-Only-Hotspot und schickt
     * SSID/Passwort durch den Tunnel ans Radio (WlanAuto). Standard an.
     */
    /**
     * Fester Handy-Hotspot statt App-Hotspot (ab 1.0.52): Radio bekommt einmal SSID/Passwort des
     * dauerhaften Pixel-Hotspots und verbindet sich danach selbst. Android gibt die Zugangsdaten
     * des Tethering-Hotspots normalen Apps nicht heraus, darum einmal von Hand eintragen.
     */
    var hotspotFixed: Boolean
        get() = sp.getBoolean("hotspot_fixed", false)
        set(v) = sp.edit().putBoolean("hotspot_fixed", v).apply()
    var hotspotSsid: String
        get() = sp.getString("hotspot_ssid", "") ?: ""
        set(v) = sp.edit().putString("hotspot_ssid", v.trim()).apply()
    var hotspotPsk: String
        get() = sp.getString("hotspot_psk", "") ?: ""
        set(v) = sp.edit().putString("hotspot_psk", v).apply()

    var wlanAuto: Boolean
        get() = sp.getBoolean("wlan_auto", true)
        set(v) = sp.edit().putBoolean("wlan_auto", v).apply()

    var wlanDirect: Boolean
        get() = sp.getBoolean("wlan_direct", true)
        set(v) = sp.edit().putBoolean("wlan_direct", v).apply()

    var dashConfig: String
        get() = sp.getString("dash_cfg", "") ?: ""
        set(v) = sp.edit().putString("dash_cfg", v).apply()

    /** VZE-Aktionen (Gateway schreiben, Schilder senden) erlaubt. Standard aus. */
    var vzeArmed: Boolean
        get() = sp.getBoolean("vze_armed", false)
        set(v) = sp.edit().putBoolean("vze_armed", v).apply()

    /** VZE automatisch: bei Auto-Bluetooth/AA im Hintergrund Kamera mit OSM-Tempo spielen. */
    var vzeAuto: Boolean
        get() = sp.getBoolean("vze_auto", false)
        set(v) = sp.edit().putBoolean("vze_auto", v).apply()

    /** HERE-API-Schluessel (nur lokal gespeichert, nie im Repo/Log); leer = nur OpenStreetMap. */
    var hereKey: String
        get() = sp.getString("here_key", "") ?: ""
        set(v) = sp.edit().putString("here_key", v.trim()).apply()

    /** HERE-OAuth-Zugang fuer die Usage API (Verbrauch aus dem Konto): Access Key ID, Secret, Org-ID. Nur lokal. */
    var hereKeyId: String
        get() = sp.getString("here_key_id", "") ?: ""
        set(v) = sp.edit().putString("here_key_id", v.trim()).apply()
    var hereKeySecret: String
        get() = sp.getString("here_key_secret", "") ?: ""
        set(v) = sp.edit().putString("here_key_secret", v.trim()).apply()
    var hereOrg: String
        get() = sp.getString("here_org", "") ?: ""
        set(v) = sp.edit().putString("here_org", v.trim()).apply()
    /** Cache-Dauer in Tagen fuer OSM-Kacheln und HERE-Ergebnisse (0 = unbegrenzt). */
    var osmCacheDays: Int
        get() = sp.getInt("osm_cache_days", 30)
        set(v) = sp.edit().putInt("osm_cache_days", v).apply()
    var hereCacheDays: Int
        get() = sp.getInt("here_cache_days", 30)
        set(v) = sp.edit().putInt("here_cache_days", v).apply()

    /** Feldgroesse fuer gespeicherte HERE-Ergebnisse in Metern (55/110/220) und Autobahn-Automatik. */
    var hereCellM: Int
        get() = sp.getInt("here_cell_m", 55)
        set(v) = sp.edit().putInt("here_cell_m", v).apply()
    var hereCellAuto: Boolean
        get() = sp.getBoolean("here_cell_auto", true)
        set(v) = sp.edit().putBoolean("here_cell_auto", v).apply()

    /** VZE automatisch nur bei wachem Auto (Radio per Bluetooth oder Android Auto verbunden), sonst kein MX+-Suchen. Standard an. */
    var vzeCarGate: Boolean
        get() = sp.getBoolean("vze_car_gate", true)
        set(v) = sp.edit().putBoolean("vze_car_gate", v).apply()

    /** Ab diesem Monatsverbrauch (Transaktionen laut HERE-Konto) bis Monatsende nur OSM. */
    var hereLimit: Int
        get() = sp.getInt("here_limit", 25000)
        set(v) = sp.edit().putInt("here_limit", v).apply()
    /** Letzter Verbrauch aus dem HERE-Konto: Wert, Monat "yyyy-MM", Abrufzeit. */
    var hereUsed: Long
        get() = sp.getLong("here_used", -1L)
        set(v) = sp.edit().putLong("here_used", v).apply()
    var hereUsedMonth: String
        get() = sp.getString("here_used_month", "") ?: ""
        set(v) = sp.edit().putString("here_used_month", v).apply()
    var hereUsedAt: Long
        get() = sp.getLong("here_used_at", 0L)
        set(v) = sp.edit().putLong("here_used_at", v).apply()

    /** Frame-Vorlage fuer das Testschild (leer = Vorbelegung). */
    var vzeTemplate: String
        get() = sp.getString("vze_tpl", "") ?: ""
        set(v) = sp.edit().putString("vze_tpl", v).apply()

    /** Routing-Regeln, eine je Zeile: slot src dst rx tx (leer = Vorbelegung). */
    var vzeRules: String
        get() = sp.getString("vze_rules", "") ?: ""
        set(v) = sp.edit().putString("vze_rules", v).apply()

    /** WLAN des VZE-Moduls (WeAct CAN485); Standard der Firmware: VZE-Kamera-XXXX / golf7vze. */
    var vzeModSsid: String
        get() = sp.getString("vze_mod_ssid", "") ?: ""
        set(v) = sp.edit().putString("vze_mod_ssid", v).apply()

    var vzeModPass: String
        get() = sp.getString("vze_mod_pass", "golf7vze") ?: "golf7vze"
        set(v) = sp.edit().putString("vze_mod_pass", v).apply()

    var vzeSpeed: Int
        get() = sp.getInt("vze_speed", 50)
        set(v) = sp.edit().putInt("vze_speed", v).apply()

    var vzeIntervalMs: Int
        get() = sp.getInt("vze_iv", 500)
        set(v) = sp.edit().putInt("vze_iv", v).apply()

    /** Bei NRC 0x31 das Routing-Prüfbyte automatisch suchen (0x00..0xFF). */
    var vzeAutoCheck: Boolean
        get() = sp.getBoolean("vze_autochk", true)
        set(v) = sp.edit().putBoolean("vze_autochk", v).apply()

    /** Automatische Update-Pruefung beim App-Start (App) bzw. beim Tunnel-Aufbau (SD-Image). Standard an. */
    var updateCheckApp: Boolean
        get() = sp.getBoolean("upd_app", true)
        set(v) = sp.edit().putBoolean("upd_app", v).apply()
    var updateCheckSd: Boolean
        get() = sp.getBoolean("upd_sd", true)
        set(v) = sp.edit().putBoolean("upd_sd", v).apply()
    /** Vom Nutzer uebersprungene Versionen (App-Version bzw. SD-Tag), werden nicht mehr angeboten. */
    var updateSkipApp: String
        get() = sp.getString("upd_skip_app", "") ?: ""
        set(v) = sp.edit().putString("upd_skip_app", v).apply()
    var updateSkipSd: String
        get() = sp.getString("upd_skip_sd", "") ?: ""
        set(v) = sp.edit().putString("upd_skip_sd", v).apply()
}
