package de.mib2mods.aafahrzeug.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.notif.MfaBridge
import kotlinx.coroutines.delay

/** Wunsch 1 + 2: Handy-Benachrichtigungen und Playlist in der MFA (Radio: HMI-Komponente aanotif). */
@Composable
fun NotifSection() {
    val c = LocalContext.current
    var granted by remember { mutableStateOf(MfaBridge.accessGranted(c)) }
    var notif by remember { mutableStateOf(Prefs.notifOn) }
    var queue by remember { mutableStateOf(Prefs.queueOn) }
    var status by remember { mutableStateOf(MfaBridge.status) }
    LaunchedEffect(Unit) {
        while (true) {
            granted = MfaBridge.accessGranted(c)
            status = MfaBridge.status
            delay(2000)
        }
    }
    Section("Nachrichten und Playlist in der MFA", Icons.Rounded.Notifications,
        subtitle = if (granted) status else "Benachrichtigungszugriff fehlt", collapsible = true, startOpen = !granted) {
        Hint("Neue Benachrichtigungen erscheinen während der Fahrt einige Sekunden auf der Audio-Seite der MFA und stehen im Telefonmenü des Kombis unter „Nachrichten“. " +
            "„Playlist“ zeigt die Warteschlange der spielenden Musik-App, OK am Lenkrad springt zum Titel. Braucht SD-Paket mit HMI-Komponente aanotif.")
        if (!granted) {
            FilledTonalButton(onClick = {
                c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Benachrichtigungszugriff erlauben") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Benachrichtigungen ans Radio", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(notif, { notif = it; Prefs.notifOn = it })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Playlist ans Radio", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(queue, { queue = it; Prefs.queueOn = it })
        }
        val recent = MfaBridge.recent()
        if (recent.isNotEmpty()) Hint("Zuletzt: " + recent.take(3).joinToString(" · ") { it.app + ": " + it.title })
    }
}
