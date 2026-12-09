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
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.update.UpdateCheck

/**
 * Handy-App: sechs Bereiche unten (Start, Sound, Fahrzeug, Pakete, Dashboard, Werkzeuge).
 * Fragt beim ersten Start die noetigen Berechtigungen ab: Benachrichtigungen
 * (Flash-Fortschritt), Standort (Tempolimit, GPS-Tempo), Bluetooth (OBD).
 */
class MainActivity : ComponentActivity() {
    /** Tab-Nummern bleiben fest (Benachrichtigungen oeffnen "tab"=1 = Pakete); Sound ist Nr. 4, steht aber an 2. Stelle; Fahrzeug (VW-Einstellungen) ist Nr. 5 an 3. Stelle. */
    private val tabs = listOf<Triple<Int, String, ImageVector>>(
        Triple(0, "Start", Icons.Rounded.DirectionsCar),
        Triple(4, "Sound", Icons.Rounded.GraphicEq),
        Triple(5, "Fahrzeug", Icons.Rounded.Tune),
        Triple(1, "Pakete", Icons.Rounded.SystemUpdate),
        Triple(2, "Cockpit", Icons.Rounded.Dashboard),
        Triple(3, "Tools", Icons.Rounded.Build),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        askPermissions()
        de.mib2mods.aafahrzeug.vze.VzeAutoService.start(this, "App geöffnet")
        val startTab = intent.getIntExtra("tab", 0)
        // Update-Pruefung beim App-Start (nur Kaltstart, nicht bei Drehen o. ae.)
        if (savedInstanceState == null) UpdateCheck.checkApp()
        setContent {
            AppTheme(dynamic = Prefs.sp.getBoolean("dynamic_color", false)) {
                var tab by rememberSaveable { mutableIntStateOf(startTab) }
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
                                4 -> SoundTab()
                                5 -> SetupTab()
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
