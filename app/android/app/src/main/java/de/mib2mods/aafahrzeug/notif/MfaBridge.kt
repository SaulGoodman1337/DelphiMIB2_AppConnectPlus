package de.mib2mods.aafahrzeug.notif

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import de.mib2mods.aafahrzeug.RadioFiles
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import java.io.FileNotFoundException

/**
 * Wunsch 1 + 2 (09.12.2026): Benachrichtigungen und Playlist in die MFA. Die App schreibt
 * zwei kleine Dateien ins RAM des Radios (HMI-Komponente aanotif liest sie alle 0,5 s) und
 * liest die Titelwahl aus dem Kombi zurueck. Aufruf [tick] jede Sekunde aus der
 * LinkManager-Schleife, nur solange die Verbindung zum Radio steht.
 */
object MfaBridge {
    const val NOTIF = "ram/aaapp/notif.txt"
    const val QUEUE = "ram/aaapp/queue.txt"
    const val PLAY = "ram/aaapp/play.txt"

    @Volatile private var notes: List<NotifFormat.Note> = emptyList()
    @Volatile private var dirty = false
    private var seq = System.currentTimeMillis() / 1000
    private var qSeq = 0L
    private var qBody = ""
    private var qWritten = false
    private var playSeen = false
    private var playLast = ""
    @Volatile var status = "aus"
        private set

    /** Vom NotifyListener (Binder-Thread). */
    fun posted(n: NotifFormat.Note) {
        if (!Prefs.notifOn || !de.mib2mods.aafahrzeug.link.LinkManager.aaConnected) return   /* nur waehrend der Fahrt sammeln */
        synchronized(this) {
            val l = NotifFormat.add(notes, n) ?: return
            notes = l
            seq++
            dirty = true
        }
    }

    fun recent(): List<NotifFormat.Note> = notes

    /** Benachrichtigungszugriff erteilt? (Einstellungen-Eintrag enabled_notification_listeners) */
    fun accessGranted(c: Context): Boolean {
        val flat = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(c, NotifyListener::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /** Neue Verbindung zum Radio: alles einmal neu schreiben, alte Titelwahl verwerfen. */
    fun reset() {
        synchronized(this) { if (notes.isNotEmpty()) dirty = true }
        qWritten = false
        playSeen = false
    }

    fun tick(c: Context, f: RadioFiles, names: Set<String>? = null) {
        if (!accessGranted(c)) { status = "Benachrichtigungszugriff fehlt"; return }
        val parts = ArrayList<String>()
        if (Prefs.notifOn) {
            val text: String?
            synchronized(this) {
                text = if (dirty) NotifFormat.notifFile(seq, notes, System.currentTimeMillis()) else null
                dirty = false
            }
            if (text != null) try {
                f.write(NOTIF, text.toByteArray(Charsets.UTF_8))
            } catch (e: Exception) {
                synchronized(this) { dirty = true }
                AppLog.log("MFA-Nachricht: ${e.message}")
            }
            parts.add("${notes.size} Nachrichten")
        }
        if (Prefs.queueOn) {
            val ctl = controller(c)
            parts.add(queue(f, ctl))
            play(f, ctl, names)
        }
        status = parts.joinToString(", ").ifEmpty { "aus" }
    }

    private fun controller(c: Context): MediaController? = try {
        val m = c.getSystemService(MediaSessionManager::class.java)
        val list = m.getActiveSessions(ComponentName(c, NotifyListener::class.java))
        list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
    } catch (e: SecurityException) {
        null
    }

    private fun queue(f: RadioFiles, ctl: MediaController?): String {
        val q = ctl?.queue
        val tracks = q?.map { NotifFormat.Track(it.queueId, NotifFormat.clean(it.description.title, NotifFormat.MAX_TITLE), NotifFormat.clean(it.description.subtitle, 40)) } ?: emptyList()
        val app = ctl?.packageName?.substringAfterLast('.') ?: ""
        val active = ctl?.playbackState?.activeQueueItemId ?: -1L
        val body = NotifFormat.queueBody(app, active, tracks)
        if (body != qBody || !qWritten) {
            try {
                if (tracks.isEmpty() && ctl == null) f.remove(QUEUE)
                else f.write(QUEUE, NotifFormat.queueFile(++qSeq, body).toByteArray(Charsets.UTF_8))
                qBody = body
                qWritten = true
            } catch (e: Exception) {
                AppLog.log("MFA-Playlist: ${e.message}")
            }
        }
        return if (ctl == null) "keine Medien-App" else "Playlist ${tracks.size} Titel ($app)"
    }

    /** Titelwahl im Kombi (play.txt). Eine beim Verbindungsaufbau schon liegende Datei wird nur geloescht. */
    private fun play(f: RadioFiles, ctl: MediaController?, names: Set<String>?) {
        // names = Inhalt von ram/aaapp (LinkManager, 1 LIST/s): fehlt play.txt, gar nicht erst lesen
        if (names != null && PLAY.substringAfterLast('/') !in names) { playSeen = true; return }
        val txt = try { f.readText(PLAY) } catch (_: FileNotFoundException) { playSeen = true; return } catch (e: Exception) { return }
        val removed = try { f.remove(PLAY) } catch (e: Exception) { false }
        val first = !playSeen
        playSeen = true
        if (first || (!removed && txt == playLast)) { playLast = txt; return }
        playLast = txt
        val id = NotifFormat.parsePlay(txt) ?: return
        if (ctl == null) { AppLog.log("Kombi: Titelwahl $id, aber keine Medien-App"); return }
        ctl.transportControls.skipToQueueItem(id)
        AppLog.log("Kombi: Titelwahl Queue-ID $id an ${ctl.packageName}")
    }
}
