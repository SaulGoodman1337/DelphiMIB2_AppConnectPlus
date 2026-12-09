package de.mib2mods.aafahrzeug.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.flash.FlashService
import de.mib2mods.aafahrzeug.flash.FlashState
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.update.AppUpdater
import de.mib2mods.aafahrzeug.update.UpdateCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Rueckfrage zur automatischen Update-Pruefung (UpdateCheck.offer):
 * App-Update -> APK laden und Installer starten; SD-Image -> FlashService
 * (Upload ueber den Tunnel nach aaflash/, Aktivierung beim naechsten Radiostart).
 */
@Composable
fun UpdateDialog(onSd: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val o by UpdateCheck.offer.collectAsState()
    val st by LinkManager.state.collectAsState()
    var progress by remember { mutableIntStateOf(-1) }
    val off = o ?: return
    val r = off.release
    val size = String.format(Locale.GERMANY, "%.1f MB", r.size / 1048576.0)
    AlertDialog(
        onDismissRequest = { if (progress < 0) UpdateCheck.later(ctx) },
        title = { Text(when { off.downgrade -> "SD-Paket im gewählten Kanal"; off.sd -> "Neues SD-Image verfügbar"; else -> "App-Update verfügbar" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (off.sd) {
                    Text(if (off.downgrade) "Kanal ${r.channel} gewählt, auf der Karte steckt ein Paket des anderen Kanals.\nAuf der Karte: ${off.current}\nKanal ${r.channel}: ${r.tag} (${r.date}, $size)\n\nDieses Paket laden und aufs Radio übertragen?"
                         else "Auf der Karte: ${off.current}\nNeu: ${r.tag} (${r.date}, ${r.channel}, $size)\n\nJetzt laden und aufs Radio übertragen?")
                    Text(
                        if (st.tunnel) "Android Auto muss dabei über den Dongle laufen. Aktiviert wird beim nächsten Radiostart. Zurück geht es durch Einspielen eines älteren Pakets."
                        else "Die Verbindung zum Radio steht gerade nicht. Übertragen geht erst wieder mit Android Auto und aktivem Tunnel.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text("Installiert: ${off.current}\nNeu: ${r.version} (${r.date}, ${r.channel}, $size)\n\nJetzt aktualisieren?")
                    if (progress >= 0) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                }
                val log = off.changelog.ifBlank { r.changelog }
                if (log.isNotBlank()) {
                    Text("Änderungen", style = MaterialTheme.typography.titleSmall)
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                        Text(log, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = progress < 0 && (!off.sd || (st.tunnel && !FlashState.busy)), onClick = {
                if (off.sd) {
                    UpdateCheck.later(ctx)
                    AppLog.log("Update-Prüfung: SD ${r.tag} übertragen (Nutzer)")
                    UpdateCheck.markFlashed(r.tag)
                    FlashService.fromRelease(ctx, r.downloadUrl, r.name)
                    onSd()
                } else {
                    progress = 0
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { AppUpdater.install(ctx, r) { p -> progress = p } }
                        } catch (e: Exception) {
                            AppLog.log("App-Update: ${e.message}")
                        }
                        progress = -1
                        UpdateCheck.later(ctx)
                    }
                }
            }) { Text(if (off.sd) "Jetzt übertragen" else "Jetzt aktualisieren") }
        },
        dismissButton = {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                TextButton(enabled = progress < 0, onClick = { UpdateCheck.later(ctx) }) { Text("Später") }
                TextButton(enabled = progress < 0, onClick = { UpdateCheck.skip(ctx, off) }) { Text("Diese Version überspringen") }
            }
        },
    )
}
