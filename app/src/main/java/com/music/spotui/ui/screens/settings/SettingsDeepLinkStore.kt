package com.music.spotui.ui.screens.settings

import java.util.concurrent.atomic.AtomicReference

/**
 * Lightweight deep-link bridge allowing diagnostics/fault cards or notifications to open
 * Settings directly to a specific tab (e.g. "TURBO") and auto-expand/scroll to a section ID.
 */
object SettingsDeepLinkStore {
    data class Target(
        val tabName: String,
        val sectionId: String? = null,
    )

    private val pending = AtomicReference<Target?>(null)

    fun setPendingTarget(tabName: String, sectionId: String? = null) {
        pending.set(Target(tabName = tabName, sectionId = sectionId))
    }

    fun consumePendingTarget(): Target? = pending.getAndSet(null)
}
