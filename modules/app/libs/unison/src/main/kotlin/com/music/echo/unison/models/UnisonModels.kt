package com.music.echo.unison.models

import kotlinx.serialization.Serializable

@Serializable
data class UnisonEntry(
    val id: String = "",
    val videoId: String? = null,
    val title: String = "",
    val artist: String = "",
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val duration: Int = 0,
)

@Serializable
data class UnisonResponse(
    val entry: UnisonEntry? = null,
)

@Serializable
data class UnisonSearchResponse(
    val results: List<UnisonEntry> = emptyList(),
)
