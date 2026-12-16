package com.music.spotui.ui.screens

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.metrolist.spotify.Spotify
import com.music.spotui.ui.screens.SpotifyLogin.helper.openSpotifyInChromeCustomTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Official Spotify OAuth 2.0 Authorization Code with PKCE via Chrome Custom Tabs and a
 * local loopback HTTP redirect (`127.0.0.1:45891/callback`).
 */
object SpotifyOAuth {
    private const val PREF_NAME = "spotui_spotify_oauth"
    private const val KEY_CLIENT_ID = "client_id"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_EXPIRES_AT_MS = "expires_at_ms"

    private const val LOOPBACK_PORT = 45891
    const val REGISTERED_REDIRECT_URI = "http://127.0.0.1:$LOOPBACK_PORT/callback"

    private const val AUTHORIZE_URL = "https://accounts.spotify.com/authorize"
    private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
    private const val SCOPES =
        "user-read-private user-read-email user-library-read user-library-modify playlist-read-private playlist-read-collaborative playlist-modify-public playlist-modify-private user-read-recently-played user-top-read user-follow-read user-follow-modify"

    private val CLIENT_ID_REGEX = Regex("^[0-9a-fA-F]{32}$")

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isValidClientId(raw: String): Boolean = CLIENT_ID_REGEX.matches(raw.trim())

    fun clientId(context: Context): String =
        prefs(context).getString(KEY_CLIENT_ID, "").orEmpty()

    fun saveClientId(context: Context, raw: String): Boolean {
        val cleaned = raw.trim()
        prefs(context).edit().putString(KEY_CLIENT_ID, cleaned).apply()
        return isValidClientId(cleaned)
    }

    fun isSignedIn(context: Context): Boolean {
        val p = prefs(context)
        val access = p.getString(KEY_ACCESS_TOKEN, "").orEmpty()
        val refresh = p.getString(KEY_REFRESH_TOKEN, "").orEmpty()
        return access.isNotBlank() || refresh.isNotBlank()
    }

    fun accessToken(context: Context): String =
        prefs(context).getString(KEY_ACCESS_TOKEN, "").orEmpty()

    @Volatile
    private var activeServerSocket: ServerSocket? = null

    @Volatile
    private var activeLoginJob: Job? = null

    @Volatile
    private var cancelledByUser: Boolean = false

    internal fun trackLoginJob(job: Job) {
        activeLoginJob = job
    }

    internal fun clearLoginJob(job: Job?) {
        if (job == null || activeLoginJob === job) {
            activeLoginJob = null
        }
    }

    @JvmOverloads
    fun cancelLogin(context: Context? = null) {
        cancelledByUser = true
        activeLoginJob?.cancel()
        activeLoginJob = null
        val sock = activeServerSocket
        activeServerSocket = null
        runCatching { sock?.close() }
    }

    fun signOut(context: Context) {
        cancelLogin(context)
        prefs(context).edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT_MS)
            .apply()
    }

    internal suspend fun authorizeWithLoopback(
        context: Context,
        onStatus: (String) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val cid = clientId(context).trim()
        require(isValidClientId(cid)) { "Enter a valid 32-character Spotify Client ID." }

        cancelledByUser = false
        val verifier = generateCodeVerifier()
        val challenge = generateCodeChallenge(verifier)
        val state = generateRandomUrlSafe(24)

        val serverSocket = ServerSocket(LOOPBACK_PORT, 4, InetAddress.getByName("127.0.0.1")).apply {
            soTimeout = 180_000
        }
        activeServerSocket = serverSocket

        try {
            val authUri = Uri.parse(AUTHORIZE_URL).buildUpon()
                .appendQueryParameter("client_id", cid)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("redirect_uri", REGISTERED_REDIRECT_URI)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("state", state)
                .appendQueryParameter("scope", SCOPES)
                .build()
                .toString()

            withContext(Dispatchers.Main) {
                onStatus("Complete Spotify approval in your browser…")
                openSpotifyInChromeCustomTab(context, authUri)
            }

            val code = withTimeout(180_000L) {
                waitForLoopbackAuthCode(serverSocket, state)
            }
            withContext(Dispatchers.Main) {
                onStatus("Exchanging authorization code for token…")
            }
            exchangeAuthorizationCode(context, cid, code, verifier)
            true
        } catch (t: Throwable) {
            if (cancelledByUser || t is CancellationException) {
                throw CancellationException("Spotify OAuth sign-in cancelled")
            }
            throw t
        } finally {
            if (activeServerSocket === serverSocket) {
                activeServerSocket = null
            }
            runCatching { serverSocket.close() }
        }
    }

    private fun waitForLoopbackAuthCode(server: ServerSocket, expectedState: String): String {
        while (true) {
            val socket = server.accept()
            socket.use { client ->
                client.soTimeout = 5_000
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine().orEmpty()
                val path = requestLine.split(" ").getOrNull(1).orEmpty()
                if (!path.startsWith("/callback")) {
                    writeHttpResponse(client, "404 Not Found", "<html><body>Not found</body></html>")
                    return@use
                }
                val parsed = Uri.parse("http://127.0.0.1$path")
                val err = parsed.getQueryParameter("error")
                val returnedState = parsed.getQueryParameter("state").orEmpty()
                val code = parsed.getQueryParameter("code").orEmpty()

                if (!err.isNullOrBlank()) {
                    writeHttpResponse(client, "400 Bad Request", "<html><body><h3>Spotify authorization declined ($err). You may close this tab.</h3></body></html>")
                    error("Spotify OAuth denied: $err")
                }
                if (returnedState != expectedState || code.isBlank()) {
                    writeHttpResponse(client, "400 Bad Request", "<html><body><h3>Invalid OAuth state or missing code.</h3></body></html>")
                    error("Invalid OAuth callback state")
                }
                writeHttpResponse(
                    client,
                    "200 OK",
                    "<html><body style='font-family:sans-serif;background:#0B0E14;color:#fff;text-align:center;padding:32px'><h2>SpotUI Connected</h2><p>You may return to SpotUI now.</p></body></html>",
                )
                return code
            }
        }
    }

    private fun writeHttpResponse(socket: java.net.Socket, status: String, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(headers.toByteArray(Charsets.US_ASCII))
            write(bytes)
            flush()
        }
    }

    private fun exchangeAuthorizationCode(
        context: Context,
        clientId: String,
        code: String,
        verifier: String,
    ) {
        val bodyParams = listOf(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to REGISTERED_REDIRECT_URI,
            "client_id" to clientId,
            "code_verifier" to verifier,
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

        val conn = (URI(TOKEN_URL).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            conn.outputStream.use { it.write(bodyParams.toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                error("Token exchange HTTP $status: $text")
            }
            val json = JSONObject(text)
            val accessToken = json.optString("access_token").trim()
            val refreshToken = json.optString("refresh_token").trim()
            val expiresInSec = json.optLong("expires_in", 3600L)
            require(accessToken.isNotBlank()) { "Spotify token response missing access_token" }

            prefs(context).edit()
                .putString(KEY_ACCESS_TOKEN, accessToken)
                .apply {
                    if (refreshToken.isNotBlank()) putString(KEY_REFRESH_TOKEN, refreshToken)
                }
                .putLong(KEY_EXPIRES_AT_MS, System.currentTimeMillis() + expiresInSec * 1000L)
                .apply()

            Spotify.accessToken = accessToken
        } finally {
            conn.disconnect()
        }
    }

    private fun generateCodeVerifier(): String = generateRandomUrlSafe(64)

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun generateRandomUrlSafe(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}

internal fun processOAuthLogin(
    context: Context,
    scope: CoroutineScope,
    setProcessing: (Boolean) -> Unit,
    setStatus: (String) -> Unit,
    setError: (Boolean) -> Unit,
    onComplete: (Boolean) -> Unit,
    onSuccess: () -> Unit,
) {
    SpotifyOAuth.cancelLogin(context)
    setProcessing(true)
    setError(false)
    setStatus("Starting Spotify OAuth PKCE server…")
    val job = scope.launch {
        try {
            val ok = SpotifyOAuth.authorizeWithLoopback(context, onStatus = setStatus)
            if (ok) {
                setStatus("Spotify OAuth connected!")
                onComplete(true)
                onSuccess()
            } else {
                setError(true)
                setStatus("Spotify OAuth did not complete.")
                onComplete(false)
            }
        } catch (cancelled: CancellationException) {
            setStatus("Spotify OAuth sign-in cancelled.")
            onComplete(false)
            throw cancelled
        } catch (err: Throwable) {
            setError(true)
            setStatus("OAuth failed: ${err.message ?: err.javaClass.simpleName}")
            onComplete(false)
        } finally {
            SpotifyOAuth.clearLoginJob(coroutineContext[Job])
            setProcessing(false)
        }
    }
    SpotifyOAuth.trackLoginJob(job)
}
