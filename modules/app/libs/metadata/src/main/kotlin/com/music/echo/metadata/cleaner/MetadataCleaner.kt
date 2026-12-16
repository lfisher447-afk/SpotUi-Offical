package com.music.echo.metadata.cleaner

import com.music.echo.metadata.models.CleanedMetadata
import com.music.echo.metadata.models.VersionInfo
import com.music.echo.metadata.models.VersionType
import java.text.Normalizer

object CleanerRules {
    val junkBracketPatterns = listOf(
        Regex("""(?i)\s*[\(\[](?:official\s+)?(?:music\s+)?(?:hd\s+|4k\s+)?(?:video|audio|lyric\s*video|lyrics|visualizer|mv|m/v|hq|hd|4k|uhd|audio\s+only|full\s+song|explicit|clean\s+version|out\s+now|topic|vevo)[\)\]]"""),
        Regex("""(?i)\s*[\(\[]\s*(?:prod\.?|produced)\s+by\s+[^\)\]]+[\)\]]"""),
        Regex("""(?i)\s*\|\s*(?:official|music|video|audio|lyrics|hd|4k).*$"""),
    )

    val channelSuffixRegex = Regex("""(?i)\s*(?:-\s*topic|vevo|official|music\s+channel|records|recordings|entertainment)$""")
    val featRegex = Regex("""(?i)(?:\s+[\(\[]?\s*(?:feat\.?|ft\.?|featuring|with)\s+([^\)\]]+)[\)\]]?)""")

    val versionPatterns: List<Pair<Regex, Pair<VersionType, String>>> = listOf(
        Regex("""(?i)\b(?:slowed(?:\s*(?:\+|&|and)\s*reverb)?)\b""") to (VersionType.SLOWED to "Slowed"),
        Regex("""(?i)\b(?:sped\s*up|nightcore|speed\s*up)\b""") to (VersionType.SPED_UP to "Sped Up"),
        Regex("""(?i)\b(?:remix|bootleg|flip|rework|vip\s*mix)\b""") to (VersionType.REMIX to "Remix"),
        Regex("""(?i)\b(?:acoustic|unplugged)\b""") to (VersionType.ACOUSTIC to "Acoustic"),
        Regex("""(?i)\b(?:live(?:\s+at|\s+from|\s+in|\s+version|\s+session)?)\b""") to (VersionType.LIVE to "Live"),
        Regex("""(?i)\b(?:instrumental)\b""") to (VersionType.INSTRUMENTAL to "Instrumental"),
        Regex("""(?i)\b(?:karaoke)\b""") to (VersionType.KARAOKE to "Karaoke"),
        Regex("""(?i)\b(?:radio\s*edit)\b""") to (VersionType.RADIO_EDIT to "Radio Edit"),
        Regex("""(?i)\b(?:extended(?:\s*mix|\s*version)?)\b""") to (VersionType.EXTENDED to "Extended"),
        Regex("""(?i)\b(?:remaster(?:ed)?(?:\s*\d{4})?)\b""") to (VersionType.REMASTERED to "Remastered"),
        Regex("""(?i)\b(?:cover)\b""") to (VersionType.COVER to "Cover"),
        Regex("""(?i)\b(?:demo)\b""") to (VersionType.DEMO to "Demo"),
        Regex("""(?i)\b(?:deluxe)\b""") to (VersionType.DELUXE to "Deluxe"),
    )
}

data class TitleArtistSplit(
    val title: String,
    val artists: List<String>,
)

data class TagExtractionResult(
    val cleanedTitle: String,
    val featuredArtists: List<String>,
    val versions: List<VersionInfo>,
)

object MetadataCleaner {
    fun clean(rawTitle: String, rawArtist: String = ""): CleanedMetadata {
        val sanitizedTitle = sanitizeUnicode(ApiText.clean(rawTitle))
        val sanitizedArtist = scrubChannelJunk(sanitizeUnicode(ApiText.clean(rawArtist)))

        val split = splitArtistTitle(sanitizedTitle, sanitizedArtist)
        val extracted = extractTagsAndVersions(split.title)
        val normalizedArtists = split.artists
            .flatMap { it.split(Regex("""\s*(?:,|&|×|x\s+|and\s+)\s*""", RegexOption.IGNORE_CASE)) }
            .map { scrubChannelJunk(it).trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }

        return CleanedMetadata(
            title = extracted.cleanedTitle.ifBlank { sanitizedTitle },
            artists = normalizedArtists,
            featuredArtists = extracted.featuredArtists,
            versions = extracted.versions,
            rawTitle = rawTitle,
            rawArtist = rawArtist,
        )
    }

    fun sanitizeUnicode(input: String): String {
        if (input.isBlank()) return ""
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFKC)
        return normalized
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u2013', '-')
            .replace('\u2014', '-')
            .replace(Regex("""[\u200B-\u200D\uFEFF]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun splitArtistTitle(title: String, artist: String): TitleArtistSplit {
        val cleanArtist = artist.trim()
        val separators = listOf(" - ", " – ", " — ", " : ")
        for (sep in separators) {
            val idx = title.indexOf(sep)
            if (idx > 1 && idx < title.length - sep.length - 1) {
                val left = title.substring(0, idx).trim()
                val right = title.substring(idx + sep.length).trim()
                if (cleanArtist.isBlank()) {
                    return TitleArtistSplit(title = right, artists = listOf(left))
                }
                if (left.equals(cleanArtist, ignoreCase = true) ||
                    cleanArtist.contains(left, ignoreCase = true)
                ) {
                    return TitleArtistSplit(title = right, artists = listOf(cleanArtist))
                }
            }
        }
        val artists = if (cleanArtist.isNotBlank()) listOf(cleanArtist) else emptyList()
        return TitleArtistSplit(title = title, artists = artists)
    }

    fun extractTagsAndVersions(title: String): TagExtractionResult {
        var working = title
        val featured = mutableListOf<String>()
        val versions = mutableListOf<VersionInfo>()

        CleanerRules.featRegex.findAll(working).forEach { match ->
            val rawFeat = match.groupValues.getOrNull(1).orEmpty()
            rawFeat.split(Regex("""\s*(?:,|&|\band\b)\s*""", RegexOption.IGNORE_CASE))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { featured += it }
        }
        working = CleanerRules.featRegex.replace(working, " ")

        for (junk in CleanerRules.junkBracketPatterns) {
            working = junk.replace(working, " ")
        }

        val bracketed = Regex("""[\(\[]([^\)\]]+)[\)\]]""")
        working = bracketed.replace(working) { match ->
            val inside = match.groupValues[1].trim()
            var matchedVersion: VersionInfo? = null
            for ((regex, info) in CleanerRules.versionPatterns) {
                if (regex.containsMatchIn(inside)) {
                    matchedVersion = VersionInfo(info.first, inside.ifBlank { info.second })
                    break
                }
            }
            if (matchedVersion != null) {
                if (versions.none { it.type == matchedVersion.type }) {
                    versions += matchedVersion
                }
                " "
            } else {
                match.value
            }
        }

        working = working.replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd('-', '|', '/')
            .trim()

        return TagExtractionResult(
            cleanedTitle = working,
            featuredArtists = featured.distinctBy { it.lowercase() },
            versions = versions,
        )
    }

    fun scrubChannelJunk(artist: String): String {
        if (artist.isBlank()) return ""
        return CleanerRules.channelSuffixRegex.replace(artist.trim(), "").trim()
    }

    fun splitCamelCase(input: String): String =
        input.replace(Regex("""(?<=[a-z])(?=[A-Z])"""), " ").trim()
}
