package echo.music.usbaudio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import echo.music.usbaudio.model.DacCapabilities
import echo.music.usbaudio.model.DacFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class DacDeviceState {
    data object Disconnected : DacDeviceState()
    data class PermissionRequired(val device: UsbDevice, val name: String) : DacDeviceState()
    data class Connected(
        val deviceName: String,
        val capabilities: DacCapabilities,
        val activeFormat: DacFormat,
        val isBitPerfect: Boolean,
    ) : DacDeviceState()
    data class Error(val message: String) : DacDeviceState()
}

/**
 * Manages USB-C / OTG Audio Class DAC discovery, Android AudioDeviceInfo telemetry,
 * USB permission negotiation, and bit-perfect output state reporting.
 */
class UsbDacManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _state = MutableStateFlow<DacDeviceState>(DacDeviceState.Disconnected)
    val state: StateFlow<DacDeviceState> = _state.asStateFlow()

    val volumeController = VolumeController()

    @Volatile var bitPerfectPreferred: Boolean = true
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            @Suppress("DEPRECATION")
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            when (action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    if (device != null && UsbDeviceDetector.isUsbAudioDevice(device)) {
                        handleDeviceAttached(device)
                    } else {
                        scanExistingDevices()
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    _state.value = DacDeviceState.Disconnected
                    scanExistingDevices()
                }
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted && device != null) {
                        connectDevice(device)
                    } else {
                        _state.value = DacDeviceState.Error("USB audio permission was declined")
                    }
                }
            }
        }
    }

    fun register() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
        scanExistingDevices()
    }

    fun unregister() {
        if (!registered) return
        runCatching { appContext.unregisterReceiver(receiver) }
        registered = false
    }

    fun scanExistingDevices() {
        val usbDevice = usbManager?.deviceList?.values?.firstOrNull { UsbDeviceDetector.isUsbAudioDevice(it) }
        if (usbDevice != null) {
            handleDeviceAttached(usbDevice)
            return
        }
        // Also inspect Android AudioManager for USB-C DAC headsets/dongles exposed via system AudioTrack
        val audioUsb = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        if (audioUsb != null) {
            val rates = audioUsb.sampleRates.toList().ifEmpty { listOf(44_100, 48_000, 96_000, 192_000) }
            val name = audioUsb.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
            val caps = DacCapabilities(
                deviceName = name,
                vendorId = 0,
                productId = audioUsb.id,
                supportedSampleRates = rates.sorted(),
                supportedBitDepths = listOf(16, 24, 32),
            )
            _state.value = DacDeviceState.Connected(
                deviceName = name,
                capabilities = caps,
                activeFormat = DacFormat(sampleRateHz = rates.maxOrNull() ?: 48_000, bitDepth = 24),
                isBitPerfect = bitPerfectPreferred,
            )
        } else {
            _state.value = DacDeviceState.Disconnected
        }
    }

    fun requestPermission(device: UsbDevice) {
        val mgr = usbManager ?: return
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getBroadcast(appContext, 0, Intent(ACTION_USB_PERMISSION).setPackage(appContext.packageName), flags)
        mgr.requestPermission(device, pi)
    }

    private fun handleDeviceAttached(device: UsbDevice) {
        val name = device.productName?.takeIf { it.isNotBlank() } ?: "USB DAC (${device.vendorId}:${device.productId})"
        val mgr = usbManager
        if (mgr != null && !mgr.hasPermission(device)) {
            _state.value = DacDeviceState.PermissionRequired(device, name)
        } else {
            connectDevice(device)
        }
    }

    private fun connectDevice(device: UsbDevice) {
        val name = device.productName?.takeIf { it.isNotBlank() } ?: "USB DAC"
        val caps = DacCapabilities(
            deviceName = name,
            vendorId = device.vendorId,
            productId = device.productId,
        )
        _state.value = DacDeviceState.Connected(
            deviceName = name,
            capabilities = caps,
            activeFormat = DacFormat(sampleRateHz = 96_000, bitDepth = 24),
            isBitPerfect = bitPerfectPreferred,
        )
    }

    companion object {
        private const val ACTION_USB_PERMISSION = "echo.music.usbaudio.USB_PERMISSION"
    }
}
