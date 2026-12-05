package dev.lackluster.mihelper.hook.rules.system

import com.highcapable.kavaref.extension.toClassOrNull
import com.highcapable.kavaref.KavaRef.Companion.resolve
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.RemotePreferences.get
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe

/**
 * 核心破解：在 system_server 放行降级 / 签名一致性 / 最低 SDK 校验。
 * 每一条单独 try，失败不影响其它；开关关闭时不挂任何 hook。
 */
object CorePatch : BaseHooker() {
    override val supportsHotReload: Boolean = false
    override val supportsRuntimeToggle: Boolean = true

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.BYPASS_VERIFICATION.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        if (!Preferences.Plus.BYPASS_VERIFICATION.get()) return

        // 降级检查
        runCatching {
            "com.android.server.pm.PackageManagerServiceUtils".toClassOrNull()?.resolve()
                ?.firstMethodOrNull { name = "checkDowngrade" }
                ?.hook { result(null) }
        }

        // 签名一致性
        runCatching {
            "com.android.server.pm.PackageManagerServiceUtils".toClassOrNull()?.resolve()
                ?.firstMethodOrNull { name = "verifySignatures" }
                ?.hook { result(null) }
        }

        // SigningDetails 能力判断（两个已知重载）
        runCatching {
            val sd = "android.content.pm.SigningDetails".toClassOrNull() ?: return@runCatching
            runCatching {
                sd.resolve().firstMethodOrNull {
                    name = "checkCapability"
                    parameters("android.content.pm.SigningDetails", Int::class)
                }?.hook { result(true) }
            }
            runCatching {
                sd.resolve().firstMethodOrNull {
                    name = "checkCapability"
                    parameters(String::class, Int::class)
                }?.hook { result(true) }
            }
        }

        // 最低 SDK
        runCatching {
            "android.content.pm.parsing.ParsingPackageUtils".toClassOrNull()?.resolve()
                ?.firstMethodOrNull { name = "checkMinimumVersion" }
                ?.hook { result(null) }
        }
    }
}
