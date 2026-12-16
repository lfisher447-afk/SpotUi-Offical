package com.music.spotui.ui.screens.SpotifyLogin

import android.content.Context

/** Account details captured by the YouTube Music WebView login. */
data class SavedYtAccountData(
    val name: String,
    val email: String,
    val channelHandle: String,
    val cookie: String,
    val visitorData: String,
    val dataSyncId: String,
    val avatarUrl: String,
)

/**
 * Stores the profile and session identifiers of the signed-in YouTube Music account.
 * The cookie is deliberately not written here: `setYoutubeCookie` already persists it.
 */
object LoginPreferenceKeys {
    private const val PREF_NAME = "spotui_yt_account"
    const val VISITOR_DATA_KEY = "visitor_data"
    const val DATA_SYNC_ID_KEY = "data_sync_id"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getString(context: Context, key: String): String =
        prefs(context).getString(key, "").orEmpty()

    fun upsertYtAccount(context: Context, account: SavedYtAccountData) {
        prefs(context).edit()
            .putString("name", account.name)
            .putString("email", account.email)
            .putString("channel_handle", account.channelHandle)
            .putString("avatar_url", account.avatarUrl)
            .putString(VISITOR_DATA_KEY, account.visitorData)
            .putString(DATA_SYNC_ID_KEY, account.dataSyncId)
            .apply()
    }
}
