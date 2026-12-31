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
import android.graphics.Color
import android.util.AttributeSet
import android.view.LayoutInflater
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.content.res.use
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import io.openmessages.R
import io.openmessages.common.util.extensions.getColorCompat
import io.openmessages.common.util.extensions.resolveThemeAttribute
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.databinding.GroupAvatarViewBinding
import io.openmessages.model.Recipient

class GroupAvatarView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ConstraintLayout(context, attrs) {

    private var layout: GroupAvatarViewBinding =
        GroupAvatarViewBinding.inflate(LayoutInflater.from(context), this)

    var recipients: List<Recipient> = ArrayList()
        set(value) {
            field = value.inAvatarOrder()
            updateView()
        }

    /** The colour of the ring that sets the front avatar apart, that of what the avatars sit on */
    private var ringColor: Int? = null

    init {
        context.obtainStyledAttributes(attrs, R.styleable.GroupAvatarView).use { styled ->
            if (styled.hasValue(R.styleable.GroupAvatarView_ringColor)) {
                ringColor = styled.getColor(R.styleable.GroupAvatarView_ringColor, Color.TRANSPARENT)
            }
        }
    }

    /** The colour of the bar these avatars sit on, see [AvatarView.barColor] */
    var barColor: Int? = null
        set(value) {
            if (field == value) return
            field = value
            updateView()
        }

    /** Each picture then shows it is pressed, in its own shape */
    override fun setOnClickListener(listener: OnClickListener?) {
        super.setOnClickListener(listener)
        val pressed = context.resolveThemeAttribute(android.R.attr.selectableItemBackground)
        listOf(layout.avatar1, layout.avatar2).forEach { avatar ->
            avatar.foreground = if (listener == null) null else ContextCompat.getDrawable(context, pressed)
        }
    }

    override fun onFinishInflate() {
        super.onFinishInflate()

        if (!isInEditMode) {
            updateView()
        }
    }

    private fun updateView() {
        layout.avatar1Frame.setBackgroundTint(when (recipients.size > 1) {
            true -> barColor ?: ringColor ?: context.resolveThemeColor(android.R.attr.windowBackground)
            false -> context.getColorCompat(android.R.color.transparent)
        })
        layout.avatar1Frame.updateLayoutParams<LayoutParams> {
            matchConstraintPercentWidth = if (recipients.size > 1) 0.75f else 1.0f
        }
        layout.avatar2.isVisible = recipients.size > 1


        layout.avatar1.barColor = barColor
        layout.avatar2.barColor = barColor
        recipients.getOrNull(0).run(layout.avatar1::setRecipient)
        recipients.getOrNull(1).run(layout.avatar2::setRecipient)
    }

}

/** The order the recipients of a group take in its picture, which shows the first two */
fun List<Recipient>.inAvatarOrder() = sortedWith(compareByDescending { recipient -> recipient.contact?.lookupKey })
