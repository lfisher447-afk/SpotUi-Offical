package org.eclipse.Mrbean.client

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.metrolist.innertube.network.AuthSessionStore
import com.metrolist.innertube.network.DnsOverHttpsPreset
import java.io.IOException

/**
 * Concrete Media3 transport owner for MrBean settings.
 *
 * Reuses the cached, HTTP/2-multiplexed OkHttpClient and connection pool from
 * [MrbeanDownloadClient] so playback and cache preloads never allocate fresh sockets
 * or TLS handshakes per track, while providing offline awareness and bounded retries.
 */
object MrbeanMediaDataSource {
    private val USER_AGENT = "Spotui-MrBean/${com.music.spotui.BuildConfig.VERSION_NAME} (Android Media3)"

    fun isNetworkConnected(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun upstreamFactory(context: Context): DataSource.Factory {
        val snapshot = MrbeanNetworkSettings.snapshot(context)
        val hasCustomNetwork =
            AuthSessionStore.dnsPreset != DnsOverHttpsPreset.SYSTEM ||
                AuthSessionStore.okHttpProxy() != null
        if (!snapshot.enabled && !hasCustomNetwork) {
            return DefaultHttpDataSource.Factory()
                .setUserAgent(USER_AGENT)
                .setConnectTimeoutMs(snapshot.connectTimeoutMs)
                .setReadTimeoutMs(snapshot.readTimeoutMs)
                .setAllowCrossProtocolRedirects(true)
        }
        val client = MrbeanDownloadClient.playbackOkHttpClient(context)
        return OkHttpDataSource.Factory(client)
            .setUserAgent(USER_AGENT)
            .setDefaultRequestProperties(
                mapOf(
                    "Accept" to "*/*",
                    "Accept-Encoding" to "identity",
                    "Cache-Control" to "no-transform",
                ),
            )
    }

    fun buildLoadErrorHandlingPolicy(context: Context): LoadErrorHandlingPolicy {
        val offline = !isNetworkConnected(context)
        return object : DefaultLoadErrorHandlingPolicy(if (offline) 1 else 3) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val err = loadErrorInfo.exception
                if (!isNetworkConnected(context) || err is PlaybackException) {
                    return androidx.media3.common.C.TIME_UNSET
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }

            override fun getMinimumLoadableRetryCount(dataType: Int): Int {
                return if (!isNetworkConnected(context)) 1 else 3
            }
        }
    }
}
