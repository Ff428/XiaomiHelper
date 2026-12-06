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

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.FILE_PICKER.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        runCatching {
            val cls = Class.forName(
                "com.android.fileexplorer.picker.PickMainNavigatorActivity", false, classLoader
            )
            val met = cls.getDeclaredMethod("onCreate", Bundle::class.java)
            met.isAccessible = true
            met.hook { forwardToDocumentsUi() }
        }
        // MIUI/HyperOS 把 GET_CONTENT(image/*) 解析到「安全访问」界面
        // com.android.photopicker/.hyper.HyperMainActivity，这里转发到 AOSP DocumentsUI
        runCatching {
            val cls = Class.forName("com.android.photopicker.hyper.HyperMainActivity", false, classLoader)
            val met = cls.getDeclaredMethod("onCreate", Bundle::class.java)
            met.isAccessible = true
            met.hook { forwardToDocumentsUi() }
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

    private fun HookScope.forwardToDocumentsUi(): HookResult {
        val activity = thisObject as? Activity ?: return result(proceed())
        val calling = runCatching { activity.callingPackage }.getOrNull()
        if (calling.isNullOrEmpty() || calling == "com.android.fileexplorer") {
            return result(proceed())
        }
        return runCatching {
            val origin = activity.intent
            val next = Intent(origin)
            if (origin?.action != Intent.ACTION_GET_CONTENT) {
                next.action = Intent.ACTION_OPEN_DOCUMENT
            }
            next.component = ComponentName(DSU_PKG, DSU_PICK)
            next.putExtra(KEY_CALLER, calling)
            next.putExtra(KEY_FLAGS, (origin?.flags ?: 0) and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
            next.addFlags(FLAG_PREVIOUS_IS_TOP)
            activity.startActivity(next)
            activity.finish()
            result(null)
        }.getOrElse { result(proceed()) }
    }
}
