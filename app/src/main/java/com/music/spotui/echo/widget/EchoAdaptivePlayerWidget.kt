package com.music.spotui.echo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.music.spotui.MainActivity
import com.music.spotui.R
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.tools.EchoWidgetBitmapHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * Echo Adaptive Player Home Screen Widget (Echo Bug Fix #25):
 * - Downscales cover art strictly under Binder IPC transaction limits via EchoWidgetBitmapHelper.
 * - Falls back to live playback metadata on empty cache.
 * - Refreshes immediately on track transitions or control taps.
 */
class EchoAdaptivePlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAllWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_PLAY -> {
                if (SongPlayer.isPlaying()) SongPlayer.pause() else SongPlayer.play()
                refreshNow(context)
            }
            ACTION_REFRESH -> refreshNow(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_PLAY = "com.music.spotui.echo.widget.ACTION_TOGGLE_PLAY"
        const val ACTION_REFRESH = "com.music.spotui.echo.widget.ACTION_REFRESH"
        private const val PREF = "echo_adaptive_widget_state"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun updateTrackMetadata(
            context: Context,
            title: String,
            artist: String,
            coverUrl: String?,
            isPlaying: Boolean,
        ) {
            context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("title", title)
                .putString("artist", artist)
                .putString("coverUrl", coverUrl.orEmpty())
                .putBoolean("isPlaying", isPlaying)
                .apply()
            refreshNow(context)
        }

        fun refreshNow(context: Context) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, EchoAdaptivePlayerWidget::class.java))
            if (ids.isNotEmpty()) {
                updateAllWidgets(appCtx, mgr, ids)
            }
        }

        private fun updateAllWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val title = prefs.getString("title", null)?.takeIf { it.isNotBlank() } ?: "SpotUI • Echo"
            val artist = prefs.getString("artist", null)?.takeIf { it.isNotBlank() } ?: "Tap to open player"
            val coverUrl = prefs.getString("coverUrl", null).orEmpty()
            val playing = prefs.getBoolean("isPlaying", SongPlayer.isPlaying())

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val launchPi = PendingIntent.getActivity(
                context,
                1001,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val toggleIntent = Intent(context, EchoAdaptivePlayerWidget::class.java).apply {
                action = ACTION_TOGGLE_PLAY
            }
            val togglePi = PendingIntent.getBroadcast(
                context,
                1002,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            fun buildViews(artBitmap: android.graphics.Bitmap?): RemoteViews =
                RemoteViews(context.packageName, R.layout.widget_echo_adaptive_player).apply {
                    setTextViewText(R.id.echo_widget_title, title)
                    setTextViewText(R.id.echo_widget_artist, artist)
                    setTextViewText(R.id.echo_widget_play_btn, if (playing) "PAUSE" else "PLAY")
                    setOnClickPendingIntent(R.id.echo_widget_root, launchPi)
                    setOnClickPendingIntent(R.id.echo_widget_play_btn, togglePi)
                    if (artBitmap != null) {
                        setImageViewBitmap(R.id.echo_widget_cover, artBitmap)
                    } else {
                        setImageViewResource(R.id.echo_widget_cover, R.mipmap.ic_launcher)
                    }
                }

            val immediate = buildViews(null)
            ids.forEach { id -> manager.updateAppWidget(id, immediate) }

            if (coverUrl.startsWith("http")) {
                scope.launch {
                    val bmp = runCatching {
                        val conn = (URL(coverUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 4000
                            readTimeout = 4000
                        }
                        conn.inputStream.use { stream ->
                            EchoWidgetBitmapHelper.decodeBinderSafeBitmap(stream.readBytes())
                        }
                    }.getOrNull()
                    if (bmp != null) {
                        val withArt = buildViews(bmp)
                        ids.forEach { id -> manager.updateAppWidget(id, withArt) }
                    }
                }
            }
        }
    }
}
