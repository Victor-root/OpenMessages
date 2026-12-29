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
package io.openmessages.feature.compose.part

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
import android.media.MediaMetadataRetriever.METADATA_KEY_TITLE
import android.view.View
import android.widget.SeekBar
import io.openmessages.common.AppMediaPlayer
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.base.BaseViewHolder
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.widget.BubbleImageView
import io.openmessages.databinding.MmsAudioPreviewListItemBinding
import io.openmessages.extensions.isAudio
import io.openmessages.extensions.resourceExists
import io.openmessages.feature.compose.MessagesAdapter
import io.openmessages.model.Message
import io.openmessages.model.MmsPart
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.schedulers.Schedulers
import java.util.concurrent.TimeUnit
import javax.inject.Inject


class AudioBinder @Inject constructor(colors: Colors, private val context: Context) :
    PartBinder() {

    @Inject lateinit var navigator: Navigator

    override val partLayout = R.layout.mms_audio_preview_list_item
    override var theme = colors.theme()

    override fun canBindPart(part: MmsPart) = part.isAudio()

    var audioState = MessagesAdapter.AudioState(-1, AppMediaPlayer.PlayingState.Stopped)

    private fun startSeekBarUpdateTimer() {
        audioState.apply {
            seekBarUpdater?.dispose()
            seekBarUpdater = Observable.interval(500, TimeUnit.MILLISECONDS)
                .subscribeOn(Schedulers.single())
                .observeOn(AndroidSchedulers.mainThread())
                .doOnNext {
                    viewHolder?.let { holder ->
                        val binding = MmsAudioPreviewListItemBinding.bind(holder.itemView)
                        binding.seekBar.progress = AppMediaPlayer.currentPosition
                        binding.time.text = formatTime(AppMediaPlayer.currentPosition)
                    }
                }
                .subscribe()
        }
    }

    /** m:ss, as the player of the dialer shows it */
    private fun formatTime(millis: Int): String {
        val seconds = (millis / 1000).coerceAtLeast(0)
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    /** The bar and the time follow the player, for the sound playing or paused */
    private fun showProgress(binding: MmsAudioPreviewListItemBinding) {
        binding.seekBar.max = AppMediaPlayer.duration
        binding.seekBar.isEnabled = true
        binding.seekBar.progress = AppMediaPlayer.currentPosition
        binding.time.text = formatTime(AppMediaPlayer.currentPosition)
    }

    private fun uiToPlaying(binding: MmsAudioPreviewListItemBinding) {
        showProgress(binding)
        binding.playPause.setImageResource(R.drawable.ic_pause_rounded_24dp)
        binding.playPause.tag = AppMediaPlayer.PlayingState.Playing
    }

    private fun uiToPaused(binding: MmsAudioPreviewListItemBinding) {
        showProgress(binding)
        binding.playPause.setImageResource(R.drawable.ic_play_arrow_rounded_24dp)
        binding.playPause.tag = AppMediaPlayer.PlayingState.Paused
    }

    /** Stopped, the time is the length of the sound, which the time view carries from its binding */
    private fun uiToStopped(binding: MmsAudioPreviewListItemBinding) {
        val duration = binding.time.tag as? Int ?: 0
        binding.seekBar.progress = 0
        binding.seekBar.max = duration
        binding.seekBar.isEnabled = false
        binding.time.text = formatTime(duration)
        binding.playPause.setImageResource(R.drawable.ic_play_arrow_rounded_24dp)
        binding.playPause.tag = AppMediaPlayer.PlayingState.Stopped
    }

    override fun bindPart(
        holder: BaseViewHolder,
        part: MmsPart,
        message: Message,
        canGroupWithPrevious: Boolean,
        canGroupWithNext: Boolean,
    ) {
        val binding = MmsAudioPreviewListItemBinding.bind(holder.itemView)

        // click on background - passes back to compose view model
        holder.itemView.setOnClickListener { clicks.onNext(part.id) }

        // play/pause button click handling
        binding.playPause.setOnClickListener {
            when (binding.playPause.tag) {
                AppMediaPlayer.PlayingState.Playing -> {
                    if (audioState.partId == part.id) {
                        note { "audio part ${part.id} paused" }
                        AppMediaPlayer.pause()
                        uiToPaused(binding)
                        audioState.state = AppMediaPlayer.PlayingState.Paused

                        // stop progress bar update timer
                        audioState.seekBarUpdater?.dispose()
                    }
                }
                AppMediaPlayer.PlayingState.Paused -> {
                    if (audioState.partId == part.id) {
                        note { "audio part ${part.id} resumed" }
                        AppMediaPlayer.start()
                        uiToPlaying(binding)
                        audioState.state = AppMediaPlayer.PlayingState.Playing

                        // start progress bar update timer
                        startSeekBarUpdateTimer()
                    }
                }
                else -> {
                    if (part.getUri().resourceExists(context)) {
                        AppMediaPlayer.reset() // make sure reset before trying to (re-)use

                        AppMediaPlayer.setOnPreparedListener {
                            // start media playing
                            AppMediaPlayer.start()
                            note { "audio part ${part.id} playing, ${AppMediaPlayer.duration} ms" }

                            uiToPlaying(binding)

                            // set current view holder and part as active
                            audioState.apply {
                                audioState.state = AppMediaPlayer.PlayingState.Playing
                                partId = part.id
                                viewHolder = holder
                            }

                            // start progress bar update timer
                            startSeekBarUpdateTimer()
                        }

                        AppMediaPlayer.setOnErrorListener { _, what, extra ->
                            note { "audio part ${part.id} failed to play: $what, $extra" }
                            false
                        }

                        AppMediaPlayer.setOnCompletionListener {   // also called on error, after the error listener
                            note { "audio part ${part.id} ended or stopped" }
                            audioState.apply {
                                // if this part is currently active, set it to stopped and inactive
                                if ((partId == part.id) && (viewHolder != null)) {
                                    val stoppedBinding = MmsAudioPreviewListItemBinding.bind(viewHolder!!.itemView)
                                    uiToStopped(stoppedBinding)
                                }

                                state = AppMediaPlayer.PlayingState.Stopped
                                partId = -1
                                viewHolder = null
                            }
                        }

                        // start the media player play sequence
                        AppMediaPlayer.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)     // music, maybe?? could be voice. don't want to use CONTENT_TYPE_UNKNOWN though
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .build()
                        )

                        AppMediaPlayer.setDataSource(context, part.getUri())

                        AppMediaPlayer.prepareAsync()
                    } else {
                        note { "audio part ${part.id} not played: the file cannot be read" }
                    }
                }
            }
        }

        // if this item is the active active audio item update the active view holder
        if (audioState.partId == part.id)
            audioState.viewHolder = holder
        // else, this is not the active item so ensure the stored view holder is not this one
        else if (audioState.viewHolder == holder)
            audioState.viewHolder = null

        // tint colours
        val secondaryColor =
            if (!message.isMe())
                theme.theme
            else
                holder.itemView.context.resolveThemeColor(R.attr.bubbleColor)
        val primaryColor =
            if (!message.isMe())
                theme.textPrimary
            else
                holder.itemView.context.resolveThemeColor(android.R.attr.textColorPrimary)

        // the sound's title if it has one, and its length, which is shown until it plays
        var duration = 0
        MediaMetadataRetriever().apply {
            try {
                if (part.getUri().resourceExists(context))
                    setDataSource(context, part.getUri())

                duration = extractMetadata(METADATA_KEY_DURATION)?.toIntOrNull() ?: 0

                binding.metadataTitle.apply {
                    text = extractMetadata(METADATA_KEY_TITLE)

                    if (text.isNullOrEmpty())
                        visibility = View.GONE
                    else {
                        visibility = View.VISIBLE
                        setTextColor(primaryColor)
                    }
                }
            } catch (e: Exception) {
                noteFailure(e) { "reading the length of audio part ${part.id}" }
            }
            finally {
                release()
            }
        }
        binding.time.tag = duration

        // seek bar
        binding.seekBar.apply {
            setColors(primaryColor)

            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(p0: SeekBar?, progress: Int, fromUser: Boolean) {
                    // if seek was initiated by the user and this part is currently playing
                    if (fromUser)
                        AppMediaPlayer.seekTo(progress)
                }
                override fun onStartTrackingTouch(p0: SeekBar?) { /* nothing */ }
                override fun onStopTrackingTouch(p0: SeekBar?) { /* nothing */ }
            })
        }

        binding.time.setTextColor(primaryColor)

        // playPause button
        binding.playPause.apply {
            if ((audioState.partId == part.id) &&
                (audioState.state == AppMediaPlayer.PlayingState.Playing))
                uiToPlaying(binding)
            else if ((audioState.partId == part.id) &&
                (audioState.state == AppMediaPlayer.PlayingState.Paused))
                uiToPaused(binding)
            else
                uiToStopped(binding)

            setTint(primaryColor)
        }

        // the bubble the controls sit in
        binding.thumbnail.apply {
            bubbleStyle = when {
                !canGroupWithPrevious && canGroupWithNext ->
                    if (message.isMe()) BubbleImageView.Style.OUT_FIRST else BubbleImageView.Style.IN_FIRST

                canGroupWithPrevious && canGroupWithNext ->
                    if (message.isMe()) BubbleImageView.Style.OUT_MIDDLE else BubbleImageView.Style.IN_MIDDLE

                canGroupWithPrevious && !canGroupWithNext ->
                    if (message.isMe()) BubbleImageView.Style.OUT_LAST else BubbleImageView.Style.IN_LAST

                else -> BubbleImageView.Style.ONLY
            }
            setTint(secondaryColor)
        }
    }
}
