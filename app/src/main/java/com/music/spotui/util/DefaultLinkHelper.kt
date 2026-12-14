package com.music.spotui.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings

data class HandlerAppInfo(val packageName: String, val label: String)

object DefaultLinkHelper {
    private const val PREF_NAME = "default_link_prefs"
    private const val KEY_DONT_SHOW_AGAIN = "dont_show_default_prompt"

    fun isAppDefaultLinkHandler(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dvm = context.getSystemService(DomainVerificationManager::class.java) ?: return@runCatching false
            val userState = runCatching { dvm.getDomainVerificationUserState(context.packageName) }.getOrNull()
            if (userState != null && userState.isLinkHandlingAllowed) {
                val hostStates = userState.hostToStateMap
                val approved = hostStates.any { (host, state) ->
                    host.contains("spotify") && (
                        state == DomainVerificationUserState.DOMAIN_STATE_VERIFIED ||
                        state == DomainVerificationUserState.DOMAIN_STATE_SELECTED
                    )
                }
                if (approved) return@runCatching true
            }
            false
        } else {
            val testIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/track/55T3HvQKuTr6N57mMoIgMc"))
            val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.resolveActivity(
                    testIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.resolveActivity(testIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolveInfo?.activityInfo?.packageName == context.packageName
        }
    }.getOrDefault(false)

    fun isOfficialSpotifyInstalled(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo("com.spotify.music", PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo("com.spotify.music", 0)
        }
        true
    }.getOrDefault(false)

    fun getCurrentDefaultHandlerApp(context: Context): HandlerAppInfo? = runCatching {
        val testIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/track/55T3HvQKuTr6N57mMoIgMc"))
        val pm = context.packageManager ?: return@runCatching null
        val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(
                testIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(testIntent, PackageManager.MATCH_DEFAULT_ONLY)
        } ?: return@runCatching null
        val activityInfo = resolveInfo.activityInfo ?: return@runCatching null
        val targetPackage = activityInfo.packageName ?: return@runCatching null

        if (targetPackage == context.packageName) return@runCatching null

        if (targetPackage == "android" || targetPackage == "com.android.internal.app" || targetPackage.contains("resolver")) {
            return@runCatching null
        }

        val appLabel = runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(targetPackage, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(targetPackage, 0)
            }
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault(targetPackage)

        HandlerAppInfo(packageName = targetPackage, label = appLabel)
    }.getOrNull()

    fun openAppDetailsSettings(context: Context, packageName: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val intent = Intent(
                    Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                    Uri.parse("package:$packageName")
                ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
                context.startActivity(intent)
            } else {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
                context.startActivity(intent)
            }
        }.onFailure {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            runCatching { context.startActivity(fallback) }
        }
    }

    fun openSpotuiDefaultSettings(context: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val intent = Intent(
                    Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
                context.startActivity(intent)
            } else {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
                context.startActivity(intent)
            }
        }.onFailure {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            runCatching { context.startActivity(fallback) }
        }
    }

    fun shouldShowPrompt(context: Context): Boolean = runCatching {
        if (com.music.spotui.data.api.SpotifySession.spDc(context).isBlank()) return@runCatching false
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DONT_SHOW_AGAIN, false)) return@runCatching false
        val launchCount = prefs.getInt("launch_count", 0) + 1
        prefs.edit().putInt("launch_count", launchCount).apply()
        if (launchCount < 3) return@runCatching false
        !isAppDefaultLinkHandler(context)
    }.getOrDefault(false)

    fun setDontShowAgain(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DONT_SHOW_AGAIN, true)
            .apply()
    }

    fun resetDontShowAgain(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DONT_SHOW_AGAIN, false)
            .apply()
    }
}
