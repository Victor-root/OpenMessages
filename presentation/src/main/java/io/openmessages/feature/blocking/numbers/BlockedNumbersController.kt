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
package io.openmessages.feature.blocking.numbers

import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.jakewharton.rxbinding4.view.clicks
import io.openmessages.R
import io.openmessages.common.base.BaseController
import io.openmessages.common.glass.asGlassButton
import io.openmessages.common.glass.wrapInGlassSource
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.widget.TextInputDialog
import io.openmessages.injection.appComponent
import io.openmessages.util.DisplayNames
import io.openmessages.util.PhoneNumberUtils
import io.openmessages.databinding.BlockedNumbersControllerBinding
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject

class BlockedNumbersController : BaseController<BlockedNumbersControllerBinding, BlockedNumbersView, BlockedNumbersState, BlockedNumbersPresenter>(),
    BlockedNumbersView {

    @Inject override lateinit var presenter: BlockedNumbersPresenter
    @Inject lateinit var colors: Colors
    @Inject lateinit var phoneNumberUtils: PhoneNumberUtils
    @Inject lateinit var displayNames: DisplayNames

    private val adapter by lazy { BlockedNumbersAdapter(activity!!, displayNames) }
    private val saveAddressSubject: Subject<String> = PublishSubject.create()

    init {
        appComponent.inject(this)
        retainViewMode = RetainViewMode.RETAIN_DETACH
    }

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup): BlockedNumbersControllerBinding =
        BlockedNumbersControllerBinding.inflate(inflater, container, false)

    override fun onAttach(view: View) {
        super.onAttach(view)
        presenter.bindIntents(this)
        setTitle(R.string.blocked_numbers_title)
        showBackButton(true)
    }

    override fun onViewCreated() {
        super.onViewCreated()
        if (themedActivity?.isGlass == true) binding.add.asGlassButton(binding.numbers.wrapInGlassSource(), 28)
        binding.add.setBackgroundTint(colors.theme().theme)
        binding.add.setTint(colors.theme().textPrimary)
        adapter.emptyView = binding.empty
        binding.numbers.adapter = adapter
    }

    override fun render(state: BlockedNumbersState) {
        state.numbers?.let { adapter.data = it }
    }

    override fun unblockAddress(): Observable<Long> = adapter.unblockAddress
    override fun addAddress(): Observable<*> = binding.add.clicks()
    override fun saveAddress(): Observable<String> = saveAddressSubject

    override fun showAddDialog() {
        val dialog = TextInputDialog(activity!!, colors, colors.theme().theme,
                activity!!.getString(R.string.blocked_numbers_dialog_title), clearable = false,
                listener = saveAddressSubject::onNext)
                .setInput(InputType.TYPE_CLASS_PHONE, R.string.blocked_numbers_dialog_hint)
                .setSaveLabel(R.string.blocked_numbers_dialog_block)
        val textWatcher = BlockedNumberTextWatcher(dialog.field, phoneNumberUtils)
        dialog.setOnDismissListener { textWatcher.dispose() }
        dialog.show()
    }

}
