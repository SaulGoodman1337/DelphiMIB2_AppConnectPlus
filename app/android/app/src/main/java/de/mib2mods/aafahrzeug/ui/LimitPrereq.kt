package de.mib2mods.aafahrzeug.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.mib2mods.aafahrzeug.core.Prefs

/**
 * Voraussetzungen fuer das automatische Tempolimit (ab 1.0.52, Daniel 10.12. 09:22: "Pruefung einbauen und wenn noetig
 * anzeigen mit direkt Button zu dem richtigen Setting im Android-Menue").
 *
 * LimitAuto startet LimitService, sobald Android Auto verbunden ist, meist mit der App im Hintergrund. Dafuer noetig:
 *  1. Standort (genau) erteilt: sonst kein GPS, LimitService.start bricht ab.
 *  2. Standort "Immer erlauben" (ACCESS_BACKGROUND_LOCATION, ab Android 10): ein aus dem Hintergrund gestarteter
 *     Vordergrunddienst bekommt sonst keinen Standort (Android 14: startForeground Typ location wirft SecurityException,
 *     LimitService weicht auf dataSync aus und bekommt kein GPS).
 *  3. Akku-Optimierung aus: Ausnahme der Startsperre fuer Vordergrunddienste aus dem Hintergrund (ab Android 12).
 *  4. Benachrichtigungen (ab Android 13): der Dienst laeuft auch ohne, aber seine Benachrichtigung (und die
 *     Flash-/Update-Hinweise) waeren unsichtbar.
 * Knoepfe fuehren direkt zur Stelle: Laufzeit-Dialog fuer Standort/Benachrichtigungen; "Immer erlauben" ueber die
 * Laufzeit-Anfrage, die Android ab 11 direkt als Standort-Seite der App oeffnet (Rueckfall App-Details);
 * Akku ueber ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS (Ja/Nein-Dialog fuer diese App).
 */
object LimitPrereq {
    enum class Need(val text: String, val button: String) {
        LOCATION("Standort ist nicht erlaubt: ohne GPS kein Tempolimit.", "Standort erlauben"),
        BACKGROUND("Standort steht nicht auf „Immer erlauben“: im Hintergrund bekommt der Dienst kein GPS.", "Immer erlauben"),
        BATTERY("Akku-Optimierung ist an: Android verbietet den Start, solange die App nicht offen ist.", "Akku-Optimierung aus"),
        NOTIFY("Benachrichtigungen sind aus: der Dienst läuft, aber man sieht ihn nicht.", "Benachrichtigungen an"),
    }

    fun missing(c: Context): List<Need> {
        val out = ArrayList<Need>()
        fun granted(p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!fine) out += Need.LOCATION
        if (Build.VERSION.SDK_INT >= 29 && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) out += Need.BACKGROUND
        val pm = c.getSystemService(PowerManager::class.java)
        if (pm?.isIgnoringBatteryOptimizations(c.packageName) != true) out += Need.BATTERY
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) out += Need.NOTIFY
        return out
    }

    fun appDetails(c: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName))

    fun start(c: Context, i: Intent) {
        try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
            try { c.startActivity(appDetails(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }
    }
}

/**
 * Hinweis "Tempolimit kann nicht automatisch starten" mit je einem Knopf pro fehlender Voraussetzung.
 * Wird bei jedem Zurueckkehren in die App neu geprueft (ON_RESUME) und verschwindet, wenn alles erfuellt ist
 * oder der Tempolimit-Schalter aus ist.
 */
@Composable
fun LimitPrereqBanner(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) rev++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val after: (Boolean) -> Unit = { rev++ }
    val askFine = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), after)
    val askBg = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        rev++
        // Android kann die Anfrage still ablehnen (schon zweimal abgelehnt): dann die App-Seite oeffnen
        if (!ok) LimitPrereq.start(ctx, LimitPrereq.appDetails(ctx))
    }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        rev++
        if (!ok && Build.VERSION.SDK_INT >= 26) LimitPrereq.start(ctx,
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    }
    val miss = remember(rev, Prefs.limitOn) { if (Prefs.limitOn) LimitPrereq.missing(ctx) else emptyList() }
    if (miss.isEmpty()) return
    Section("Tempolimit kann nicht automatisch starten", Icons.Rounded.Warning, modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (n in miss) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(n.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                FilledTonalButton(onClick = {
                    when (n) {
                        LimitPrereq.Need.LOCATION -> askFine.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        // erst "genau", dann "immer": Android verlangt die Reihenfolge
                        LimitPrereq.Need.BACKGROUND -> if (LimitPrereq.Need.LOCATION in miss) askFine.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                            else if (Build.VERSION.SDK_INT >= 29) askBg.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        LimitPrereq.Need.BATTERY -> {
                            @android.annotation.SuppressLint("BatteryLife")
                            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
                            LimitPrereq.start(ctx, i)
                        }
                        LimitPrereq.Need.NOTIFY -> if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) { Text(n.button) }
            }
            Hint("Der Hinweis verschwindet, sobald alles passt. Tempolimit-Schalter aus = kein Hinweis.")
        }
    }
}
