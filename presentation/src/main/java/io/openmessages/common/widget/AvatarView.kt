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
package io.openmessages.common.widget

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import com.bumptech.glide.Glide
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setTint
import io.openmessages.databinding.AvatarViewBinding
import io.openmessages.injection.appComponent
import io.openmessages.model.Recipient
import javax.inject.Inject

class AvatarView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    @Inject lateinit var colors: Colors
    @Inject lateinit var navigator: Navigator

    private var lookupKey: String? = null
    private var fullName: String? = null
    private var photoUri: String? = null
    private var lastUpdated: Long? = null
    private var theme: Colors.Theme
    private var layout: AvatarViewBinding

    init {
        if (!isInEditMode) {
            appComponent.inject(this)
        }

        theme = colors.theme()

        layout = AvatarViewBinding.inflate(LayoutInflater.from(context), this)
        setBackgroundResource(R.drawable.rounded_rect_12dp)
        clipToOutline = true
    }

    /**
     * Use the contact information to display the avatar.
     */
    fun setRecipient(recipient: Recipient?) {
        lookupKey = recipient?.contact?.lookupKey
        fullName = recipient?.contact?.name
        photoUri = recipient?.contact?.photoUri
        lastUpdated = recipient?.contact?.lastUpdate
        theme = colors.theme(recipient)
        updateView()
    }

    override fun onFinishInflate() {
        super.onFinishInflate()

        if (!isInEditMode) {
            updateView()
        }
    }

    /**
     * The colour of the bar this avatar sits on, when it sits on one rather than on the screen's
     * background. Its own colour can be the bar's, so its tile is then lifted off it.
     */
    var barColor: Int? = null
        set(value) {
            if (field == value) return
            field = value
            updateView()
        }

    private fun updateView() {
        // Apply theme
        val tile = when (val bar = barColor) {
            null -> theme.theme
            else -> ColorUtils.compositeColors(
                ColorUtils.setAlphaComponent(colors.contentColorOnTheme(bar), 0x40), theme.theme)
        }
        // Lifted off the bar, a tile may be too light for the white its colour goes with
        val content = theme.textPrimary.takeIf { color ->
            barColor == null || ColorUtils.calculateContrast(color, tile) >= MIN_CONTRAST
        } ?: colors.mostLegibleOn(tile)
        setBackgroundTint(tile)
        layout.initial.setTextColor(content)
        layout.icon.setTint(content)

        val initials = initialsOf(fullName)
        layout.initial.text = initials
        layout.icon.visibility = if (initials != null) GONE else VISIBLE

        layout.photo.setImageDrawable(null)
        photoUri?.let { photoUri ->
            Glide.with(layout.photo)
                    .load(photoUri)
                    .listener(noteLoadFailure { "loading a contact photo" })
                    .into(layout.photo)
        }
    }

    private companion object {
        /** What large letters and icons need against what they are on */
        const val MIN_CONTRAST = 3.0
    }
}

/**
 * The initials an avatar shows for [fullName]: its first and last words' first letters, or null to
 * show the person icon instead
 */
fun initialsOf(fullName: String?): String? {
    val initials = fullName
            ?.substringBefore(',')
            ?.split(" ").orEmpty()
            .filter { name -> name.isNotEmpty() }
            .map { name -> name[0] }
            .filter { initial -> initial.isLetterOrDigit() }
            .map { initial -> initial.toString() }

    return when {
        initials.isEmpty() -> null
        initials.size > 1 -> initials.first() + initials.last()
        else -> initials.first()
    }
}
