package echo.music.dsp.controller

import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import echo.music.dsp.AutomixDuckAudioProcessor
import echo.music.dsp.CustomEqualizerAudioProcessor
import echo.music.dsp.SpatialReverbAudioProcessor
import echo.music.dsp.StereoWidenerAudioProcessor
import echo.music.dsp.core.models.ParametricEQ
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@UnstableApi
data class PlayerDspProcessors(
    val equalizer: CustomEqualizerAudioProcessor = CustomEqualizerAudioProcessor(),
    val automixDuck: AutomixDuckAudioProcessor = AutomixDuckAudioProcessor(),
    val stereoWidener: StereoWidenerAudioProcessor = StereoWidenerAudioProcessor(),
    val spatialReverb: SpatialReverbAudioProcessor = SpatialReverbAudioProcessor(),
) {
    fun asList(): List<AudioProcessor> = listOf(equalizer, stereoWidener, spatialReverb, automixDuck)
}

@UnstableApi
data class DspState(
    val eqEnabled: Boolean = false,
    val limiterEnabled: Boolean = true,
    val stereoWidenerEnabled: Boolean = false,
    val stereoWidth: Float = 1.0f,
    val spatialReverbEnabled: Boolean = false,
    val reverbWetMix: Float = 0.22f,
    val reverbRoomSize: Float = 0.55f,
    val orbit8DEnabled: Boolean = false,
    val currentEq: ParametricEQ = ParametricEQ(),
    val sampleRateHz: Int = 48_000,
    val gainReductionDb: Float = 0f,
)

@UnstableApi
interface DspController {
    val state: StateFlow<DspState>
    fun getAudioProcessors(): List<AudioProcessor>
    fun createProcessors(): PlayerDspProcessors
    fun releaseProcessors()
    fun setEqEnabled(enabled: Boolean)
    fun setLimiterEnabled(enabled: Boolean)
    fun applyParametricEQ(eq: ParametricEQ)
    fun setStereoWidener(enabled: Boolean, width: Float)
    fun setSpatialReverb(enabled: Boolean, wetMix: Float, roomSize: Float, orbit8D: Boolean)
    fun setAutomixDuckGain(gain: Float, rampMs: Float = 45f)
}

@UnstableApi
class DspControllerImpl : DspController {
    private var processors: PlayerDspProcessors = PlayerDspProcessors()
    private val _state = MutableStateFlow(DspState())
    override val state: StateFlow<DspState> = _state.asStateFlow()

    override fun getAudioProcessors(): List<AudioProcessor> = processors.asList()

    override fun createProcessors(): PlayerDspProcessors {
        processors = PlayerDspProcessors()
        syncToProcessors()
        return processors
    }

    override fun releaseProcessors() {
        processors.equalizer.reset()
        processors.stereoWidener.reset()
        processors.spatialReverb.reset()
        processors.automixDuck.reset()
    }

    override fun setEqEnabled(enabled: Boolean) {
        processors.equalizer.setEnabled(enabled)
        _state.value = _state.value.copy(eqEnabled = enabled)
    }

    override fun setLimiterEnabled(enabled: Boolean) {
        processors.equalizer.setLimiterEnabled(enabled)
        _state.value = _state.value.copy(limiterEnabled = enabled)
    }

    override fun applyParametricEQ(eq: ParametricEQ) {
        processors.equalizer.applyParametricEQ(eq)
        _state.value = _state.value.copy(
            currentEq = eq,
            sampleRateHz = processors.equalizer.activeSampleRate,
            gainReductionDb = processors.equalizer.lastGainReductionDb(),
        )
    }

    override fun setStereoWidener(enabled: Boolean, width: Float) {
        processors.stereoWidener.enabled = enabled
        processors.stereoWidener.width = width.coerceIn(0f, 2f)
        _state.value = _state.value.copy(stereoWidenerEnabled = enabled, stereoWidth = width.coerceIn(0f, 2f))
    }

    override fun setSpatialReverb(enabled: Boolean, wetMix: Float, roomSize: Float, orbit8D: Boolean) {
        processors.spatialReverb.enabled = enabled
        processors.spatialReverb.wetMix = wetMix.coerceIn(0f, 0.75f)
        processors.spatialReverb.roomSize = roomSize.coerceIn(0f, 1f)
        processors.spatialReverb.orbit8DEnabled = orbit8D
        _state.value = _state.value.copy(
            spatialReverbEnabled = enabled,
            reverbWetMix = wetMix.coerceIn(0f, 0.75f),
            reverbRoomSize = roomSize.coerceIn(0f, 1f),
            orbit8DEnabled = orbit8D,
        )
    }

    override fun setAutomixDuckGain(gain: Float, rampMs: Float) {
        processors.automixDuck.setDuckGain(gain, rampMs)
    }

    private fun syncToProcessors() {
        val s = _state.value
        processors.equalizer.setEnabled(s.eqEnabled)
        processors.equalizer.setLimiterEnabled(s.limiterEnabled)
        processors.equalizer.applyParametricEQ(s.currentEq)
        processors.stereoWidener.enabled = s.stereoWidenerEnabled
        processors.stereoWidener.width = s.stereoWidth
        processors.spatialReverb.enabled = s.spatialReverbEnabled
        processors.spatialReverb.wetMix = s.reverbWetMix
        processors.spatialReverb.roomSize = s.reverbRoomSize
        processors.spatialReverb.orbit8DEnabled = s.orbit8DEnabled
    }
}
