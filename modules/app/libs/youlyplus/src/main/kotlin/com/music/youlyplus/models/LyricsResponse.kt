package com.music.youlyplus.models

import kotlinx.serialization.Serializable

@Serializable
data class Syllable(
    val time: Long = 0L,
    val duration: Long = 0L,
    val text: String = "",
    val isBackground: Boolean = false,
)

@Serializable
data class LyricsItem(
    val time: Long = 0L,
    val duration: Long = 0L,
    val text: String = "",
    val syllabus: List<Syllable>? = null,
)

@Serializable
data class LyricsResponse(
    val type: String? = null,
    val lyrics: List<LyricsItem> = emptyList(),
)
