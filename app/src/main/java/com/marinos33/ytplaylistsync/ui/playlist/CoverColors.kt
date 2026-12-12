package com.marinos33.ytplaylistsync.ui.playlist

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette

/**
 * Turns covers into background colors. Only the hue and a bounded saturation come from the cover, the
 * lightness is set by the theme so that the text stays readable on any of them.
 */
object CoverColors {
    data class Tint(val hue: Float, val saturation: Float)

    private val cache = LruCache<String, Tint>(500)

    fun cached(url: String?): Tint? = url?.let(cache::get)

    /** For a playlist without cover, always the same color for the same name. */
    fun fromName(name: String) = Tint(Math.floorMod(name.hashCode(), 360).toFloat(), 0.3f)

    /** Reads the cover in the background, then calls [onReady] on the main thread. */
    fun read(url: String, cover: Bitmap, onReady: (Tint) -> Unit) {
        Palette.from(cover).generate { palette ->
            val hsl = (palette?.vibrantSwatch ?: palette?.dominantSwatch)?.hsl ?: return@generate
            val tint = Tint(hsl[0], hsl[1])
            cache.put(url, tint)
            onReady(tint)
        }
    }

    fun base(context: Context, tint: Tint) = if (isDark(context)) color(tint, 0.4f, 0.17f) else color(tint, 0.5f, 0.87f)

    fun fill(context: Context, tint: Tint) = if (isDark(context)) color(tint, 0.4f, 0.27f) else color(tint, 0.5f, 0.74f)

    private fun color(tint: Tint, maxSaturation: Float, lightness: Float) =
        ColorUtils.HSLToColor(floatArrayOf(tint.hue, tint.saturation.coerceAtMost(maxSaturation), lightness))

    private fun isDark(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}
