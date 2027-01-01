package dev.cambraia.openherdr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cambraia.openherdr.data.Shortcut
import dev.cambraia.openherdr.voice.ModelSetup
import dev.cambraia.openherdr.voice.ModelState

data class SettingsInfo(
    val keyFingerprint: String?,
    val keyProtection: String?,
    val version: String,
)

/** Settings tab: device key, the density of the workspaces list, shortcut buttons, voice dictation and what the app does (and does not) do. */
@Composable
fun SettingsTab(
    info: SettingsInfo,
    compact: Boolean,
    shortcuts: List<Shortcut>,
    model: ModelState,
    bottomInset: Dp,
    onDeviceKey: () -> Unit,
    onCompact: (Boolean) -> Unit,
    onShortcuts: () -> Unit,
    onDownloadModel: () -> Unit,
    onCancelDownload: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomInset),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { ScreenHeader("Settings", inset = 8.dp) }

        item { SectionLabel("Security") }
        item {
            LinkPanel(Glyphs.Key, "Device key", onDeviceKey) {
                Text(
                    info.keyFingerprint ?: "Creating…",
                    fontFamily = Mono, fontSize = 12.sp, color = Graphite.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                info.keyProtection?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Graphite.faint) }
            }
        }

        item { SectionLabel("Display") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.toggleable(compact, role = Role.Switch, onValueChange = onCompact).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Leading(Glyphs.DensitySmall)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("Compact list", style = MaterialTheme.typography.titleMedium)
                        Text("Lower cards and names, so that more workspaces fit.", style = MaterialTheme.typography.bodySmall, color = Graphite.muted)
                    }
                    Switch(checked = compact, onCheckedChange = null)
                }
            }
        }

        item { SectionLabel("Terminal") }
        item {
            LinkPanel(Glyphs.Keyboard, "Shortcut buttons", onShortcuts) {
                Text(
                    shortcuts.joinToString("  ") { it.label }.ifEmpty { "None" },
                    style = MaterialTheme.typography.bodySmall, color = Graphite.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        item { SectionLabel("Voice") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                    Leading(Glyphs.Mic)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Dictation", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Dot(if (model == ModelState.Installed) Graphite.good else Graphite.faint, 5.dp)
                            Text(
                                model.label(),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (model == ModelState.Installed) Graphite.good else Graphite.muted,
                            )
                        }
                        Text(
                            "NVIDIA Parakeet TDT 0.6B v3 runs on this phone. Speak in Portuguese, English or 23 other European languages; audio never leaves the device.",
                            style = MaterialTheme.typography.bodySmall, color = Graphite.muted, modifier = Modifier.padding(top = 4.dp),
                        )
                        ModelProgress(model, onDownloadModel, onCancelDownload)
                    }
                }
            }
        }

        item { SectionLabel("About") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("OpenHerdr ${info.version}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "No accounts, no telemetry, no cloud. Talks only to your servers over SSH, and to GitHub when you download the speech model.",
                        style = MaterialTheme.typography.bodySmall, color = Graphite.muted,
                    )
                    Text(
                        "Apache-2.0. Unbounded and Geist fonts (OFL), sherpa-onnx (Apache-2.0), Backdrop (Apache-2.0), Parakeet model (CC-BY-4.0, NVIDIA). Not affiliated with herdr.",
                        style = MaterialTheme.typography.bodySmall, color = Graphite.faint,
                    )
                }
            }
        }
    }
}

/** A setting that opens its own screen, with its present value under the title. */
@Composable
private fun LinkPanel(icon: ImageVector, title: String, onClick: () -> Unit, value: @Composable () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Leading(icon)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                value()
            }
            Icon(Glyphs.Chevron, contentDescription = null, tint = Graphite.faint)
        }
    }
}

@Composable
private fun Leading(icon: ImageVector) {
    androidx.compose.material3.Surface(color = Graphite.high, shape = MaterialTheme.shapes.medium, modifier = Modifier.size(44.dp)) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Graphite.text, modifier = Modifier.size(22.dp))
        }
    }
}

private fun ModelState.label(): String = when (this) {
    is ModelState.Missing -> "Not set up"
    is ModelState.Downloading -> "Downloading"
    is ModelState.Unpacking -> "Installing"
    ModelState.Installed -> "Ready"
}

/** How far the setup is, for Settings and for someone who taps the microphone meanwhile. */
internal fun ModelState.progressText(): String = when (this) {
    is ModelState.Missing -> error.orEmpty()
    is ModelState.Downloading -> "${waiting ?: "Downloading the speech model"}, ${ModelSetup.megabytes(bytes)} of ${ModelSetup.totalMegabytes} MB"
    is ModelState.Unpacking -> "Installing the speech model, ${(fraction * 100).toInt()}%"
    ModelState.Installed -> "The speech model is ready"
}

/** What is left to do before dictation works: one button, then progress. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModelProgress(model: ModelState, onDownload: () -> Unit, onCancel: () -> Unit) {
    val small = MaterialTheme.typography.bodySmall
    val gap = Modifier.padding(top = 10.dp)
    when (model) {
        ModelState.Installed -> Unit
        is ModelState.Missing -> {
            model.error?.let { Text(it, style = small, color = Graphite.needsYou, modifier = gap) }
            Button(onClick = onDownload, shapes = ButtonDefaults.shapes(), modifier = gap) {
                Text(if (model.error == null) "Download speech model" else "Try again")
            }
            Text("${ModelSetup.totalMegabytes} MB from GitHub, once.", style = small, color = Graphite.faint, modifier = Modifier.padding(top = 4.dp))
        }
        is ModelState.Downloading -> {
            LinearProgressIndicator(progress = { model.bytes / 1_000_000f / ModelSetup.totalMegabytes }, modifier = gap.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(model.progressText(), style = small, color = Graphite.muted, modifier = Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
            Text("It goes on if you leave the app.", style = small, color = Graphite.faint)
        }
        is ModelState.Unpacking -> {
            LinearProgressIndicator(progress = { model.fraction }, modifier = gap.fillMaxWidth())
            Text("${model.progressText()}. This can take a few minutes.", style = small, color = Graphite.muted, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
