package de.mib2mods.aafahrzeug.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * App-Protokoll: Ringpuffer der letzten 300 Zeilen fuer die Diagnose-Seite und
 * Datei files/debug.log (max. 512 KB, dann nach debug.1.log rotiert). Die
 * Datei geht beim Log-Export als handy/debug.log mit ins ZIP.
 */
object AppLog {
    private const val MAX_LINES = 300
    private const val MAX_FILE = 512 * 1024L
    private val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.GERMANY)
    private val lines = ArrayDeque<String>()
    private val _flow = MutableStateFlow<List<String>>(emptyList())
    val flow: StateFlow<List<String>> = _flow
    @Volatile private var dir: File? = null

    fun init(c: Context) {
        dir = c.filesDir
    }

    @JvmStatic
    fun log(text: String) {
        val line = synchronized(ts) { ts.format(Date()) } + " " + text
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
            _flow.value = lines.toList()
        }
        val d = dir ?: return
        try {
            synchronized(this) {
                val f = File(d, "debug.log")
                if (f.length() > MAX_FILE) f.renameTo(File(d, "debug.1.log"))
                f.appendText(line + "\n")
            }
        } catch (_: Exception) {
        }
    }

    /** Kompatibel zu den Java-Klassen aus 0.9 (DebugActivity.log(ctx, text)). */
    @JvmStatic
    fun log(@Suppress("UNUSED_PARAMETER") c: Context?, text: String) = log(text)

    fun files(c: Context): List<File> =
        listOf("debug.1.log", "debug.log", "handy-gps.1.log", "handy-gps.log").map { File(c.filesDir, it) }.filter { it.isFile }
}
