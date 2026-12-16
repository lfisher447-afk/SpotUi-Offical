package echo.music.dsp.data

import android.content.Context
import echo.music.dsp.core.models.FilterType
import echo.music.dsp.core.models.ParametricEQ
import echo.music.dsp.core.models.ParametricEQBand
import echo.music.dsp.core.models.SavedEQProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class EQProfileRepository(private val context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("echo_eq_profiles", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _profiles = MutableStateFlow<List<SavedEQProfile>>(emptyList())
    val profiles: StateFlow<List<SavedEQProfile>> = _profiles.asStateFlow()

    private val _activeProfileId = MutableStateFlow<String?>(null)
    val activeProfileId: StateFlow<String?> = _activeProfileId.asStateFlow()

    init {
        loadProfiles()
    }

    fun loadProfiles() {
        val raw = prefs.getString("custom_profiles_json", null)
        val custom = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<SavedEQProfile>>(raw) }.getOrDefault(emptyList())
        }
        _profiles.value = builtInProfiles() + custom
        _activeProfileId.value = prefs.getString("active_profile_id", "builtin_flat")
    }

    fun saveProfile(profile: SavedEQProfile) {
        val currentCustom = _profiles.value.filterNot { it.isBuiltIn }.toMutableList()
        val existingIdx = currentCustom.indexOfFirst { it.id == profile.id }
        if (existingIdx >= 0) currentCustom[existingIdx] = profile else currentCustom += profile
        prefs.edit().putString("custom_profiles_json", json.encodeToString(currentCustom)).apply()
        _profiles.value = builtInProfiles() + currentCustom
    }

    fun deleteProfile(id: String) {
        val currentCustom = _profiles.value.filterNot { it.isBuiltIn || it.id == id }
        prefs.edit().putString("custom_profiles_json", json.encodeToString(currentCustom)).apply()
        _profiles.value = builtInProfiles() + currentCustom
        if (_activeProfileId.value == id) setActiveProfile("builtin_flat")
    }

    fun setActiveProfile(id: String?) {
        _activeProfileId.value = id
        prefs.edit().putString("active_profile_id", id).apply()
    }

    fun getAllProfiles(): List<SavedEQProfile> = _profiles.value

    fun getActiveProfile(): SavedEQProfile? = _profiles.value.firstOrNull { it.id == _activeProfileId.value }

    companion object {
        fun builtInProfiles(): List<SavedEQProfile> = listOf(
            SavedEQProfile(
                id = "builtin_flat",
                name = "Flat Reference",
                description = "Neutral studio reference curve (0 dB across all bands)",
                isBuiltIn = true,
                eq = ParametricEQ(
                    preamp = 0.0,
                    bands = listOf(
                        ParametricEQBand(32.0, 0.0, 1.0, FilterType.LSC),
                        ParametricEQBand(64.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(125.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(250.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(500.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(1000.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(2000.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(4000.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(8000.0, 0.0, 1.41, FilterType.PK),
                        ParametricEQBand(16000.0, 0.0, 0.9, FilterType.HSC),
                    ),
                ),
            ),
            SavedEQProfile(
                id = "builtin_harman_2019",
                name = "Harman Target 2019",
                description = "AutoEQ Harman Over-Ear reference tuning with sub-bass lift",
                isBuiltIn = true,
                eq = ParametricEQ(
                    preamp = -4.2,
                    bands = listOf(
                        ParametricEQBand(45.0, 4.2, 0.71, FilterType.LSC),
                        ParametricEQBand(180.0, -1.5, 1.2, FilterType.PK),
                        ParametricEQBand(1200.0, 0.8, 1.4, FilterType.PK),
                        ParametricEQBand(3000.0, 2.6, 1.6, FilterType.PK),
                        ParametricEQBand(8000.0, -1.2, 2.2, FilterType.PK),
                        ParametricEQBand(12500.0, 1.4, 0.8, FilterType.HSC),
                    ),
                ),
            ),
            SavedEQProfile(
                id = "builtin_bass_punch",
                name = "Sub-Bass Punch",
                description = "Deep controlled low-end with crisp hi-hat presence",
                isBuiltIn = true,
                eq = ParametricEQ(
                    preamp = -5.5,
                    bands = listOf(
                        ParametricEQBand(55.0, 5.5, 0.8, FilterType.LSC),
                        ParametricEQBand(110.0, 2.8, 1.3, FilterType.PK),
                        ParametricEQBand(320.0, -1.8, 1.1, FilterType.PK),
                        ParametricEQBand(2800.0, 1.5, 1.4, FilterType.PK),
                        ParametricEQBand(10000.0, 2.4, 0.9, FilterType.HSC),
                    ),
                ),
            ),
            SavedEQProfile(
                id = "builtin_vocal_air",
                name = "Vocal & Air",
                description = "Forward intimate vocals and sparkling upper harmonics",
                isBuiltIn = true,
                eq = ParametricEQ(
                    preamp = -3.4,
                    bands = listOf(
                        ParametricEQBand(80.0, -1.2, 0.9, FilterType.LSC),
                        ParametricEQBand(900.0, 1.6, 1.3, FilterType.PK),
                        ParametricEQBand(2600.0, 3.4, 1.5, FilterType.PK),
                        ParametricEQBand(5500.0, 1.8, 1.8, FilterType.PK),
                        ParametricEQBand(12000.0, 2.2, 0.85, FilterType.HSC),
                    ),
                ),
            ),
            SavedEQProfile(
                id = "builtin_late_night",
                name = "Late Night Warm",
                description = "Smooth rolled-off highs and gentle bass warmth for low-volume listening",
                isBuiltIn = true,
                eq = ParametricEQ(
                    preamp = -2.5,
                    bands = listOf(
                        ParametricEQBand(75.0, 2.5, 0.75, FilterType.LSC),
                        ParametricEQBand(250.0, 1.2, 1.1, FilterType.PK),
                        ParametricEQBand(3500.0, -2.0, 1.5, FilterType.PK),
                        ParametricEQBand(9500.0, -3.5, 0.85, FilterType.HSC),
                    ),
                ),
            ),
        )
    }
}
