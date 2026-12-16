package com.music.echo.metadata.models

import kotlinx.serialization.Serializable

@Serializable
enum class VersionType {
    ORIGINAL,
    REMIX,
    ACOUSTIC,
    LIVE,
    INSTRUMENTAL,
    KARAOKE,
    RADIO_EDIT,
    EXTENDED,
    REMASTERED,
    SLOWED,
    SPED_UP,
    COVER,
    DEMO,
    DELUXE,
    EXPLICIT,
    CLEAN,
    OTHER,
}

@Serializable
data class VersionInfo(
    val type: VersionType,
    val label: String,
)

@Serializable
data class CleanedMetadata(
    val title: String,
    val artists: List<String> = emptyList(),
    val featuredArtists: List<String> = emptyList(),
    val versions: List<VersionInfo> = emptyList(),
    val rawTitle: String = title,
    val rawArtist: String = artists.joinToString(", "),
) {
    fun toDisplayTitle(includeVersions: Boolean = true): String {
        val versionSuffix = if (includeVersions && versions.isNotEmpty()) {
            " (" + versions.joinToString(" • ") { it.label } + ")"
        } else {
            ""
        }
        return (title.trim() + versionSuffix).trim()
    }

    fun toSearchQuery(): String {
        val primaryArtist = artists.firstOrNull().orEmpty()
        return listOf(title.trim(), primaryArtist.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }
}
