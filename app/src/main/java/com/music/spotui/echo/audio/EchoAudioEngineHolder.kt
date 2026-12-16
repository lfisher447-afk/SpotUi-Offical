package com.music.spotui.echo.audio

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import echo.music.dsp.controller.DspControllerImpl
import echo.music.dsp.data.EQProfileRepository
import echo.music.usbaudio.UsbDacManager

/**
 * Process-scoped holder for Echo Music's Audio DSP controller, EQ profile repository,
 * and USB DAC manager so both ExoPlayer's audio processor chain and the Audio Lab / Axion EQ
 * Compose screens manipulate the exact same live PCM processors.
 */
@OptIn(UnstableApi::class)
object EchoAudioEngineHolder {
    val dspController: DspControllerImpl = DspControllerImpl()

    @Volatile private var eqRepo: EQProfileRepository? = null
    @Volatile private var usbDacManager: UsbDacManager? = null

    fun eqRepository(context: Context): EQProfileRepository =
        eqRepo ?: synchronized(this) {
            eqRepo ?: EQProfileRepository(context.applicationContext).also { repo ->
                eqRepo = repo
                repo.getActiveProfile()?.let { dspController.applyParametricEQ(it.eq) }
            }
        }

    fun usbDac(context: Context): UsbDacManager =
        usbDacManager ?: synchronized(this) {
            usbDacManager ?: UsbDacManager(context.applicationContext).also { mgr ->
                mgr.register()
                usbDacManager = mgr
            }
        }
}
