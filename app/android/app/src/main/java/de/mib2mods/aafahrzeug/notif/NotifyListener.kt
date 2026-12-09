package de.mib2mods.aafahrzeug.notif

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import de.mib2mods.aafahrzeug.core.AppLog

/**
 * Benachrichtigungszugriff (Android-Einstellungen > Apps > Spezieller App-Zugriff >
 * Zugriff auf Benachrichtigungen > AppConnect+). Zwei Aufgaben:
 *  - neue Benachrichtigungen an [MfaBridge] (Wunsch 1, MFA-Popup und Liste "Nachrichten");
 *  - der Zugriff erlaubt MediaSessionManager.getActiveSessions() fuer die Playlist (Wunsch 2).
 * Gelesen wird nur, gesendet wird nur, solange Android Auto und die Verbindung zum Radio stehen.
 */
class NotifyListener : NotificationListenerService() {
    override fun onListenerConnected() {
        connected = true
        AppLog.log("Benachrichtigungszugriff aktiv")
    }

    override fun onListenerDisconnected() {
        connected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val s = sbn ?: return
        try {
            val n = s.notification ?: return
            val x = n.extras
            val media = x?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
            val title = NotifFormat.clean(x?.getCharSequence(Notification.EXTRA_TITLE), NotifFormat.MAX_TITLE)
            val text = NotifFormat.clean(lastMessage(x) ?: x?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x?.getCharSequence(Notification.EXTRA_TEXT), NotifFormat.MAX_TEXT)
            val ongoing = (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE)) != 0
            val summary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0
            if (!NotifFormat.wanted(s.packageName, n.category, ongoing, summary, media, title, text)) return
            if (!NotifFormat.allowed(s.packageName, de.mib2mods.aafahrzeug.core.Prefs.notifAll, de.mib2mods.aafahrzeug.core.Prefs.notifApps)) return
            MfaBridge.posted(NotifFormat.Note(s.key, appLabel(s.packageName), title, text, System.currentTimeMillis()))
        } catch (e: Exception) {
            AppLog.log("Benachrichtigung: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    /** MessagingStyle: Text der letzten Nachricht (EXTRA_TEXT ist dort oft nur "2 neue Nachrichten"). */
    private fun lastMessage(x: android.os.Bundle?): CharSequence? {
        val arr = x?.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
        val last = arr.lastOrNull() as? android.os.Bundle ?: return null
        return last.getCharSequence("text")
    }

    private fun appLabel(pkg: String): String = try {
        val pm = packageManager
        NotifFormat.clean(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)), 24)
    } catch (e: Exception) {
        pkg.substringAfterLast('.')
    }

    companion object {
        @Volatile var connected = false
    }
}
