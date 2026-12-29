package io.openmessages.feature.blocking.manager

import android.content.Context
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import io.openmessages.R
import io.openmessages.blocking.BlockingClient
import io.openmessages.blocking.CallBlockerBlockingClient
import io.openmessages.blocking.CallControlBlockingClient
import io.openmessages.blocking.BuiltInBlockingClient
import io.openmessages.blocking.ShouldIAnswerBlockingClient
import io.openmessages.common.Navigator
import io.openmessages.common.base.BasePresenter
import io.openmessages.repository.ConversationRepository
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.schedulers.Schedulers
import javax.inject.Inject

class BlockingManagerPresenter @Inject constructor(
    private val callBlocker: CallBlockerBlockingClient,
    private val callControl: CallControlBlockingClient,
    private val context: Context,
    private val conversationRepo: ConversationRepository,
    private val navigator: Navigator,
    private val prefs: Preferences,
    private val builtIn: BuiltInBlockingClient,
    private val shouldIAnswer: ShouldIAnswerBlockingClient
) : BasePresenter<BlockingManagerView, BlockingManagerState>(BlockingManagerState(
        blockingManager = prefs.blockingManager.get(),
        callBlockerInstalled = callBlocker.isAvailable(),
        callControlInstalled = callControl.isAvailable(),
        siaInstalled = shouldIAnswer.isAvailable()
)) {

    init {
        disposables += prefs.blockingManager.asObservable()
                .subscribe { manager -> newState { copy(blockingManager = manager) } }
    }

    override fun bindIntents(view: BlockingManagerView) {
        super.bindIntents(view)

        view.activityResumed()
                .map { callBlocker.isAvailable() }
                .distinctUntilChanged()
                .autoDispose(view.scope())
                .subscribe { available -> newState { copy(callBlockerInstalled = available) } }

        view.activityResumed()
                .map { callControl.isAvailable() }
                .distinctUntilChanged()
                .autoDispose(view.scope())
                .subscribe { available -> newState { copy(callControlInstalled = available) } }

        view.activityResumed()
                .map { shouldIAnswer.isAvailable() }
                .distinctUntilChanged()
                .autoDispose(view.scope())
                .subscribe { available -> newState { copy(siaInstalled = available) } }

        view.builtInClicked()
                .observeOn(Schedulers.io())
                .map { getAddressesToBlock(builtIn) }
                .doOnNext { numbers -> note { "back to the built-in blocking, ${numbers.size} numbers to copy" } }
                .switchMap { numbers -> builtIn.block(numbers).andThen(Observable.just(Unit)) } // Hack
                .autoDispose(view.scope())
                .subscribe {
                    prefs.blockingManager.set(Preferences.BLOCKING_MANAGER_DEFAULT)
                }

        view.callBlockerClicked()
                .filter {
                    val installed = callBlocker.isAvailable()
                    if (!installed) {
                        note { "Call Blocker not installed, opening its store page" }
                        navigator.installCallBlocker()
                    }

                    val enabled = prefs.blockingManager.get() == Preferences.BLOCKING_MANAGER_CB
                    installed && !enabled
                }
                .autoDispose(view.scope())
                .subscribe {
                    prefs.blockingManager.set(Preferences.BLOCKING_MANAGER_CB)
                }

        view.callControlClicked()
                .filter {
                    val installed = callControl.isAvailable()
                    if (!installed) {
                        note { "Call Control not installed, opening its store page" }
                        navigator.installCallControl()
                    }

                    val enabled = prefs.blockingManager.get() == Preferences.BLOCKING_MANAGER_CC
                    installed && !enabled
                }
                .observeOn(Schedulers.io())
                .map { getAddressesToBlock(callControl) }
                .observeOn(AndroidSchedulers.mainThread())
                .switchMap { numbers ->
                    when (numbers.size) {
                        0 -> Observable.just(true)
                        else -> view.showCopyDialog(context.getString(R.string.blocking_manager_call_control_title))
                                .toObservable()
                    }
                }
                .doOnNext { newState { copy() } } // Radio button may have been selected when it shouldn't, fix it
                .filter { it }
                .observeOn(Schedulers.io())
                .map { getAddressesToBlock(callControl) } // This sucks. Can't wait to use coroutines
                .doOnNext { numbers -> note { "copying ${numbers.size} blocked numbers to Call Control" } }
                .switchMap { numbers -> callControl.block(numbers).andThen(Observable.just(Unit)) } // Hack
                .autoDispose(view.scope())
                .subscribe {
                    callControl.shouldBlock("callcontrol").blockingGet()
                    prefs.blockingManager.set(Preferences.BLOCKING_MANAGER_CC)
                }

        view.siaClicked()
                .filter {
                    val installed = shouldIAnswer.isAvailable()
                    if (!installed) {
                        note { "Should I Answer not installed, opening its store page" }
                        navigator.installSia()
                    }

                    val enabled = prefs.blockingManager.get() == Preferences.BLOCKING_MANAGER_SIA
                    installed && !enabled
                }
                .autoDispose(view.scope())
                .subscribe {
                    prefs.blockingManager.set(Preferences.BLOCKING_MANAGER_SIA)
                }
    }

    private fun getAddressesToBlock(client: BlockingClient) = conversationRepo.getBlockedConversations()
        .fold(listOf<String>()) { numbers, conversation -> numbers + conversation.recipients.map { it.address } }
        .filter { number -> client.isBlacklisted(number).blockingGet() !is BlockingClient.Action.Block }

}
