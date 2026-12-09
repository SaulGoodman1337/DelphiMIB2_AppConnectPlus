package de.mib2mods.aafahrzeug.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * true = alle Section-Karten darunter starten aufgeklappt. Die Tools-Seiten mit nur einem
 * Bereich setzen das, damit man nach dem Tippen auf die Zeile nicht nochmal aufklappen muss.
 */
val LocalSectionsOpen = staticCompositionLocalOf { false }

/** Karte mit Titelzeile, optional einklappbar. */
@Composable
fun Section(
    title: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    collapsible: Boolean = false,
    startOpen: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val forceOpen = LocalSectionsOpen.current
    var open by rememberSaveable(title) { mutableStateOf(startOpen || !collapsible || forceOpen) }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier.fillMaxWidth().then(if (collapsible) Modifier.clickable { open = !open } else Modifier).padding(18.dp, 16.dp, 18.dp, if (open) 6.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (collapsible) Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(open, enter = expandVertically(), exit = shrinkVertically()) {
            Column(Modifier.padding(18.dp, 4.dp, 18.dp, 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/** Statuspunkt; pulsiert, solange [busy]. */
@Composable
fun StatusDot(on: Boolean, busy: Boolean = false, dotSize: Int = 10) {
    val color by animateColorAsState(if (on) Ok else if (busy) Amber else Warn.copy(alpha = 0.8f), label = "dot")
    val t = rememberInfiniteTransition(label = "pulse")
    val pulse by t.animateFloat(1f, 2.4f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Canvas(Modifier.size((dotSize * 2.4f).dp)) {
        val r = dotSize.dp.toPx() / 2
        if (busy || on) drawCircle(color.copy(alpha = (0.35f * (2.4f - pulse) / 1.4f).coerceIn(0f, 1f)), r * pulse)
        drawCircle(color, r)
    }
}

/** Kleines animiertes Ringinstrument fuer Wertekacheln. */
@Composable
fun MiniGauge(label: String, value: Double?, text: String, unit: String, min: Double, max: Double, warn: Double?, modifier: Modifier = Modifier) {
    val frac by animateFloatAsState(
        if (value == null) 0f else ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f),
        animationSpec = tween(700, easing = FastOutSlowInEasing), label = "g",
    )
    val isWarn = warn != null && value != null && value >= warn
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Card(modifier, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(96.dp)) {
                val sw = 9.dp.toPx()
                val tl = Offset(sw / 2, sw / 2)
                val sz = Size(size.width - sw, size.height - sw)
                drawArc(track, 135f, 270f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
                if (frac > 0.003f) drawArc(
                    Brush.sweepGradient(if (isWarn) listOf(Amber, Warn, Amber) else listOf(Cyan, Violet, Cyan)),
                    135f, 270f * frac, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (isWarn) Warn else MaterialTheme.colorScheme.onSurface)
                Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Zeile Schluessel/Wert. */
@Composable
fun KeyValue(k: String, v: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(v, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Hint(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)

/**
 * Lange Erklärung hinter "Wie funktioniert das?": hält die Bereiche kurz, der Text bleibt erreichbar.
 */
@Composable
fun MoreInfo(text: String, label: String = "Wie funktioniert das?") {
    var open by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { open = !open }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp)) {
            Text(if (open) "Erklärung ausblenden" else label, style = MaterialTheme.typography.labelLarge)
        }
        AnimatedVisibility(open, enter = expandVertically(), exit = shrinkVertically()) { Hint(text) }
    }
}

/**
 * Kopfkarte eines Tabs wie bei Sound und Fahrzeug: Statuspunkt, Titel, Zustandstext,
 * optional Knopf rechts (z. B. neu prüfen) und weiterer Inhalt darunter.
 */
@Composable
fun TabHero(
    title: String,
    on: Boolean,
    busy: Boolean,
    text: String,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Cyan.copy(alpha = 0.18f), Violet.copy(alpha = 0.20f)))).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(on, busy = busy)
                    Spacer(Modifier.width(10.dp))
                    Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    action?.invoke()
                }
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                content()
            }
        }
    }
}
