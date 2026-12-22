@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.aether.audio.player.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.aether.audio.player.playback.PlaybackManager
import com.aether.audio.player.playback.StudioRack
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ParametricBand(
    val frequency: Double = 1000.0,
    val gain: Double = 0.0,
    val q: Double = 1.4,
)

data class StudioRackSettings(
    val enabled: Boolean = false,
    val highPassHz: Double = 0.0,
    val lowPassHz: Double = 0.0,
    val parametric: List<ParametricBand> = defaultParametricBands(),
    val outputTrimDb: Double = 0.0,
    val delayMs: Double = 0.0,
    val invertLeft: Boolean = false,
    val invertRight: Boolean = false,
)

data class StudioSettings(
    val enabled: Boolean = false,
    val bands: List<Double> = List(10) { 0.0 },
    val preamp: Double = 0.0,
    val bass: Double = 0.0,
    val treble: Double = 0.0,
    val stereoWidth: Double = 100.0,
    val autoHeadroom: Boolean = true,
    val peakProtection: Boolean = true,
    val balance: Double = 0.0,
    val mono: Boolean = false,
    val rack: StudioRackSettings = StudioRackSettings(),
)

data class StudioUiState(
    val settings: StudioSettings = StudioSettings(),
)

fun defaultParametricBands(): List<ParametricBand> =
    listOf(120.0, 1000.0, 8000.0).map { ParametricBand(frequency = it) }

/**
 * Native Studio state and persistence. The values are deliberately bounded at
 * the same limits as the DSP/rack engine, so a slider can never create invalid
 * coefficients or an unbounded delay buffer.
 */
@OptIn(UnstableApi::class)
class StudioController(context: Context, private val manager: PlaybackManager) {
    private val prefs = context.getSharedPreferences("aether_native_studio", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val _state = MutableStateFlow(StudioUiState(settings = loadSettings()))
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    init {
        applyToPlayer()
    }

    fun update(transform: (StudioSettings) -> StudioSettings) {
        val next = sanitize(transform(_state.value.settings))
        _state.value = _state.value.copy(settings = next)
        prefs.edit().putString("settings", gson.toJson(next)).apply()
        applyToPlayer()
    }

    fun reset() {
        update { StudioSettings() }
    }

    private fun applyToPlayer() {
        val settings = _state.value.settings
        val rack = settings.rack
        val nativeRack = StudioRack(
            rack.enabled,
            rack.highPassHz,
            rack.lowPassHz,
            arrayOf(
                doubleArrayOf(rack.parametric[0].frequency, rack.parametric[0].gain, rack.parametric[0].q),
                doubleArrayOf(rack.parametric[1].frequency, rack.parametric[1].gain, rack.parametric[1].q),
                doubleArrayOf(rack.parametric[2].frequency, rack.parametric[2].gain, rack.parametric[2].q),
            ),
            rack.outputTrimDb,
            rack.delayMs,
            rack.invertLeft,
            rack.invertRight,
        )
        manager.applyEQ(
            settings.enabled,
            settings.bands.toDoubleArray(),
            settings.preamp,
            settings.bass,
            settings.treble,
            settings.stereoWidth,
            settings.autoHeadroom,
            settings.peakProtection,
            settings.balance,
            settings.mono,
            nativeRack,
        )
    }

    private fun loadSettings(): StudioSettings {
        val raw = prefs.getString("settings", null) ?: return StudioSettings()
        return runCatching {
            val parsed: StudioSettings? = gson.fromJson(raw, StudioSettings::class.java)
            parsed?.let(::sanitize) ?: StudioSettings()
        }.getOrDefault(StudioSettings())
    }

    private fun sanitize(settings: StudioSettings): StudioSettings {
        val bands = List(10) { index ->
            bounded(settings.bands.getOrElse(index) { 0.0 }, -12.0, 12.0, 0.0)
        }
        val rack = settings.rack
        val parametric = List(3) { index ->
            val band = rack.parametric.getOrElse(index) { defaultParametricBands()[index] }
            ParametricBand(
                frequency = bounded(band.frequency, 20.0, 20000.0, defaultParametricBands()[index].frequency),
                gain = bounded(band.gain, -12.0, 12.0, 0.0),
                q = bounded(band.q, 0.2, 12.0, 1.4),
            )
        }
        return settings.copy(
            bands = bands,
            preamp = bounded(settings.preamp, -12.0, 12.0, 0.0),
            bass = bounded(settings.bass, 0.0, 100.0, 0.0),
            treble = bounded(settings.treble, 0.0, 100.0, 0.0),
            stereoWidth = bounded(settings.stereoWidth, 0.0, 200.0, 100.0),
            balance = bounded(settings.balance, -1.0, 1.0, 0.0),
            rack = rack.copy(
                highPassHz = if (rack.highPassHz == 0.0) 0.0 else bounded(rack.highPassHz, 20.0, 1000.0, 0.0),
                lowPassHz = if (rack.lowPassHz == 0.0) 0.0 else bounded(rack.lowPassHz, 1000.0, 20000.0, 0.0),
                parametric = parametric,
                outputTrimDb = bounded(rack.outputTrimDb, -24.0, 0.0, 0.0),
                delayMs = bounded(rack.delayMs, 0.0, 100.0, 0.0),
            ),
        )
    }

    private fun bounded(value: Double, min: Double, max: Double, fallback: Double): Double =
        if (value.isFinite()) value.coerceIn(min, max) else fallback
}
