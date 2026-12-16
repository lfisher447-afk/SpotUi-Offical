package echo.music.dsp.core.models

import kotlinx.serialization.Serializable

@Serializable
enum class FilterType {
    PK,   // Peaking EQ
    LSC,  // Low-shelf
    HSC,  // High-shelf
    LP,   // Low-pass
    HP,   // High-pass
    BP,   // Band-pass
    NO,   // Notch
    AP,   // All-pass
}

@Serializable
data class ParametricEQBand(
    val frequency: Double,
    val gain: Double,
    val q: Double = 1.41,
    val filterType: FilterType = FilterType.PK,
    val enabled: Boolean = true,
)

@Serializable
data class ParametricEQ(
    val preamp: Double = 0.0,
    val bands: List<ParametricEQBand> = emptyList(),
)

@Serializable
data class SavedEQProfile(
    val id: String,
    val name: String,
    val description: String = "",
    val eq: ParametricEQ,
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)
