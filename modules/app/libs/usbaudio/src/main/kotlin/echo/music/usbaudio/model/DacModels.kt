package echo.music.usbaudio.model

enum class VolumeMode {
    HARDWARE_UAC,
    SOFTWARE,
    FIXED_BIT_PERFECT,
}

data class DacFormat(
    val sampleRateHz: Int = 48_000,
    val bitDepth: Int = 24,
    val channelCount: Int = 2,
) {
    val label: String get() = "${sampleRateHz / 1000.0} kHz / ${bitDepth}-bit"
}

data class DacCapabilities(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val supportedSampleRates: List<Int> = listOf(44_100, 48_000, 88_200, 96_000, 192_000),
    val supportedBitDepths: List<Int> = listOf(16, 24, 32),
    val maxChannels: Int = 2,
    val supportsHardwareVolume: Boolean = true,
)
