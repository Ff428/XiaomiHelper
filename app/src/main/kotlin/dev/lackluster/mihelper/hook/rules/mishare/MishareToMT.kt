package dev.lackluster.mihelper.hook.rules.mishare

import android.content.Context
import android.content.Intent
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe

/**
 * 小米互传「打开文件夹」改为调起 MT 管理器（照 HyperF nt1 的实现）。
 *
 * hook 点：com.miui.mishare.view.e#k(Context, ...) —— 返回 Intent，
 * 互传收到目录分享时用它跳转到文件浏览。这里把返回的 Intent 换成
 * MT 的 bin.mt.plus.ACTION_SHORTCUT，path 为当前分享目录。
 * MT 未安装时保持原 Intent。
 */
object MishareToMT : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    private const val MT_PKG = "bin.mt.plus"
    private const val MT_ACTION = "bin.mt.plus.ACTION_SHORTCUT"
    private const val MT_ACTIVITY = "bin.mt.plus.ShortcutActivity"
    private const val MT_FLAGS = 0x34000000 // NEW_TASK | SINGLE_TOP | CLEAR_TOP
    private const val EXTRA_EXPLORER_PATH = "explorer_path"

    private var methodF: java.lang.reflect.Method? = null

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.MISHARE_MT.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        val cls = runCatching { Class.forName("com.miui.mishare.view.e", false, classLoader) }.getOrNull() ?: return
        runCatching {
            val f = Class.forName("com.miui.mishare.file.a", false, classLoader).getDeclaredMethod("f")
            f.isAccessible = true
            methodF = f
        }
        cls.declaredMethods.filter {
            it.name == "k" && it.parameterCount == 4 && Context::class.java.isAssignableFrom(it.parameterTypes[0])
        }.forEach { met ->
            runCatching {
                met.isAccessible = true
                met.hook {
                    val context = args.firstOrNull() as? Context
                    val original = proceed()
                    val intent = original as? Intent
                    if (context == null || intent == null) return@hook result(original)
                    val path = resolveShareDir(intent)
                    if (path.isNullOrEmpty()) return@hook result(original)
                    val mt = buildMtIntent(path)
                    val available = runCatching {
                        context.packageManager.queryIntentActivities(mt, 0).isNotEmpty()
                    }.getOrDefault(false)
                    result(if (available) mt else original)
                }
            }
        }
    }

    private fun resolveShareDir(intent: Intent): String? {
        runCatching {
            val value = methodF?.invoke(null)
            if (value is String && value.isNotEmpty()) return value
        }
        return intent.getStringExtra(EXTRA_EXPLORER_PATH)
    }

    private fun buildMtIntent(path: String) = Intent(MT_ACTION).apply {
        setClassName(MT_PKG, MT_ACTIVITY)
        putExtra("path", path)
        putExtra("operation", "goto")
        putExtra("folderColorIcon", "ic_folder")
        addFlags(MT_FLAGS)
    }
}
