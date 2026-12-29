/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
package io.openmessages.common.util

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.res.getColorOrThrow
import androidx.core.graphics.ColorUtils
import io.openmessages.R
import io.openmessages.common.util.extensions.getColorCompat
import io.openmessages.common.util.extensions.setTint
import io.openmessages.compat.SubscriptionInfoCompat
import io.openmessages.model.Recipient
import io.openmessages.util.Preferences
import io.reactivex.rxjava3.core.Observable
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.absoluteValue
import kotlin.math.pow

@Singleton
class Colors @Inject constructor(
    private val context: Context,
    private val prefs: Preferences
) {

    companion object {
        /**
         * The default brand color (violet). This is the only theme that shows the brand gradient
         * (toolbar, drawer header, FAB, scroll-to-top, swipe background); every custom color the
         * user picks is painted as a single flat color instead.
         */
        const val DEFAULT_THEME = 0xFF6A2CD0.toInt()

        /** How far a colour must stand out from a light background to read as text */
        private const val MIN_CONTRAST_ON_LIGHT = 3.0

        /** Below this, a colour is taken for the background it is on */
        private const val MIN_CONTRAST_TO_SHOW = 1.3

        /**
         * [color] as text or an icon on the screen's background in [themed]'s mode: lightened on a
         * dark background, where a deep colour would hardly show, and on a light one darkened only
         * as far as a light colour, yellow or lime, needs to read
         */
        fun readableOnBackground(themed: Context, color: Int): Int {
            if (isNight(themed)) return readableOnDark(color)

            var readable = color
            var black = 0f
            while (ColorUtils.calculateContrast(readable, Color.WHITE) < MIN_CONTRAST_ON_LIGHT && black < 1f) {
                black += 0.1f
                readable = ColorUtils.blendARGB(color, Color.BLACK, black)
            }
            return readable
        }

        /** [color] as text or an icon on a surface that is dark in either mode: white for a black */
        fun readableOnDark(color: Int): Int = when {
            isLostOn(Color.BLACK, color) -> Color.WHITE
            else -> ColorUtils.blendARGB(color, Color.WHITE, 0.45f)
        }

        /** Whether a surface in [color] can't be told from the screen's background in [themed]'s mode */
        fun isLostOnBackground(themed: Context, color: Int): Boolean =
            isLostOn(if (isNight(themed)) Color.BLACK else Color.WHITE, color)

        private fun isLostOn(background: Int, color: Int) =
            ColorUtils.calculateContrast(color, background) < MIN_CONTRAST_TO_SHOW

        private fun isNight(themed: Context) =
            themed.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
    }

    /**
     * Whether the status- and navigation-bar icons drawn on top of [color] should use the dark
     * (black) variant. Returns true for light theme colors and false for dark ones, based on
     * perceived brightness (ITU-R BT.601).
     *
     * The bar background is painted with the theme color in code, but the light/dark icon flag is
     * NOT inferred from it automatically — and stock Android (light mode, API 27+) defaults the
     * navigation bar to dark icons (windowLightNavigationBar), which are invisible on a dark brand
     * bar such as the default violet. Some OEMs override this, which is why the icons could look
     * white on one phone and black on another for the same color.
     */
    fun useDarkSystemBarIcons(color: Int): Boolean =
            (Color.red(color) * 0.299 + Color.green(color) * 0.587 + Color.blue(color) * 0.114) > 150

    /**
     * The colour for content drawn on top of [color]: toolbar icons and title, the compose and
     * scroll-to-top glyphs, the switch thumb.
     *
     * Deliberately keyed on the same test as [useDarkSystemBarIcons] rather than on
     * [textPrimaryOnThemeForColor], which uses a different threshold and disagrees on a few of the
     * palette colours (light green, orange, grey). The status bar sits directly above the toolbar,
     * so the two must never resolve differently for the same colour.
     */
    fun contentColorOnTheme(color: Int): Int = when {
        useDarkSystemBarIcons(color) -> context.getColorCompat(R.color.contentOnLightTheme)
        else -> Color.WHITE
    }

    /**
     * White or the dark of our light themes, the one that stays the most legible on all of [surfaces]:
     * one glass takes several as things scroll by behind it
     */
    fun mostLegibleOn(vararg surfaces: Int): Int = listOf(Color.WHITE, context.getColorCompat(R.color.contentOnLightTheme))
        .maxBy { content -> surfaces.minOf { surface -> ColorUtils.calculateContrast(content, surface) } }

    data class Theme(val theme: Int, private val colors: Colors) {
        val highlight by lazy { colors.highlightColorForTheme(theme) }
        val textPrimary by lazy { colors.textPrimaryOnThemeForColor(theme) }
        val textSecondary by lazy { colors.textSecondaryOnThemeForColor(theme) }
        val textTertiary by lazy { colors.textTertiaryOnThemeForColor(theme) }
    }

    val materialColors: List<List<Int>> = listOf(
        R.array.material_red,
        R.array.material_pink,
        R.array.material_purple,
        R.array.material_deep_purple,
        R.array.material_indigo,
        R.array.material_blue,
        R.array.material_light_blue,
        R.array.material_cyan,
        R.array.material_teal,
        R.array.material_green,
        R.array.material_light_green,
        R.array.material_lime,
        R.array.material_yellow,
        R.array.material_amber,
        R.array.material_orange,
        R.array.material_deep_orange,
        R.array.material_brown,
        R.array.material_gray,
        R.array.material_blue_gray)
            .map { res -> context.resources.obtainTypedArray(res) }
            .map { typedArray -> (0 until typedArray.length()).map(typedArray::getColorOrThrow) }

    /** The palette on offer for the app and conversations */
    val themeColors: List<Int> = context.resources.obtainTypedArray(R.array.theme_colors)
            .let { typedArray -> (0 until typedArray.length()).map(typedArray::getColorOrThrow) }

    private val minimumContrastRatio = 2

    // Cache these values so they don't need to be recalculated
    private val primaryTextLuminance = measureLuminance(context.getColorCompat(R.color.textPrimaryDark))
    private val secondaryTextLuminance = measureLuminance(context.getColorCompat(R.color.textSecondaryDark))
    private val tertiaryTextLuminance = measureLuminance(context.getColorCompat(R.color.textTertiaryDark))

    fun theme(recipient: Recipient? = null): Theme {
        val pref = prefs.theme(recipient?.id ?: 0)
        val color = when {
            recipient == null || !prefs.autoColor.get() || pref.isSet -> pref.get()
            else -> generateColor(recipient)
        }
        return Theme(color, this)
    }

    /** See [Companion.readableOnBackground] */
    fun readableOnBackground(themed: Context, color: Int): Int = Companion.readableOnBackground(themed, color)

    /** The tint of a selected row in [color], see [readableOnBackground] */
    fun selectionTint(themed: Context, color: Int): Int =
        ColorUtils.setAlphaComponent(readableOnBackground(themed, color), 0x29)

    /**
     * The colour Android gives [subscription]'s SIM, as an icon reads on the screen's background in
     * [themed]'s mode, or null for a SIM it gives none
     */
    fun sim(themed: Context, subscription: SubscriptionInfoCompat?): Int? = subscription?.color
        ?.takeIf { color -> Color.alpha(color) != 0 }
        ?.let { color -> readableOnBackground(themed, color) }

    /**
     * Paints the SIM button of a message being written, its slot number drawn inside the icon, in
     * the colour of [subscription]'s SIM, or [defaultTint] and [defaultIndex] for a SIM without one
     */
    fun paintSimButton(icon: ImageView, index: TextView, subscription: SubscriptionInfoCompat?,
                       defaultTint: Int, defaultIndex: Int) {
        val simColor = sim(icon.context, subscription)
        icon.setTint(simColor ?: defaultTint)
        index.setTextColor(simColor?.let(::contentColorOnTheme) ?: defaultIndex)
    }

    /**
     * The colour each conversation was last shown in, so that a screen opening on it can start in
     * that colour rather than the app's while its conversation is read from the database
     */
    private val conversationColors = HashMap<Long, Int>()

    fun rememberConversationColor(threadId: Long, color: Int) {
        conversationColors[threadId] = color
    }

    fun conversationColor(threadId: Long): Int? = conversationColors[threadId]

    fun themeObservable(recipient: Recipient? = null): Observable<Theme> {
        val pref = when {
            recipient == null -> prefs.theme()
            prefs.autoColor.get() -> prefs.theme(recipient.id, generateColor(recipient))
            else -> prefs.theme(recipient.id, prefs.theme().get())
        }
        return pref.asObservable()
                .map { color -> Theme(color, this) }
    }

    fun highlightColorForTheme(theme: Int): Int = FloatArray(3)
            .apply { Color.colorToHSV(theme, this) }
            .let { hsv -> hsv.apply { set(2, 0.75f) } } // 75% value
            .let { hsv -> Color.HSVToColor(85, hsv) } // 33% alpha

    fun textPrimaryOnThemeForColor(color: Int): Int = color
            .let { theme -> measureLuminance(theme) }
            .let { themeLuminance -> primaryTextLuminance / themeLuminance }
            .let { contrastRatio -> contrastRatio < minimumContrastRatio }
            .let { contrastRatio -> if (contrastRatio) R.color.textPrimary else R.color.textPrimaryDark }
            .let { res -> context.getColorCompat(res) }

    fun textSecondaryOnThemeForColor(color: Int): Int = color
            .let { theme -> measureLuminance(theme) }
            .let { themeLuminance -> secondaryTextLuminance / themeLuminance }
            .let { contrastRatio -> contrastRatio < minimumContrastRatio }
            .let { contrastRatio -> if (contrastRatio) R.color.textSecondary else R.color.textSecondaryDark }
            .let { res -> context.getColorCompat(res) }

    fun textTertiaryOnThemeForColor(color: Int): Int = color
            .let { theme -> measureLuminance(theme) }
            .let { themeLuminance -> tertiaryTextLuminance / themeLuminance }
            .let { contrastRatio -> contrastRatio < minimumContrastRatio }
            .let { contrastRatio -> if (contrastRatio) R.color.textTertiary else R.color.textTertiaryDark }
            .let { res -> context.getColorCompat(res) }

    /**
     * Measures the luminance value of a color to be able to measure the contrast ratio between two materialColors
     * Based on https://stackoverflow.com/a/9733420
     */
    private fun measureLuminance(color: Int): Double {
        val array = intArrayOf(Color.red(color), Color.green(color), Color.blue(color))
                .map { if (it < 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

        return 0.2126 * array[0] + 0.7152 * array[1] + 0.0722 * array[2] + 0.05
    }


    private fun generateColor(recipient: Recipient): Int {
        val index = recipient.address.hashCode().absoluteValue % themeColors.size
        return themeColors[index]
    }
}
