package echo.music.usbaudio

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import echo.music.usbaudio.model.VolumeMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.pow

object UsbDeviceDetector {
    fun isAudioClassDevice(deviceClass: Int): Boolean =
        deviceClass == UsbConstants.USB_CLASS_AUDIO

    fun isUsbAudioDevice(device: UsbDevice): Boolean {
        if (isAudioClassDevice(device.deviceClass)) return true
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO) return true
        }
        return false
    }
}

class VolumeController {
    @Volatile var mode: VolumeMode = VolumeMode.FIXED_BIT_PERFECT
    @Volatile var sliderPosition: Float = 1.0f
        private set

    fun calculateDbForSlider(slider: Float): Float {
        val clamped = slider.coerceIn(0f, 1f)
        if (clamped <= 0.0001f) return -60f
        return (20f * log10(clamped)).coerceIn(-60f, 0f)
    }

    fun dbToUacMillibel(db: Float): Short =
        (db.coerceIn(-60f, 0f) * 256f).toInt().coerceIn(Short.MIN_VALUE.toInt(), 0).toShort()

    fun setVolume(slider: Float) {
        sliderPosition = slider.coerceIn(0f, 1f)
    }

    fun getEffectiveSoftwareMultiplier(): Float = when (mode) {
        VolumeMode.FIXED_BIT_PERFECT -> 1.0f
        VolumeMode.HARDWARE_UAC -> 1.0f
        VolumeMode.SOFTWARE -> {
            val db = calculateDbForSlider(sliderPosition)
            if (db <= -59.5f) 0f else 10.0.pow(db / 20.0).toFloat().coerceIn(0f, 1f)
        }
    }
}

object BitPerfectPcm {
    fun outputBits(supportedBitDepths: List<Int>, requestedBits: Int): Int {
        if (supportedBitDepths.isEmpty()) return 16
        return supportedBitDepths.filter { it >= requestedBits }.minOrNull()
            ?: supportedBitDepths.maxOrNull()
            ?: 16
    }

    fun bytesPerSample(bitDepth: Int): Int = when (bitDepth) {
        16 -> 2
        24 -> 3
        32 -> 4
        else -> 2
    }

    /**
     * Converts interleaved little-endian PCM16 input into packed 16-bit, 24-bit, or 32-bit PCM
     * with zero resampling for bit-perfect USB DAC transport.
     */
    fun convertPcm16ToDepth(input: ByteBuffer, targetBitDepth: Int, gain: Float = 1f): ByteArray {
        val dup = input.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val sampleCount = dup.remaining() / 2
        val outBps = bytesPerSample(targetBitDepth)
        val out = ByteArray(sampleCount * outBps)
        var offset = 0
        val applyGain = kotlin.math.abs(gain - 1f) > 0.001f
        for (i in 0 until sampleCount) {
            val raw = dup.short.toInt()
            val sample16 = if (applyGain) (raw * gain).toInt().coerceIn(-32768, 32767) else raw
            when (targetBitDepth) {
                16 -> {
                    out[offset] = (sample16 and 0xFF).toByte()
                    out[offset + 1] = ((sample16 shr 8) and 0xFF).toByte()
                }
                24 -> {
                    val s24 = sample16 shl 8
                    out[offset] = (s24 and 0xFF).toByte()
                    out[offset + 1] = ((s24 shr 8) and 0xFF).toByte()
                    out[offset + 2] = ((s24 shr 16) and 0xFF).toByte()
                }
                32 -> {
                    val s32 = sample16 shl 16
                    out[offset] = (s32 and 0xFF).toByte()
                    out[offset + 1] = ((s32 shr 8) and 0xFF).toByte()
                    out[offset + 2] = ((s32 shr 16) and 0xFF).toByte()
                    out[offset + 3] = ((s32 shr 24) and 0xFF).toByte()
                }
            }
            offset += outBps
        }
        return out
    }
}
