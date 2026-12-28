package io.openmessages.feature.blocking.manager

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isInvisible
import com.jakewharton.rxbinding4.view.clicks
import io.openmessages.R
import io.openmessages.common.base.BaseController
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.common.util.extensions.themeButtons
import io.openmessages.databinding.BlockingManagerControllerBinding
import io.openmessages.injection.appComponent
import io.openmessages.util.Preferences
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.subjects.PublishSubject
import javax.inject.Inject

class BlockingManagerController : BaseController<BlockingManagerControllerBinding, BlockingManagerView, BlockingManagerState, BlockingManagerPresenter>(),
    BlockingManagerView {

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup): BlockingManagerControllerBinding =
        BlockingManagerControllerBinding.inflate(inflater, container, false)

    @Inject lateinit var colors: Colors
    @Inject override lateinit var presenter: BlockingManagerPresenter

    private val activityResumedSubject: PublishSubject<Unit> = PublishSubject.create()

    init {
        appComponent.inject(this)
        retainViewMode = RetainViewMode.RETAIN_DETACH
    }

    override fun onAttach(view: View) {
        super.onAttach(view)
        presenter.bindIntents(this)
        setTitle(R.string.blocking_manager_title)
        showBackButton(true)

        val states = arrayOf(
                intArrayOf(android.R.attr.state_activated),
                intArrayOf(-android.R.attr.state_activated))

        val textTertiary = view.context.resolveThemeColor(android.R.attr.textColorTertiary)
        val imageTintList = ColorStateList(states,
            intArrayOf(colors.readableOnBackground(view.context, colors.theme().theme), textTertiary))

        binding.builtIn.actionView.imageTintList = imageTintList
        binding.callBlocker.actionView.imageTintList = imageTintList
        binding.callControl.actionView.imageTintList = imageTintList
        binding.shouldIAnswer.actionView.imageTintList = imageTintList
    }

    override fun onActivityResumed(activity: Activity) {
        activityResumedSubject.onNext(Unit)
    }

    override fun render(state: BlockingManagerState) {
        binding.builtIn.actionView.setImageResource(getActionIcon(true))
        binding.builtIn.actionView.isActivated = true
        binding.builtIn.actionView.isInvisible = state.blockingManager != Preferences.BLOCKING_MANAGER_DEFAULT

        binding.callBlocker.actionView.setImageResource(getActionIcon(state.callBlockerInstalled))
        binding.callBlocker.actionView.isActivated = state.callBlockerInstalled
        binding.callBlocker.actionView.isInvisible = state.blockingManager != Preferences.BLOCKING_MANAGER_CB
                && state.callBlockerInstalled

        binding.callControl.actionView.setImageResource(getActionIcon(state.callControlInstalled))
        binding.callControl.actionView.isActivated = state.callControlInstalled
        binding.callControl.actionView.isInvisible = state.blockingManager != Preferences.BLOCKING_MANAGER_CC
                && state.callControlInstalled

        binding.shouldIAnswer.actionView.setImageResource(getActionIcon(state.siaInstalled))
        binding.shouldIAnswer.actionView.isActivated = state.siaInstalled
        binding.shouldIAnswer.actionView.isInvisible = state.blockingManager != Preferences.BLOCKING_MANAGER_SIA
                && state.siaInstalled
    }

    private fun getActionIcon(installed: Boolean): Int = when {
        !installed -> R.drawable.ic_chevron_right_black_24dp
        else -> R.drawable.ic_check_white_24dp
    }

    override fun activityResumed(): Observable<*> = activityResumedSubject
    override fun builtInClicked(): Observable<*> = binding.builtIn.clicks()
    override fun callBlockerClicked(): Observable<*> = binding.callBlocker.clicks()
    override fun callControlClicked(): Observable<*> = binding.callControl.clicks()
    override fun siaClicked(): Observable<*> = binding.shouldIAnswer.clicks()

    override fun showCopyDialog(manager: String): Single<Boolean> = Single.create { emitter ->
        AlertDialog.Builder(activity!!)
                .setTitle(R.string.blocking_manager_copy_title)
                .setMessage(resources?.getString(R.string.blocking_manager_copy_summary, manager))
                .setPositiveButton(R.string.button_continue) { _, _ -> emitter.onSuccess(true) }
                .setNegativeButton(R.string.button_cancel) { _, _ -> emitter.onSuccess(false) }
                .setCancelable(false)
                .show()
                .themeButtons(colors.theme().theme)
    }

}
