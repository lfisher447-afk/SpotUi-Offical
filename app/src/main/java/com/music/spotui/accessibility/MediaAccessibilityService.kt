@file:Suppress("TooManyFunctions", "LongMethod", "MagicNumber")

package com.music.spotui.accessibility

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.music.spotui.MainActivity
import com.music.spotui.audio.AudioEffectController
import com.music.spotui.audio.EqPresetCatalog
import com.music.spotui.audio.SpatialWideningAudioProcessor
import com.music.spotui.data.bridge.MicBridgeController
import com.music.spotui.data.preferences.FLOATER_OVERLAY_PREFS_NAME
import com.music.spotui.data.preferences.ProAudioPreferences
import com.music.spotui.data.preferences.Spatial8dMotionMode
import com.music.spotui.data.preferences.SpatialProfile
import com.music.spotui.data.preferences.dspSettingsUpdates
import com.music.spotui.data.preferences.floaterSettingsUpdates
import com.music.spotui.data.preferences.getBassBoostStrength
import com.music.spotui.data.preferences.getEqBass
import com.music.spotui.data.preferences.getEqBrilliance
import com.music.spotui.data.preferences.getEqHighMid
import com.music.spotui.data.preferences.getEqLowMid
import com.music.spotui.data.preferences.getEqPreampDb
import com.music.spotui.data.preferences.getEqPreset
import com.music.spotui.data.preferences.getEqSubBass
import com.music.spotui.data.preferences.getEqTreble
import com.music.spotui.data.preferences.getEqVocal
import com.music.spotui.data.preferences.getFloaterAutoHideMs
import com.music.spotui.data.preferences.getFloaterHapticStrength
import com.music.spotui.data.preferences.getSpatial8dIntensity
import com.music.spotui.data.preferences.getSpatialElevationDepth
import com.music.spotui.data.preferences.getSpatialProfile
import com.music.spotui.data.preferences.getSpatialRoomDelayMs
import com.music.spotui.data.preferences.getSpatialStrength
import com.music.spotui.data.preferences.isAudioNormalizerEnabled
import com.music.spotui.data.preferences.isEqEnabled
import com.music.spotui.translator.GameVoiceTranslatorEngine
import com.music.spotui.translator.TranslationEnginePreferences
import com.music.spotui.translator.TranslatorModelManager
import com.music.spotui.data.preferences.isEqSpatialEnabled
import com.music.spotui.data.preferences.isFloaterEqAnd3dEnabled
import com.music.spotui.data.preferences.isFloaterHapticsEnabled
import com.music.spotui.data.preferences.isFloaterStartExpanded
import com.music.spotui.data.preferences.isHeadphoneCrossfeedEnabled
import com.music.spotui.data.preferences.isLimiterEnabled
import com.music.spotui.data.preferences.isSkipSilenceEnabled
import com.music.spotui.data.preferences.isSpatial8dEnabled
import com.music.spotui.data.preferences.isSpatialCorrelationGuardEnabled
import com.music.spotui.data.preferences.resetFloaterGeometry
import com.music.spotui.data.preferences.setAudioNormalizerEnabled
import com.music.spotui.data.preferences.setBassBoostStrength
import com.music.spotui.data.preferences.setEqBass
import com.music.spotui.data.preferences.setEqBrilliance
import com.music.spotui.data.preferences.setEqEnabled
import com.music.spotui.data.preferences.setEqHighMid
import com.music.spotui.data.preferences.setEqLowMid
import com.music.spotui.data.preferences.setEqPreampDb
import com.music.spotui.data.preferences.setEqPreset
import com.music.spotui.data.preferences.setEqSpatialEnabled
import com.music.spotui.data.preferences.setEqSubBass
import com.music.spotui.data.preferences.setEqTreble
import com.music.spotui.data.preferences.setEqVocal
import com.music.spotui.data.preferences.setFloaterAutoHideMs
import com.music.spotui.data.preferences.setFloaterHapticsEnabled
import com.music.spotui.data.preferences.setHeadphoneCrossfeedEnabled
import com.music.spotui.data.preferences.setLimiterEnabled
import com.music.spotui.data.preferences.setPlaybackPitchPref
import com.music.spotui.data.preferences.setPlaybackSpeedPref
import com.music.spotui.data.preferences.setSkipSilenceEnabled
import com.music.spotui.data.preferences.setSpatial8dEnabled
import com.music.spotui.data.preferences.setSpatial8dIntensity
import com.music.spotui.data.preferences.setSpatialCorrelationGuardEnabled
import com.music.spotui.data.preferences.setSpatialElevationDepth
import com.music.spotui.data.preferences.setSpatialProfile
import com.music.spotui.data.preferences.setSpatialRoomDelayMs
import com.music.spotui.data.preferences.setSpatialStrength
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.notification.PlaybackService
import com.music.spotui.ui.theme.SpotuiTheme
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.DevConsoleManager.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Material 3 Expressive Floating Audio Studio Console + Conditional In-Game Live Translation Bubble.
 *
 * Uses `TYPE_ACCESSIBILITY_OVERLAY` with `canRetrieveWindowContent="false"` and `isAccessibilityTool="true"`
 * so SpotUI controls (including In-App Volume, 7-band EQ, 3D Spatial, Queue, Pro Tools, corner-drag resizing,
 * and Game-only Auto-Detect -> English Translation) float cleanly over apps & games without `SYSTEM_ALERT_WINDOW`.
 */
class MediaAccessibilityService : AccessibilityService(), FloaterCallbacks {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlayScope: CoroutineScope? = null

    private var windowManager: WindowManager? = null
    private val prefs: SharedPreferences by lazy(LazyThreadSafetyMode.NONE) {
        applicationContext.getSharedPreferences(FLOATER_OVERLAY_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val uiStateFlow = MutableStateFlow(FloaterUiModel())

    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleLifecycleOwner: OverlayLifecycleOwner? = null

    private var currentOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var isDrawerExpanded: Boolean = false
    private var activeTab: FloaterTab = FloaterTab.PLAYER
    private var isSidebarCompact: Boolean = false
    private var lastUnmutedVolumePct: Int = 100

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var accessibilityButtonCallback: AccessibilityButtonController.AccessibilityButtonCallback? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoDismissRunnable = Runnable {
        DevConsoleManager.log(LogLevel.INFO, TAG, "Floater auto-dismissed after idle timeout")
        hideOverlay()
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refreshUiState()
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refreshUiState()
        override fun onPlaybackStateChanged(playbackState: Int) = refreshUiState()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        currentOrientation = resources.configuration.orientation
        AudioEffectController.refreshOutputRoute(applicationContext)
        GameTranslatorEngine.hydratePreferences(applicationContext)
        inspectCurrentWindowsForGame()

        activeTab = FloaterTab.entries.firstOrNull {
            it.key == prefs.getString(KEY_ACTIVE_TAB, FloaterTab.PLAYER.key)
        } ?: FloaterTab.PLAYER
        val translateUnlocked = GameTranslatorEngine.isGameActiveFlow.value ||
            GameTranslatorEngine.alwaysUnlockTranslatorFlow.value
        if (activeTab == FloaterTab.TRANSLATE && !translateUnlocked) {
            activeTab = FloaterTab.PLAYER
        }
        isSidebarCompact = prefs.getBoolean(KEY_SIDEBAR_COMPACT, false)

        registerAccessibilityButton()
        ensureMediaControllerConnected()
        observeGameBubbleVisibility()

        DevConsoleManager.log(
            LogLevel.INFO,
            TAG,
            "MediaAccessibilityService connected (Material 3 Expressive Floater + Game Translation ready)",
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            GameTranslatorEngine.updateForegroundPackage(
                context = applicationContext,
                rawPackage = event.packageName,
                rawClassName = event.className,
            )
            val translateUnlocked = GameTranslatorEngine.isGameActiveFlow.value ||
                GameTranslatorEngine.alwaysUnlockTranslatorFlow.value
            if (!translateUnlocked && activeTab == FloaterTab.TRANSLATE) {
                activeTab = FloaterTab.PLAYER
                val v = overlayView
                val p = overlayParams
                if (v != null && p != null) {
                    updateWindowFocusableMode(p)
                    runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
                }
            }
            refreshUiState()
        }
    }

    private fun inspectCurrentWindowsForGame() {
        val candidates = mutableListOf<Pair<String?, String?>>()
        runCatching {
            windows?.forEach { info ->
                val pkg = info.root?.packageName?.toString()
                if (!pkg.isNullOrBlank()) candidates.add(pkg to null)
            }
        }
        runCatching {
            val activePkg = rootInActiveWindow?.packageName?.toString()
            if (!activePkg.isNullOrBlank()) candidates.add(0, activePkg to null)
        }
        if (candidates.isNotEmpty()) {
            GameTranslatorEngine.inspectActiveWindows(applicationContext, candidates)
        }
    }

    override fun onInterrupt() {
        hideOverlay()
        hideTranslationBubble()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        currentOrientation = newConfig.orientation
        val wm = windowManager ?: (getSystemService(Context.WINDOW_SERVICE) as? WindowManager).also {
            windowManager = it
        }
        val bounds = safeWindowBounds()

        // Re-clamp floating game translation bubble even when main overlay is hidden
        val bView = bubbleView
        val bParams = bubbleParams
        if (bView != null && bParams != null) {
            val bubbleW = dpToPx(GameTranslatorEngine.bubbleWidthDpFlow.value.roundToInt().coerceIn(160, 420))
            val minBX = bounds.left + dpToPx(4)
            val maxBX = (bounds.right - bubbleW - dpToPx(6)).coerceAtLeast(minBX)
            val minBY = bounds.top + dpToPx(6)
            val maxBY = (bounds.bottom - dpToPx(88)).coerceAtLeast(minBY)
            bParams.x = bParams.x.coerceIn(minBX, maxBX)
            bParams.y = bParams.y.coerceIn(minBY, maxBY)
            runCatching { if (bView.isAttachedToWindow) wm?.updateViewLayout(bView, bParams) }
        }

        val view = overlayView ?: return
        val params = overlayParams ?: return
        applyOrientationPlacement(params, newConfig.orientation, isDrawerExpanded)
        updateWindowFocusableMode(params)
        runCatching {
            if (view.isAttachedToWindow) wm?.updateViewLayout(view, params)
        }
        refreshUiState()
    }

    override fun onDestroy() {
        cancelAutoDismissTimer()
        unregisterAccessibilityButton()
        hideOverlay()
        hideTranslationBubble()
        GameTranslatorEngine.destroy()
        releaseMediaController()
        serviceScope.cancel()
        windowManager = null
        DevConsoleManager.log(LogLevel.INFO, TAG, "MediaAccessibilityService destroyed cleanly")
        super.onDestroy()
    }

    private fun observeGameBubbleVisibility() {
        serviceScope.launch {
            combine(
                GameTranslatorEngine.isGameActiveFlow,
                GameTranslatorEngine.alwaysUnlockTranslatorFlow,
                GameTranslatorEngine.bubbleEnabledFlow,
                GameTranslatorEngine.isListeningFlow,
                GameVoiceTranslatorEngine.captionState,
            ) { isGame, alwaysUnlocked, bubbleOn, listening, caption ->
                val unlocked = isGame || alwaysUnlocked || caption.captureActive
                val showBubble = (isGame || caption.captureActive || (alwaysUnlocked && listening)) && bubbleOn
                Triple(unlocked, showBubble, caption.captureActive)
            }
                .collectLatest { (unlocked, shouldShowBubble, _) ->
                    if (!unlocked && activeTab == FloaterTab.TRANSLATE) {
                        activeTab = FloaterTab.PLAYER
                        val v = overlayView
                        val p = overlayParams
                        if (v != null && p != null) {
                            updateWindowFocusableMode(p)
                            runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
                        }
                    }
                    if (shouldShowBubble) {
                        showTranslationBubble()
                        updateTranslationBubbleTouchMode()
                    } else {
                        hideTranslationBubble()
                    }
                    refreshUiState()
                }
        }
        serviceScope.launch {
            TranslationEnginePreferences.state.collectLatest {
                updateTranslationBubbleTouchMode()
                refreshUiState()
            }
        }
    }

    private fun registerAccessibilityButton() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val controller = runCatching { accessibilityButtonController }.getOrNull() ?: return
        val callback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController) {
                serviceScope.launch { toggleOverlay() }
            }

            override fun onAvailabilityChanged(
                controller: AccessibilityButtonController,
                available: Boolean,
            ) {
                DevConsoleManager.log(LogLevel.INFO, TAG, "Accessibility button available=$available")
            }
        }
        accessibilityButtonCallback = callback
        runCatching { controller.registerAccessibilityButtonCallback(callback) }
    }

    private fun unregisterAccessibilityButton() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val callback = accessibilityButtonCallback ?: return
        accessibilityButtonCallback = null
        runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(callback) }
    }

    private fun toggleOverlay() {
        if (overlayView != null) hideOverlay() else showOverlay()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOverlay() {
        if (overlayView != null) return
        val wm = windowManager ?: (getSystemService(Context.WINDOW_SERVICE) as? WindowManager).also {
            windowManager = it
        } ?: return

        GameTranslatorEngine.refreshMicPermission(applicationContext)
        GameTranslatorEngine.refreshTranslatorReadiness(applicationContext)
        MicBridgeController.refreshStatus(applicationContext, includeLogs = false)
        inspectCurrentWindowsForGame()
        isDrawerExpanded = isFloaterEqAnd3dEnabled(this) && isFloaterStartExpanded(this)
        val translateUnlocked = GameTranslatorEngine.isGameActiveFlow.value ||
            GameTranslatorEngine.alwaysUnlockTranslatorFlow.value
        if (activeTab == FloaterTab.TRANSLATE && !translateUnlocked) {
            activeTab = FloaterTab.PLAYER
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        applyOrientationPlacement(params, currentOrientation, isDrawerExpanded)
        updateWindowFocusableMode(params)

        val owner = OverlayLifecycleOwner()
        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                SpotuiTheme(darkTheme = true, dynamicColor = true) {
                    val model by uiStateFlow.collectAsStateWithLifecycle()
                    val bubble by GameTranslatorEngine.bubbleStateFlow.collectAsStateWithLifecycle()
                    val history by GameTranslatorEngine.historyFlow.collectAsStateWithLifecycle()
                    val hasMic by GameTranslatorEngine.hasMicPermissionFlow.collectAsStateWithLifecycle()
                    val listening by GameTranslatorEngine.isListeningFlow.collectAsStateWithLifecycle()
                    val srcLang by GameTranslatorEngine.sourceLangFlow.collectAsStateWithLifecycle()
                    val bubbleOn by GameTranslatorEngine.bubbleEnabledFlow.collectAsStateWithLifecycle()
                    val bubbleW by GameTranslatorEngine.bubbleWidthDpFlow.collectAsStateWithLifecycle()
                    val bubbleSp by GameTranslatorEngine.bubbleTextSizeSpFlow.collectAsStateWithLifecycle()
                    val bubbleAlpha by GameTranslatorEngine.bubbleOpacityFlow.collectAsStateWithLifecycle()

                    FloaterExpressiveConsole(
                        state = model,
                        translationBubble = bubble,
                        translationHistory = history,
                        hasMicPermission = hasMic,
                        isListening = listening,
                        translateSourceLang = srcLang,
                        bubbleEnabled = bubbleOn,
                        bubbleWidthDp = bubbleW,
                        bubbleTextSizeSp = bubbleSp,
                        bubbleOpacity = bubbleAlpha,
                        callbacks = this@MediaAccessibilityService,
                    )
                }
            }
        }

        val container = OverlayTouchContainer(this) {
            hideOverlay()
        }.apply {
            addView(composeView)
        }
        owner.attachTo(container)
        owner.onAttach()

        val attached = runCatching {
            wm.addView(container, params)
            true
        }.getOrElse { err ->
            DevConsoleManager.log(LogLevel.ERROR, TAG, "Failed attaching Floater ComposeView: ${err.message}", err)
            owner.onDetach()
            false
        }
        if (!attached) return

        overlayView = container
        overlayParams = params
        overlayLifecycleOwner = owner

        startOverlayObservers()
        refreshUiState()
        resetAutoDismissTimer()
        performHaptic(isAccent = true)
    }

    private fun hideOverlay() {
        cancelAutoDismissTimer()
        overlayScope?.cancel()
        overlayScope = null

        val view = overlayView
        val owner = overlayLifecycleOwner
        overlayView = null
        overlayParams = null
        overlayLifecycleOwner = null

        owner?.onDetach()
        if (view != null) {
            runCatching {
                if (view.isAttachedToWindow) windowManager?.removeViewImmediate(view)
            }
        }
    }

    private fun showTranslationBubble() {
        if (bubbleView != null) return
        val wm = windowManager ?: (getSystemService(Context.WINDOW_SERVICE) as? WindowManager).also {
            windowManager = it
        } ?: return

        val bounds = safeWindowBounds()
        val bubbleW = dpToPx(GameTranslatorEngine.bubbleWidthDpFlow.value.roundToInt().coerceIn(160, 420))
        val minBX = bounds.left + dpToPx(4)
        val maxBX = (bounds.right - bubbleW - dpToPx(6)).coerceAtLeast(minBX)
        val minBY = bounds.top + dpToPx(6)
        val maxBY = (bounds.bottom - dpToPx(80)).coerceAtLeast(minBY)
        val savedX = prefs.getInt(KEY_BUBBLE_X, bounds.left + dpToPx(10)).coerceIn(minBX, maxBX)
        val savedY = prefs.getInt(KEY_BUBBLE_Y, bounds.top + dpToPx(12)).coerceIn(minBY, maxBY)

        TranslationEnginePreferences.hydrateIfNeeded(applicationContext)
        val clickThrough = TranslationEnginePreferences.state.value.clickThroughLocked &&
            GameVoiceTranslatorEngine.captionState.value.captureActive
        val bubbleFlags = if (clickThrough) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            bubbleFlags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        val owner = OverlayLifecycleOwner()
        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                SpotuiTheme(darkTheme = true, dynamicColor = true) {
                    val captionState by GameVoiceTranslatorEngine.captionState.collectAsStateWithLifecycle()
                    val transConfig by TranslationEnginePreferences.state.collectAsStateWithLifecycle()
                    val bubble by GameTranslatorEngine.bubbleStateFlow.collectAsStateWithLifecycle()
                    val widthDp by GameTranslatorEngine.bubbleWidthDpFlow.collectAsStateWithLifecycle()
                    val textSizeSp by GameTranslatorEngine.bubbleTextSizeSpFlow.collectAsStateWithLifecycle()
                    val opacity by GameTranslatorEngine.bubbleOpacityFlow.collectAsStateWithLifecycle()
                    val gameLabel by GameTranslatorEngine.activeGameLabelFlow.collectAsStateWithLifecycle()

                    GameLiveCaptionHost(
                        captionState = captionState,
                        config = transConfig,
                        bubble = bubble,
                        widthDp = widthDp,
                        textSizeSp = textSizeSp,
                        opacity = opacity,
                        gameLabel = gameLabel,
                        onBubbleDrag = { dx, dy ->
                            val v = bubbleView ?: return@GameLiveCaptionHost
                            val p = bubbleParams ?: return@GameLiveCaptionHost
                            val b = safeWindowBounds()
                            val bWidthPx = dpToPx(GameTranslatorEngine.bubbleWidthDpFlow.value.roundToInt().coerceIn(160, 420))
                            val minBX = b.left + dpToPx(4)
                            val maxBX = (b.right - bWidthPx - dpToPx(4)).coerceAtLeast(minBX)
                            val minBY = b.top + dpToPx(4)
                            val maxBY = (b.bottom - dpToPx(64)).coerceAtLeast(minBY)
                            p.x = (p.x + dx.roundToInt()).coerceIn(minBX, maxBX)
                            p.y = (p.y + dy.roundToInt()).coerceIn(minBY, maxBY)
                            runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
                        },
                        onBubbleDragEnd = {
                            val p = bubbleParams ?: return@GameLiveCaptionHost
                            prefs.edit().putInt(KEY_BUBBLE_X, p.x).putInt(KEY_BUBBLE_Y, p.y).apply()
                        },
                        onBubbleResizeWidthPx = { dx ->
                            val density = resources.displayMetrics.density.coerceAtLeast(1f)
                            val currentDp = GameTranslatorEngine.bubbleWidthDpFlow.value
                            GameTranslatorEngine.setBubbleWidthDp(applicationContext, currentDp + (dx / density))
                        },
                        onBubbleTextSizeDelta = { deltaSp ->
                            val currentSp = GameTranslatorEngine.bubbleTextSizeSpFlow.value
                            GameTranslatorEngine.setBubbleTextSizeSp(applicationContext, currentSp + deltaSp)
                        },
                        onDismissBubble = {
                            GameTranslatorEngine.setBubbleEnabled(applicationContext, false)
                        },
                        onOpenTranslatorTab = {
                            if (overlayView == null) {
                                activeTab = FloaterTab.TRANSLATE
                                showOverlay()
                            } else {
                                isDrawerExpanded = true
                                activeTab = FloaterTab.TRANSLATE
                                updateExpandedLayout()
                            }
                        },
                    )
                }
            }
        }

        val container = OverlayTouchContainer(this).apply { addView(composeView) }
        owner.attachTo(container)
        owner.onAttach()

        val attached = runCatching {
            wm.addView(container, params)
            true
        }.getOrDefault(false)
        if (!attached) {
            owner.onDetach()
            return
        }
        bubbleView = container
        bubbleParams = params
        bubbleLifecycleOwner = owner
    }

    private fun updateTranslationBubbleTouchMode() {
        val v = bubbleView ?: return
        val p = bubbleParams ?: return
        val clickThrough = TranslationEnginePreferences.state.value.clickThroughLocked &&
            GameVoiceTranslatorEngine.captionState.value.captureActive
        p.flags = if (clickThrough) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
    }

    private fun hideTranslationBubble() {
        val view = bubbleView
        val owner = bubbleLifecycleOwner
        bubbleView = null
        bubbleParams = null
        bubbleLifecycleOwner = null
        owner?.onDetach()
        if (view != null) {
            runCatching { if (view.isAttachedToWindow) windowManager?.removeViewImmediate(view) }
        }
    }

    private fun startOverlayObservers() {
        overlayScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        overlayScope = scope

        scope.launch {
            while (isActive && overlayView != null) {
                refreshUiState()
                delay(500L)
            }
        }
        scope.launch {
            dspSettingsUpdates.collectLatest {
                if (overlayView != null) refreshUiState()
            }
        }
        scope.launch {
            floaterSettingsUpdates.collectLatest {
                if (overlayView == null) return@collectLatest
                if (!isFloaterEqAnd3dEnabled(this@MediaAccessibilityService)) {
                    isDrawerExpanded = false
                    updateExpandedLayout()
                }
                resetAutoDismissTimer()
                refreshUiState()
            }
        }
        scope.launch {
            GameTranslatorEngine.micRmsNormalizedFlow.collectLatest {
                if (overlayView != null && activeTab == FloaterTab.TRANSLATE) {
                    refreshUiState()
                }
            }
        }
        scope.launch {
            while (isActive && overlayView != null) {
                MicBridgeController.refreshStatus(applicationContext, includeLogs = false)
                delay(2000L)
            }
        }
        scope.launch {
            combine(
                MicBridgeController.bridgePhase,
                MicBridgeController.isRoutingEnabled,
                MicBridgeController.autoOnMic,
                MicBridgeController.activeMicLabel,
                MicBridgeController.isDaemonRunning,
            ) { _, _, _, _, _ -> }.collectLatest {
                if (overlayView != null) refreshUiState()
            }
        }
        scope.launch {
            combine(
                MicBridgeController.keepAliveSilence,
                MicBridgeController.duckOnVoice,
                MicBridgeController.manualOverride,
                MicBridgeController.manualTargetPkg,
                MicBridgeController.actualOutputActive,
            ) { _, _, _, _, _ -> }.collectLatest {
                if (overlayView != null) refreshUiState()
            }
        }
        scope.launch {
            combine(
                MicBridgeController.outputHealthLabel,
                MicBridgeController.executionPrivilege,
                MicBridgeController.translatorRelayActive,
                ProAudioPreferences.state,
                GameVoiceTranslatorEngine.captionState,
            ) { _, _, _, _, _ -> }.collectLatest {
                if (overlayView != null) refreshUiState()
            }
        }
        scope.launch {
            SpatialWideningAudioProcessor.liveAzimuthDeg.collectLatest { az ->
                if (overlayView != null && isDrawerExpanded && activeTab == FloaterTab.SPATIAL_3D) {
                    uiStateFlow.value = uiStateFlow.value.copy(spatial8dAzimuthDeg = az)
                    delay(90L)
                }
            }
        }
        scope.launch {
            combine(
                GameTranslatorEngine.targetLangFlow,
                GameTranslatorEngine.continuousListenFlow,
                GameTranslatorEngine.downloadedModelsFlow,
                GameTranslatorEngine.modelDownloadBusyFlow,
            ) { _, _, _, _ -> }.collectLatest {
                if (overlayView != null) refreshUiState()
            }
        }
    }

    private fun refreshUiState() {
        val snap = SongPlayer.getNowPlayingSnapshot(applicationContext)
        val vol = SongPlayer.getAppVolumePercent(applicationContext)
        if (vol > 0) lastUnmutedVolumePct = vol

        val coverUri = snap.queue.getOrNull(snap.activeQueueIndex)?.coverUri
            ?: com.music.spotui.data.preferences.loadLastPlayback(applicationContext)?.first?.coverUri.orEmpty()

        val route = AudioEffectController.refreshOutputRoute(applicationContext)
        val params = overlayParams
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val wDp = ((params?.width ?: getSavedWidthPx(currentOrientation, isDrawerExpanded)) / density).roundToInt()
        val hDp = (((if ((params?.height ?: -1) > 0) params!!.height else overlayView?.height ?: dpToPx(220))) / density).roundToInt()

        val isGame = GameTranslatorEngine.isGameActiveFlow.value
        val alwaysUnlock = GameTranslatorEngine.alwaysUnlockTranslatorFlow.value
        val captureActive = GameVoiceTranslatorEngine.isCaptureActive()
        val effectiveTab = if (activeTab == FloaterTab.TRANSLATE && !(isGame || alwaysUnlock || captureActive)) FloaterTab.PLAYER else activeTab
        val proAudio = ProAudioPreferences.hydrateIfNeeded(applicationContext)
        val transConfig = TranslationEnginePreferences.hydrateIfNeeded(applicationContext)
        val captionSnap = GameVoiceTranslatorEngine.captionState.value

        uiStateFlow.value = FloaterUiModel(
            songId = snap.songId,
            title = snap.title.ifBlank { mediaController?.mediaMetadata?.title?.toString().orEmpty() }.ifBlank { "SpotUI Ready" },
            artist = snap.artist.ifBlank { mediaController?.mediaMetadata?.artist?.toString().orEmpty() }.ifBlank { "Tap Play to resume" },
            album = snap.album,
            coverUri = coverUri,
            sourceLabel = snap.sourceLabel.ifBlank { "SPOTUI" },
            qualityLabel = snap.qualityLabel.ifBlank { "32-bit DSP" },
            isPlaying = snap.isPlaying || (mediaController?.isPlaying == true),
            isResolving = snap.isResolving,
            isShuffled = snap.isShuffled,
            repeatMode = snap.repeatMode,
            isLiked = snap.isLiked,
            positionMs = snap.positionMs,
            durationMs = snap.durationMs,
            activeQueueIndex = snap.activeQueueIndex,
            queue = snap.queue,
            inAppVolumePct = vol,
            isDrawerExpanded = isDrawerExpanded,
            floaterEq3dEnabled = isFloaterEqAnd3dEnabled(this),
            isSidebarCompact = isSidebarCompact,
            activeTab = effectiveTab,
            widthDp = wDp,
            heightDp = hDp,
            eqEnabled = isEqEnabled(this),
            eqPresetName = getEqPreset(this).ifBlank { "Flat" },
            bandSubBass = getEqSubBass(this),
            bandBass = getEqBass(this),
            bandLowMid = getEqLowMid(this),
            bandVocal = getEqVocal(this),
            bandHighMid = getEqHighMid(this),
            bandTreble = getEqTreble(this),
            bandBrilliance = getEqBrilliance(this),
            bassBoostStrength = getBassBoostStrength(this),
            preampDb = getEqPreampDb(this),
            normalizerEnabled = isAudioNormalizerEnabled(this),
            limiterEnabled = isLimiterEnabled(this),
            spatialEnabled = isEqSpatialEnabled(this),
            spatialProfile = getSpatialProfile(this),
            spatialStrength = getSpatialStrength(this),
            spatialRoomDelayMs = getSpatialRoomDelayMs(this),
            spatialElevationDepth = getSpatialElevationDepth(this),
            advanced8dEnabled = isSpatial8dEnabled(this),
            advanced8dDepth = getSpatial8dIntensity(this),
            spatial8dMotionMode = proAudio.spatial8dMotionMode,
            spatial8dSpeedHz = proAudio.spatial8dSpeedHz,
            spatial8dAzimuthDeg = SpatialWideningAudioProcessor.liveAzimuthDeg.value,
            crossfeedEnabled = isHeadphoneCrossfeedEnabled(this),
            correlationGuardEnabled = isSpatialCorrelationGuardEnabled(this),
            audioRouteLabel = route.route.label,
            audioDeviceName = route.deviceName,
            speed = snap.speed,
            pitch = snap.pitch,
            skipSilence = isSkipSilenceEnabled(this),
            sleepTimerRemainingMs = snap.sleepTimerRemainingMs,
            abLoopStartMs = snap.abLoopStartMs,
            abLoopEndMs = snap.abLoopEndMs,
            autoHideMs = getFloaterAutoHideMs(this),
            hapticsEnabled = isFloaterHapticsEnabled(this),
            isGameActive = isGame,
            activeGameLabel = GameTranslatorEngine.activeGameLabelFlow.value,
            alwaysUnlockTranslator = alwaysUnlock || captureActive,
            targetLangCode = GameTranslatorEngine.targetLangFlow.value,
            continuousListen = GameTranslatorEngine.continuousListenFlow.value,
            micRmsNormalized = GameTranslatorEngine.micRmsNormalizedFlow.value,
            speechEngineAvailable = GameTranslatorEngine.speechEngineAvailableFlow.value,
            speechEngineLabel = GameTranslatorEngine.speechEngineLabelFlow.value,
            downloadedModelLangs = GameTranslatorEngine.downloadedModelsFlow.value,
            modelDownloadBusyLang = GameTranslatorEngine.modelDownloadBusyFlow.value,
            internalCaptureActive = captureActive,
            clickThroughLocked = transConfig.clickThroughLocked,
            translationEngineBadge = transConfig.engineBackend.badge,
            voskModelReady = TranslatorModelManager.hasValidVoskModel(applicationContext),
            showDualLineCaption = transConfig.showDualLineCaption,
            translatorCaptureSourceId = captionSnap.captureSourceId,
            translatorUsingFoxygenRelay = captionSnap.usingFoxygenRelay,
            micBridgeDaemonRunning = MicBridgeController.isDaemonRunning.value,
            micBridgeEnabled = MicBridgeController.isRoutingEnabled.value,
            micBridgeAutoOnMic = MicBridgeController.autoOnMic.value,
            micBridgeMixMic = MicBridgeController.mixRealMic.value,
            micBridgeMusicGain = MicBridgeController.musicGain.value,
            micBridgeVoiceGain = MicBridgeController.voiceMicGain.value,
            micBridgePhase = MicBridgeController.bridgePhase.value,
            micBridgeActiveMicApp = MicBridgeController.activeMicLabel.value
                ?: MicBridgeController.activeMicPkg.value.orEmpty(),
            micBridgeManualOverride = MicBridgeController.manualOverride.value,
            micBridgeManualTarget = MicBridgeController.manualTargetLabel.value
                .ifBlank { MicBridgeController.manualTargetPkg.value },
            micBridgeKeepAlive = MicBridgeController.keepAliveSilence.value,
            micBridgeDuckOnVoice = MicBridgeController.duckOnVoice.value,
            micBridgeFeatureCount = MicBridgeController.featureCount.value,
            micBridgeOutputActive = MicBridgeController.actualOutputActive.value,
            micBridgeOutputLabel = MicBridgeController.outputHealthLabel.value,
            micBridgePrivilege = MicBridgeController.executionPrivilege.value,
            micBridgeTranslatorRelay = MicBridgeController.translatorRelayActive.value,
        )
    }

    private fun updateExpandedLayout() {
        val v = overlayView ?: return
        val p = overlayParams ?: return
        applyOrientationPlacement(p, currentOrientation, isDrawerExpanded)
        updateWindowFocusableMode(p)
        runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
        refreshUiState()
    }

    private fun updateWindowFocusableMode(params: WindowManager.LayoutParams) {
        val unlocked = GameTranslatorEngine.isGameActiveFlow.value ||
            GameTranslatorEngine.alwaysUnlockTranslatorFlow.value ||
            GameVoiceTranslatorEngine.isCaptureActive()
        val allowKeyboardInput = isDrawerExpanded && activeTab == FloaterTab.TRANSLATE && unlocked
        if (allowKeyboardInput) {
            params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
    }

    // ── FloaterCallbacks Implementation ──────────────────────────────────────────────────────

    override fun onInteraction() = resetAutoDismissTimer()

    override fun onHaptic(isAccent: Boolean) = performHaptic(isAccent)

    override fun onClose() = hideOverlay()

    override fun onOpenApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        runCatching { startActivity(intent) }
        hideOverlay()
    }

    override fun onToggleLike() {
        resetAutoDismissTimer()
        SongPlayer.toggleCurrentTrackLike(applicationContext)
        refreshUiState()
    }

    override fun onToggleExpand() {
        resetAutoDismissTimer()
        isDrawerExpanded = !isDrawerExpanded
        updateExpandedLayout()
    }

    override fun onSelectTab(tab: FloaterTab) {
        resetAutoDismissTimer()
        activeTab = tab
        prefs.edit().putString(KEY_ACTIVE_TAB, tab.key).apply()
        val p = overlayParams
        val v = overlayView
        if (p != null && v != null) {
            updateWindowFocusableMode(p)
            runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
        }
        refreshUiState()
    }

    override fun onToggleSidebarCompact() {
        resetAutoDismissTimer()
        isSidebarCompact = !isSidebarCompact
        prefs.edit().putBoolean(KEY_SIDEBAR_COMPACT, isSidebarCompact).apply()
        refreshUiState()
    }

    override fun onSnapOverlayToEdge() {
        resetAutoDismissTimer()
        val v = overlayView ?: return
        val p = overlayParams ?: return
        val b = safeWindowBounds()
        val margin = dpToPx(6)
        val minX = b.left + margin
        val maxX = (b.right - p.width - margin).coerceAtLeast(minX)
        val center = p.x + p.width / 2
        p.x = if (center < (b.left + b.right) / 2) minX else maxX
        val h = if (p.height > 0) p.height else v.height.coerceAtLeast(dpToPx(220))
        val minY = b.top + margin
        val maxY = (b.bottom - h - margin).coerceAtLeast(minY)
        p.y = p.y.coerceIn(minY, maxY)
        runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
        saveDragCoordinates(currentOrientation, p.x, p.y, h, p.width)
        performHaptic(isAccent = true)
    }

    override fun onTogglePlayPause() {
        resetAutoDismissTimer()
        val snap = SongPlayer.getNowPlayingSnapshot(applicationContext)
        val ctrl = mediaController
        if (snap.queue.isNotEmpty() || SongPlayer.isPlaybackActiveNow()) {
            SongPlayer.togglePlayOrResume(applicationContext)
        } else if (ctrl != null && ctrl.isConnected) {
            if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
        } else {
            SongPlayer.togglePlayOrResume(applicationContext)
        }
        mainHandler.postDelayed({ if (overlayView != null) refreshUiState() }, 140L)
    }

    override fun onPrevious() {
        resetAutoDismissTimer()
        SongPlayer.triggerPrevious(applicationContext)
        mainHandler.postDelayed({ if (overlayView != null) refreshUiState() }, 180L)
    }

    override fun onNext() {
        resetAutoDismissTimer()
        SongPlayer.triggerNext(applicationContext)
        mainHandler.postDelayed({ if (overlayView != null) refreshUiState() }, 180L)
    }

    override fun onToggleShuffle() {
        resetAutoDismissTimer()
        SongPlayer.toggleShuffle(applicationContext)
        refreshUiState()
    }

    override fun onCycleRepeat() {
        resetAutoDismissTimer()
        SongPlayer.cycleRepeatMode(applicationContext)
        refreshUiState()
    }

    override fun onSeekTo(positionMs: Long) {
        resetAutoDismissTimer()
        SongPlayer.seekTo(positionMs)
        refreshUiState()
    }

    override fun onSeekBy(deltaMs: Long) {
        resetAutoDismissTimer()
        val cur = SongPlayer.getCurrentPosition()
        val dur = SongPlayer.getDuration().coerceAtLeast(0L)
        val target = (cur + deltaMs).let { if (dur > 0L) it.coerceIn(0L, dur) else it.coerceAtLeast(0L) }
        SongPlayer.seekTo(target)
        refreshUiState()
    }

    override fun onPlayQueueIndex(index: Int) {
        resetAutoDismissTimer()
        SongPlayer.playQueueItemAt(applicationContext, index)
        mainHandler.postDelayed({ if (overlayView != null) refreshUiState() }, 200L)
    }

    override fun onShuffleUpcomingQueue() {
        resetAutoDismissTimer()
        SongPlayer.shuffleUpcomingQueue()
        refreshUiState()
    }

    override fun onDeduplicateQueue() {
        resetAutoDismissTimer()
        SongPlayer.deduplicateQueue()
        refreshUiState()
    }

    override fun onVolumeChange(percent: Int) {
        resetAutoDismissTimer()
        val clamped = percent.coerceIn(0, 100)
        if (clamped > 0) lastUnmutedVolumePct = clamped
        SongPlayer.setAppVolumePercent(applicationContext, clamped)
        refreshUiState()
    }

    override fun onToggleMute() {
        resetAutoDismissTimer()
        val cur = SongPlayer.getAppVolumePercent(applicationContext)
        if (cur > 0) {
            lastUnmutedVolumePct = cur
            SongPlayer.setAppVolumePercent(applicationContext, 0)
        } else {
            SongPlayer.setAppVolumePercent(applicationContext, lastUnmutedVolumePct.coerceIn(10, 100))
        }
        refreshUiState()
    }

    override fun onToggleEq(enabled: Boolean) {
        setEqEnabled(applicationContext, enabled)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onSelectEqPreset(name: String) {
        EqPresetCatalog.findByName(name)?.let { EqPresetCatalog.applyPreset(applicationContext, it) }
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onEqBandChange(bandIndex: Int, value: Float) {
        when (bandIndex) {
            0 -> setEqSubBass(applicationContext, value)
            1 -> setEqBass(applicationContext, value)
            2 -> setEqLowMid(applicationContext, value)
            3 -> setEqVocal(applicationContext, value)
            4 -> setEqHighMid(applicationContext, value)
            5 -> setEqTreble(applicationContext, value)
            6 -> setEqBrilliance(applicationContext, value)
        }
        setEqPreset(applicationContext, "Custom")
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onBassBoostChange(strength: Int) {
        setBassBoostStrength(applicationContext, strength.coerceIn(0, 1000))
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onPreampChange(db: Float) {
        setEqPreampDb(applicationContext, db)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onToggleNormalizer(enabled: Boolean) {
        setAudioNormalizerEnabled(applicationContext, enabled)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onToggleLimiter(enabled: Boolean) {
        setLimiterEnabled(applicationContext, enabled)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onResetEqFlat() {
        EqPresetCatalog.resetFlat(applicationContext)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onToggleSpatial(enabled: Boolean) {
        setEqSpatialEnabled(applicationContext, enabled)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onSelectSpatialProfile(profile: SpatialProfile) {
        setSpatialProfile(applicationContext, profile)
        if (!isEqSpatialEnabled(applicationContext)) setEqSpatialEnabled(applicationContext, true)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onSpatialStrengthChange(strength: Int) {
        setSpatialStrength(applicationContext, strength)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onSpatialDelayChange(delayMs: Float) {
        setSpatialRoomDelayMs(applicationContext, delayMs)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onSpatialElevationChange(depth: Float) {
        setSpatialElevationDepth(applicationContext, depth)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onToggle8dAudio(enabled: Boolean) {
        setSpatial8dEnabled(applicationContext, enabled)
        if (enabled && !isEqSpatialEnabled(applicationContext)) setEqSpatialEnabled(applicationContext, true)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onSelect8dMotionMode(mode: Spatial8dMotionMode) {
        ProAudioPreferences.setSpatial8dMotionMode(applicationContext, mode)
        if (!isSpatial8dEnabled(applicationContext)) setSpatial8dEnabled(applicationContext, true)
        if (!isEqSpatialEnabled(applicationContext)) setEqSpatialEnabled(applicationContext, true)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun on8dDepthChange(depth: Float) {
        setSpatial8dIntensity(applicationContext, depth)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun on8dSpeedChange(speedHz: Float) {
        ProAudioPreferences.setSpatial8dSpeedHz(applicationContext, speedHz)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onToggleCrossfeed(enabled: Boolean) {
        setHeadphoneCrossfeedEnabled(applicationContext, enabled)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onToggleCorrelationGuard(enabled: Boolean) {
        setSpatialCorrelationGuardEnabled(applicationContext, enabled)
        SongPlayer.refreshAudioEffects(applicationContext)
        refreshUiState()
    }

    override fun onSpeedChange(speed: Float) {
        setPlaybackSpeedPref(applicationContext, speed)
        SongPlayer.refreshPlaybackTuning(applicationContext)
        refreshUiState()
    }

    override fun onPitchChange(pitch: Float) {
        setPlaybackPitchPref(applicationContext, pitch)
        SongPlayer.refreshPlaybackTuning(applicationContext)
        refreshUiState()
    }

    override fun onResetSpeedPitch() {
        setPlaybackSpeedPref(applicationContext, 1.0f)
        setPlaybackPitchPref(applicationContext, 1.0f)
        SongPlayer.refreshPlaybackTuning(applicationContext)
        refreshUiState()
    }

    override fun onToggleSkipSilence(enabled: Boolean) {
        setSkipSilenceEnabled(applicationContext, enabled)
        SongPlayer.refreshPlaybackTuning(applicationContext)
        refreshUiState()
    }

    override fun onSetSleepTimer(minutes: Int) {
        if (minutes <= 0) {
            SongPlayer.cancelSleepTimer()
        } else {
            SongPlayer.setSleepTimer(minutes * 60_000L)
        }
        refreshUiState()
    }

    override fun onSetAbStart() {
        SongPlayer.setAbLoopStart()
        refreshUiState()
    }

    override fun onSetAbEnd() {
        SongPlayer.setAbLoopEnd()
        refreshUiState()
    }

    override fun onClearAbLoop() {
        SongPlayer.clearAbLoop()
        refreshUiState()
    }

    override fun onCycleAutoHide() {
        val next = when (getFloaterAutoHideMs(this)) {
            5_000L -> 12_000L
            12_000L -> 25_000L
            25_000L -> 0L
            else -> 5_000L
        }
        setFloaterAutoHideMs(applicationContext, next)
        resetAutoDismissTimer()
        refreshUiState()
    }

    override fun onToggleHaptics(enabled: Boolean) {
        setFloaterHapticsEnabled(applicationContext, enabled)
        if (enabled) performHaptic(true)
        refreshUiState()
    }

    override fun onResetGeometry() {
        resetFloaterGeometry(applicationContext)
        val v = overlayView
        val p = overlayParams
        if (v != null && p != null) {
            applyOrientationPlacement(p, currentOrientation, isDrawerExpanded)
            runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
        }
        refreshUiState()
    }

    override fun onHeaderDrag(dxPx: Float, dyPx: Float) {
        val v = overlayView ?: return
        val p = overlayParams ?: return
        val b = safeWindowBounds()
        val h = if (p.height > 0) p.height else v.height.coerceAtLeast(dpToPx(220))
        val minX = b.left + dpToPx(4)
        val maxX = (b.right - p.width - dpToPx(4)).coerceAtLeast(minX)
        val minY = b.top + dpToPx(4)
        val maxY = (b.bottom - h - dpToPx(4)).coerceAtLeast(minY)
        p.x = (p.x + dxPx.roundToInt()).coerceIn(minX, maxX)
        p.y = (p.y + dyPx.roundToInt()).coerceIn(minY, maxY)
        runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
    }

    override fun onHeaderDragEnd() {
        val v = overlayView ?: return
        val p = overlayParams ?: return
        val h = if (p.height > 0) p.height else v.height.coerceAtLeast(dpToPx(220))
        saveDragCoordinates(currentOrientation, p.x, p.y, h, p.width)
    }

    override fun onCornerResize(dxPx: Float, dyPx: Float, isLeftCorner: Boolean) {
        val v = overlayView ?: return
        val p = overlayParams ?: return
        val b = safeWindowBounds()
        val isLandscape = currentOrientation == Configuration.ORIENTATION_LANDSCAPE
        val maxCapDp = if (isLandscape && isDrawerExpanded) 780 else 600
        val maxW = (b.usableWidth - dpToPx(12)).coerceAtMost(dpToPx(maxCapDp))
        val minW = dpToPx(if (isLandscape && isDrawerExpanded) 460 else 296).coerceAtMost(maxW)

        val deltaX = if (isLeftCorner) -dxPx else dxPx
        val newW = (p.width + deltaX.roundToInt()).coerceIn(minW, maxW)
        if (isLeftCorner) {
            val rightEdge = p.x + p.width
            val minX = b.left + dpToPx(4)
            val maxX = (b.right - newW - dpToPx(4)).coerceAtLeast(minX)
            p.x = (rightEdge - newW).coerceIn(minX, maxX)
        } else {
            val minX = b.left + dpToPx(4)
            val maxX = (b.right - newW - dpToPx(4)).coerceAtLeast(minX)
            p.x = p.x.coerceIn(minX, maxX)
        }
        p.width = newW

        if (isDrawerExpanded) {
            val minH = dpToPx(if (isLandscape) 232 else 280)
            val baseH = if (p.height > 0) p.height else v.height.coerceAtLeast(dpToPx(300))
            val maxH = (b.bottom - p.y - dpToPx(6)).coerceAtLeast(minH)
            p.height = (baseH + dyPx.roundToInt()).coerceIn(minH, maxH)
        }
        runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
        refreshUiState()
    }

    override fun onCornerResizeEnd() {
        val v = overlayView ?: return
        val p = overlayParams ?: return
        val h = if (p.height > 0) p.height else v.height.coerceAtLeast(dpToPx(220))
        saveDragCoordinates(currentOrientation, p.x, p.y, h, p.width)
        saveGeometry(currentOrientation, p.width, if (isDrawerExpanded) p.height else 0)
        performHaptic(isAccent = true)
    }

    override fun onRequestMicPermission() {
        resetAutoDismissTimer()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_REQUEST_MIC_PERMISSION, true)
        }
        runCatching { startActivity(intent) }
    }

    override fun onToggleListening() {
        resetAutoDismissTimer()
        if (GameTranslatorEngine.isListeningFlow.value) {
            GameTranslatorEngine.stopListening()
        } else {
            GameTranslatorEngine.startListening(applicationContext)
        }
    }

    override fun onToggleInternalCapture() {
        resetAutoDismissTimer()
        if (GameVoiceTranslatorEngine.isCaptureActive()) {
            GameVoiceTranslatorEngine.stopCapture(applicationContext)
        } else {
            GameVoiceTranslatorEngine.startSmartCapture(applicationContext)
        }
        refreshUiState()
    }

    override fun onToggleClickThroughLock(locked: Boolean) {
        resetAutoDismissTimer()
        TranslationEnginePreferences.setClickThroughLocked(applicationContext, locked)
        updateTranslationBubbleTouchMode()
        refreshUiState()
    }

    override fun onSelectTranslateSource(code: String) {
        resetAutoDismissTimer()
        GameTranslatorEngine.setSourceLanguage(applicationContext, code)
        refreshUiState()
    }

    override fun onSelectTranslateTarget(code: String) {
        resetAutoDismissTimer()
        GameTranslatorEngine.setTargetLanguage(applicationContext, code)
        refreshUiState()
    }

    override fun onSwapTranslateLanguages() {
        resetAutoDismissTimer()
        GameTranslatorEngine.swapLanguages(applicationContext)
        refreshUiState()
    }

    override fun onToggleContinuousListen(continuous: Boolean) {
        resetAutoDismissTimer()
        GameTranslatorEngine.setContinuousListen(applicationContext, continuous)
        refreshUiState()
    }

    override fun onDownloadLanguagePack(code: String) {
        resetAutoDismissTimer()
        GameTranslatorEngine.downloadLanguagePack(applicationContext, code)
        refreshUiState()
    }

    override fun onTranslateManualText(text: String) {
        resetAutoDismissTimer()
        GameTranslatorEngine.translateTextNow(text, recordHistory = true)
    }

    override fun onToggleBubbleVisible(enabled: Boolean) {
        resetAutoDismissTimer()
        GameTranslatorEngine.setBubbleEnabled(applicationContext, enabled)
    }

    override fun onBubbleWidthChange(widthDp: Float) {
        resetAutoDismissTimer()
        GameTranslatorEngine.setBubbleWidthDp(applicationContext, widthDp)
    }

    override fun onBubbleTextSizeChange(sizeSp: Float) {
        resetAutoDismissTimer()
        GameTranslatorEngine.setBubbleTextSizeSp(applicationContext, sizeSp)
    }

    override fun onBubbleOpacityChange(opacity: Float) {
        resetAutoDismissTimer()
        GameTranslatorEngine.setBubbleOpacity(applicationContext, opacity)
    }

    override fun onResetBubblePosition() {
        resetAutoDismissTimer()
        val b = safeWindowBounds()
        val topLeftX = b.left + dpToPx(10)
        val topLeftY = b.top + dpToPx(12)
        prefs.edit().putInt(KEY_BUBBLE_X, topLeftX).putInt(KEY_BUBBLE_Y, topLeftY).apply()
        val v = bubbleView
        val p = bubbleParams
        if (v != null && p != null) {
            p.gravity = Gravity.TOP or Gravity.START
            p.x = topLeftX
            p.y = topLeftY
            runCatching { if (v.isAttachedToWindow) windowManager?.updateViewLayout(v, p) }
        }
        GameTranslatorEngine.setBubbleEnabled(applicationContext, true)
    }

    override fun onClearTranslationHistory() {
        resetAutoDismissTimer()
        GameTranslatorEngine.clearHistory()
    }

    override fun onApplyCodmMicPreset() {
        resetAutoDismissTimer()
        MicBridgeController.applyCodmPreset(applicationContext)
        refreshUiState()
    }

    override fun onToggleMicBridgeEnabled(enabled: Boolean) {
        resetAutoDismissTimer()
        MicBridgeController.setRoutingEnabled(enabled)
        refreshUiState()
    }

    override fun onToggleMicBridgeAutoOnMic(enabled: Boolean) {
        resetAutoDismissTimer()
        MicBridgeController.setAutoOnMic(enabled)
        refreshUiState()
    }

    override fun onToggleMicBridgeMixMic(mix: Boolean) {
        resetAutoDismissTimer()
        MicBridgeController.setMixRealMic(mix)
        refreshUiState()
    }

    override fun onToggleMicBridgeKeepAlive(enabled: Boolean) {
        resetAutoDismissTimer()
        MicBridgeController.setKeepAliveSilence(enabled)
        refreshUiState()
    }

    override fun onToggleMicBridgeDuck(enabled: Boolean) {
        resetAutoDismissTimer()
        MicBridgeController.setDuckOnVoice(enabled)
        refreshUiState()
    }

    override fun onToggleManualBridgeCodm() {
        resetAutoDismissTimer()
        if (MicBridgeController.manualOverride.value) {
            MicBridgeController.setManualOverride(false)
        } else {
            MicBridgeController.manualConnect(
                applicationContext,
                "com.activision.callofduty.shooter",
                "Call of Duty: Mobile",
            )
        }
        refreshUiState()
    }

    override fun onProbeMicOutput() {
        resetAutoDismissTimer()
        MicBridgeController.probeAudioNow(applicationContext)
        MicBridgeController.refreshStatus(applicationContext, includeLogs = false)
        refreshUiState()
    }

    override fun onRebuildMicBridgeHal() {
        resetAutoDismissTimer()
        MicBridgeController.restartAudioPolicy()
        refreshUiState()
    }

    override fun onMicBridgeMusicGainChange(gain: Float) {
        resetAutoDismissTimer()
        MicBridgeController.setMusicGain(gain)
        refreshUiState()
    }

    override fun onMicBridgeVoiceGainChange(gain: Float) {
        resetAutoDismissTimer()
        MicBridgeController.setVoiceMicGain(gain)
        refreshUiState()
    }

    // ── Helpers ──────────────────────────────────────────────────────────────────────────────

    private fun performHaptic(isAccent: Boolean) {
        if (!isFloaterHapticsEnabled(this)) return
        val strength = getFloaterHapticStrength(this)
        val durationMs = if (isAccent) strength.accentDurationMs else strength.clickDurationMs
        val amplitude = strength.amplitude

        overlayView?.let { v ->
            runCatching {
                val flag = if (isAccent) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
                v.performHapticFeedback(flag)
            }
        }

        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return@runCatching
            if (!vib.hasVibrator()) return@runCatching
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amp = if (vib.hasAmplitudeControl()) amplitude else VibrationEffect.DEFAULT_AMPLITUDE
                vib.vibrate(VibrationEffect.createOneShot(durationMs, amp))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        }
    }

    private fun resetAutoDismissTimer() {
        if (overlayView == null) return
        mainHandler.removeCallbacks(autoDismissRunnable)
        val timeoutMs = getFloaterAutoHideMs(this)
        if (timeoutMs > 0L) {
            mainHandler.postDelayed(autoDismissRunnable, timeoutMs)
        }
    }

    private fun cancelAutoDismissTimer() {
        mainHandler.removeCallbacks(autoDismissRunnable)
    }

    private data class SafeWindowBounds(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val usableWidth: Int get() = (right - left).coerceAtLeast(240)
        val usableHeight: Int get() = (bottom - top).coerceAtLeast(240)
    }

    private fun safeWindowBounds(): SafeWindowBounds {
        val wm = windowManager ?: (getSystemService(Context.WINDOW_SERVICE) as? WindowManager).also {
            windowManager = it
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val metrics = wm.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            val r = metrics.bounds
            return SafeWindowBounds(
                left = r.left + insets.left,
                top = r.top + insets.top,
                right = r.right - insets.right,
                bottom = r.bottom - insets.bottom,
            )
        }
        val m = resources.displayMetrics
        return SafeWindowBounds(
            left = 0,
            top = dpToPx(24),
            right = m.widthPixels,
            bottom = (m.heightPixels - dpToPx(24)).coerceAtLeast(dpToPx(240)),
        )
    }

    private fun applyOrientationPlacement(
        params: WindowManager.LayoutParams,
        orientation: Int,
        expanded: Boolean,
    ) {
        params.gravity = Gravity.TOP or Gravity.START
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val prefix = if (isLandscape) KEY_LANDSCAPE_PREFIX else KEY_PORTRAIT_PREFIX

        params.width = getSavedWidthPx(orientation, expanded)
        params.height = if (expanded) getSavedExpandedHeightPx(orientation) else WindowManager.LayoutParams.WRAP_CONTENT

        val b = safeWindowBounds()
        val estHeight = if (params.height > 0) params.height else dpToPx(240)
        val defaultX = b.left + ((b.usableWidth - params.width) / 2).coerceAtLeast(dpToPx(6))
        val defaultY = if (isLandscape) {
            b.top + dpToPx(12)
        } else {
            (b.bottom - estHeight - dpToPx(56)).coerceAtLeast(b.top + dpToPx(12))
        }

        val hasSaved = prefs.getBoolean("${prefix}_saved", false)
        val targetX = if (hasSaved) prefs.getInt("${prefix}_x", defaultX) else defaultX
        val targetY = if (hasSaved) prefs.getInt("${prefix}_y", defaultY) else defaultY

        val minX = b.left + dpToPx(4)
        val maxX = (b.right - params.width - dpToPx(4)).coerceAtLeast(minX)
        val minY = b.top + dpToPx(4)
        val maxY = (b.bottom - estHeight - dpToPx(4)).coerceAtLeast(minY)
        params.x = targetX.coerceIn(minX, maxX)
        params.y = targetY.coerceIn(minY, maxY)
    }

    private fun saveDragCoordinates(orientation: Int, x: Int, y: Int, estHeight: Int, widthPx: Int) {
        val prefix = if (orientation == Configuration.ORIENTATION_LANDSCAPE) KEY_LANDSCAPE_PREFIX else KEY_PORTRAIT_PREFIX
        val b = safeWindowBounds()
        val minX = b.left + dpToPx(4)
        val maxX = (b.right - widthPx - dpToPx(4)).coerceAtLeast(minX)
        val minY = b.top + dpToPx(4)
        val maxY = (b.bottom - estHeight - dpToPx(4)).coerceAtLeast(minY)
        prefs.edit()
            .putBoolean("${prefix}_saved", true)
            .putInt("${prefix}_x", x.coerceIn(minX, maxX))
            .putInt("${prefix}_y", y.coerceIn(minY, maxY))
            .apply()
    }

    private fun saveGeometry(orientation: Int, widthPx: Int, heightPx: Int) {
        val prefix = if (orientation == Configuration.ORIENTATION_LANDSCAPE) KEY_LANDSCAPE_PREFIX else KEY_PORTRAIT_PREFIX
        val keyW = if (isDrawerExpanded) "${prefix}_w_exp" else "${prefix}_w_comp"
        val editor = prefs.edit().putInt(keyW, widthPx)
        if (isDrawerExpanded && heightPx > 0) editor.putInt("${prefix}_h_exp", heightPx)
        editor.apply()
    }

    private fun getSavedWidthPx(orientation: Int, expanded: Boolean): Int {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val prefix = if (isLandscape) KEY_LANDSCAPE_PREFIX else KEY_PORTRAIT_PREFIX
        val b = safeWindowBounds()
        val maxCapDp = if (isLandscape && expanded) 780 else 600
        val maxW = (b.usableWidth - dpToPx(12)).coerceAtMost(dpToPx(maxCapDp)).coerceAtLeast(dpToPx(260))
        val minW = dpToPx(if (isLandscape && expanded) 460 else 296).coerceAtMost(maxW)
        val defW = dpToPx(
            when {
                isLandscape && expanded -> 660
                isLandscape -> 420
                else -> 360
            },
        ).coerceIn(minW, maxW)
        val keyW = if (expanded) "${prefix}_w_exp" else "${prefix}_w_comp"
        val fallback = if (expanded) prefs.getInt("${prefix}_w_comp", defW) else defW
        return prefs.getInt(keyW, fallback).coerceIn(minW, maxW)
    }

    private fun getSavedExpandedHeightPx(orientation: Int): Int {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val prefix = if (isLandscape) KEY_LANDSCAPE_PREFIX else KEY_PORTRAIT_PREFIX
        val b = safeWindowBounds()
        val maxH = (b.usableHeight - dpToPx(16)).coerceAtLeast(dpToPx(220))
        val minH = dpToPx(if (isLandscape) 232 else 280).coerceAtMost(maxH)
        val defH = dpToPx(if (isLandscape) 310 else 480).coerceIn(minH, maxH)
        return prefs.getInt("${prefix}_h_exp", defH).coerceIn(minH, maxH)
    }

    private fun ensureMediaControllerConnected() {
        val existing = mediaController
        if (existing != null && existing.isConnected) {
            refreshUiState()
            return
        }
        if (controllerFuture != null) return

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                if (controllerFuture !== future) {
                    MediaController.releaseFuture(future)
                    return@addListener
                }
                val controller = runCatching { future.get() }.getOrNull() ?: run {
                    controllerFuture = null
                    return@addListener
                }
                mediaController?.removeListener(playerListener)
                mediaController = controller
                controller.addListener(playerListener)
                refreshUiState()
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    private fun releaseMediaController() {
        mediaController?.removeListener(playerListener)
        mediaController = null
        val future = controllerFuture
        controllerFuture = null
        if (future != null) runCatching { MediaController.releaseFuture(future) }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val TAG = "MediaAccessibility"
        const val EXTRA_REQUEST_MIC_PERMISSION = "com.music.spotui.EXTRA_REQUEST_MIC_PERMISSION"
        private const val KEY_PORTRAIT_PREFIX = "portrait"
        private const val KEY_LANDSCAPE_PREFIX = "landscape"
        private const val KEY_ACTIVE_TAB = "active_tab"
        private const val KEY_SIDEBAR_COMPACT = "sidebar_compact"
        private const val KEY_BUBBLE_X = "game_trans_bubble_x"
        private const val KEY_BUBBLE_Y = "game_trans_bubble_y"
    }
}
