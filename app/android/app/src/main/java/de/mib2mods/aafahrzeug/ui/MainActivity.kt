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

/**
 * Handy-App: vier Bereiche unten (Start, Pakete, Dashboard, Werkzeuge).
 * Fragt beim ersten Start die noetigen Berechtigungen ab: Benachrichtigungen
 * (Flash-Fortschritt), Standort (Tempolimit, GPS-Tempo), Bluetooth (OBD).
 */
class MainActivity : ComponentActivity() {
    private val tabs = listOf<Pair<String, ImageVector>>(
        "Start" to Icons.Rounded.DirectionsCar,
        "Pakete" to Icons.Rounded.SystemUpdate,
        "Dashboard" to Icons.Rounded.Dashboard,
        "Werkzeuge" to Icons.Rounded.Build,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        askPermissions()
        de.mib2mods.aafahrzeug.vze.VzeAutoService.start(this, "App geöffnet")
        val startTab = intent.getIntExtra("tab", 0)
        setContent {
            AppTheme(dynamic = Prefs.sp.getBoolean("dynamic_color", false)) {
                var tab by rememberSaveable { mutableIntStateOf(startTab) }
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                            tabs.forEachIndexed { i, (label, icon) ->
                                NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, label) }, label = { Text(label) })
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
                            when (t) {
                                0 -> HomeTab(onOpenPackages = { tab = 1 })
                                1 -> PackagesTab()
                                2 -> DashboardTab()
                                else -> ToolsTab()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun askPermissions() {
        val want = ArrayList<String>()
        fun need(p: String) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) want += p
        }
        need(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) need(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 31) need(Manifest.permission.BLUETOOTH_CONNECT)
        if (want.isNotEmpty()) requestPermissions(want.toTypedArray(), 1)
    }
}
