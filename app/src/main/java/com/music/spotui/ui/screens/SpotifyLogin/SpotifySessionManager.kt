package com.music.spotui.ui.screens.SpotifyLogin

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.metrolist.spotify.Spotify
import com.metrolist.spotify.SpotifyAuth
import com.music.spotui.data.api.SpotifySession
import com.music.spotui.data.api.SpotifyTokenProvider
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Snapshot of a persisted Spotify web session.
 *
 * [spDc] / [spKey] are the login cookies. The remaining fields are a cache of the last token and
 * profile fetched for that exact account.
 */
data class SpotifySessionData(
    val spDc: String,
    val spKey: String? = null,
    val accessToken: String? = null,
    val expiresAt: Long = 0L,
    val accountName: String? = null,
    val accountAvatarUrl: String? = null,
)

/**
 * Manages Spotify session state, persistence and token refreshes for the login / import flow.
 *
 * Built on SpotUi's own storage instead of Echo's DataStore keys:
 *  - the `sp_dc` / `sp_key` cookies stay in [SpotifySession], the single source of truth that
 *    [SpotifyTokenProvider] and the rest of the app already read;
 *  - the cached token and profile live in a small separate SharedPreferences file and are tagged
 *    with a fingerprint of the `sp_dc` they belong to, so a token is never served for a different
 *    account if the cookie is changed by another login path.
 */
object SpotifySessionManager {
    private const val TAG = "SpotifySessionManager"
    private const val PREFS = "spotify_session_profile"
    private const val KEY_OWNER = "owner"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_EXPIRES_AT = "expires_at"
    private const val KEY_ACCOUNT_NAME = "account_name"
    private const val KEY_ACCOUNT_AVATAR = "account_avatar_url"

    private const val TOKEN_EXPIRY_GRACE_MS = 60_000L
    private const val MIN_REFRESH_DELAY_MS = 30_000L
    private const val MAX_REFRESH_DELAY_MS = 15 * 60_000L
    private const val RETRY_DELAY_MS = 60_000L

    private val refreshMutex = Mutex()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var autoRefreshJob: Job? = null

    /** Runs [block] on an application-lifetime scope, so it survives leaving a screen. */
    fun launch(block: suspend CoroutineScope.() -> Unit): Job = appScope.launch(block = block)

    /**
     * Hydrates the saved session at cold start and keeps the access token fresh in the
     * background. Safe to call more than once; only one refresh loop is ever running.
     */
    fun installAutoRefresh(context: Context) {
        val app = context.applicationContext
        SpotifyTokenProvider.syncAuthState(app)
        synchronized(this) {
            if (autoRefreshJob?.isActive == true) return
            autoRefreshJob =
                appScope.launch {
                    while (isActive) {
                        val waitMs =
                            try {
                                if (!SpotifySession.hasSession(app)) {
                                    MAX_REFRESH_DELAY_MS
                                } else {
                                    val token = getValidAccessToken(app)
                                    if (token.isNullOrBlank()) RETRY_DELAY_MS else nextRefreshDelayMs(app)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                Log.w(TAG, "Background token refresh failed", e)
                                RETRY_DELAY_MS
                            }
                        delay(waitMs)
                    }
                }
        }
    }

    suspend fun getSession(context: Context): SpotifySessionData? =
        withContext(Dispatchers.IO) { readSession(context.applicationContext) }

    suspend fun saveSession(
        context: Context,
        session: SpotifySessionData,
    ) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val spDc = session.spDc.trim()
        require(spDc.isNotBlank()) { "Empty Spotify session" }

        SpotifySession.setSpDc(app, spDc, session.spKey.orEmpty())
        profilePrefs(app)
            .edit()
            .putString(KEY_OWNER, fingerprint(spDc))
            .putOrRemove(KEY_ACCESS_TOKEN, session.accessToken)
            .putLong(KEY_EXPIRES_AT, session.expiresAt)
            .putOrRemove(KEY_ACCOUNT_NAME, session.accountName)
            .putOrRemove(KEY_ACCOUNT_AVATAR, session.accountAvatarUrl)
            .apply()
        SpotifyTokenProvider.syncAuthState(app)
    }

    suspend fun clearSession(context: Context) {
        val app = context.applicationContext
        withContext(Dispatchers.IO) {
            SpotifySession.setSpDc(app, "") // also clears sp_key and SpotifyTokenProvider
            profilePrefs(app).edit().clear().apply()
            Spotify.accessToken = null
            SpotifyTokenProvider.syncAuthState(app)
        }
        // WebView cookie APIs must be used from the main thread.
        withContext(Dispatchers.Main) {
            runCatching { clearSpotifyWebCookies() }
                .onFailure { Log.w(TAG, "Could not clear Spotify WebView cookies", it) }
        }
    }

    /**
     * Returns an active, non-expired access token. If the cached token is expired or missing it is
     * refreshed from the persisted `sp_dc` cookie. A rejected cookie (HTTP 401) ends the session.
     */
    suspend fun getValidAccessToken(context: Context): String? =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            refreshMutex.withLock {
                val session = readSession(app) ?: return@withLock null

                val cached = session.accessToken
                if (!cached.isNullOrBlank() &&
                    session.expiresAt > System.currentTimeMillis() + TOKEN_EXPIRY_GRACE_MS
                ) {
                    Spotify.accessToken = cached
                    return@withLock cached
                }

                try {
                    val token = SpotifyAuth.fetchAccessToken(session.spDc, session.spKey.orEmpty()).getOrThrow()
                    check(!token.isAnonymous && token.accessToken.isNotBlank()) { "Invalid Spotify token" }
                    // The user may have logged out or switched account while the request ran.
                    if (SpotifySession.spDc(app) != session.spDc) return@withLock null

                    Spotify.accessToken = token.accessToken
                    profilePrefs(app)
                        .edit()
                        .putString(KEY_OWNER, fingerprint(session.spDc))
                        .putString(KEY_ACCESS_TOKEN, token.accessToken)
                        .putLong(KEY_EXPIRES_AT, token.accessTokenExpirationTimestampMs)
                        .apply()
                    token.accessToken
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to refresh Spotify access token", e)
                    if ((e as? Spotify.SpotifyException)?.statusCode == 401 &&
                        SpotifySession.spDc(app) == session.spDc
                    ) {
                        clearSession(app)
                    }
                    null
                }
            }
        }

    private fun readSession(app: Context): SpotifySessionData? {
        val spDc = SpotifySession.spDc(app)
        if (spDc.isBlank()) return null

        val prefs = profilePrefs(app)
        // Cached token/profile only count if they were saved for this exact sp_dc.
        val owned = prefs.getString(KEY_OWNER, null) == fingerprint(spDc)
        return SpotifySessionData(
            spDc = spDc,
            spKey = SpotifySession.spKey(app).ifBlank { null },
            accessToken = if (owned) prefs.getString(KEY_ACCESS_TOKEN, null) else null,
            expiresAt = if (owned) prefs.getLong(KEY_EXPIRES_AT, 0L) else 0L,
            accountName = if (owned) prefs.getString(KEY_ACCOUNT_NAME, null) else null,
            accountAvatarUrl = if (owned) prefs.getString(KEY_ACCOUNT_AVATAR, null) else null,
        )
    }

    /** Sleep until just inside the refresh window, so the next check actually refreshes. */
    private fun nextRefreshDelayMs(app: Context): Long {
        val expiresAt = readSession(app)?.expiresAt ?: return RETRY_DELAY_MS
        val untilRefreshWindow = expiresAt - TOKEN_EXPIRY_GRACE_MS - System.currentTimeMillis() + 1_000L
        return untilRefreshWindow.coerceIn(MIN_REFRESH_DELAY_MS, MAX_REFRESH_DELAY_MS)
    }

    private fun profilePrefs(app: Context): SharedPreferences =
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun SharedPreferences.Editor.putOrRemove(
        key: String,
        value: String?,
    ): SharedPreferences.Editor = if (value.isNullOrBlank()) remove(key) else putString(key, value)

    private fun fingerprint(spDc: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(spDc.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
