package dev.lackluster.mihelper.hook.rules.documentsui

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.base.HookResult
import dev.lackluster.mihelper.hook.base.HookScope
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe

/**
 * 文件选择器增强（照 HyperF mb0 的 jb0 实现）。
 *
 * 1) com.android.fileexplorer.picker.PickMainNavigatorActivity#onCreate(Bundle)
 *    小米文件管理器的选择器只要被第三方调用，就转发到 AOSP DocumentsUI 的 PickActivity，
 *    并把调用方包名与 grant flags 透传过去。
 * 2) com.android.documentsui.picker.ActionHandler#initLocation(Intent)
 *    没有 INITIAL_URI 时注入 content://com.android.externalstorage.documents/root/primary。
 */
object FilePickerEnhance : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    private const val EXTRA_INITIAL_URI = "android.provider.extra.INITIAL_URI"
    private const val KEY_CALLER = "eta_dsu_caller_pkg"
    private const val KEY_FLAGS = "eta_dsu_grant_flags"
    private const val INITIAL_URI = "content://com.android.externalstorage.documents/root/primary"
    private const val DSU_PKG = "com.google.android.documentsui"
    private const val DSU_PICK = "com.android.documentsui.picker.PickActivity"
    private const val FLAG_PREVIOUS_IS_TOP = 0x02000000
    private const val REQ_FORWARD = 0x5A11

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.FILE_PICKER.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        runCatching {
            installForwarder(
                Class.forName("com.android.fileexplorer.picker.PickMainNavigatorActivity", false, classLoader)
            )
        }
        // MIUI/HyperOS 把 GET_CONTENT(image/*) 解析到「安全访问」界面
        // com.android.photopicker/.hyper.HyperMainActivity，这里转发到 AOSP DocumentsUI
        runCatching {
            installForwarder(
                Class.forName("com.android.photopicker.hyper.HyperMainActivity", false, classLoader)
            )
        }
        runCatching {
            val cls = Class.forName("com.android.documentsui.picker.ActionHandler", false, classLoader)
            val met = cls.getDeclaredMethod("initLocation", Intent::class.java)
            met.isAccessible = true
            met.hook {
                (args.lastOrNull() as? Intent)?.let { intent ->
                    if (!intent.hasExtra(EXTRA_INITIAL_URI)) {
                        intent.putExtra(EXTRA_INITIAL_URI, Uri.parse(INITIAL_URI))
                    }
                }
                result(proceed())
            }
        }
    }

    /**
     * 给一个 Activity 装「转发到 DocumentsUI + 把结果回传给调用方」的 hook。
     *
     * 必须走 startActivityForResult + onActivityResult 回传，
     * 之前用 startActivity 直接甩过去，调用方的 ActivityResult 收不到结果，选完图就崩；
     * 而且原 Activity 调 finish 后窗口残留，会看到「安全访问」界面。
     */
    private fun installForwarder(cls: Class<*>) {
        runCatching {
            val onC = cls.getDeclaredMethod("onCreate", Bundle::class.java)
            onC.isAccessible = true
            onC.hook { forwardToDocumentsUi() }
        }
        runCatching {
            val onR = cls.getDeclaredMethod(
                "onActivityResult",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Intent::class.java
            )
            onR.isAccessible = true
            onR.hook {
                val activity = thisObject as? Activity ?: return@hook result(proceed())
                val requestCode = args.getOrNull(0) as? Int
                if (requestCode != REQ_FORWARD) return@hook result(proceed())
                val resultCode = args.getOrNull(1) as? Int ?: Activity.RESULT_CANCELED
                val data = args.getOrNull(2) as? Intent
                runCatching { activity.setResult(resultCode, data) }
                runCatching { activity.finish() }
                result(null)
            }
        }
    }

    private fun HookScope.forwardToDocumentsUi(): HookResult {
        val activity = thisObject as? Activity ?: return result(proceed())
        val calling = runCatching { activity.callingPackage }.getOrNull()
        if (calling.isNullOrEmpty() || calling == "com.android.fileexplorer") {
            return result(proceed())
        }
        // 先让原 Activity 正常跑完 onCreate，生命周期完整，onActivityResult 才会回调；
        // 再把它的窗口做成全透明，避免返回时露出「安全访问」的空白界面。
        val value = proceed()
        runCatching {
            activity.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
            activity.window?.setDimAmount(0f)
        }
        runCatching {
            val origin = activity.intent
            val next = Intent(origin)
            if (origin?.action != Intent.ACTION_GET_CONTENT) {
                next.action = Intent.ACTION_OPEN_DOCUMENT
            }
            next.component = ComponentName(DSU_PKG, DSU_PICK)
            next.putExtra(KEY_CALLER, calling)
            next.putExtra(KEY_FLAGS, (origin?.flags ?: 0) and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
            next.addFlags(FLAG_PREVIOUS_IS_TOP)
            // 不在这里 finish：等 DocumentsUI 返回结果，在 onActivityResult 里回传后关掉
            activity.startActivityForResult(next, REQ_FORWARD)
        }
        return result(value)
    }
}
