package com.duallink.app.notif

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.duallink.app.prefs.Prefs.notifAvatarBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 镜像通知点开后进入的「会话历史」页：一条消息一行，可一直往下翻。
 *
 * 为什么需要它：系统通知卡（InboxStyle）最多铺五六行，用户反馈「历史太有限，
 * 要点开可以一个一个展开」。系统样式这条路的天花板改不掉，只能自己开一页
 * 把收端累积的历史逐条列出来（[NotifRenderer.entriesOf]）。
 *
 * 边界：
 * - 不跳来源 App（用户既有约束），点击镜像通知进的是这一页。
 * - 历史只存在于本进程内存（[NotifRenderer] 的 LRU 表），进程被系统回收后清空，
 *   页面会给出「历史已失效」的说明，不假装有数据。
 * - 一页只读：不提供删除/清空，避免和通知侧的撤下逻辑互相打架；长按复制单条正文。
 */
class MirrorHistoryActivity : Activity() {

    private var session: String = ""
    private var titleText: String = ""
    private var appText: String = ""

    private lateinit var iconView: ImageView
    private lateinit var titleView: TextView
    private lateinit var metaView: TextView
    private lateinit var emptyView: TextView
    private lateinit var listView: ListView

    private var entries: List<NotifHistory.Entry> = emptyList()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val night: Boolean by lazy {
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private val bgColor: Int get() = if (night) 0xFF121212.toInt() else 0xFFF7F8FA.toInt()
    private val itemBgColor: Int get() = if (night) 0xFF1E1E1E.toInt() else 0xFFFFFFFF.toInt()
    private val mainTextColor: Int get() = if (night) 0xFFFFFFFF.toInt() else 0xFF1A1A1A.toInt()
    private val hintTextColor: Int get() = if (night) 0xFF9AA0A6.toInt() else 0xFF6B7280.toInt()
    private val stampTextColor: Int get() = if (night) 0xFF80868E.toInt() else 0xFF9AA0A6.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        bind(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let {
            setIntent(it)
            bind(it)
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(0, dp(14), 0, 0)
            // 顶部让开状态栏：本页是独立任务里的全屏页，不处理 inset 的话图标和标题会钻到状态栏下面
            setOnApplyWindowInsetsListener { v, insets ->
                val top = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
                } else {
                    @Suppress("DEPRECATION")
                    insets.systemWindowInsetTop
                }
                v.setPadding(0, top + dp(14), 0, 0)
                insets
            }
        }

        // 顶部与通知卡一致：左侧来源应用图标（+ 会话头像角标），右侧标题与来源说明
        iconView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        titleView = TextView(this).apply {
            setTextColor(mainTextColor)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
        }
        metaView = TextView(this).apply {
            setTextColor(hintTextColor)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, 0)
        }
        val headerTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView)
            addView(metaView)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(12))
            addView(iconView, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
            addView(headerTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        emptyView = TextView(this).apply {
            setTextColor(hintTextColor)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(48), dp(32), dp(48))
            visibility = View.GONE
        }
        listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            setPadding(dp(12), 0, dp(12), dp(12))
            clipToPadding = false
        }

        root.addView(header)
        root.addView(emptyView)
        root.addView(
            listView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(root)
        root.requestApplyInsets()
    }

    private fun bind(src: Intent) {
        session = src.getStringExtra(EXTRA_SESSION) ?: ""
        titleText = src.getStringExtra(EXTRA_TITLE) ?: "镜像通知"
        appText = src.getStringExtra(EXTRA_APP) ?: "对端"

        entries = if (session.isEmpty()) emptyList() else NotifRenderer.entriesOf(session)

        // 来源应用图标：与镜像通知 largeIcon 同一套合成（本机装了来源应用优先用本机图标，
        // 没装用载荷带来的来源图标；会话头像角标受本机「显示聊天头像角标」开关控制）。
        // 进程被回收后历史已清空、没有会话元信息，此时隐藏图标即可。
        val meta = if (session.isEmpty()) null else NotifRenderer.metaOf(session)
        val icon = meta?.let {
            NotifIcon.largeIcon(
                this,
                it.pkg,
                if (notifAvatarBadge) it.avatar else "",
                it.appIcon,
            )
        }
        if (icon != null) {
            iconView.setImageBitmap(icon)
            iconView.visibility = View.VISIBLE
        } else {
            iconView.setImageDrawable(null)
            iconView.visibility = View.GONE
        }

        titleView.text = titleText
        metaView.text = if (entries.isEmpty()) {
            "来自 $appText"
        } else {
            "来自 $appText · 共 ${entries.size} 条 · 长按可复制某一条"
        }

        if (entries.isEmpty()) {
            emptyView.text = "这一条没有历史内容。\n收端只在收到通知时累积历史，进程被系统回收后这里不会保留。"
            emptyView.visibility = View.VISIBLE
            listView.visibility = View.GONE
        } else {
            emptyView.visibility = View.GONE
            listView.visibility = View.VISIBLE
            listView.adapter = RowAdapter()
            // 按聊天习惯：最新的在底部，进来直接定位到最新一条
            listView.setSelection(entries.size - 1)
        }
    }

    /** 一行 = 时间（小字）+ 正文（可换行，最多 12 行后省略）。 */
    private inner class RowAdapter : BaseAdapter() {
        override fun getCount(): Int = entries.size

        override fun getItem(position: Int): NotifHistory.Entry = entries[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, recycled: View?, parent: ViewGroup?): View {
            val row = (recycled as? LinearLayout) ?: LinearLayout(this@MirrorHistoryActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }

            val entry = entries[position]
            row.setBackgroundColor(itemBgColor)

            val time = TextView(this@MirrorHistoryActivity).apply {
                setTextColor(stampTextColor)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
                text = timeFmt.format(Date(entry.ts))
            }
            val body = TextView(this@MirrorHistoryActivity).apply {
                setTextColor(mainTextColor)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
                setLineSpacing(dp(2).toFloat(), 1f)
                maxLines = 12
                text = entry.text
            }

            row.removeAllViews()
            row.addView(time)
            row.addView(body)
            row.setOnLongClickListener {
                copy(entry.text)
                true
            }
            return row
        }
    }

    private fun copy(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("DualLink 镜像消息", text))
        Toast.makeText(applicationContext, "已复制这一条", Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** 会话标识：[NotifRenderer.keyOf] 的产物（对端包名|归一化会话标题；无标题时退回 包名|通知 id）。 */
        const val EXTRA_SESSION = "session"

        /** 通知标题（含「N条新消息」这类角标），直接当页面标题。 */
        const val EXTRA_TITLE = "title"

        /** 来源应用名（QQ/微信…），只用于「来自 X」这一行。 */
        const val EXTRA_APP = "app"
    }
}
