package dev.lackluster.mihelper.hook.rules.securitycenter

import com.highcapable.kavaref.extension.toClassOrNull
import com.highcapable.kavaref.KavaRef.Companion.resolve
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe

/**
 * 短路 ADB 安装的联网校验（srv.sec.miui.com），断网也能装。
 */
object AdbInstallVerifySkip : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.GUARD_ADB_VERIFY.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        runCatching {
            val base = "com.miui.permcenter.install.AdbInstallVerifyActivity".toClassOrNull() ?: return
            base.declaredClasses.forEach { inner ->
                runCatching {
                    inner.resolve().firstMethodOrNull { name = "doInBackground" }?.hook {
                        result(null)
                    }
                }
            }
        }
        runCatching {
            "com.miui.permcenter.install.AdbInstallActivity".toClassOrNull()?.resolve()
                ?.firstMethodOrNull { name = "doInBackground" }?.hook { result(null) }
        }
    }
}
