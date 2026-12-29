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
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import io.openmessages.contentproviders.MmsPartProvider
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.base.BaseViewModel
import io.openmessages.common.util.extensions.makeToast
import io.openmessages.interactor.SaveImage
import io.openmessages.manager.PermissionManager
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.util.DisplayNames
import io.openmessages.util.mime
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Maybe
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.schedulers.Schedulers
import javax.inject.Inject
import javax.inject.Named

class GalleryViewModel @Inject constructor(
    private val displayNames: DisplayNames,
    conversationRepo: ConversationRepository,
    @Named("partId") private val partId: Long,
    private val context: Context,
    private val messageRepo: MessageRepository,
    private val navigator: Navigator,
    private val saveImage: SaveImage,
    private val permissions: PermissionManager
) : BaseViewModel<GalleryView, GalleryState>(GalleryState()) {
    init {
        val threadId = Maybe.fromCallable {
            messageRepo.getMessageForPart(partId)?.threadId ?: run {
                note { "gallery: no message for part $partId, nothing to show" }
                null
            }
        }
                .subscribeOn(Schedulers.io())
                .cache()

        disposables += threadId
                .flatMapObservable(messageRepo::getPartsForConversation)
                .subscribe { parts ->
                    note { "gallery: ${parts.size} parts in the conversation" }
                    newState { copy(parts = parts) }
                }

        disposables += threadId
                .flatMapObservable(conversationRepo::observeConversation)
                .subscribe { conversation -> newState { copy(title = conversation.value?.let(displayNames::of)) } }
    }

    override fun bindView(view: GalleryView) {
        super.bindView(view)

        // When the screen is touched, toggle the visibility of the navigation UI
        view.screenTouched()
                .withLatestFrom(state) { _, state -> state.navigationVisible }
                .map { navigationVisible -> !navigationVisible }
                .autoDispose(view.scope())
                .subscribe { navigationVisible -> newState { copy(navigationVisible = navigationVisible) } }

        // Save image to device
        view.optionsItemSelected()
                .filter { it == R.id.save }
                .filter {
                    permissions.hasStorage().also {
                        if (!it) {
                            note { "not saved: no storage permission, asking" }
                            view.requestStoragePermission()
                        }
                    }
                }
                .withLatestFrom(view.pageChanged()) { _, part -> part.id }
                .autoDispose(view.scope())
                .subscribe { partId ->
                    note { "saving part $partId" }
                    saveImage.execute(partId) { context.makeToast(R.string.gallery_toast_saved) }
                }

        // Share image externally
        view.optionsItemSelected()
                .filter { it == R.id.share }
                .withLatestFrom(view.pageChanged()) { _, part -> part }
                .autoDispose(view.scope())
                .subscribe {
                    note { "sharing part ${it.id}, ${mime(it.type)}" }
                    navigator.shareFile(
                        MmsPartProvider().getUriForMmsPartId(context, it.id, it.getBestFilename()),
                        it.type
                    )
                }

        // message part context menu item selected - forward
        view.optionsItemSelected()
            .filter { it == R.id.forward }
            .withLatestFrom(view.pageChanged()) { _, part -> part }
            .autoDispose(view.scope())
            .subscribe {
                note { "forwarding part ${it.id}, ${mime(it.type)}" }
                navigator.showCompose("", listOf(it.getUri()))
            }

        // message part context menu item selected - open externally
        view.optionsItemSelected()
            .filter { it == R.id.openExternally }
            .withLatestFrom(view.pageChanged()) { _, part -> part }
            .autoDispose(view.scope())
            .subscribe {
                note { "opening part ${it.id} in another app, ${mime(it.type)}" }
                navigator.viewFile(
                    MmsPartProvider().getUriForMmsPartId(context, it.id, it.getBestFilename()),
                    it.type
                )
            }
    }

}
