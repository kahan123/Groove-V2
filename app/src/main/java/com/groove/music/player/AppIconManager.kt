package com.groove.music.player

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.groove.music.domain.model.AppIconStyle
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Switches Android launcher icon cleanly via enabled/disabled <activity-alias> declarations in AndroidManifest.
 */
@Singleton
class AppIconManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val aliasMap = mapOf(
        AppIconStyle.EMERALD to "com.groove.music.LauncherEmerald",
        AppIconStyle.GOLD to "com.groove.music.LauncherGold",
        AppIconStyle.VIOLET to "com.groove.music.LauncherViolet",
        AppIconStyle.MONOCHROME to "com.groove.music.LauncherMono",
    )

    fun applyIconStyle(style: AppIconStyle) {
        val pm = context.packageManager
        aliasMap.forEach { (key, fqcn) ->
            val targetState = if (key == style) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                val component = ComponentName(context.packageName, fqcn)
                if (pm.getComponentEnabledSetting(component) != targetState) {
                    pm.setComponentEnabledSetting(
                        component,
                        targetState,
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
        }
    }
}
