package com.music.spotui.sync

object OwnLibraryChanges {
    fun changed(reason: String = "sync", targetId: String? = null) {
        com.music.spotui.data.api.OwnLibraryChanges.notifyChanged(reason = reason, targetId = targetId)
    }
}
