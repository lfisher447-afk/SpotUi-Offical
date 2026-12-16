package echo.music.dsp.core.parser

import echo.music.dsp.core.models.FilterType
import echo.music.dsp.core.models.ParametricEQ
import echo.music.dsp.core.models.ParametricEQBand
import java.io.File
import java.io.InputStream

/**
 * Parses EqualizerAPO / AutoEQ ParametricEQ text files:
 *   Preamp: -6.2 dB
 *   Filter 1: ON PK Fc 105 Hz Gain 4.8 dB Q 0.70
 */
object ParametricEQParser {
    private val preampRegex = Regex("""(?i)^Preamp:\s*([+-]?\d+(?:\.\d+)?)\s*dB""")
    private val filterRegex = Regex(
        """(?i)^Filter\s+\d+:\s*(ON|OFF)\s+([A-Z0-9]+)\s+Fc\s+([0-9]+(?:\.[0-9]+)?)\s*Hz(?:\s+Gain\s+([+-]?[0-9]+(?:\.[0-9]+)?)\s*dB)?(?:\s+Q\s+([0-9]+(?:\.[0-9]+)?))?""",
    )

    fun parseFile(file: File): Result<ParametricEQ> = runCatching {
        parseText(file.readText())
    }

    fun parseFile(stream: InputStream): Result<ParametricEQ> = runCatching {
        parseText(stream.bufferedReader().use { it.readText() })
    }

    fun parseText(text: String): ParametricEQ {
        var preamp = 0.0
        val bands = mutableListOf<ParametricEQBand>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            parsePreamp(line)?.let { preamp = it; return@forEach }
            parseFilterLine(line)?.let { bands += it }
        }
        return ParametricEQ(preamp = preamp.coerceIn(-24.0, 24.0), bands = bands)
    }

    fun parsePreamp(line: String): Double? =
        preampRegex.find(line)?.groupValues?.getOrNull(1)?.toDoubleOrNull()

    fun parseFilterLine(line: String): ParametricEQBand? {
        val m = filterRegex.find(line) ?: return null
        val enabled = m.groupValues[1].equals("ON", ignoreCase = true)
        val type = parseFilterType(m.groupValues[2]) ?: return null
        val freq = m.groupValues[3].toDoubleOrNull()?.coerceIn(10.0, 24000.0) ?: return null
        val gain = m.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() }?.toDoubleOrNull()?.coerceIn(-24.0, 24.0) ?: 0.0
        val q = m.groupValues.getOrNull(5)?.takeIf { it.isNotBlank() }?.toDoubleOrNull()?.coerceIn(0.1, 24.0) ?: 1.41
        return ParametricEQBand(
            frequency = freq,
            gain = gain,
            q = q,
            filterType = type,
            enabled = enabled,
        )
    }

    fun parseFilterType(token: String): FilterType? = when (token.uppercase()) {
        "PK", "PEQ", "PEAKING" -> FilterType.PK
        "LS", "LSC", "LOWSHELF" -> FilterType.LSC
        "HS", "HSC", "HIGHSHELF" -> FilterType.HSC
        "LP", "LPQ", "LOWPASS" -> FilterType.LP
        "HP", "HPQ", "HIGHPASS" -> FilterType.HP
        "BP", "BANDPASS" -> FilterType.BP
        "NO", "NOTCH" -> FilterType.NO
        "AP", "ALLPASS" -> FilterType.AP
        else -> null
    }

    fun toEqualizerApoText(eq: ParametricEQ): String = buildString {
        appendLine("Preamp: ${"%.2f".format(eq.preamp)} dB")
        eq.bands.forEachIndexed { idx, band ->
            val state = if (band.enabled) "ON" else "OFF"
            appendLine(
                "Filter ${idx + 1}: $state ${band.filterType.name} Fc ${"%.1f".format(band.frequency)} Hz Gain ${"%.2f".format(band.gain)} dB Q ${"%.2f".format(band.q)}",
            )
        }
    }
}
