package com.music.spotui.translator

import java.text.Normalizer
import java.util.Locale

data class LexiconMatch(
    val detectedLangCode: String,
    val englishMeaning: String,
)

/**
 * Ultra-fast (<1ms) offline tactical FPS / Battle Royale / MOBA squad voice callout dictionary.
 * Covers Call of Duty: Mobile, PUBG Mobile, Valorant, Apex Legends, and Free Fire voice chat callouts
 * across Spanish, Russian, Arabic, French, Portuguese, German, Japanese, Korean, Chinese, Turkish, Italian, and Polish,
 * with exact lookup plus diacritic-insensitive partial & multi-token phrase matching.
 */
object GamingCalloutLexicon {
    private val exactEntries: Map<String, LexiconMatch> = mapOf(
        // Spanish
        "enemigo" to LexiconMatch("es", "Enemy"),
        "enemigo aqui" to LexiconMatch("es", "Enemy here"),
        "enemigos aqui" to LexiconMatch("es", "Enemies here!"),
        "arriba" to LexiconMatch("es", "Above / Upstairs"),
        "abajo" to LexiconMatch("es", "Below / Downstairs"),
        "izquierda" to LexiconMatch("es", "Left"),
        "a la izquierda" to LexiconMatch("es", "On the left"),
        "derecha" to LexiconMatch("es", "Right"),
        "a la derecha" to LexiconMatch("es", "On the right"),
        "atras" to LexiconMatch("es", "Behind us"),
        "atrás" to LexiconMatch("es", "Behind us"),
        "detras" to LexiconMatch("es", "Behind us!"),
        "enfrente" to LexiconMatch("es", "Ahead / Front"),
        "recargando" to LexiconMatch("es", "Reloading"),
        "francotirador" to LexiconMatch("es", "Sniper!"),
        "granada" to LexiconMatch("es", "Grenade!"),
        "humo" to LexiconMatch("es", "Smoke out!"),
        "cegadora" to LexiconMatch("es", "Flashbang!"),
        "cuidado" to LexiconMatch("es", "Watch out!"),
        "ayuda" to LexiconMatch("es", "Help me!"),
        "ayudame" to LexiconMatch("es", "Help me!"),
        "ayúdame" to LexiconMatch("es", "Help me!"),
        "reviveme" to LexiconMatch("es", "Revive me"),
        "revíveme" to LexiconMatch("es", "Revive me"),
        "uno menos" to LexiconMatch("es", "One down"),
        "tumbado" to LexiconMatch("es", "Knocked one"),
        "poca vida" to LexiconMatch("es", "One-shot / Low HP"),
        "un tiro" to LexiconMatch("es", "One-shot!"),
        "necesito municion" to LexiconMatch("es", "Need ammo"),
        "necesito balas" to LexiconMatch("es", "Need ammo"),
        "necesito curas" to LexiconMatch("es", "Need heals"),
        "sin balas" to LexiconMatch("es", "Out of ammo!"),
        "vamos" to LexiconMatch("es", "Let's push!"),
        "pusheen" to LexiconMatch("es", "Push them!"),
        "espera" to LexiconMatch("es", "Hold / Wait"),
        "cubre" to LexiconMatch("es", "Cover me"),
        "cubreme" to LexiconMatch("es", "Cover me!"),
        "rotamos" to LexiconMatch("es", "Let's rotate"),
        "hola amigos" to LexiconMatch("es", "Hello friends"),
        // Russian
        "справа" to LexiconMatch("ru", "On the right"),
        "слева" to LexiconMatch("ru", "On the left"),
        "сзади" to LexiconMatch("ru", "Behind us!"),
        "сверху" to LexiconMatch("ru", "Above / Roof"),
        "снизу" to LexiconMatch("ru", "Below"),
        "враг" to LexiconMatch("ru", "Enemy"),
        "враг рядом" to LexiconMatch("ru", "Enemy close!"),
        "снайпер" to LexiconMatch("ru", "Sniper!"),
        "граната" to LexiconMatch("ru", "Grenade!"),
        "смок" to LexiconMatch("ru", "Smoke!"),
        "флешка" to LexiconMatch("ru", "Flashbang!"),
        "перезарядка" to LexiconMatch("ru", "Reloading"),
        "помоги" to LexiconMatch("ru", "Help me!"),
        "подними" to LexiconMatch("ru", "Revive me!"),
        "осторожно" to LexiconMatch("ru", "Watch out!"),
        "пуш" to LexiconMatch("ru", "Push now!"),
        "рашим" to LexiconMatch("ru", "Rush in!"),
        "минус один" to LexiconMatch("ru", "One down"),
        "лоу хп" to LexiconMatch("ru", "Low HP / One-shot"),
        "патроны нужны" to LexiconMatch("ru", "Need ammo"),
        "хил нужен" to LexiconMatch("ru", "Need heals"),
        "прикрой" to LexiconMatch("ru", "Cover me"),
        // Arabic
        "يلا" to LexiconMatch("ar", "Let's go!"),
        "يمين" to LexiconMatch("ar", "Right"),
        "يسار" to LexiconMatch("ar", "Left"),
        "ورا" to LexiconMatch("ar", "Behind you!"),
        "فوق" to LexiconMatch("ar", "Above / Roof"),
        "تحت" to LexiconMatch("ar", "Below"),
        "قناص" to LexiconMatch("ar", "Sniper!"),
        "انتبه" to LexiconMatch("ar", "Watch out!"),
        "ساعدني" to LexiconMatch("ar", "Help me!"),
        "واحد طاح" to LexiconMatch("ar", "Knocked one"),
        "دمه قليل" to LexiconMatch("ar", "One-shot / Low HP"),
        "بش" to LexiconMatch("ar", "Push!"),
        "تعال" to LexiconMatch("ar", "Come here"),
        "طلق" to LexiconMatch("ar", "Need ammo"),
        // French
        "à gauche" to LexiconMatch("fr", "Left"),
        "a gauche" to LexiconMatch("fr", "Left"),
        "à droite" to LexiconMatch("fr", "Right"),
        "a droite" to LexiconMatch("fr", "Right"),
        "derrière" to LexiconMatch("fr", "Behind us!"),
        "derriere" to LexiconMatch("fr", "Behind us!"),
        "en haut" to LexiconMatch("fr", "Above / Upstairs"),
        "en bas" to LexiconMatch("fr", "Below"),
        "ennemi" to LexiconMatch("fr", "Enemy!"),
        "sniper" to LexiconMatch("fr", "Sniper!"),
        "grenade" to LexiconMatch("fr", "Grenade!"),
        "je recharge" to LexiconMatch("fr", "Reloading"),
        "aidez moi" to LexiconMatch("fr", "Help me!"),
        "aidez-moi" to LexiconMatch("fr", "Help me!"),
        "couvre moi" to LexiconMatch("fr", "Cover me!"),
        "un mort" to LexiconMatch("fr", "One down"),
        "low hp" to LexiconMatch("fr", "Low HP!"),
        // Portuguese
        "esquerda" to LexiconMatch("pt", "Left"),
        "direita" to LexiconMatch("pt", "Right"),
        "atrás" to LexiconMatch("pt", "Behind us"),
        "atras" to LexiconMatch("pt", "Behind us"),
        "em cima" to LexiconMatch("pt", "Above / Upstairs"),
        "inimigo" to LexiconMatch("pt", "Enemy"),
        "recarregando" to LexiconMatch("pt", "Reloading"),
        "me ajuda" to LexiconMatch("pt", "Help me!"),
        "me levanta" to LexiconMatch("pt", "Revive me!"),
        "deitei um" to LexiconMatch("pt", "Knocked one"),
        "miado" to LexiconMatch("pt", "Low HP / One-shot"),
        "bora" to LexiconMatch("pt", "Let's push!"),
        // German
        "links" to LexiconMatch("de", "Left"),
        "rechts" to LexiconMatch("de", "Right"),
        "hinter uns" to LexiconMatch("de", "Behind us!"),
        "oben" to LexiconMatch("de", "Above"),
        "achtung" to LexiconMatch("de", "Watch out!"),
        "nachladen" to LexiconMatch("de", "Reloading"),
        "gegner" to LexiconMatch("de", "Enemy!"),
        "hilfe" to LexiconMatch("de", "Help me!"),
        "pushen" to LexiconMatch("de", "Push now!"),
        // Japanese / Korean / Chinese / Turkish / Polish / Italian
        "助けて" to LexiconMatch("ja", "Help me!"),
        "後ろ" to LexiconMatch("ja", "Behind us!"),
        "右" to LexiconMatch("ja", "Right"),
        "左" to LexiconMatch("ja", "Left"),
        "敵" to LexiconMatch("ja", "Enemy!"),
        "リロード" to LexiconMatch("ja", "Reloading"),
        "ロー" to LexiconMatch("ja", "Low HP!"),
        "도와줘" to LexiconMatch("ko", "Help me!"),
        "뒤에" to LexiconMatch("ko", "Behind us!"),
        "오른쪽" to LexiconMatch("ko", "Right"),
        "왼쪽" to LexiconMatch("ko", "Left"),
        "적" to LexiconMatch("ko", "Enemy!"),
        "右边" to LexiconMatch("zh", "Right"),
        "左边" to LexiconMatch("zh", "Left"),
        "后面" to LexiconMatch("zh", "Behind us!"),
        "前面有人" to LexiconMatch("zh", "Enemy ahead!"),
        "救我" to LexiconMatch("zh", "Revive / Help me!"),
        "残血" to LexiconMatch("zh", "One-shot / Low HP"),
        "arkamda" to LexiconMatch("tr", "Behind me!"),
        "dikkat" to LexiconMatch("tr", "Watch out!"),
        "yardım" to LexiconMatch("tr", "Help me!"),
        "yardim" to LexiconMatch("tr", "Help me!"),
        "solda" to LexiconMatch("tr", "On the left"),
        "sagda" to LexiconMatch("tr", "On the right"),
        "sağda" to LexiconMatch("tr", "On the right"),
        "za nami" to LexiconMatch("pl", "Behind us!"),
        "lewo" to LexiconMatch("pl", "Left"),
        "prawo" to LexiconMatch("pl", "Right"),
        "dietro" to LexiconMatch("it", "Behind us!"),
        "sinistra" to LexiconMatch("it", "Left"),
        "destra" to LexiconMatch("it", "Right"),
    )

    private val normalizedIndex: Map<String, LexiconMatch> by lazy {
        exactEntries.entries.associate { (k, v) -> foldAccents(k) to v }
    }

    private val sortedPhraseKeys: List<String> by lazy {
        normalizedIndex.keys.sortedByDescending { it.length }
    }

    private val profanityTokens = listOf("fuck", "shit", "bitch", "puta", "mierda", "blyat", "cyka", "kurwa")

    fun lookupExact(text: String, sourceHint: String = "auto"): LexiconMatch? {
        val clean = normalizeRaw(text)
        if (clean.isEmpty()) return null
        val match = exactEntries[clean] ?: normalizedIndex[foldAccents(clean)] ?: return null
        return withSourceHint(match, sourceHint)
    }

    /**
     * Checks exact callouts first, then scans normalized tactical phrases inside multi-clause
     * game voice transcripts (e.g. "necesito municion, enemigo a la izquierda" -> "Need ammo · Enemy · On the left").
     */
    fun lookupSmart(text: String, sourceHint: String = "auto"): LexiconMatch? {
        lookupExact(text, sourceHint)?.let { return it }
        val folded = foldAccents(normalizeRaw(text))
        if (folded.length < 2) return null

        val matchedSpans = mutableListOf<Pair<IntRange, LexiconMatch>>()
        for (phrase in sortedPhraseKeys) {
            if (phrase.length < 3) continue
            val regex = if (phrase.any { it.code > 127 }) {
                Regex(Regex.escape(phrase))
            } else {
                Regex("\\b${Regex.escape(phrase)}\\b")
            }
            val found = regex.find(folded) ?: continue
            val overlaps = matchedSpans.any { (r, _) ->
                found.range.first <= r.last && r.first <= found.range.last
            }
            if (!overlaps) {
                matchedSpans.add(found.range to normalizedIndex.getValue(phrase))
            }
        }
        if (matchedSpans.isEmpty()) return null

        matchedSpans.sortBy { it.first.first }
        // Only treat as full lexicon hit when callouts cover most of a short tactical utterance
        val coveredChars = matchedSpans.sumOf { it.first.last - it.first.first + 1 }
        val wordCount = folded.split(Regex("\\s+")).count { it.isNotBlank() }
        if (wordCount > 8 && coveredChars < folded.length * 0.45f) return null

        val primaryLang = matchedSpans.groupingBy { it.second.detectedLangCode }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?: matchedSpans.first().second.detectedLangCode
        val combinedMeaning = matchedSpans.map { it.second.englishMeaning }.distinct().joinToString(" · ")
        return withSourceHint(LexiconMatch(primaryLang, combinedMeaning), sourceHint)
    }

    private fun withSourceHint(match: LexiconMatch, sourceHint: String): LexiconMatch {
        if (sourceHint != "auto" && sourceHint.isNotBlank() && !sourceHint.equals(match.detectedLangCode, ignoreCase = true)) {
            return match.copy(detectedLangCode = sourceHint.lowercase(Locale.US))
        }
        return match
    }

    private fun normalizeRaw(text: String): String =
        text.trim()
            .lowercase(Locale.US)
            .replace(Regex("[!?.,。،]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun foldAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    fun applyProfanityMaskIfEnabled(text: String, maskEnabled: Boolean): String {
        if (!maskEnabled) return text
        var result = text
        for (bad in profanityTokens) {
            val regex = Regex("\\b${Regex.escape(bad)}\\b", RegexOption.IGNORE_CASE)
            result = result.replace(regex) { m ->
                val v = m.value
                if (v.length <= 2) "**" else "${v.first()}${"*".repeat(v.length - 2)}${v.last()}"
            }
        }
        return result
    }
}
