package dev.lackluster.mihelper.hook.rules.system

import com.highcapable.kavaref.extension.toClassOrNull
import com.highcapable.kavaref.KavaRef.Companion.resolve
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.RemotePreferences.get
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe

/**
 * 核心破解（system_server 内）。
 * 每个开关独立驱动对应 hook，全部单独 runCatching，任一失败不影响其它。
 */
object CorePatch : BaseHooker() {
    override val supportsHotReload: Boolean = false
    override val supportsRuntimeToggle: Boolean = false

    private val keys = listOf(
        Preferences.Plus.BYPASS_VERIFICATION,
        Preferences.Plus.BYPASS_EXACT_SIG_MATCH,
        Preferences.Plus.ALLOW_DOWNGRADE,
        Preferences.Plus.BYPASS_MIN_SDK
    )

    override fun onInit() {
        keys.forEach { key ->
            registerDisposeCleanup(key.observe { updateSelfState(it || anyOtherOn()) })
        }
    }

    private fun anyOtherOn(): Boolean = keys.any { it.get() }

    override fun onStart() {
        if (Preferences.Plus.ALLOW_DOWNGRADE.get()) {
            runCatching {
                "com.android.server.pm.PackageManagerServiceUtils".toClassOrNull()?.resolve()
                    ?.firstMethodOrNull { name = "checkDowngrade" }
                    ?.hook { result(null) }
            }
        }

        if (Preferences.Plus.BYPASS_VERIFICATION.get()) {
            runCatching {
                "com.android.server.pm.PackageManagerServiceUtils".toClassOrNull()?.resolve()
                    ?.firstMethodOrNull { name = "verifySignatures" }
                    ?.hook { result(null) }
            }
        }

        if (Preferences.Plus.BYPASS_EXACT_SIG_MATCH.get()) {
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
        }

        if (Preferences.Plus.BYPASS_MIN_SDK.get()) {
            runCatching {
                "android.content.pm.parsing.ParsingPackageUtils".toClassOrNull()?.resolve()
                    ?.firstMethodOrNull { name = "checkMinimumVersion" }
                    ?.hook { result(null) }
            }
        }
    }
}
