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

import android.Manifest
import android.graphics.Color
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import dagger.android.AndroidInjection
import io.openmessages.R
import io.openmessages.common.ViewModelFactory
import io.openmessages.common.base.BaseActivity
import io.openmessages.common.util.DateFormatter
import io.openmessages.common.util.extensions.setVisible
import io.openmessages.databinding.GalleryActivityBinding
import io.openmessages.model.MmsPart
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject

class GalleryActivity : BaseActivity(), GalleryView {

    // Full-screen media viewer with its own chrome, its bars black like its background
    override val supportsEdgeToEdge get() = false

    /** Dark over the pictures, as the title written on it is always white */
    override val glassTint get() = Color.BLACK

    /** The pictures fill the screen, the bar over them */
    override fun onHeaderHeight(height: Int) = Unit

    private lateinit var binding: GalleryActivityBinding

    @Inject lateinit var dateFormatter: DateFormatter
    @Inject lateinit var viewModelFactory: ViewModelFactory
    @Inject lateinit var pagerAdapter: GalleryPagerAdapter

    val partId by lazy { intent.getLongExtra("partId", 0L) }

    /** The part on screen: the one tapped at first, then whichever was swiped to */
    private var shownPartId = 0L

    private val optionsItemSubject: Subject<Int> = PublishSubject.create()
    private val pageChangedSubject: Subject<MmsPart> = PublishSubject.create()
    private val viewModel by lazy { ViewModelProvider(this, viewModelFactory)[GalleryViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)
        binding = GalleryActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBars(Color.BLACK)
        menuAccent = Color.WHITE
        shownPartId = savedInstanceState?.getLong(SHOWN_PART_KEY) ?: partId
        showBackButton(true)
        viewModel.bindView(this)

        binding.pager.adapter = pagerAdapter
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                this@GalleryActivity.onPageSelected(position)
            }
        })

        // Open on the part to show, once the parts have come in
        pagerAdapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                pagerAdapter.data.indexOfFirst { part -> part.id == shownPartId }
                        .takeIf { index -> index != -1 }
                        ?.let { index ->
                            onPageSelected(index)
                            binding.pager.setCurrentItem(index, false)
                            pagerAdapter.unregisterAdapterDataObserver(this)
                        }
            }
        })
    }

    fun onPageSelected(position: Int) {
        pagerAdapter.pause()
        binding.toolbarSubtitle.text = pagerAdapter.getItemOrNull(position)?.messages?.firstOrNull()?.date
                ?.let(dateFormatter::getDetailedTimestamp)
        binding.toolbarSubtitle.isVisible = binding.toolbarTitle.text.isNotBlank()

        pagerAdapter.getItemOrNull(position)?.let { part ->
            shownPartId = part.id
            pageChangedSubject.onNext(part)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(SHOWN_PART_KEY, shownPartId)
        super.onSaveInstanceState(outState)
    }

    override fun render(state: GalleryState) {
        toolbar?.setVisible(state.navigationVisible)

        title = state.title
        state.parts?.let { pagerAdapter.data = it }
    }

    override fun optionsItemSelected(): Observable<Int> = optionsItemSubject

    override fun screenTouched(): Observable<*> = pagerAdapter.clicks

    override fun pageChanged(): Observable<MmsPart> = pageChangedSubject

    override fun requestStoragePermission() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 0)
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.mms_part_menu, menu)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> onBackPressedDispatcher.onBackPressed()
            else -> optionsItemSubject.onNext(item.itemId)
        }
        return true
    }

    override fun onPause() {
        super.onPause()
        pagerAdapter.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        pagerAdapter.destroy()
    }

    private companion object {
        const val SHOWN_PART_KEY = "shownPart"
    }

}
