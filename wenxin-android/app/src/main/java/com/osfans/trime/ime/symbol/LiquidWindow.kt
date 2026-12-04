/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.symbol

import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayoutManager
import com.osfans.trime.daemon.RimeSession
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.SymbolHistory
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.model.LiquidKeyboard
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import com.osfans.trime.ime.keyboard.KeyboardWindow
import com.osfans.trime.ime.keyboard.WenxinHandwritingWindow
import com.osfans.trime.ime.window.BoardWindow
import com.osfans.trime.ime.window.BoardWindowManager
import com.osfans.trime.ime.window.ResidentWindow
import org.kodein.di.instance

class LiquidWindow :
    BoardWindow.BarBoardWindow(),
    ResidentWindow {
    override val showBar get() = !theme.liquidKeyboard.sideTabs
    override val showTitle = false

    private val service: TrimeInputMethodService by di.instance()
    private val rime: RimeSession by di.instance()
    private val theme: Theme by di.instance()
    private val windowManager: BoardWindowManager by di.instance()
    private val commonKeyboardActionListener: CommonKeyboardActionListener by di.instance()

    private lateinit var liquidLayout: LiquidLayout
    private var activeTab = ""
    private var handwritingReturn: WenxinHandwritingWindow? = null
    val returnsToHandwriting get() = handwritingReturn != null

    fun openForHandwriting(window: WenxinHandwritingWindow) {
        val tab = LiquidData.getTagList().indexOfFirst { it.label == "中文" }
        if (tab < 0) return
        handwritingReturn = window
        windowManager.attachWindow(this)
        setDataByIndex(tab)
    }

    private fun returnToInput() {
        val handwriting = handwritingReturn
        if (handwriting != null) windowManager.attachWindow(handwriting) else windowManager.attachWindow(KeyboardWindow)
    }
    private val railIndices get() = LiquidData.getTagList().indices.filter { LiquidData.getTagList()[it].label != "表情" }
    private val symbolHistory = SymbolHistory(180)
    var currentDataType: LiquidData.Type = LiquidData.Type.SINGLE
        private set

    private val adapter by lazy {
        LiquidAdapter(theme) {
            when (currentDataType) {
                LiquidData.Type.SYMBOL -> triggerSymbolInput(this.altText)
                LiquidData.Type.TABS -> {
                    val realPosition = LiquidData.getTagList()
                        .indexOfFirst { it.label == this.text }
                    setDataByIndex(realPosition)
                }
                else -> {
                    val text = this.text
                    service.postRimeJob { commitLiteral(text) }
                    if (currentDataType != LiquidData.Type.HISTORY) {
                        symbolHistory.insert(this.text)
                        symbolHistory.save()
                    }
                    if (theme.liquidKeyboard.sideTabs && !liquidLayout.keepOpen) {
                        returnToInput()
                    }
                }
            }
        }
    }

    private val mainLayoutManager by lazy {
        FlexboxLayoutManager(context).apply {
            flexDirection = FlexDirection.ROW
            flexWrap = FlexWrap.WRAP
        }
    }

    companion object : ResidentWindow.Key

    override val key: ResidentWindow.Key
        get() = LiquidWindow

    override fun onCreateView(): View = LiquidLayout(context, theme, commonKeyboardActionListener).apply {
        liquidLayout = this
        setReturnAction(::returnToInput)
        tabsUi.apply {
            val tags = LiquidData.getTagList()
            setTags(if (theme.liquidKeyboard.sideTabs) railIndices.map { tags[it] } else tags)
            setOnTabClickListener { i ->
                setDataByIndex(if (theme.liquidKeyboard.sideTabs) railIndices[i] else i)
            }
        }
        recyclerView.apply {
            if (theme.liquidKeyboard.sideTabs) {
                layoutManager = GridLayoutManager(context, 4).apply {
                    spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                        override fun getSpanSize(position: Int) = if (activeTab == "网络") 2 else 1
                    }
                }
            } else {
                layoutManager = mainLayoutManager
            }
            this.adapter = this@LiquidWindow.adapter
        }
    }

    override fun onCreateBarView() = liquidLayout.tabsUi.root.takeUnless { theme.liquidKeyboard.sideTabs }

    override fun onAttached() {
        if (theme.liquidKeyboard.sideTabs) liquidLayout.resetLock()
    }

    override fun onDetached() {
        handwritingReturn = null
    }

    fun setDataByIndex(i: Int) {
        val tag = LiquidData.getTagList()[i]
        activeTab = tag.label
        currentDataType = tag.type
        liquidLayout.tabsUi.activateTab(if (theme.liquidKeyboard.sideTabs) railIndices.indexOf(i) else i)
        if (theme.liquidKeyboard.sideTabs) liquidLayout.recyclerView.requestLayout()
        when (tag.type) {
            LiquidData.Type.HISTORY -> {
                symbolHistory.load()
                submitData(symbolHistory.toOrderedList().map { LiquidKeyboard.KeyItem(it) })
            }
            else -> {
                val data = LiquidData.getDataByIndex(i)
                submitData(data)
            }
        }
    }

    private fun submitData(data: List<LiquidKeyboard.KeyItem>) {
        adapter.submitList(data)
        if (theme.liquidKeyboard.sideTabs) liquidLayout.recyclerView.scrollToPosition(0)
    }

    private fun triggerSymbolInput(symbol: String) {
        rime.launchOnReady {
            val (isAsciiMode, isAsciiPunch) = it.statusCached.run { isAsciiMode to isAsciiPunct }
            if (isAsciiMode) it.setRuntimeOption("ascii_mode", false)
            if (isAsciiPunch) it.setRuntimeOption("ascii_punch", false)
            it.clearComposition()
            it.simulateKeySequence(symbol)
            if (isAsciiPunch) it.setRuntimeOption("ascii_punch", true)
            ContextCompat.getMainExecutor(service).execute {
                returnToInput()
            }
        }
    }
}
