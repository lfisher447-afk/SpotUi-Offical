package com.metrolist.innertube.models

import kotlinx.serialization.Serializable

@Serializable
data class Runs(
    val runs: List<Run>?,
)

@Serializable
data class Run(
    val text: String,
    val navigationEndpoint: NavigationEndpoint?,
) {
    val cleanText: String
        get() = com.music.echo.metadata.cleaner.ApiText.clean(text)
}

fun List<Run>.splitBySeparator(): List<List<Run>> {
    val res = mutableListOf<List<Run>>()
    var tmp = mutableListOf<Run>()
    forEach { run ->
        val cleaned = run.cleanText
        if (cleaned == "•") {
            res.add(tmp)
            tmp = mutableListOf()
        } else {
            tmp.add(run.copy(text = cleaned))
        }
    }
    res.add(tmp)
    return res
}

fun List<Run>.splitArtistsByConjunction(): List<Run> {
    val result = mutableListOf<Run>()
    val words = ArtistConjunctions.conjunctions
    val conjunctionPattern = Regex(
        if (words.isNotEmpty()) " (${words.joinToString("|") { Regex.escape(it) }}) | & "
        else " & ",
        RegexOption.IGNORE_CASE
    )
    forEach { run ->
        val text = run.cleanText
        if (text.isBlank() ||
            text.equals("amp;", ignoreCase = true) ||
            text.equals("&", ignoreCase = true) ||
            text == "•" ||
            text == "," ||
            words.any { text.equals(it, ignoreCase = true) }
        ) {
            return@forEach
        }
        if (text.contains(conjunctionPattern)) {
            val parts = text.split(conjunctionPattern)
            parts.forEachIndexed { index, part ->
                val p = com.music.echo.metadata.cleaner.ApiText.clean(part)
                if (p.isNotBlank() && !p.equals("amp;", ignoreCase = true)) {
                    result.add(Run(p, if (index == 0) run.navigationEndpoint else null))
                }
            }
        } else {
            result.add(run.copy(text = text))
        }
    }
    return result
}

object ArtistConjunctions {
    var conjunctions: List<String> = listOf("and")
}

fun List<List<Run>>.clean(): List<List<Run>> {
    val firstGroup = getOrNull(0) ?: return this
    val hasArtistSignals = firstGroup.any { it.navigationEndpoint != null } ||
        firstGroup.any { it.text.contains(" & ") } ||
        ArtistConjunctions.conjunctions.any { conj ->
            firstGroup.any { it.text.trim().equals(conj, ignoreCase = true) }
        }
    return if (hasArtistSignals) this else drop(1)
}

fun List<Run>.oddElements() =
    filterIndexed { index, _ ->
        index % 2 == 0
    }
