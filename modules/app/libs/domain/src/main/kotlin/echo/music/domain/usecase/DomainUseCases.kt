package echo.music.domain.usecase

import echo.music.domain.models.Song
import echo.music.domain.repositories.SongRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

class GetQuickPicksUseCase(
    private val songRepository: SongRepository,
) {
    operator fun invoke(limit: Int = 20): Flow<List<Song>> =
        combine(
            songRepository.getRecentlyPlayed(limit * 2),
            songRepository.getLikedSongs(),
        ) { recent, liked ->
            val seen = HashSet<String>()
            val merged = mutableListOf<Song>()
            for (s in recent + liked) {
                if (seen.add(s.id)) merged += s
                if (merged.size >= limit) break
            }
            merged
        }
}

class ResolveLocalMixUseCase(
    private val songRepository: SongRepository,
) {
    suspend operator fun invoke(seedArtist: String? = null, limit: Int = 25): List<Song> {
        val pool = (songRepository.getRecentlyPlayed(100).first() + songRepository.getLikedSongs().first())
            .distinctBy { it.id }
        if (seedArtist.isNullOrBlank()) return pool.shuffled().take(limit)
        val prioritized = pool.filter { song ->
            song.artists.any { it.name.contains(seedArtist, ignoreCase = true) }
        }
        val remainder = pool.filterNot { it in prioritized }.shuffled()
        return (prioritized.shuffled() + remainder).take(limit)
    }
}
