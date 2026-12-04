/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui.main

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.osfans.trime.R
import com.osfans.trime.wenxin.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

/** Native reading surface. No preview/sample content is ever loaded here. */
class MainFragment : Fragment() {
    private val store by lazy { ReviewStore(requireContext()) }
    private lateinit var content: LinearLayout
    private lateinit var navigation: LinearLayout
    private var tab = 0
    private var date = ReviewContract.yesterday()
    private var day: ReviewDay? = null
    private var busy = false
    private var generationError = false
    private var reviewMode = ReviewMode.FIRST
    private var notes = JSONArray()
    private var noteQuery = ""
    private var noteEditor: ComponentDialog? = null
    private var loadGeneration = 0
    private val ink = Color.rgb(72,66,61)
    private val muted = Color.rgb(153,143,132)
    private val rose = Color.rgb(182,129,131)
    private val pageColor = Color.rgb(251,248,241)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun dialogBuilder() = AlertDialog.Builder(requireContext(), R.style.Theme_WenxinDialog)

    private fun dialogBody(view: View, horizontal: Int) = FrameLayout(view.context).apply {
        setPadding(dp(horizontal), dp(16), dp(horizontal), dp(12))
        addView(view, FrameLayout.LayoutParams(-1, -2))
    }

    private fun dialogField() = EditText(dialogBuilder().context).apply {
        textSize = 16f
        setTextColor(ink)
        setHintTextColor(Color.rgb(116, 105, 95))
        setLineSpacing(dp(4).toFloat(), 1f)
        background = GradientDrawable().apply {
            setColor(Color.rgb(244, 238, 231))
            cornerRadius = dp(14).toFloat()
        }
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt("tab") ?: 0
        date = savedInstanceState?.getString("date") ?: ReviewContract.yesterday()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val root = LinearLayout(requireContext()).apply { orientation=LinearLayout.VERTICAL;setBackgroundColor(pageColor) }
        val scroll = ScrollView(requireContext()).apply { isFillViewport=true;clipToPadding=false }
        content = LinearLayout(requireContext()).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(22),dp(12),dp(22),dp(30)) }
        scroll.addView(content)
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        line(root,0)
        navigation = LinearLayout(requireContext()).apply { orientation=LinearLayout.HORIZONTAL;setPadding(dp(4),dp(8),dp(4),dp(14)) }
        root.addView(navigation)
        return root
    }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out);out.putInt("tab",tab);out.putString("date",date) }
    private val quoteClock = android.os.Handler(android.os.Looper.getMainLooper())
    private var quoteDate = ""
    private var quoteViews: List<TextView> = emptyList()
    private val refreshQuote = object : Runnable {
        override fun run() {
            updateQuote()
            quoteClock.postDelayed(this, 30_000)
        }
    }

    override fun onResume() {
        super.onResume()
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        refreshQuote.run()
        load()
    }

    override fun onPause() {
        quoteClock.removeCallbacks(refreshQuote)
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onPause()
    }
    override fun onDestroyView() {
        loadGeneration++
        quoteViews = emptyList()
        noteEditor?.dismiss()
        super.onDestroyView()
    }
    private fun load() {
        val token=++loadGeneration
        val selected=date
        lifecycleScope.launch {
            val result=withContext(Dispatchers.IO) { runCatching { store.load(selected) to JSONArray(store.notes()) } }
            if (view==null || token!=loadGeneration) return@launch
            result.onSuccess { day=it.first;notes=it.second }.onFailure { day=null }
            render()
        }
    }
    private fun text(value: String, size: Float=14f, color: Int=ink, target: LinearLayout=content, top: Int=0): TextView {
        return TextView(requireContext()).apply {
            this.text=value;textSize=size;setTextColor(color);setLineSpacing(dp(4).toFloat(),1.1f)
            includeFontPadding=false
            target.addView(this,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(top) })
        }
    }
    private fun action(value: CharSequence, size: Float=14f, top: Int=8, block: ()->Unit): TextView {
        return text("",size,rose,top=top).apply {
            text = value
            setPadding(0,dp(10),0,dp(10));isFocusable=true;isClickable=true
            val a=requireContext().obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground));background=a.getDrawable(0);a.recycle()
            setOnClickListener { block() }
        }
    }
    private fun line(target: LinearLayout=content, top: Int=20) {
        target.addView(View(requireContext()).apply { setBackgroundColor(Color.rgb(234,227,216)) },LinearLayout.LayoutParams(-1,dp(1)).apply { topMargin=dp(top);bottomMargin=if(target===content)dp(18) else 0 })
    }
    private fun render() {
        if(view==null)return
        quoteViews = emptyList()
        content.removeAllViews();navigation.removeAllViews()
        listOf("每日回顾","问心","备忘录","我的").forEachIndexed { i,label ->
            navigation.addView(TextView(requireContext()).apply {
                text=label;textSize=13f;gravity=Gravity.CENTER;setTextColor(if(tab==i)rose else muted);setPadding(0,dp(12),0,dp(12));isFocusable=true;isClickable=true
                val icons=intArrayOf(com.osfans.trime.R.drawable.ic_baseline_book_24,com.osfans.trime.R.drawable.ic_app_icon_foreground,com.osfans.trime.R.drawable.ic_baseline_edit_24,com.osfans.trime.R.drawable.ic_wenxin_person)
                val icon=androidx.core.content.ContextCompat.getDrawable(requireContext(),icons[i])?.mutate()
                icon?.setTint(if(tab==i)rose else muted)
                icon?.setBounds(0,0,dp(if(i==1)30 else 22),dp(if(i==1)30 else 22))
                setCompoundDrawables(null,icon,null,null);compoundDrawablePadding=dp(4)
                setOnClickListener { tab=i;render() }
            },LinearLayout.LayoutParams(0,-2,1f))
        }
        when(tab){0->daily();1->insight();2->memo();3->mine()}
    }
    private fun updateQuote() {
        if (quoteViews.isEmpty()) return
        if (date == quoteDate) return
        val (year, month, dayOfMonth) = date.split('-').map(String::toInt)
        val utcDay = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month - 1, dayOfMonth)
        }.timeInMillis / 86_400_000
        val note = DailyNote.forDay(utcDay)
        quoteViews[0].text = note?.first ?: "这一天暂无笺语"
        quoteViews[1].text = note?.second.orEmpty()
        quoteViews[1].visibility = if (note == null) View.GONE else View.VISIBLE
        quoteDate = date
    }

    private fun daily() {
        dateHeading("每日一笺", 19f)
        renderDailyBody()
    }

    private fun dateHeading(title: String, size: Float) {
        val heading = LinearLayout(requireContext()).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        content.addView(heading, LinearLayout.LayoutParams(-1, -2))
        text(title, size, target = heading).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }
        heading.addView(androidx.appcompat.widget.AppCompatButton(requireContext()).apply {
            text = "$date  ▾"
            contentDescription = "选择回顾日期，当前为 $date"
            textSize = 13f
            setTextColor(ink)
            isAllCaps = false
            minHeight = dp(50)
            val fill = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.rgb(241, 233, 224))
            }
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(45, 182, 129, 131)),
                android.graphics.drawable.InsetDrawable(fill, 0, dp(2), 0, dp(2)),
                null,
            )
            setPadding(dp(18), dp(8), dp(18), dp(8))
            isEnabled = !busy
            alpha = if (busy) 0.55f else 1f
            setOnClickListener { chooseDate() }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    }

    private fun renderDailyBody() {
        quoteViews = listOf(
            text("", 23f, top = 16).apply {
                typeface = android.graphics.Typeface.SERIF
                setLineSpacing(dp(5).toFloat(), 1.15f)
            },
            text("", 12f, muted, top = 14).apply { gravity = Gravity.END },
        )
        quoteDate = ""
        updateQuote()
        line(top = 24)
        val data=day
        val review=data?.review
        if(review==null){
            text(if(busy) "正在整理这一天……" else "这一天还没有回顾",17f)
            text(if(generationError) "生成未完成，请检查网络、模型设置与云端授权后重试。" else if(data==null) "记录暂时无法读取，请稍后重试。" else if(data.fragments.isEmpty()) "没有记录，不代表这一天没有值得记住的事。" else "已有${data.fragments.size}个输入片段，可以整理这一天。",14f,muted,top=12)
            if(data!=null&&data.fragments.isNotEmpty()&&!busy) action("生成这一天的回顾") { generate() }
        } else {
            reviewSection("微光成行")
            review.activities.forEachIndexed { index, item -> itemRow(item, index + 1) }
            if (review.activities.isEmpty()) {
                text("不必急着填满今天，那些尚未落笔的瞬间，正在真实的生活之中流淌。", 14f, muted, top = 12)
            }
            line(top = 24)
            reviewSection("心有所系")
            review.focuses.forEachIndexed { index, item -> itemRow(item, index + 1) }
            if(review.focuses.isEmpty())text("还没有发现由不同片段共同支持的持续关注。",14f,muted,top=12)
            line(top = 24)
            reviewSection("每日总结")
            val paragraphs = review.summaryParagraphs.ifEmpty {
                listOf(review.overview,review.encouragement).filter { it.isNotBlank() }.distinct()
            }
            paragraphs.forEachIndexed { i,paragraph ->
                text(paragraph.trim(),15f,top=if(i==0)18 else 24).apply {
                    typeface = generatedBodyTypeface
                    val indent = kotlin.math.ceil(paint.measureText("　　")).toInt()
                    text = android.text.SpannableString(text).apply {
                        setSpan(
                            android.text.style.LeadingMarginSpan.Standard(indent, 0),
                            0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    }
                    setPadding(dp(8), 0, dp(8), 0)
                    setLineSpacing(dp(5).toFloat(), 1.45f)
                    if(android.os.Build.VERSION.SDK_INT>=23){breakStrategy=android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY;hyphenationFrequency=android.text.Layout.HYPHENATION_FREQUENCY_NONE}
                }
            }
            val summarySources = review.summaryEvidence.flatten().distinct()
            if (summarySources.isNotEmpty()) {
                action("查看每日总结的原文依据  ›", 13f, top = 12) { showEvidence(summarySources) }
            }
            if (!busy) {
                action("重新生成", 13f, top = 18) { generate(ReviewMode.REGENERATE) }
                action("补充原文依据", 13f, top = 8) { generate(ReviewMode.SUPPLEMENT) }
            } else {
                text(if (reviewMode == ReviewMode.SUPPLEMENT) "正在补充原文依据……" else "正在重新生成回顾……", 13f, muted, top = 12)
            }
        }
        line(top = 24)
        reviewSection("输入回顾")
        val fragmentCount = data?.fragments?.size
        val fragmentAction = if (fragmentCount == null) "查看输入片段" else "查看回顾日的 $fragmentCount 个输入片段"
        action("$fragmentAction  ›",14f,4) {
            dialogBuilder().setTitle("查看输入片段")
                .setItems(arrayOf("$date · 回顾日片段","${ReviewContract.day()} · 今日片段")){_,i->fragments(if(i==0)date else ReviewContract.day())}.show()
        }
        text("回顾依据已记录的输入，可能未涵盖完整生活。",11f,muted,top=12)
    }
    private fun reviewSection(title: String) {
        androidx.core.view.ViewCompat.setAccessibilityHeading(text(title, 19f), true)
    }
    private val generatedBodyTypeface = android.graphics.Typeface.SERIF

    private fun showEvidence(citations: List<ReviewEvidence>) {
        val sources=day?.fragments.orEmpty().associateBy { it.id }
        val evidence=citations.sortedBy { sources[it.id]?.time }.joinToString("\n\n") {
            val source=sources[it.id]
            (source?.let { f->SimpleDateFormat("HH:mm",Locale.ROOT).format(Date(f.time)) } ?: "")+"\n“${it.quote}”"
        }
        dialog("原文依据",evidence)
    }

    private fun itemRow(item: ReviewItem, number: Int) {
        numberedRow(item.text, number) { showEvidence(item.evidence) }
    }

    private fun numberedRow(title: String, number: Int, onClick: () -> Unit) {
        val prefix = "$number.  "
        val label = android.text.SpannableString("$prefix$title  ›").apply {
            val paint = android.text.TextPaint().apply {
                typeface = generatedBodyTypeface
                textSize = android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics,
                )
            }
            val indent = kotlin.math.ceil(paint.measureText(prefix)).toInt()
            setSpan(android.text.style.LeadingMarginSpan.Standard(0, indent), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.ForegroundColorSpan(rose), 0, prefix.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        action(label,15f,10,onClick).apply {
            typeface = generatedBodyTypeface
            setTextColor(ink)
            setLineSpacing(dp(5).toFloat(), 1.2f)
        }
    }
    private fun chooseDate() {
        val (year, month, dayOfMonth) = date.split('-').map(String::toInt)
        val picker = LayoutInflater.from(dialogBuilder().context).inflate(R.layout.wenxin_review_date_picker, null) as DatePicker
        picker.maxDate = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis - 1
        picker.init(year, month - 1, dayOfMonth, null)
        dialogBuilder()
            .setTitle("选择回顾日期")
            .setView(dialogBody(picker, 8))
            .setNegativeButton("取消", null)
            .setPositiveButton("查看回顾") { _, _ ->
                picker.clearFocus()
                val selected = String.format(Locale.ROOT, "%04d-%02d-%02d", picker.year, picker.month + 1, picker.dayOfMonth)
                if (selected != date) {
                    date = selected
                    day = null
                    generationError = false
                    load()
                }
            }
            .show()
    }
    private fun fragments(selected: String) { lifecycleScope.launch {
        val data=withContext(Dispatchers.IO){runCatching { store.load(selected) }.getOrNull()}
        if(view==null)return@launch
        val notice = store.recordingNotice(selected)
        val entries=data?.fragments
        if(entries.isNullOrEmpty()){
            dialog("$selected · 输入片段",if(data==null)"记录暂时无法读取。" else notice ?: "这一天还没有记录到输入片段。")
            return@launch
        }
        val labels=entries.map { SimpleDateFormat("HH:mm",Locale.ROOT).format(Date(it.time))+"\n"+it.text }.toTypedArray()
        val checked=BooleanArray(entries.size)
        val picker=dialogBuilder()
            .setTitle("$selected · 输入片段")
            .setMultiChoiceItems(labels,checked){_,index,value->checked[index]=value}
            .setNegativeButton("关闭",null)
            .setPositiveButton("删除所选",null)
            .apply {
                if (notice != null) setNeutralButton("保存情况") { _, _ ->
                    dialog("保存情况", notice)
                }
            }
            .create()
        picker.setOnShowListener {
            picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ids=entries.filterIndexed { index,_->checked[index] }.map { it.id }.toSet()
                if(ids.isEmpty()){
                    Toast.makeText(requireContext(),"请先勾选要删除的片段",Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                dialogBuilder().setTitle("删除 ${ids.size} 个输入片段？")
                    .setMessage("所选片段将从本机永久删除，同时清除这一天已生成的回顾，避免继续显示其中的内容。已发送至模型服务的内容无法通过此操作撤回。")
                    .setNegativeButton("取消",null)
                    .setPositiveButton("删除"){_,_->
                        lifecycleScope.launch {
                            val result=withContext(Dispatchers.IO){runCatching { store.deleteFragments(selected,ids) }}
                            if(view==null)return@launch
                            if(result.isSuccess){
                                picker.dismiss()
                                load()
                                Toast.makeText(requireContext(),"已删除所选片段",Toast.LENGTH_SHORT).show()
                            }else{
                                Toast.makeText(requireContext(),"删除未完成，请重试",Toast.LENGTH_SHORT).show()
                            }
                        }
                    }.show()
            }
        }
        picker.show()
    } }
    private fun generate(mode: ReviewMode = ReviewMode.FIRST) {
        if(busy)return
        reviewMode = mode
        busy=true;render();val context=requireContext().applicationContext;val selected=date
        lifecycleScope.launch {
            val result=runCatching { ReviewGenerator.generate(context,selected,mode) }
            busy=false;generationError=result.isFailure
            if (view != null) {
                if (mode != ReviewMode.FIRST && date == selected) {
                    val message = when {
                        result.isFailure && mode == ReviewMode.REGENERATE -> "重新生成未完成，已保留原回顾"
                        result.isFailure -> "未能补充原文依据，已保留原回顾"
                        mode == ReviewMode.REGENERATE -> "回顾已重新生成"
                        else -> "原文依据检查完成"
                    }
                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                }
                load()
            }
        }
    }
    private var insightRequest = 0
    private fun stamp(fragment: InputFragment) = SimpleDateFormat("MM月dd日 HH:mm",Locale.CHINA).format(Date(fragment.time))

    private fun insight() {
        dateHeading("问心", 24f)
        text("从表达的线索里，慢慢认识自己。",14f,muted,top=12)
        val selected = date
        val pending = text("正在整理这段时间的表达……",14f,muted,top=12)
        val token = ++insightRequest
        val localStore = store
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val recordedDay = localStore.load(selected)
                val inferred = revisionCandidates(recordedDay.fragments).filter { candidate ->
                    recordedDay.revisions.none { saved -> saved.versions.intersect(candidate.versions.toSet()).size >= 2 }
                }
                Triple(expressionInsights(recordedDay.fragments), recordedDay.inputSpeed,
                    (recordedDay.revisions + inferred).associateWith { draft ->
                        recordedDay.revisionReflections[revisionReflectionKey(draft)]
                    })
            } }
            if (tab != 1 || token != insightRequest) return@launch
            val snapshot = result.getOrNull()
            if (snapshot == null) { pending.text = "暂时无法读取本机片段。"; return@launch }
            val (insights, speed, revisions) = snapshot
            content.removeView(pending)
            line(); text("最长输入",18f)
            text("话说到后来，有时才听见自己真正想说的那一句。",14f,muted,top=10)
            val longest = insights.longest
            if (longest == null) text("这里为你想再读一遍的话留着位置。",14f,muted,top=10) else {
                text(longest.reading,15f,top=12).apply { typeface = generatedBodyTypeface }.formatInsightBody()
                val parts = longest.parts
                action("${stamp(parts.first())} · ${parts.size}个片段 · 查看原文",13f) {
                    dialog("原始输入",parts.joinToString("\n\n") { stamp(it) + "\n" + it.text })
                }
            }
            line(); reviewSection("高频输入")
            text("同一件事，隔些时候再说起，心里的分量也许已有了变化。",14f,muted,top=10)
            val visible = insights.words.take(5)
            if (visible.isEmpty()) text("等一些词再次出现，就能在这里重逢。",14f,muted,top=10)
            visible.forEachIndexed { index, item ->
                numberedRow(item.word,index + 1) {
                    val records = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(24), dp(4), dp(24), dp(24))
                    }
                    item.sources.forEachIndexed { index, source ->
                        if (index > 0) line(records, 20)
                        text(stamp(source),13f,muted,target=records,top=16)
                        text(source.text,16f,target=records,top=8).formatInsightBody()
                    }
                    val scroll = ScrollView(requireContext()).apply { addView(records) }
                    dialogBuilder().setTitle(item.word).setView(scroll).setPositiveButton("关闭",null).show()
                }
            }
            line()
            text("输入速度",18f)
            if (speed == null) {
                text("这一天没有输入速度记录。开启本机记录后，新的输入会计入统计。",14f,muted,top=12)
            } else {
                val seconds = speed.activeMillis / 1000
                val duration = if (seconds < 60) "${seconds} 秒" else "${seconds / 60} 分 ${seconds % 60} 秒"
                text("上屏字数  ${speed.characters} 字",15f,top=14).typeface = generatedBodyTypeface
                text("活跃输入时间  $duration",15f,top=12).typeface = generatedBodyTypeface
                if (speed.activeMillis >= 5000) {
                    val rate = kotlin.math.round(speed.characters * 60000.0 / speed.activeMillis).toLong()
                    text("平均速度  约 $rate 字/分钟",15f,top=12).typeface = generatedBodyTypeface
                } else {
                    text("活跃时间较短，暂不显示速度。",14f,muted,top=12)
                }
            }
            line()
            reviewSection("反复删改")
            text("一句话在落笔与删去之间往返。每一种说法，都试着为尚未发生的事留一点余地。",14f,muted,top=10)
            if (revisions.isEmpty()) {
                val enabled = localStore.recording && localStore.prefs.getBoolean("revisions", false)
                text(if (enabled) "这一天还没有可以回看的删改记录。" else "可在「我的 → 本机记录与云端分析」开启反复删改记录。",14f,muted,top=12)
            }
            val epoch = localStore.epoch
            val orderedRevisions = revisions.entries.sortedBy { it.key.sourceTimes.minOrNull() ?: it.key.time }
            for ((index, entry) in orderedRevisions.withIndex()) {
                val (draft, cached) = entry
                line(top=18)
                val reflection = cached ?: if (localStore.cloud) {
                    val pendingReflection = text("正在回看这段表达……",14f,muted,top=16)
                    val generated = withContext(Dispatchers.IO) {
                        runCatching {
                            val key = revisionReflectionKey(draft)
                            localStore.load(selected).revisionReflections[key]
                                ?: ReviewClient.reflectOnRevision(draft,localStore,epoch).also {
                                    localStore.saveRevisionReflection(selected,key,it,epoch)
                                }
                        }.getOrNull()
                    }
                    if (tab != 1 || token != insightRequest || localStore.epoch != epoch) return@launch
                    content.removeView(pendingReflection)
                    generated
                } else null
                if (reflection != null) {
                    numberedRow(reflection.title,index + 1) { showRevision(draft) }
                    text(reflection.analysis,15f,top=12).apply { typeface = generatedBodyTypeface }.formatInsightBody()
                    text(reflection.encouragement,15f,top=14).apply { typeface = generatedBodyTypeface }.formatInsightBody()
                } else {
                    numberedRow(draft.versions.first().lineSequence().first().take(48),index + 1) { showRevision(draft) }
                    text(if (localStore.cloud) "暂时未能生成回顾。" else "开启云端回顾后可整理这段表达。",13f,muted,top=8)
                }
            }
        }
    }

    private fun TextView.formatInsightBody() {
        val body = android.text.SpannableString(text)
        if (body.isNotEmpty()) {
            body.setSpan(
                android.text.style.LeadingMarginSpan.Standard((textSize * 2).toInt(), 0),
                0, body.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        text = body
        setLineSpacing(dp(6).toFloat(), 1.25f)
    }

    private fun showRevision(draft: RevisionDraft) {
        val records = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24),0,dp(24),dp(24))
        }
        draft.versions.forEachIndexed { index, version ->
            if (index > 0) line(records,20)
            val sourceTime = draft.sourceTimes.getOrNull(index)
            val label = if (sourceTime == null) "第 ${index + 1} 版" else SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(sourceTime))
            text(label,13f,muted,target=records,top=16)
            text(version,16f,target=records,top=8)
        }
        val scroll = ScrollView(requireContext()).apply { addView(records) }
        dialogBuilder().setTitle("原始表达").setView(scroll).setNegativeButton("关闭",null).show()
    }

    private fun memo() {
        content.isFocusableInTouchMode = true
        content.requestFocus()
        val heading = LinearLayout(requireContext()).apply { gravity = Gravity.CENTER_VERTICAL }
        content.addView(heading, LinearLayout.LayoutParams(-1, -2))
        text("备忘录", 26f, target = heading).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        heading.addView(noteButton("＋ 新建") { editNote(-1) })

        val search = dialogField().apply {
            hint = "搜索笔记"
            setSingleLine(true)
            setText(noteQuery)
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        content.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val list = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        renderNotes(list)
        search.doAfterTextChanged {
            noteQuery = it.toString()
            renderNotes(list)
        }
    }

    private fun noteButton(label: String, onClick: () -> Unit) =
        androidx.appcompat.widget.AppCompatButton(requireContext()).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            minHeight = dp(48)
            setTextColor(ink)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(241, 233, 224))
            setOnClickListener { onClick() }
        }

    private fun renderNotes(list: LinearLayout) {
        list.removeAllViews()
        val query = noteQuery.trim()
        val matches = (0 until notes.length())
            .filter { notes.getJSONObject(it).optString("body").contains(query, ignoreCase = true) }
            .sortedByDescending { notes.getJSONObject(it).optLong("updated") }
        for (index in matches) {
            val lines = notes.getJSONObject(index).optString("body").trim().lines()
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(14), 0, dp(14))
                isFocusable = true
                val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                background = attrs.getDrawable(0)
                attrs.recycle()
                setOnClickListener { editNote(index) }
            }
            list.addView(row)
            text(lines.first().ifBlank { "未命名" }, 17f, target = row).apply {
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val preview = lines.drop(1).filter { it.isNotBlank() }.joinToString(" ", limit = 3, truncated = "")
            if (preview.isNotEmpty()) {
                text(preview, 14f, Color.rgb(116, 105, 95), target = row, top = 6).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            }
            line(list, 0)
        }
        if (matches.isEmpty()) {
            text(if (query.isEmpty()) "暂无笔记" else "没有匹配的笔记", 14f, ink, target = list, top = 26)
                .gravity = Gravity.CENTER
        }
    }

    private fun editNote(index: Int) {
        val original = notes.optJSONObject(index)?.optString("body").orEmpty()
        val editor = ComponentDialog(requireContext(), android.R.style.Theme_Material_Light_NoActionBar)
        noteEditor = editor
        editor.setOnDismissListener { noteEditor = null }
        val page = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(12))
            setBackgroundColor(pageColor)
        }
        val toolbar = LinearLayout(requireContext()).apply { gravity = Gravity.CENTER_VERTICAL }
        page.addView(toolbar, LinearLayout.LayoutParams(-1, -2))
        val field = dialogField().apply {
            setText(original)
            hint = "写点什么…"
            textSize = 18f
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            background = null
            setPadding(0, dp(18), 0, 0)
            setSelection(length())
        }
        var saving = false
        fun closeEditor() {
            if (saving) return
            if (field.text.toString() == original || (index < 0 && field.text.isBlank())) {
                editor.dismiss()
            } else {
                dialogBuilder().setTitle("放弃未保存的修改？")
                    .setNegativeButton("继续编辑", null)
                    .setPositiveButton("放弃") { _, _ -> editor.dismiss() }
                    .show()
            }
        }
        toolbar.addView(noteButton("返回", ::closeEditor))
        toolbar.addView(Space(requireContext()), LinearLayout.LayoutParams(0, 1, 1f))

        fun write(updated: JSONArray) {
            saving = true
            field.isEnabled = false
            editor.setCancelable(false)
            viewLifecycleOwner.lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { store.saveNotes(updated.toString()) }.isSuccess
                }
                if (ok) {
                    loadGeneration++
                    notes = updated
                    noteQuery = ""
                    editor.dismiss()
                    render()
                } else {
                    saving = false
                    field.isEnabled = true
                    editor.setCancelable(true)
                    dialog("未能保存", "请检查存储空间或缩短内容后重试。")
                }
            }
        }

        if (index >= 0) {
            toolbar.addView(noteButton("删除") {
                if (saving) return@noteButton
                dialogBuilder().setTitle("删除这则备忘录？").setMessage("删除后无法恢复。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除") { _, _ ->
                        val updated = JSONArray(notes.toString())
                        updated.remove(index)
                        write(updated)
                    }.show()
            })
        }
        toolbar.addView(noteButton("保存") {
            if (saving) return@noteButton
            val value = field.text.toString()
            if (value.isBlank()) {
                field.error = "请先写一点内容"
                return@noteButton
            }
            if (index >= 0 && value == original) {
                editor.dismiss()
                return@noteButton
            }
            val updated = JSONArray(notes.toString())
            val entry = JSONObject().put("body", value).put("updated", System.currentTimeMillis())
            if (index < 0) updated.put(entry) else updated.put(index, entry)
            write(updated)
        })
        line(page, 8)
        page.addView(field, LinearLayout.LayoutParams(-1, 0, 1f))
        editor.setContentView(page)
        editor.setCanceledOnTouchOutside(false)
        editor.onBackPressedDispatcher.addCallback { closeEditor() }
        field.requestFocus()
        editor.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowCompat.getInsetsController(window, page)
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
            ViewCompat.setOnApplyWindowInsetsListener(page) { _, insets ->
                val edges = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                        or WindowInsetsCompat.Type.ime(),
                )
                page.setPadding(dp(22) + edges.left, dp(12) + edges.top, dp(22) + edges.right, dp(12) + edges.bottom)
                insets
            }
            @Suppress("DEPRECATION")
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    if (index < 0) WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    else WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
            )
        }
        editor.show()
    }
    private fun mine() {
        text("我的", 24f, top = 10).setTypeface(null, Typeface.BOLD)
        settingsCard("输入设置", "中文方案、多语言与纠错", NavigationRoute.WenxinInput, 20)
        val local = if (store.recording) "已开启" else "已暂停"
        val cloud = if (store.cloud) "已授权" else "未授权"
        settingsCard("记录与隐私", "本机$local · 云端$cloud", NavigationRoute.WenxinPrivacy, 12)
    }

    private fun settingsCard(title: String, detail: String, route: NavigationRoute, top: Int) {
        val context = requireContext()
        val shape = GradientDrawable().apply {
            setColor(Color.rgb(255, 253, 249))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.rgb(234, 227, 216))
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.rgb(239, 225, 220)), shape, null,
            )
            isFocusable = true
            setOnClickListener { findNavController().navigate(route) }
        }
        val labels = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        text(title, 17f, target = labels).setTypeface(null, Typeface.BOLD)
        text(detail, 13f, Color.rgb(116, 105, 95), target = labels, top = 6)
        card.addView(TextView(context).apply {
            text = "›"
            textSize = 23f
            setTextColor(rose)
            setPadding(dp(10), 0, 0, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    }

    private fun dialog(title: String,message: String) {
        dialogBuilder().setTitle(title).setMessage(message).setPositiveButton("关闭",null).show()
    }
}
