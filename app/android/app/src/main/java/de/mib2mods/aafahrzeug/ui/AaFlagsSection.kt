package de.mib2mods.aafahrzeug.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.tools.PhenotypeFlags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Werkzeuge > "Android-Auto-Flags (Root)": Widget-/Kachel-Flags von Android Auto
 * setzen. Nichts geschieht ohne Knopfdruck und Bestaetigung; vor jeder Aenderung
 * wird phenotype.db gesichert. Die Flag-Namen stehen nirgends dokumentiert: erst
 * "Flags suchen" (nur lesen), dann die gewuenschten Namen in die Liste.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AaFlagsSection() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(PhenotypeFlags.listText) }
    var terms by remember { mutableStateOf("widget, earth, weather") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<List<de.mib2mods.aafahrzeug.tools.FlagEntry>?>(null) }

    fun run(what: String, f: () -> String) {
        if (busy) return
        busy = true; msg = "$what ..."
        scope.launch {
            msg = try { withContext(Dispatchers.IO) { f() } } catch (e: Exception) { "$what: ${e.message}" }
            busy = false
        }
    }

    var nav by remember { mutableStateOf(de.mib2mods.aafahrzeug.navkarte.NavCardProvider.enabled) }
    Section("Android-Auto-Flags (Root)", Icons.Rounded.Tune, subtitle = "Widget-Flags in der phenotype.db der Play-Dienste", collapsible = true, startOpen = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Navi-Vorschlagskarte mit Fahrzeugwerten (LSPosed-Modul, Scope Android Auto; Werte = Kompaktansicht des Dashboards; wirkt nach AA-Neustart)", Modifier.weight(1f), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            Switch(nav, { nav = it; de.mib2mods.aafahrzeug.navkarte.NavCardProvider.enabled = it })
        }
        Hint("Braucht Root (su). Ändert nur, wenn du unten bestätigst; vorher wird phenotype.db gesichert. Zeilen: Name oder Name=Wert (Standard true), # = Kommentar.")
        OutlinedTextField(terms, { terms = it }, Modifier.fillMaxWidth(), label = { Text("Suchbegriffe (Komma)") }, singleLine = true)
        OutlinedButton(onClick = {
            run("Suche") { PhenotypeFlags.search(c, terms.split(',')) }
        }, enabled = !busy) { Text("Flags suchen (nur lesen)") }
        OutlinedTextField(list, { list = it; PhenotypeFlags.listText = it }, Modifier.fillMaxWidth(), label = { Text("Flags setzen") }, minLines = 3)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val e = PhenotypeFlags.parse(list)
                if (e.isEmpty()) msg = "Keine gültigen Flags in der Liste." else confirm = e
            }, enabled = !busy) { Text("Anwenden") }
            OutlinedButton(onClick = { run("Zurücksetzen") { PhenotypeFlags.reset(c) } }, enabled = !busy) { Text("Zurücksetzen") }
            OutlinedButton(onClick = { run("Sicherung zurückspielen") { PhenotypeFlags.restoreBackup(c) } }, enabled = !busy) { Text("Sicherung zurück") }
        }
        msg?.let { Text(it, style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp)) }
    }

    confirm?.let { e ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Flags per Root setzen?") },
            text = { Column { Text("Schreibt in die phenotype.db der Play-Dienste (Sicherung vorher), beendet GMS und Android Auto kurz:\n" + e.joinToString("\n") { "${it.name} = ${it.value}" }) } },
            confirmButton = { TextButton(onClick = { confirm = null; run("Setzen") { PhenotypeFlags.apply(c, e) } }) { Text("Setzen") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } },
        )
    }
}
