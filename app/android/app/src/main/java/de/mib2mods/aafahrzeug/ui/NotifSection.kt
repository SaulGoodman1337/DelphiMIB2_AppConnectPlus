package de.mib2mods.aafahrzeug.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import android.content.Context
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
        MoreInfo("Neue Benachrichtigungen erscheinen während der Fahrt einige Sekunden auf der Audio-Seite der MFA und stehen im Telefonmenü des Kombis unter „Nachrichten“. " +
            "Welche Apps durchkommen, legst du unten fest (Standard: Messenger, SMS, Telefon). „Playlist“ zeigt die Warteschlange der spielenden Musik-App, OK am Lenkrad springt zum Titel. Braucht SD-Paket mit HMI-Komponente aanotif.")
        if (!granted) {
            FilledTonalButton(onClick = {
                c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Benachrichtigungszugriff erlauben") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Benachrichtigungen ans Radio", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(notif, { notif = it; Prefs.notifOn = it })
        }
        var all by remember { mutableStateOf(Prefs.notifAll) }
        var apps by remember { mutableStateOf(Prefs.notifApps) }
        var pick by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Alle Apps (sonst nur ausgewählte)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(all, { all = it; Prefs.notifAll = it })
        }
        if (!all) OutlinedButton(onClick = { pick = true }) { Text("Apps auswählen (${apps.size})") }
        if (pick) AppPicker(c, apps, onDone = { apps = it; Prefs.notifApps = it; pick = false }, onCancel = { pick = false })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Playlist ans Radio", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(queue, { queue = it; Prefs.queueOn = it })
        }
        val recent = MfaBridge.recent()
        if (recent.isNotEmpty()) Hint("Zuletzt: " + recent.take(3).joinToString(" · ") { it.app + ": " + it.title })
    }
}


/** F7: startbare Apps mit Haken; gewaehlte zuerst, dann alphabetisch. */
@Composable
private fun AppPicker(c: Context, start: Set<String>, onDone: (Set<String>) -> Unit, onCancel: () -> Unit) {
    val list = remember { launchable(c, start) }
    var sel by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Benachrichtigungen dieser Apps") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(list) { (pkg, label) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(pkg in sel, { on -> sel = if (on) sel + pkg else sel - pkg })
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(sel) }) { Text("Übernehmen") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Abbrechen") } },
    )
}

private fun launchable(c: Context, chosen: Set<String>): List<Pair<String, String>> {
    val pm = c.packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val found = try { pm.queryIntentActivities(i, 0) } catch (e: Exception) { emptyList() }
    val m = LinkedHashMap<String, String>()
    for (r in found) {
        val pkg = r.activityInfo?.packageName ?: continue
        if (pkg == c.packageName || pkg in m) continue
        m[pkg] = r.loadLabel(pm)?.toString() ?: pkg
    }
    for (p in chosen) if (p !in m) m[p] = "$p (nicht installiert)"
    return m.entries.map { it.key to it.value }.sortedWith(compareBy({ it.first !in chosen }, { it.second.lowercase() }))
}
