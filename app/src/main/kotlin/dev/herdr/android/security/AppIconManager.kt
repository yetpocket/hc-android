package dev.herdr.android.security

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Switches between 6 bundled adaptive launcher icon aliases declared in AndroidManifest.xml.
 */
object AppIconManager {

    data class IconOption(
        val id: String,
        val label: String,
        val aliasClassName: String,
        val previewBg: Long,
        val previewFg: Long,
    )

    val icons: List<IconOption> = listOf(
        IconOption("classic", "Classic", "dev.herdr.android.LauncherClassic", 0xFF111318, 0xFF7AA2F7),
        IconOption("emerald", "Emerald", "dev.herdr.android.LauncherEmerald", 0xFF0E1F18, 0xFF50FA7B),
        IconOption("amber", "Amber", "dev.herdr.android.LauncherAmber", 0xFF22170C, 0xFFFE8019),
        IconOption("paper", "Paper", "dev.herdr.android.LauncherPaper", 0xFFF7F4EC, 0xFF2B2823),
        IconOption("cyber", "Cyber", "dev.herdr.android.LauncherCyber", 0xFF190E29, 0xFFFF79C6),
        IconOption("minimal", "Minimal", "dev.herdr.android.LauncherMinimal", 0xFF141414, 0xFFE6EAF2),
    )

    fun applyIcon(context: Context, iconId: String) {
        val pm = context.packageManager
        val pkg = context.packageName
        val chosen = icons.firstOrNull { it.id == iconId } ?: icons.first()
        for (option in icons) {
            val state = if (option.id == chosen.id) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, option.aliasClassName),
                    state,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}
