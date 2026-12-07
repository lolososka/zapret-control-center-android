package io.github.dovecoteescapee.byedpi.activities

import android.content.Context
import android.content.res.Configuration
import androidx.core.graphics.ColorUtils
import io.github.dovecoteescapee.byedpi.R
import io.github.dovecoteescapee.byedpi.utility.getPreferences

/** Accent colours shared with the site and the Windows app. Mono follows the text colour. */
enum class ZapretAccent(val id: String, private val dark: Int, private val light: Int, val label: Int) {
    Mono("mono", 0xFFF2F2F2.toInt(), 0xFF111111.toInt(), R.string.accent_mono),
    Cyan("cyan", 0xFF29C4FA.toInt(), 0xFF0A87BD.toInt(), R.string.accent_cyan),
    Violet("violet", 0xFF8B57FF.toInt(), 0xFF6A35E8.toInt(), R.string.accent_violet),
    Emerald("emerald", 0xFF23D3A2.toInt(), 0xFF0C946E.toInt(), R.string.accent_emerald),
    Rose("rose", 0xFFFF5479.toInt(), 0xFFDB2F57.toInt(), R.string.accent_rose),
    Amber("amber", 0xFFFFA644.toInt(), 0xFFC2700F.toInt(), R.string.accent_amber);

    fun color(context: Context): Int = if (isNight(context)) dark else light

    /** Readable text/icon colour on top of a filled accent surface. */
    fun onColor(context: Context): Int =
        if (ColorUtils.calculateLuminance(color(context)) > 0.45) 0xFF0A0A0A.toInt() else 0xFFFFFFFF.toInt()

    companion object {
        const val KEY = "app_accent"

        fun current(context: Context): ZapretAccent {
            val id = context.getPreferences().getString(KEY, null)
            return entries.firstOrNull { it.id == id } ?: Mono
        }

        fun save(context: Context, accent: ZapretAccent) {
            context.getPreferences().edit().putString(KEY, accent.id).apply()
        }

        private fun isNight(context: Context): Boolean =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
    }
}
