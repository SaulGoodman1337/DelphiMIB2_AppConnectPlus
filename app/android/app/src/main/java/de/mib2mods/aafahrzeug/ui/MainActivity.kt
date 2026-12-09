package de.mib2mods.aafahrzeug.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.SegmentedButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.update.UpdateCheck

/**
 * Handy-App: fuenf Bereiche unten (Start, Auto = Radio/Sound/Fahrzeug, Cockpit, Pakete, Tools).
 * Fragt beim ersten Start die noetigen Berechtigungen ab: Benachrichtigungen
 * (Flash-Fortschritt), Standort (Tempolimit, GPS-Tempo), Bluetooth (OBD).
 */
class MainActivity : ComponentActivity() {
    /**
     * Untere Leiste (Neuordnung 09.12., Thread Werkzeuge): fuenf Bereiche. Tab-Nummern bleiben fest
     * (Benachrichtigungen oeffnen "tab"=1 = Pakete). 4 = Auto (frueher Sound) mit Umschalter oben,
     * 5 = frueher eigener Tab Fahrzeug, oeffnet jetzt Auto mit der Seite Fahrzeug.
     */
    private val tabs = listOf<Triple<Int, String, ImageVector>>(
        Triple(0, "Start", Icons.Rounded.DirectionsCar),
        Triple(4, "Auto", Icons.Rounded.Tune),
        Triple(2, "Cockpit", Icons.Rounded.Dashboard),
        Triple(1, "Pakete", Icons.Rounded.SystemUpdate),
        Triple(3, "Tools", Icons.Rounded.Build),
    )

    /** Seiten im Tab Auto (VW-Bedienung ueber die HMI-Erweiterung): Radio (aaradio v4), Sound (aasound), Fahrzeug (aasetup). */
    private val autoPages = listOf<Pair<String, @androidx.compose.runtime.Composable () -> Unit>>(
        "Radio" to { RadioTab() },
        "Sound" to { SoundTab() },
        "Fahrzeug" to { SetupTab() },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        askPermissions()
        de.mib2mods.aafahrzeug.vze.VzeAutoService.start(this, "App geöffnet")
        val startExtra = intent.getIntExtra("tab", 0)
        val startTab = if (startExtra == 5) 4 else startExtra
        // Auto oeffnet die zuletzt benutzte Seite (Prefs "auto_page"), tab=5 immer Fahrzeug.
        val startAuto = if (startExtra == 5) autoPages.indexOfFirst { it.first == "Fahrzeug" }.coerceAtLeast(0)
            else Prefs.sp.getInt("auto_page", 0).coerceIn(0, autoPages.size - 1)
        // Update-Pruefung beim App-Start (nur Kaltstart, nicht bei Drehen o. ae.)
        if (savedInstanceState == null) UpdateCheck.checkApp()
        setContent {
            AppTheme(dynamic = Prefs.sp.getBoolean("dynamic_color", false)) {
                var tab by rememberSaveable { mutableIntStateOf(startTab) }
                var auto by rememberSaveable { mutableIntStateOf(startAuto) }
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                            tabs.forEach { (i, label, icon) ->
                                NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, label) }, label = { Text(label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) })
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        UpdateDialog(onSd = { tab = 1 })
                        AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
                            when (t) {
                                0 -> HomeTab(onOpenPackages = { tab = 1 })
                                1 -> PackagesTab()
                                2 -> DashboardTab()
                                4 -> AutoTab(autoPages, auto) { auto = it; Prefs.sp.edit().putInt("auto_page", it).apply() }
                                else -> ToolsTab()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        UpdateCheck.foreground = true
    }

    override fun onStop() {
        UpdateCheck.foreground = false
        super.onStop()
    }

    private fun askPermissions() {
        val want = ArrayList<String>()
        fun need(p: String) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) want += p
        }
        need(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) need(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 33) need(Manifest.permission.NEARBY_WIFI_DEVICES)   // WlanAuto: Local-Only-Hotspot
        if (Build.VERSION.SDK_INT >= 31) need(Manifest.permission.BLUETOOTH_CONNECT)
        if (want.isNotEmpty()) requestPermissions(want.toTypedArray(), 1)
    }
}

/**
 * Tab Auto: Umschalter oben (Radio | Sound | Fahrzeug), darunter die gewaehlte Seite. Nur die
 * sichtbare Seite ist aufgebaut, also fragt auch nur sie das Radio ab (acquire/release je Seite).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@androidx.compose.runtime.Composable
fun AutoTab(pages: List<Pair<String, @androidx.compose.runtime.Composable () -> Unit>>, sel: Int, onSel: (Int) -> Unit) {
    val i = sel.coerceIn(0, pages.size - 1)
    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        androidx.compose.material3.SingleChoiceSegmentedButtonRow(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
        ) {
            pages.forEachIndexed { n, (label, _) ->
                SegmentedButton(
                    selected = n == i, onClick = { onSel(n) },
                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(n, pages.size),
                    label = { Text(label, maxLines = 1) },
                )
            }
        }
        Box(Modifier.weight(1f)) {
            AnimatedContent(i, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "auto") { n -> pages[n].second() }
        }
    }
}
