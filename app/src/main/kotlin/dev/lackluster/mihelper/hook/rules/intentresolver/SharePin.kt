package dev.lackluster.mihelper.hook.rules.intentresolver

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.app.AlertDialog
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.base.HookResult
import dev.lackluster.mihelper.hook.base.HookScope
import dev.lackluster.mihelper.hook.utils.RemotePreferences.get
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 系统分享面板的置顶 / 隐藏 / 折叠（照 HyperF SharePin 重写）。
 *
 * hook 点与 HyperF ms2 一致：
 *   GroupTargetAdapter#getGroupedCollapsedLimit()I   折叠数量
 *   GroupTargetAdapter#onBindGroupTargetItem(...)     长按菜单
 *   ChooserGridAdapter#notifyDataSetChangedSafely()   重排 + 过滤
 *   ChooserListAdapter#rebuildList(Z)V                重排 + 过滤
 *
 * 数据不用 HyperF 的 chooser_pin_settings，改存模块自己的 RemotePreferences：
 *   pin:  <component 或 uid:pkg>
 *   hide: <component 或 uid:pkg>
 */
object SharePin : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    private const val PIN_PREFIX = "share_pin:"
    private const val HIDE_PREFIX = "share_hide:"
    private val LIST_FIELDS = arrayOf("mDisplayList", "mCallerTargets", "mServiceTargets", "mGroupedTargets")
    private val fieldCache = HashMap<String, Field?>()
    private val methodCache = HashMap<String, Method?>()

    @Volatile
    private var modulePrefs: android.content.SharedPreferences? = null

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.SHARE_PIN.observe { updateSelfState(it) }
        )
    }

    override fun onStart() {
        runCatching { modulePrefs = module.getRemotePreferences(Preferences.NAME) }
        hookCollapsedLimit()
        hookLongPress()
        hookReorder()
    }

    // ---------- 折叠数量 ----------
    private fun hookCollapsedLimit() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.adapter.GroupTargetAdapter", false, classLoader)
            val met = cls.getDeclaredMethod("getGroupedCollapsedLimit")
            met.isAccessible = true
            met.hook {
                if (Preferences.Plus.SHARE_COLLAPSE.get()) result(Int.MAX_VALUE) else result(proceed())
            }
        }
    }

    // ---------- 长按菜单 ----------
    private fun hookLongPress() {
        runCatching {
            val cls = Class.forName("com.android.intentresolver.adapter.GroupTargetAdapter", false, classLoader)
            val met = cls.declaredMethods.firstOrNull { it.name == "onBindGroupTargetItem" } ?: return@runCatching
            met.isAccessible = true
            met.hook {
                val value = proceed()
                runCatching { attachLongPress(args) }
                result(value)
            }
        }
    }

    private fun attachLongPress(args: List<Any?>) {
        if (!Preferences.Plus.SHARE_PIN.get() && !Preferences.Plus.SHARE_HIDE.get()) return
        val view = args.filterIsInstance<View>().firstOrNull() ?: return
        val target = args.firstOrNull {
            it != null && it !== view && it.javaClass.name.contains("TargetInfo")
        } ?: args.firstOrNull { it != null && it !== view && componentOf(it) != null } ?: return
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
        val items = arrayListOf(if (pinned) "取消置顶此入口" else "置顶此入口")
        items.add(if (hidden) "取消隐藏此入口" else "隐藏此入口")
        AlertDialog.Builder(activity)
            .setTitle(labelOf(target) ?: "分享目标")
            .setItems(items.toTypedArray()) { _, which ->
                runCatching {
                    val editor = modulePrefs?.edit() ?: return@runCatching
                    if (which == 0) editor.putBoolean(PIN_PREFIX + key, !pinned)
                    else editor.putBoolean(HIDE_PREFIX + key, !hidden)
                    editor.apply()
                }
                refreshAfterChange()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 改动后无需主动刷新：下一次面板重建会重新走 notifyDataSetChangedSafely 的重排 hook。 */
    private fun refreshAfterChange() = Unit

    // ---------- 重排 + 过滤 ----------
    private fun hookReorder() {
        runCatching {
            val grid = Class.forName("com.android.intentresolver.grid.ChooserGridAdapter", false, classLoader)
            grid.declaredMethods.firstOrNull { it.name == "notifyDataSetChangedSafely" }?.let { met ->
                met.isAccessible = true
                met.hook {
                    runCatching { reorderTree(thisObject) }
                    result(proceed())
                }
            }
        }
        runCatching {
            val list = Class.forName("com.android.intentresolver.ChooserListAdapter", false, classLoader)
            list.declaredMethods.firstOrNull { it.name == "rebuildList" }?.let { met ->
                met.isAccessible = true
                met.hook {
                    val value = proceed()
                    runCatching { reorderTree(thisObject) }
                    result(value)
                }
            }
        }
    }

    private fun reorderTree(host: Any?) {
        if (host == null) return
        val pinOn = Preferences.Plus.SHARE_PIN.get()
        val hideOn = Preferences.Plus.SHARE_HIDE.get()
        if (!pinOn && !hideOn) return
        val lists = ArrayList<MutableList<Any?>>(4)
        LIST_FIELDS.forEach { name -> listField(host, name)?.let { lists.add(it) } }
        runCatching {
            val inner = fieldOrNull(host, "mChooserListAdapter") ?: fieldOrNull(host, "mAdapter")
            if (inner != null) LIST_FIELDS.forEach { name -> listField(inner, name)?.let { lists.add(it) } }
        }
        runCatching {
            val direct = fieldOrNull(host, "mGroupTargetAdapter")
            if (direct != null) LIST_FIELDS.forEach { name -> listField(direct, name)?.let { lists.add(it) } }
        }
        lists.distinct().forEach { applyOrder(it, pinOn, hideOn) }
    }

    private fun applyOrder(list: MutableList<Any?>, pinOn: Boolean, hideOn: Boolean) {
        if (list.isEmpty()) return
        val prefs = modulePrefs ?: return
        val pinned = ArrayList<Any?>()
        val normal = ArrayList<Any?>()
        val merged = ArrayList<Any?>(list.size)
        for (item in list) {
            val key = identityKey(item)
            if (key == null) {
                merged.add(item)
                continue
            }
            if (hideOn && prefs.getBoolean(HIDE_PREFIX + key, false)) continue
            if (pinOn && prefs.getBoolean(PIN_PREFIX + key, false)) pinned.add(item) else normal.add(item)
        }
        val resultList = ArrayList<Any?>(list.size)
        resultList.addAll(pinned)
        resultList.addAll(normal)
        resultList.addAll(merged)
        if (resultList == list) return
        runCatching {
            list.clear()
            list.addAll(resultList)
        }
    }

    // ---------- 反射小工具 ----------
    private fun listField(host: Any, name: String): MutableList<Any?>? {
        val value = fieldOrNull(host, name) ?: return null
        @Suppress("UNCHECKED_CAST")
        return value as? MutableList<Any?>
    }

    private fun fieldOrNull(host: Any, name: String): Any? {
        val key = host.javaClass.name + "#" + name
        val cached = fieldCache.getOrPut(key) {
            var cls: Class<*>? = host.javaClass
            while (cls != null) {
                runCatching { cls!!.getDeclaredField(name).also { it.isAccessible = true } }.getOrNull()?.let { return@getOrPut it }
                cls = cls!!.superclass
            }
            null
        }
        return runCatching { cached?.get(host) }.getOrNull()
    }

    private fun methodOrNull(host: Any, name: String): Method? {
        val key = host.javaClass.name + "#" + name
        return methodCache.getOrPut(key) {
            var cls: Class<*>? = host.javaClass
            while (cls != null) {
                runCatching { cls!!.getMethod(name).also { it.isAccessible = true } }.getOrNull()?.let { return@getOrPut it }
                cls = cls!!.superclass
            }
            null
        }
    }

    /** 置顶/隐藏用的稳定键：优先 ComponentName 扁平串，其次 uid:pkg。 */
    private fun identityKey(item: Any?): String? {
        if (item == null) return null
        runCatching {
            val met = methodOrNull(item, "getResolvedComponentName") ?: return@runCatching
            val value = met.invoke(item)
            if (value is ComponentName) return value.flattenToString()
        }
        runCatching {
            val met = methodOrNull(item, "getResolveInfo") ?: return@runCatching
            val info = met.invoke(item) as? android.content.pm.ResolveInfo ?: return@runCatching
            val pkg = info.activityInfo?.packageName ?: return@runCatching
            return pkg
        }
        return null
    }

    private fun componentOf(item: Any?): String? {
        if (item == null) return null
        return runCatching {
            val met = methodOrNull(item, "getResolvedComponentName") ?: return@runCatching null
            (met.invoke(item) as? ComponentName)?.flattenToString()
        }.getOrNull()
    }

    private fun labelOf(item: Any?): CharSequence? {
        if (item == null) return null
        return runCatching {
            val met = methodOrNull(item, "getDisplayLabel") ?: return@runCatching null
            met.invoke(item) as? CharSequence
        }.getOrNull()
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
