package com.music.spotui.translator

import java.text.Normalizer
import java.util.Locale

data class LexiconMatch(
    val detectedLangCode: String,
    val englishMeaning: String,
)

/**
 * Ultra-fast (<1ms) offline tactical FPS / Battle Royale / MOBA squad voice callout dictionary
 * + ASR noise cleanup + Romanized gaming-slang language hint helper.
 *
 * Covers Call of Duty: Mobile, PUBG Mobile, Valorant, Apex Legends, and Free Fire voice chat
 * callouts across Spanish, Portuguese, Arabic (+ Arabizi), Russian, French, German, Japanese,
 * Korean, Chinese, Turkish, Indonesian, Tagalog, Vietnamese, Italian, and Polish.
 */
object GamingCalloutLexicon {
    private val exactEntries: Map<String, LexiconMatch> = mapOf(
        // Spanish / LatAm CODM
        "enemigo" to LexiconMatch("es", "Enemy"),
        "enemigo aqui" to LexiconMatch("es", "Enemy here"),
        "enemigos aqui" to LexiconMatch("es", "Enemies here!"),
        "aqui hay uno" to LexiconMatch("es", "One enemy right here!"),
        "arriba" to LexiconMatch("es", "Above / Upstairs"),
        "arriba techo" to LexiconMatch("es", "Up on the roof!"),
        "en el techo" to LexiconMatch("es", "On the roof!"),
        "en la ventana" to LexiconMatch("es", "In the window!"),
        "abajo" to LexiconMatch("es", "Below / Downstairs"),
        "izquierda" to LexiconMatch("es", "Left"),
        "a la izquierda" to LexiconMatch("es", "On the left"),
        "derecha" to LexiconMatch("es", "Right"),
        "a la derecha" to LexiconMatch("es", "On the right"),
        "atras" to LexiconMatch("es", "Behind us"),
        "atrás" to LexiconMatch("es", "Behind us"),
        "atras tuyo" to LexiconMatch("es", "Right behind you!"),
        "detras" to LexiconMatch("es", "Behind us!"),
        "detras de ti" to LexiconMatch("es", "Behind you!"),
        "enfrente" to LexiconMatch("es", "Ahead / Front"),
        "recargando" to LexiconMatch("es", "Reloading"),
        "francotirador" to LexiconMatch("es", "Sniper!"),
        "granada" to LexiconMatch("es", "Grenade!"),
        "humo" to LexiconMatch("es", "Smoke out!"),
        "cegadora" to LexiconMatch("es", "Flashbang!"),
        "cuidado" to LexiconMatch("es", "Watch out!"),
        "aguas" to LexiconMatch("es", "Watch out!"),
        "ayuda" to LexiconMatch("es", "Help me!"),
        "ayudame" to LexiconMatch("es", "Help me!"),
        "ayúdame" to LexiconMatch("es", "Help me!"),
        "reviveme" to LexiconMatch("es", "Revive me"),
        "revíveme" to LexiconMatch("es", "Revive me"),
        "uno menos" to LexiconMatch("es", "One down"),
        "tumbado" to LexiconMatch("es", "Knocked one"),
        "poca vida" to LexiconMatch("es", "One-shot / Low HP"),
        "esta tocado" to LexiconMatch("es", "He's weak / tagged!"),
        "sin placas" to LexiconMatch("es", "Armor cracked / No plates!"),
        "no trae placas" to LexiconMatch("es", "His armor is cracked!"),
        "un tiro" to LexiconMatch("es", "One-shot!"),
        "rematalo" to LexiconMatch("es", "Finish him off!"),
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
        "viendote" to LexiconMatch("es", "Watching you"),
        "hola amigos" to LexiconMatch("es", "Hello friends"),
        // Russian
        "справа" to LexiconMatch("ru", "On the right"),
        "слева" to LexiconMatch("ru", "On the left"),
        "сзади" to LexiconMatch("ru", "Behind us!"),
        "сверху" to LexiconMatch("ru", "Above / Roof"),
        "на крыше" to LexiconMatch("ru", "On the roof!"),
        "в окне" to LexiconMatch("ru", "In the window!"),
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
        "пушим" to LexiconMatch("ru", "Pushing now!"),
        "рашим" to LexiconMatch("ru", "Rush in!"),
        "минус один" to LexiconMatch("ru", "One down"),
        "лоу хп" to LexiconMatch("ru", "Low HP / One-shot"),
        "ваншот" to LexiconMatch("ru", "One-shot!"),
        "без брони" to LexiconMatch("ru", "Armor cracked!"),
        "добивай" to LexiconMatch("ru", "Finish him!"),
        "патроны нужны" to LexiconMatch("ru", "Need ammo"),
        "хил нужен" to LexiconMatch("ru", "Need heals"),
        "прикрой" to LexiconMatch("ru", "Cover me"),
        // Arabic (Script + Arabizi CODM callouts)
        "يلا" to LexiconMatch("ar", "Let's go!"),
        "يمين" to LexiconMatch("ar", "Right"),
        "يسار" to LexiconMatch("ar", "Left"),
        "ورا" to LexiconMatch("ar", "Behind you!"),
        "وراك" to LexiconMatch("ar", "Behind you!"),
        "فوق" to LexiconMatch("ar", "Above / Roof"),
        "تحت" to LexiconMatch("ar", "Below"),
        "قناص" to LexiconMatch("ar", "Sniper!"),
        "انتبه" to LexiconMatch("ar", "Watch out!"),
        "ساعدني" to LexiconMatch("ar", "Help me!"),
        "واحد طاح" to LexiconMatch("ar", "Knocked one"),
        "دمه قليل" to LexiconMatch("ar", "One-shot / Low HP"),
        "دمه ون شوت" to LexiconMatch("ar", "He is one-shot!"),
        "بش" to LexiconMatch("ar", "Push!"),
        "تعال" to LexiconMatch("ar", "Come here"),
        "طلق" to LexiconMatch("ar", "Need ammo"),
        "yalla" to LexiconMatch("ar", "Let's go / Push!"),
        "wara" to LexiconMatch("ar", "Behind us!"),
        "warak" to LexiconMatch("ar", "Behind you!"),
        "yemin" to LexiconMatch("ar", "Right"),
        "yesar" to LexiconMatch("ar", "Left"),
        "qannas" to LexiconMatch("ar", "Sniper!"),
        "taal" to LexiconMatch("ar", "Come here"),
        "bosh" to LexiconMatch("ar", "Push!"),
        "khalas" to LexiconMatch("ar", "Done / Clear!"),
        "sa3idni" to LexiconMatch("ar", "Help me!"),
        "3ash" to LexiconMatch("ar", "Nice play / Let's go!"),
        "emsek" to LexiconMatch("ar", "Hold / Catch him!"),
        "shuf" to LexiconMatch("ar", "Watch / Look!"),
        "ta3al" to LexiconMatch("ar", "Come here!"),
        // Spanish extras
        "no trae chaleco" to LexiconMatch("es", "His armor is cracked!"),
        "puchale" to LexiconMatch("es", "Push him now!"),
        "uno arriba" to LexiconMatch("es", "One enemy above!"),
        "cuidado atras" to LexiconMatch("es", "Watch out behind us!"),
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
        // Portuguese / BR
        "esquerda" to LexiconMatch("pt", "Left"),
        "direita" to LexiconMatch("pt", "Right"),
        "atrás" to LexiconMatch("pt", "Behind us"),
        "atras" to LexiconMatch("pt", "Behind us"),
        "costas" to LexiconMatch("pt", "Behind us / Back!"),
        "nas costas" to LexiconMatch("pt", "Behind us!"),
        "em cima" to LexiconMatch("pt", "Above / Upstairs"),
        "telhado" to LexiconMatch("pt", "On the roof!"),
        "janela" to LexiconMatch("pt", "In the window!"),
        "inimigo" to LexiconMatch("pt", "Enemy"),
        "recarregando" to LexiconMatch("pt", "Reloading"),
        "me ajuda" to LexiconMatch("pt", "Help me!"),
        "me levanta" to LexiconMatch("pt", "Revive me!"),
        "deitei um" to LexiconMatch("pt", "Knocked one"),
        "miado" to LexiconMatch("pt", "Low HP / One-shot"),
        "tocado" to LexiconMatch("pt", "Tagged / Weak!"),
        "sem colete" to LexiconMatch("pt", "Armor cracked!"),
        "bora" to LexiconMatch("pt", "Let's push!"),
        "rusha" to LexiconMatch("pt", "Rush now!"),
        "cobertura" to LexiconMatch("pt", "Cover me!"),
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
        // Japanese / Korean / Chinese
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
        // Turkish
        "arkamda" to LexiconMatch("tr", "Behind me!"),
        "arkanda" to LexiconMatch("tr", "Behind you!"),
        "dikkat" to LexiconMatch("tr", "Watch out!"),
        "yardım" to LexiconMatch("tr", "Help me!"),
        "yardim" to LexiconMatch("tr", "Help me!"),
        "solda" to LexiconMatch("tr", "On the left"),
        "sagda" to LexiconMatch("tr", "On the right"),
        "sağda" to LexiconMatch("tr", "On the right"),
        "catida" to LexiconMatch("tr", "On the roof!"),
        "çatıda" to LexiconMatch("tr", "On the roof!"),
        "canı az" to LexiconMatch("tr", "Low HP!"),
        // Indonesian
        "musuh" to LexiconMatch("id", "Enemy!"),
        "musuh di depan" to LexiconMatch("id", "Enemy ahead!"),
        "di belakang" to LexiconMatch("id", "Behind us!"),
        "tolong" to LexiconMatch("id", "Help me!"),
        "bantu saya" to LexiconMatch("id", "Help me!"),
        "maju" to LexiconMatch("id", "Push forward!"),
        "sekarat" to LexiconMatch("id", "One-shot / Critical HP!"),
        // Tagalog / Filipino
        "tara" to LexiconMatch("tl", "Let's go!"),
        "kalaban" to LexiconMatch("tl", "Enemy!"),
        "sa likod" to LexiconMatch("tl", "Behind us!"),
        "tulungan" to LexiconMatch("tl", "Help / Revive!"),
        "palag" to LexiconMatch("tl", "Fight / Push!"),
        // Polish / Italian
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

    private val asrFillerTokens = setOf("uh", "um", "erm", "hmm", "hm", "ah", "eh", "mm")

    private val romanizedHints: Map<String, String> = mapOf(
        "yalla" to "ar", "habibi" to "ar", "wallah" to "ar", "taal" to "ar", "wara" to "ar",
        "warak" to "ar", "qannas" to "ar", "khalas" to "ar", "shukran" to "ar", "aywa" to "ar",
        "bora" to "pt", "mano" to "pt", "miado" to "pt", "costas" to "pt", "rusha" to "pt", "vamo" to "pt",
        "wey" to "es", "manches" to "es", "no manches" to "es", "aguas" to "es", "orale" to "es", "cubreme" to "es",
        "kanka" to "tr", "arkamda" to "tr", "dikkat" to "tr", "yardim" to "tr", "lan" to "tr",
        "musuh" to "id", "anjir" to "id", "wkwk" to "id", "tolong" to "id", "maju" to "id",
        "tara" to "tl", "lodi" to "tl", "kalaban" to "tl", "gagi" to "tl", "sige" to "tl",
        "3ash" to "ar", "emsek" to "ar", "shuf" to "ar", "ta3al" to "ar", "sa3idni" to "ar",
        "peita" to "pt", "puchale" to "es", "tumbado" to "es",
    )

    private val profanityTokens = listOf("fuck", "shit", "bitch", "puta", "mierda", "blyat", "cyka", "kurwa")

    /**
     * Cleans Vosk / SpeechRecognizer hesitation noises ("uh", "um", "hmm") and trims
     * excessive consecutive repeated words from noisy gaming mic transcripts.
     */
    fun cleanAsrTranscript(raw: String): String {
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""
        val out = ArrayList<String>(tokens.size)
        for (tok in tokens) {
            val lower = tok.lowercase(Locale.US).replace(Regex("[^\\p{L}\\p{N}]"), "")
            if (lower in asrFillerTokens && tokens.size > 1) continue
            val prevLower = out.lastOrNull()?.lowercase(Locale.US)?.replace(Regex("[^\\p{L}\\p{N}]"), "")
            if (prevLower != null && prevLower == lower) continue
            out.add(tok)
        }
        return out.joinToString(" ").trim()
    }

    /**
     * Detects common Romanized gaming slang / Arabizi / SEA languages where ML Kit
     * returns `"und"` or misclassifies as `"en"`.
     */
    fun inferRomanizedLanguageHint(text: String): String? {
        val folded = foldAccents(normalizeRaw(text))
        if (folded.isEmpty()) return null
        val words = folded.split(Regex("\\s+")).filter { it.isNotBlank() }
        for (w in words) {
            romanizedHints[w]?.let { return it }
        }
        for ((phrase, lang) in romanizedHints) {
            if (' ' in phrase && folded.contains(phrase)) return lang
        }
        return null
    }

    fun lookupExact(text: String, sourceHint: String = "auto"): LexiconMatch? {
        val clean = normalizeRaw(text)
        if (clean.isEmpty()) return null
        val match = exactEntries[clean] ?: normalizedIndex[foldAccents(clean)] ?: return null
        return withSourceHint(match, sourceHint)
    }

    /**
     * Checks exact callouts first, then scans normalized tactical phrases inside multi-clause
     * game voice transcripts.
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

    /**
     * Produces a canonical lowercase ASCII-folded comparison key for deduplicating
     * partial vs final speech recognition subtitles without re-translating identical lines.
     */
    fun normalizeComparisonKey(text: String): String =
        foldAccents(normalizeRaw(text))
}
