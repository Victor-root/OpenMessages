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
package io.openmessages.feature.gallery

import android.content.Context
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.bumptech.glide.Glide
import com.google.android.mms.pdu_alt.ContentType
import io.openmessages.R
import io.openmessages.common.base.BaseAdapter
import io.openmessages.common.base.BaseViewHolder
import io.openmessages.common.widget.noteLoadFailure
import io.openmessages.databinding.GalleryImagePageBinding
import io.openmessages.databinding.GalleryVideoPageBinding
import io.openmessages.extensions.isImage
import io.openmessages.extensions.isVideo
import io.openmessages.model.MmsPart
import io.openmessages.util.mime
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import java.util.*
import javax.inject.Inject

class GalleryPagerAdapter @Inject constructor(private val context: Context) : BaseAdapter<MmsPart, BaseViewHolder>() {

    companion object {
        private const val VIEW_TYPE_INVALID = 0
        private const val VIEW_TYPE_IMAGE = 1
        private const val VIEW_TYPE_VIDEO = 2
    }

    val clicks: Subject<View> = PublishSubject.create()

    private val contentResolver = context.contentResolver
    private val exoPlayers = Collections.newSetFromMap(WeakHashMap<ExoPlayer?, Boolean>())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BaseViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return BaseViewHolder(when (viewType) {
            VIEW_TYPE_IMAGE -> {
                val image = GalleryImagePageBinding.inflate(inflater, parent, false).image
                // A double tap goes straight between the fitted picture and the largest zoom, rather
                // than through the middle step PhotoView takes by default. Handling double taps
                // replaces PhotoView's own handling of single taps too, so the tap is passed on here.
                image.setOnDoubleTapListener(object : GestureDetector.SimpleOnGestureListener() {
                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                        clicks.onNext(image)
                        return true
                    }

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        val scale = when {
                            image.scale > image.minimumScale -> image.minimumScale
                            else -> image.maximumScale
                        }
                        image.setScale(scale, e.x, e.y, true)
                        return true
                    }
                })
                image
            }

            VIEW_TYPE_VIDEO -> inflater.inflate(R.layout.gallery_video_page, parent, false)
                .apply { setOnClickListener(clicks::onNext) }

            else -> inflater.inflate(R.layout.gallery_invalid_page, parent, false)
                .apply {
                    note { "gallery: a part that is neither picture nor video, shown as unreadable" }
                    setOnClickListener(clicks::onNext)
                }
        })
    }

    override fun onBindViewHolder(holder: BaseViewHolder, position: Int) {
        val part = getItem(position)
        when (getItemViewType(position)) {
            VIEW_TYPE_IMAGE -> {
                val binding = GalleryImagePageBinding.bind(holder.itemView)
                // We need to explicitly request a gif from glide for animations to work
                when (part.getUri().let(contentResolver::getType)) {
                    ContentType.IMAGE_GIF -> Glide.with(context)
                            .asGif()
                            .load(part.getUri())
                            .listener(noteLoadFailure { "loading the animation of part ${part.id}" })
                            .into(binding.image)

                    else -> Glide.with(context)
                            .asBitmap()
                            .load(part.getUri())
                            .listener(noteLoadFailure { "loading the picture of part ${part.id}, ${mime(part.type)}" })
                            .into(binding.image)
                }
            }

            VIEW_TYPE_VIDEO -> {
                val binding = GalleryVideoPageBinding.bind(holder.itemView)
                releasePlayer(binding)
                val exoPlayer = ExoPlayer.Builder(context).build()
                binding.video.player = exoPlayer
                exoPlayers.add(exoPlayer)
                exoPlayer.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) =
                        noteFailure(error) { "playing video part ${part.id}, ${error.errorCodeName}" }
                })

                exoPlayer.setMediaItem(MediaItem.fromUri(part.getUri()))
                exoPlayer.prepare()
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        val part = getItem(position)
        return when {
            part.isImage() -> VIEW_TYPE_IMAGE
            part.isVideo() -> VIEW_TYPE_VIDEO
            else -> VIEW_TYPE_INVALID
        }
    }

    override fun onViewRecycled(holder: BaseViewHolder) {
        if (holder.itemViewType == VIEW_TYPE_VIDEO) releasePlayer(GalleryVideoPageBinding.bind(holder.itemView))
    }

    private fun releasePlayer(binding: GalleryVideoPageBinding) {
        (binding.video.player as? ExoPlayer)?.let { exoPlayer ->
            exoPlayers.remove(exoPlayer)
            exoPlayer.release()
        }
        binding.video.player = null
    }

    /** Stops the videos playing, which go on behind another page or once the app is left */
    fun pause() {
        exoPlayers.forEach { exoPlayer -> exoPlayer?.pause() }
    }

    fun destroy() {
        exoPlayers.forEach { exoPlayer -> exoPlayer?.release() }
    }

}
