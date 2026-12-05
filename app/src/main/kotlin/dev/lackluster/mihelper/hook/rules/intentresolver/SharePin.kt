package dev.lackluster.mihelper.hook.rules.intentresolver

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Process
import android.view.View
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.RemotePreferences.get
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe
import java.lang.ref.WeakReference
import java.lang.reflect.Field

/**
 * 系统分享面板：长按菜单（置顶/隐藏/收纳/上移下移）+ 折叠数量 + 排序过滤。
 *
 * 数据模型与 HyperF 一致，共用 Activity 的 chooser_pin_settings：
 *   keimi:order                         逗号分隔顺序
 *   <flattenComponent> = true           置顶此入口
 *   keimi:app:<userId>:<pkg> = true     置顶整个 App
 *   keimi:hidden:<flatten|uid:pkg>      隐藏
 *   keimi:allonly:<uid:pkg>             收纳进「查看全部」
 *
 * 真机结构（/system_ext/priv-app/MiIntentResolver）：
 *   GroupTargetAdapter#getGroupedCollapsedLimit()I      ← 每次 onBind 分组前调用，最可靠的排序挂点
 *   GroupTargetAdapter#onBindGroupTargetItem(ViewHolder, int)V
 *   GroupTargetAdapter$IconViewHolder{ mBoundInfo; itemview; mIsAllButton; }
 *   GroupTargetAdapter 字段：mGroupedTargets / mCallerTargets（分组视图的数据源）
 *   ChooserListAdapter#rebuildList(boolean)Z，字段 mCallerTargets/mServiceTargets/mSortedList
 */
object SharePin : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    private const val PREFS = "chooser_pin_settings"
    private const val K_ORDER = "keimi:order"
    private const val K_APP = "keimi:app:"
    private const val K_HIDDEN = "keimi:hidden:"
    private const val K_ALLONLY = "keimi:allonly:"
    private const val DEFAULT_LIMIT = 6

    private val fieldCache = HashMap<String, Field?>()

    @Volatile
    private var adapterRef: WeakReference<Any>? = null

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.SHARE_PIN.observe { updateSelfState(it) }
        )
    }

    override fun onStart() {
        hookCollapsedLimit()
        hookLongPress()
        hookRebuild()
    }

    // ---------------- 折叠数量（同时在这里做排序，onBind 前生效） ----------------
    private fun hookCollapsedLimit() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.adapter.GroupTargetAdapter", false, classLoader)
            val met = cls.getDeclaredMethod("getGroupedCollapsedLimit")
            met.isAccessible = true
            met.hook {
                runCatching { reorder(thisObject) }
                val limit = Preferences.Plus.SHARE_COLLAPSE_LIMIT.get().toIntOrNull() ?: DEFAULT_LIMIT
                result(limit.coerceIn(1, 20))
            }
        }
    }

    // ---------------- 长按菜单 ----------------
    private fun hookLongPress() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.adapter.GroupTargetAdapter", false, classLoader)
            val met = cls.declaredMethods.firstOrNull {
                it.name == "onBindGroupTargetItem" && it.parameterCount == 2
            } ?: return@runCatching
            met.isAccessible = true
            met.hook {
                adapterRef = runCatching { WeakReference(thisObject) }.getOrNull()
                val value = proceed()
                runCatching { attachLongPress(args.firstOrNull()) }
                result(value)
            }
        }
    }

    private fun attachLongPress(holder: Any?) {
        if (holder == null) return
        if (fieldOrNull(holder, "mIsAllButton") == true) return
        val target = fieldOrNull(holder, "mBoundInfo") ?: return
        val view = (fieldOrNull(holder, "itemview") as? View)
            ?: (fieldOrNull(holder, "itemView") as? View) ?: return
        val activity = findActivity(view.context) ?: return
        view.setOnLongClickListener {
            runCatching { showMenu(activity, target) }
            true
        }
    }

    private fun showMenu(activity: Activity, target: Any) {
        val comp = compKey(target)
        val app = appKey(target)
        if (comp == null && app == null) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pinOn = Preferences.Plus.SHARE_PIN.get()
        val hideOn = Preferences.Plus.SHARE_HIDE.get()
        val collectOn = Preferences.Plus.SHARE_COLLAPSE.get()

        val pinComp = comp != null && prefs.getBoolean(comp, false)
        val pinApp = app != null && prefs.getBoolean(app, false)
        val hideComp = comp != null && prefs.getBoolean(K_HIDDEN + comp, false)
        val hideApp = app != null && prefs.getBoolean(K_HIDDEN + app, false)
        val collectApp = app != null && prefs.getBoolean(K_ALLONLY + app, false)

        val items = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()

        if (comp != null && pinOn) {
            items.add(if (pinComp) "取消置顶此入口" else "置顶此入口")
            actions.add { prefs.edit().putBoolean(comp, !pinComp).apply() }
        }
        if (app != null && pinOn) {
            items.add(if (pinApp) "取消置顶整个 App" else "置顶整个 App")
            actions.add { prefs.edit().putBoolean(app, !pinApp).apply() }
        }
        if (comp != null && hideOn) {
            items.add(if (hideComp) "取消隐藏此入口" else "隐藏此入口")
            actions.add { prefs.edit().putBoolean(K_HIDDEN + comp, !hideComp).apply() }
        }
        if (app != null && hideOn) {
            items.add(if (hideApp) "取消隐藏整个 App" else "隐藏整个 App")
            actions.add { prefs.edit().putBoolean(K_HIDDEN + app, !hideApp).apply() }
        }
        if (app != null && collectOn) {
            items.add(if (collectApp) "取消收纳整个 App" else "收纳整个 App")
            actions.add { prefs.edit().putBoolean(K_ALLONLY + app, !collectApp).apply() }
        }
        if (app != null) {
            items.add("上移一位")
            actions.add { shiftOrder(prefs, app, -1) }
            items.add("下移一位")
            actions.add { shiftOrder(prefs, app, 1) }
        }
        items.add("管理已隐藏 / 已置顶")
        actions.add { showManager(activity, prefs) }

        AlertDialog.Builder(activity)
            .setTitle(labelOf(target) ?: "分享目标")
            .setItems(items.toTypedArray()) { _, which ->
                runCatching { actions.getOrNull(which)?.invoke() }
                refresh()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun showManager(activity: Activity, prefs: SharedPreferences) {
        val hidden = prefs.all.keys.filter { it.startsWith(K_HIDDEN) && prefs.getBoolean(it, false) }
        val pinned = prefs.all.keys.filter {
            prefs.getBoolean(it, false) && (it.startsWith(K_APP) || !it.startsWith("keimi:"))
        }
        val lines = ArrayList<String>()
        hidden.forEach { lines.add("隐藏中：${readable(it.removePrefix(K_HIDDEN))}") }
        pinned.forEach { lines.add("置顶中：${readable(it.removePrefix(K_APP))}") }
        if (lines.isEmpty()) lines.add("暂无已隐藏或已置顶的条目")
        AlertDialog.Builder(activity)
            .setTitle("管理已隐藏 / 已置顶")
            .setItems(lines.toTypedArray()) { _, which ->
                runCatching {
                    val editor = prefs.edit()
                    if (which < hidden.size) editor.remove(hidden[which])
                    else editor.remove(pinned[which - hidden.size])
                    editor.apply()
                }
                refresh()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun readable(key: String): String = key.substringAfterLast(':')

    private fun shiftOrder(prefs: SharedPreferences, key: String, delta: Int) {
        val current = prefs.getString(K_ORDER, "") ?: ""
        val list = ArrayList<String>()
        current.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            if (!list.contains(it)) list.add(it)
        }
        if (!list.contains(key)) list.add(key)
        val from = list.indexOf(key)
        if (from < 0) return
        var to = from + delta
        if (to < 0) to = 0
        if (to >= list.size) to = list.size - 1
        if (to == from) return
        list.removeAt(from)
        list.add(to, key)
        prefs.edit().putString(K_ORDER, list.joinToString(",")).apply()
    }

    // ---------------- 排序 + 过滤 ----------------
    private fun hookRebuild() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.ChooserListAdapter", false, classLoader)
            val met = cls.declaredMethods.firstOrNull {
                it.name == "rebuildList" && it.parameterCount == 1
            } ?: return@runCatching
            met.isAccessible = true
            met.hook {
                runCatching { reorder(thisObject) }
                val value = proceed()
                runCatching { reorder(thisObject) }
                result(value)
            }
        }
    }

    private fun reorder(host: Any?) {
        if (host == null) return
        val ctx = contextOf(host) ?: return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pinOn = Preferences.Plus.SHARE_PIN.get()
        val hideOn = Preferences.Plus.SHARE_HIDE.get()
        val collectOn = Preferences.Plus.SHARE_COLLAPSE.get()
        if (!pinOn && !hideOn && !collectOn) return
        val expanded = isGroupTargetExpanded(host)
        for (name in arrayOf("mGroupedTargets", "mCallerTargets", "mServiceTargets", "mSortedList", "mDisplayList")) {
            reorderField(host, name, prefs, pinOn, hideOn, collectOn, expanded)
        }
        val inner = fieldOrNull(host, "mDirectShareListener")
        if (inner != null) {
            for (name in arrayOf("mGroupedTargets", "mCallerTargets", "mServiceTargets")) {
                reorderField(inner, name, prefs, pinOn, hideOn, collectOn, expanded)
            }
        }
    }

    /** 原地改；列表不可变时替换字段本身。 */
    private fun reorderField(
        host: Any,
        name: String,
        prefs: SharedPreferences,
        pinOn: Boolean,
        hideOn: Boolean,
        collectOn: Boolean,
        expanded: Boolean
    ) {
        val field = findField(host, name) ?: return
        @Suppress("UNCHECKED_CAST")
        val origin = runCatching { field.get(host) }.getOrNull() as? List<Any?> ?: return
        if (origin.isEmpty()) return
        val merged = buildOrdered(origin, prefs, pinOn, hideOn, collectOn, expanded)
        if (merged == origin) return
        val mutated = runCatching {
            @Suppress("UNCHECKED_CAST")
            val mutable = origin as MutableList<Any?>
            mutable.clear()
            mutable.addAll(merged)
            true
        }.getOrDefault(false)
        if (!mutated) {
            runCatching { field.set(host, ArrayList(merged)) }
        }
    }

    private fun buildOrdered(
        list: List<Any?>,
        prefs: SharedPreferences,
        pinOn: Boolean,
        hideOn: Boolean,
        collectOn: Boolean,
        expanded: Boolean
    ): List<Any?> {
        val rank = HashMap<String, Int>()
        (prefs.getString(K_ORDER, "") ?: "").split(",").map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEachIndexed { index, key -> rank[key] = index }

        val pinned = ArrayList<Any?>()
        val normal = ArrayList<Any?>()
        val unknown = ArrayList<Any?>()
        for (item in list) {
            val comp = compKey(item)
            val app = appKey(item)
            val key = app ?: comp
            if (key == null) {
                unknown.add(item)
                continue
            }
            if (hideOn) {
                if ((comp != null && prefs.getBoolean(K_HIDDEN + comp, false)) ||
                    (app != null && prefs.getBoolean(K_HIDDEN + app, false))
                ) continue
            }
            if (collectOn && !expanded) {
                if (app != null && prefs.getBoolean(K_ALLONLY + app, false)) continue
            }
            val isPinned = pinOn && (
                (comp != null && prefs.getBoolean(comp, false)) ||
                    (app != null && prefs.getBoolean(app, false))
                )
            if (isPinned) pinned.add(item) else normal.add(item)
        }

        if (rank.isNotEmpty()) {
            val keyOf: (Any?) -> Int = { item -> rank[appKey(item) ?: compKey(item)] ?: Int.MAX_VALUE }
            pinned.sortBy(keyOf)
            normal.sortBy(keyOf)
        }

        val merged = ArrayList<Any?>(list.size)
        merged.addAll(pinned)
        merged.addAll(normal)
        merged.addAll(unknown)
        return merged
    }

    private fun refresh() {
        val adapter = adapterRef?.get() ?: return
        runCatching { callOrNull(adapter, "scheduleDeferredUpdate") }
        runCatching { callOrNull(adapter, "notifyDataSetChanged") }
    }

    // ---------------- 取状态 ----------------
    private fun isGroupTargetExpanded(host: Any): Boolean {
        val activity = (fieldOrNull(host, "mChooserActivity") as? Activity)
            ?: (contextOf(host) as? Activity)
            ?: run {
                val inner = fieldOrNull(host, "mDirectShareListener")
                if (inner == null) null else fieldOrNull(inner, "mChooserActivity") as? Activity
            }
            ?: return false
        val stub = fieldOrNull(activity, "mChooserActivityStub") ?: return false
        return fieldOrNull(stub, "mGroupTargetExpanded") == true
    }

    /** 只读 SharedPreferences 用，任何 Context 都行；ChooserListAdapter / GroupTargetAdapter 都带 mContext。 */
    private fun contextOf(host: Any): Context? {
        (fieldOrNull(host, "mContext") as? Context)?.let { return it }
        (fieldOrNull(host, "mChooserActivity") as? Context)?.let { return it }
        val inner = fieldOrNull(host, "mDirectShareListener")
        if (inner != null) {
            (fieldOrNull(inner, "mContext") as? Context)?.let { return it }
            (fieldOrNull(inner, "mChooserActivity") as? Context)?.let { return it }
        }
        return null
    }

    // ---------------- 反射工具 ----------------
    private fun findField(host: Any, name: String): Field? {
        val key = host.javaClass.name + "#" + name
        return fieldCache.getOrPut(key) {
            var cls: Class<*>? = host.javaClass
            while (cls != null) {
                val found = runCatching { cls!!.getDeclaredField(name).also { it.isAccessible = true } }.getOrNull()
                if (found != null) return@getOrPut found
                cls = cls!!.superclass
            }
            null
        }
    }

    private fun fieldOrNull(host: Any, name: String): Any? =
        runCatching { findField(host, name)?.get(host) }.getOrNull()

    private fun callOrNull(host: Any, name: String): Any? {
        var cls: Class<*>? = host.javaClass
        while (cls != null) {
            val met = runCatching { cls!!.getMethod(name).also { it.isAccessible = true } }.getOrNull()
            if (met != null) return runCatching { met.invoke(host) }.getOrNull()
            cls = cls!!.superclass
        }
        return null
    }

    private fun compKey(item: Any?): String? {
        val host = item ?: return null
        return (callOrNull(host, "getResolvedComponentName") as? ComponentName)?.flattenToString()
    }

    private fun appKey(item: Any?): String? {
        val host = item ?: return null
        val info = callOrNull(host, "getResolveInfo") as? android.content.pm.ResolveInfo ?: return null
        val pkg = info.activityInfo?.packageName ?: return null
        val userId = runCatching { Process.myUid() / 100000 }.getOrDefault(0)
        return K_APP + userId + ":" + pkg
    }

    private fun labelOf(item: Any?): CharSequence? {
        val host = item ?: return null
        return callOrNull(host, "getDisplayLabel") as? CharSequence
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        while (current != null) {
            if (current is Activity) return current
            current = (current as? ContextWrapper)?.baseContext
        }
        return null
    }
}
