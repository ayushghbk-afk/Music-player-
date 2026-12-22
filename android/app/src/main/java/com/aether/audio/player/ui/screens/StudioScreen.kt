package com.aether.audio.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aether.audio.player.player.ParametricBand
import com.aether.audio.player.player.PlayerUiState
import com.aether.audio.player.player.StudioRackSettings
import com.aether.audio.player.player.StudioSettings
import java.util.Locale

private val eqFrequencies = listOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)

/** Native Studio controls. Every callback updates StudioController and the ExoPlayer DSP. */
@Composable
fun StudioScreen(
    settings: StudioSettings,
    playerState: PlayerUiState,
    onUpdate: ((StudioSettings) -> StudioSettings) -> Unit,
    onReset: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Native Studio", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Real-time processing in the Android audio pipeline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onReset) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reset Studio")
                    }
                }
            }
        }

        item {
            Card {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Studio processing", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.enabled) "EQ and rack are active" else "Bypassed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = { enabled -> onUpdate { current -> current.copy(enabled = enabled) } },
                    )
                }
            }
        }

        item { SectionTitle("10-band equalizer") }
        itemsIndexed(settings.bands, key = { index, _ -> index }) { index, gain ->
            StudioSlider(
                label = "${eqFrequencies[index].toInt()} Hz",
                value = gain,
                min = -12.0,
                max = 12.0,
                unit = "dB",
                onValueChange = { value ->
                    onUpdate { current ->
                        val bands = current.bands.toMutableList()
                        bands[index] = value
                        current.copy(bands = bands)
                    }
                },
            )
        }

        item { SectionTitle("Tone and stereo") }
        item {
            StudioSlider(
                label = "Preamp", value = settings.preamp, min = -12.0, max = 12.0, unit = "dB",
                onValueChange = { value -> onUpdate { current -> current.copy(preamp = value) } },
            )
        }
        item {
            StudioSlider(
                label = "Bass boost", value = settings.bass, min = 0.0, max = 100.0, unit = "%",
                onValueChange = { value -> onUpdate { current -> current.copy(bass = value) } },
            )
        }
        item {
            StudioSlider(
                label = "Treble boost", value = settings.treble, min = 0.0, max = 100.0, unit = "%",
                onValueChange = { value -> onUpdate { current -> current.copy(treble = value) } },
            )
        }
        item {
            StudioSlider(
                label = "Stereo width", value = settings.stereoWidth, min = 0.0, max = 200.0, unit = "%",
                onValueChange = { value -> onUpdate { current -> current.copy(stereoWidth = value) } },
            )
        }
        item {
            StudioSlider(
                label = "Balance (left / right)", value = settings.balance, min = -1.0, max = 1.0, unit = "",
                decimals = 2,
                onValueChange = { value -> onUpdate { current -> current.copy(balance = value) } },
            )
        }
        item {
            SettingSwitch(
                title = "Mono", subtitle = "Collapse the stereo side signal",
                checked = settings.mono,
                onCheckedChange = { value -> onUpdate { current -> current.copy(mono = value) } },
            )
        }
        item {
            SettingSwitch(
                title = "Automatic headroom", subtitle = "Reduce gain when boosted filters approach clipping",
                checked = settings.autoHeadroom,
                onCheckedChange = { value -> onUpdate { current -> current.copy(autoHeadroom = value) } },
            )
        }
        item {
            SettingSwitch(
                title = "Peak protection", subtitle = "Soft-limit native PCM peaks",
                checked = settings.peakProtection,
                onCheckedChange = { value -> onUpdate { current -> current.copy(peakProtection = value) } },
            )
        }

        item { SectionTitle("System rack") }
        item {
            Card {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Rack filters", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.rack.enabled) "High/low pass and three parametric bands" else "Rack bypassed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.rack.enabled,
                        onCheckedChange = { value -> onUpdate { current -> current.copy(rack = current.rack.copy(enabled = value)) } },
                    )
                }
            }
        }
        item {
            StudioSlider(
                label = "High-pass filter", value = settings.rack.highPassHz,
                min = 0.0, max = 1000.0, unit = "Hz", decimals = 0,
                onValueChange = { value -> onUpdate { current -> current.copy(rack = current.rack.copy(highPassHz = value)) } },
            )
        }
        item {
            StudioSlider(
                label = "Low-pass filter", value = settings.rack.lowPassHz,
                min = 0.0, max = 20000.0, unit = "Hz", decimals = 0,
                onValueChange = { value -> onUpdate { current -> current.copy(rack = current.rack.copy(lowPassHz = value)) } },
            )
        }
        itemsIndexed(settings.rack.parametric, key = { index, _ -> index }) { index, band ->
            Card {
                Column(Modifier.padding(12.dp)) {
                    Text("Parametric band ${index + 1}", style = MaterialTheme.typography.titleSmall)
                    StudioSlider(
                        label = "Frequency", value = band.frequency, min = 20.0, max = 20000.0,
                        unit = "Hz", decimals = 0,
                        onValueChange = { value -> updateParametric(settings, onUpdate, index) { band -> band.copy(frequency = value) } },
                    )
                    StudioSlider(
                        label = "Gain", value = band.gain, min = -12.0, max = 12.0, unit = "dB",
                        onValueChange = { value -> updateParametric(settings, onUpdate, index) { band -> band.copy(gain = value) } },
                    )
                    StudioSlider(
                        label = "Q", value = band.q, min = 0.2, max = 12.0, unit = "",
                        decimals = 2,
                        onValueChange = { value -> updateParametric(settings, onUpdate, index) { band -> band.copy(q = value) } },
                    )
                }
            }
        }
        item {
            StudioSlider(
                label = "Output trim", value = settings.rack.outputTrimDb,
                min = -24.0, max = 0.0, unit = "dB",
                onValueChange = { value -> onUpdate { current -> current.copy(rack = current.rack.copy(outputTrimDb = value)) } },
            )
        }
        item {
            StudioSlider(
                label = "Stereo delay", value = settings.rack.delayMs,
                min = 0.0, max = 100.0, unit = "ms", decimals = 1,
                onValueChange = { value -> onUpdate { current -> current.copy(rack = current.rack.copy(delayMs = value)) } },
            )
        }
        item {
            Row(modifier = Modifier.fillMaxWidth()) {
                SettingSwitch(
                    title = "Invert left", subtitle = "Rack polarity",
                    checked = settings.rack.invertLeft,
                    onCheckedChange = { value -> onUpdate { current -> current.copy(rack = current.rack.copy(invertLeft = value)) } },
                    modifier = Modifier.weight(1f),
                )
                SettingSwitch(
                    title = "Invert right", subtitle = "Rack polarity",
                    checked = settings.rack.invertRight,
                    onCheckedChange = { value -> onUpdate { current -> current.copy(rack = current.rack.copy(invertRight = value)) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item { SectionTitle("Live output meters") }
        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        if (playerState.isPlaying) "Measured from native PCM" else "Play a track to measure output",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    MeterRow("Left", playerState.leftMeterDb)
                    MeterRow("Right", playerState.rightMeterDb)
                    MeterRow("Peak", playerState.peakMeterDb)
                    if (playerState.clipping) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Clipping detected — lower preamp or enable protection",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        item {
            Text(
                "Meters are estimates from processed PCM, not a true-peak or loudness certification.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun updateParametric(
    settings: StudioSettings,
    onUpdate: ((StudioSettings) -> StudioSettings) -> Unit,
    index: Int,
    transform: (ParametricBand) -> ParametricBand,
) {
    onUpdate { current ->
        val bands = current.rack.parametric.toMutableList()
        bands[index] = transform(bands[index])
        current.copy(rack = current.rack.copy(parametric = bands))
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StudioSlider(
    label: String,
    value: Double,
    min: Double,
    max: Double,
    unit: String,
    decimals: Int = 1,
    onValueChange: (Double) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            val number = String.format(Locale.US, "%.${decimals}f", value)
            val valueText = if (unit == "Hz" && value == 0.0) "Off" else "$number${if (unit.isBlank()) "" else " $unit"}"
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.toFloat().coerceIn(min.toFloat(), max.toFloat()),
            onValueChange = { onValueChange(it.toDouble()) },
            valueRange = min.toFloat()..max.toFloat(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MeterRow(label: String, value: Float) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(String.format(Locale.US, "%.1f dBFS", value), style = MaterialTheme.typography.bodyMedium)
    }
}
