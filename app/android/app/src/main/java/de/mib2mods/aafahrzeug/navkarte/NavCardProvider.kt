package de.mib2mods.aafahrzeug.navkarte

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.dash.DashConfig
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.Signals
import java.util.Locale

/**
 * Liefert dem LSPosed-Hook in Android Auto die Zeilen fuer die Navi-Vorschlagskarte:
 * content://de.mib2mods.aafahrzeug.navkarte/slots -> Spalten name, tta.
 * Nur lesend, nur Fahrzeugwerte (keine persoenlichen Daten). Leeres Ergebnis =
 * Karte nicht anfassen (Schalter aus oder keine frischen Werte).
 */
class NavCardProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(arrayOf("name", "tta"))
        if (!enabled) return c
        val values = DashConfig.compact.value.map { k ->
            val def = Signals.def(k)
            val s = DataHub.get(k)
            val text = s?.value?.let { v -> String.format(Locale.GERMANY, "%.${def?.decimals ?: 0}f", v) } ?: s?.text?.takeIf { it.startsWith("<") }
            Triple(def?.label ?: k, text, def?.unit ?: "")
        }
        for (slot in NavCard.slots(values)) c.addRow(arrayOf(slot.name, slot.tta))
        return c
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.de.mib2mods.navkarte"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        /** Cockpit > Kompaktansicht: Navi-Vorschlagskarte ersetzen (Standard an, wirkt nur mit LSPosed). */
        var enabled: Boolean
            get() = runCatching { Prefs.sp.getBoolean("navkarte_on", true) }.getOrDefault(false)
            set(v) = Prefs.sp.edit().putBoolean("navkarte_on", v).apply()
    }
}
