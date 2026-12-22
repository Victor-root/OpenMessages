package io.openmessages.common.util.extensions

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import io.openmessages.R
import io.openmessages.common.util.Colors
import io.openmessages.common.widget.inAvatarOrder
import io.openmessages.model.Conversation

/** The icons of two of the recipients, one over the other as GroupAvatarView shows them; not on the main thread */
fun Conversation.getThemedIcon(context: Context, colors: Colors, width: Int, height: Int): IconCompat {
    val size = minOf(width, height)
    val iconSize = size * 7 / 10
    val icons = recipients.inAvatarOrder().take(2)
        .mapNotNull { recipient -> recipient.getThemedBitmap(context, colors.theme(recipient), iconSize, iconSize) }
    if (icons.size < 2) return IconCompat.createWithResource(context, R.mipmap.ic_shortcut_people)

    val (front, back) = icons
    val bitmap = createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val offset = (size - iconSize).toFloat()
    Canvas(bitmap).apply {
        drawBitmap(back, offset, 0f, null)
        val gap = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        drawCircle(iconSize / 2f, offset + iconSize / 2f, iconSize / 2f + size * 0.03f, gap)
        drawBitmap(front, 0f, offset, null)
    }
    return IconCompat.createWithBitmap(bitmap)
}

/**
 * Whether a row showing this conversation shows the same thing as one showing [other]: what it
 * shows comes from the conversation, its last message and the contacts of its recipients
 */
fun Conversation.looksLike(other: Conversation): Boolean {
    return this == other &&
            lastMessage == other.lastMessage &&
            lastMessage?.parts == other.lastMessage?.parts &&
            recipients == other.recipients &&
            recipients.map { it.contact } == other.recipients.map { it.contact }
}
