package de.mib2mods.aafahrzeug.link

import android.content.Context
import de.mib2mods.aafahrzeug.core.AppLog
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dongle-Bootbericht (ab 1.0.53, Dongle-Dev-Image ab Dongle-4): der Dongle schreibt pro Boot einen
 * Bericht nur in seinen RAM (/tmp/aa-proxy-bootdiag.log: Phasenzeiten Kernel, init-Skripte,
 * WLAN-AP, Bluetooth, Handy-WLAN/TCP, USB/AOA zum Radio, dazu dmesg/syslog). Die App holt ihn in
 * jeder AA-Sitzung über die Brücke 9999 (GET /bootdiag) und legt ihn unter files/dongle/ ab, einmal
 * pro Boot (boot_id), die letzten [KEEP]. Der Log-Export packt sie als dongle/ ins ZIP.
 * Auf dem Dongle wird dafür nichts auf die eMMC geschrieben.
 */
object DongleBootDiag {
    private const val KEEP = 10
    @Volatile private var running = false

    private fun dir(c: Context): File = File(c.filesDir, "dongle").apply { mkdirs() }

    fun files(c: Context): List<File> =
        dir(c).listFiles { f -> f.name.startsWith("bootdiag-") }?.sortedBy { it.name } ?: emptyList()

    /** Neue AA-Sitzung (Brücke 9999 neu verbunden): Bericht im Hintergrund abholen. */
    fun onSession(c: Context) {
        if (running) return
        running = true
        val app = c.applicationContext
        Thread({
            try { fetch(app) } catch (_: InterruptedException) { } finally { running = false }
        }, "dongle-bootdiag").apply { isDaemon = true }.start()
    }

    private fun fetch(c: Context) {
        // Der Dongle schreibt den Bericht 10 s nach Beginn der AA-Sitzung (max. 130 s nach dem Boot).
        Thread.sleep(20_000)
        repeat(6) {
            val text = try { DongleApi.bootdiag() } catch (_: Exception) { null }
            if (text != null) { save(c, text); return }
            Thread.sleep(30_000)
        }
        AppLog.log("Dongle-Bootbericht: keiner abrufbar (Stabil-Image, älterer Dongle oder AA-Sitzung zu kurz)")
    }

    private fun save(c: Context, text: String) {
        val id = Regex("boot_id:\\s*([0-9a-f]{8})").find(text)?.groupValues?.get(1) ?: "unbekannt"
        if (files(c).any { it.name.endsWith("-$id.txt") }) return   // diesen Boot schon geholt
        val name = "bootdiag-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(Date()) + "-$id.txt"
        File(dir(c), name).writeText(text)
        files(c).dropLast(KEEP).forEach { it.delete() }
        AppLog.log("Dongle-Bootbericht gespeichert: dongle/$name (${text.length / 1024} KB)")
    }
}
