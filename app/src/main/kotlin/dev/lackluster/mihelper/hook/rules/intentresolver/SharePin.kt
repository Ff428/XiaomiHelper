package dev.lackluster.mihelper.hook.rules.intentresolver

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.base.HookScope
import dev.lackluster.mihelper.hook.utils.RemotePreferences.get
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 系统分享面板：折叠数量 / 长按置顶隐藏 / 重排过滤。
 *
 * 目标 APK 实测结构（/system_ext/priv-app/MiIntentResolver，Android 17 + HyperOS 4）：
 *   com.android.intentresolver.adapter.GroupTargetAdapter
 *     getGroupedCollapsedLimit()I
 *     onBindGroupTargetItem(androidx.recyclerview.widget.RecyclerView$ViewHolder, int)V
 *   com.android.intentresolver.adapter.GroupTargetAdapter$IconViewHolder
 *     TargetInfo mBoundInfo; View itemview; boolean mIsAllButton; ImageView icon; TextView text;
 *   com.android.intentresolver.ChooserListAdapter
 *     rebuildList(boolean)Z ; updateList(List)List
 *     List mCallerTargets / mServiceTargets / mSortedList
 *   com.android.intentresolver.chooser.TargetInfo
 *     getResolveInfo()ResolveInfo ; getResolvedComponentName()ComponentName ; getDisplayLabel()CharSequence
 *
 * 注意：本机型没有 com.android.intentresolver.grid.ChooserGridAdapter（那是 AOSP 名，
 * 这里叫 MiuiChooserGridAdapter），所以重排挂在 ChooserListAdapter.rebuildList 上。
 */
object SharePin : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    private const val PIN_PREFIX = "share_pin:"
    private const val HIDE_PREFIX = "share_hide:"
    private const val COLLAPSE_ALL = 9999

    @Volatile
    private var modulePrefs: android.content.SharedPreferences? = null

    private val fieldCache = HashMap<String, Field?>()

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.SHARE_PIN.observe { updateSelfState(it) }
        )
    }

    override fun onStart() {
        runCatching { modulePrefs = module.getRemotePreferences(Preferences.NAME) }
        hookCollapsedLimit()
        hookLongPress()
        hookRebuild()
    }

    // ---------- 折叠数量 ----------
    private fun hookCollapsedLimit() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.adapter.GroupTargetAdapter", false, classLoader)
            val met = cls.getDeclaredMethod("getGroupedCollapsedLimit")
            met.isAccessible = true
            met.hook {
                if (Preferences.Plus.SHARE_COLLAPSE.get()) result(COLLAPSE_ALL) else result(proceed())
            }
        }
    }

    // ---------- 长按菜单 ----------
    private fun hookLongPress() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.adapter.GroupTargetAdapter", false, classLoader)
            val met = cls.declaredMethods.firstOrNull {
                it.name == "onBindGroupTargetItem" && it.parameterCount == 2
            } ?: return@runCatching
            met.isAccessible = true
            met.hook {
                val value = proceed()
                runCatching { attachLongPress(args.firstOrNull()) }
                result(value)
            }
        }
    }

    private fun attachLongPress(holder: Any?) {
        if (holder == null) return
        if (!Preferences.Plus.SHARE_PIN.get() && !Preferences.Plus.SHARE_HIDE.get()) return
        // 「全部」按钮不参与置顶/隐藏
        if (fieldOrNull(holder, "mIsAllButton") == true) return
        val target = fieldOrNull(holder, "mBoundInfo") ?: return
        val view = (fieldOrNull(holder, "itemview") as? View)
            ?: (fieldOrNull(holder, "itemView") as? View)
            ?: return
        val activity = findActivity(view.context) ?: return
        view.setOnLongClickListener {
            runCatching { showMenu(activity, target) }
            true
        }
    }

    private fun showMenu(activity: Activity, target: Any) {
        val key = identityKey(target) ?: return
        val pinned = modulePrefs?.getBoolean(PIN_PREFIX + key, false) == true
        val hidden = modulePrefs?.getBoolean(HIDE_PREFIX + key, false) == true
        val items = arrayListOf(if (pinned) "取消置顶" else "置顶此入口")
        items.add(if (hidden) "取消隐藏" else "隐藏此入口")
        AlertDialog.Builder(activity)
            .setTitle(labelOf(target) ?: "分享目标")
            .setItems(items.toTypedArray()) { _, which ->
                runCatching {
                    val editor = modulePrefs?.edit() ?: return@runCatching
                    if (which == 0) editor.putBoolean(PIN_PREFIX + key, !pinned)
                    else editor.putBoolean(HIDE_PREFIX + key, !hidden)
                    editor.apply()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- 重排 + 过滤 ----------
    private fun hookRebuild() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.ChooserListAdapter", false, classLoader)
            val met = cls.declaredMethods.firstOrNull {
                it.name == "rebuildList" && it.parameterCount == 1
            } ?: return@runCatching
            met.isAccessible = true
            met.hook {
                // 先排原列表，rebuildList 内部才会按新顺序生成 mSortedList
                runCatching { reorder(thisObject) }
                val value = proceed()
                runCatching { reorder(thisObject) }
                result(value)
            }
        }
    }

    private fun reorder(host: Any?) {
        if (host == null) return
        val pinOn = Preferences.Plus.SHARE_PIN.get()
        val hideOn = Preferences.Plus.SHARE_HIDE.get()
        if (!pinOn && !hideOn) return
        val prefs = modulePrefs ?: return
        for (name in arrayOf("mCallerTargets", "mServiceTargets", "mSortedList")) {
            val list = fieldOrNull(host, name) as? MutableList<Any?> ?: continue
            applyOrder(list, prefs, pinOn, hideOn)
        }
    }

    private fun applyOrder(
        list: MutableList<Any?>,
        prefs: android.content.SharedPreferences,
        pinOn: Boolean,
        hideOn: Boolean
    ) {
        if (list.isEmpty()) return
        val pinned = ArrayList<Any?>()
        val normal = ArrayList<Any?>()
        val unknown = ArrayList<Any?>()
        for (item in list) {
            val key = identityKey(item)
            if (key == null) {
                unknown.add(item)
                continue
            }
            if (hideOn && prefs.getBoolean(HIDE_PREFIX + key, false)) continue
            if (pinOn && prefs.getBoolean(PIN_PREFIX + key, false)) pinned.add(item) else normal.add(item)
        }
        val merged = ArrayList<Any?>(list.size)
        merged.addAll(pinned)
        merged.addAll(normal)
        merged.addAll(unknown)
        if (merged == list) return
        runCatching {
            list.clear()
            list.addAll(merged)
        }
    }

    // ---------- 反射工具 ----------
    private fun fieldOrNull(host: Any, name: String): Any? {
        val key = host.javaClass.name + "#" + name
        val cached = fieldCache.getOrPut(key) {
            var cls: Class<*>? = host.javaClass
            while (cls != null) {
                val found = runCatching { cls!!.getDeclaredField(name).also { it.isAccessible = true } }.getOrNull()
                if (found != null) return@getOrPut found
                cls = cls!!.superclass
            }
            null
        }
        return runCatching { cached?.get(host) }.getOrNull()
    }

    private fun callOrNull(host: Any, name: String): Any? {
        var cls: Class<*>? = host.javaClass
        while (cls != null) {
            val met = runCatching { cls!!.getMethod(name).also { it.isAccessible = true } }.getOrNull()
            if (met != null) return runCatching { met.invoke(host) }.getOrNull()
            cls = cls!!.superclass
        }
        return null
    }

    private fun identityKey(item: Any?): String? {
        val host = item ?: return null
        (callOrNull(host, "getResolvedComponentName") as? ComponentName)?.let {
            return it.flattenToString()
        }
        val info = callOrNull(host, "getResolveInfo") as? android.content.pm.ResolveInfo
        return info?.activityInfo?.packageName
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
