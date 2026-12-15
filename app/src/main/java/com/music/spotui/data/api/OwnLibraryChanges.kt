package com.music.spotui.data.api

import com.music.spotui.util.DevConsoleManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class LibraryChangeEvent(
    val reason: String,
    val targetId: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

object OwnLibraryChanges {
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private val _events = MutableSharedFlow<LibraryChangeEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<LibraryChangeEvent> = _events.asSharedFlow()

    fun notifyChanged(reason: String = "library", targetId: String? = null) {
        val next = _revision.value + 1L
        _revision.value = next
        _events.tryEmit(LibraryChangeEvent(reason = reason, targetId = targetId))
        DevConsoleManager.logPlaylistSync(
            "Library change #$next ($reason${targetId?.let { ":$it" } ?: ""})",
        )
    }
}
