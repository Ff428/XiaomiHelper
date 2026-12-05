package dev.lackluster.mihelper.hook.rules.securitycenter

import android.app.AppOpsManager
import com.highcapable.kavaref.KavaRef.Companion.resolve
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.DexKit
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe
import dev.lackluster.mihelper.hook.utils.toTyped
import org.luckypray.dexkit.query.enums.StringMatchType

/**
 * 关闭手机管家的 USB 安装拦截。
 * 1) 把安装拦截门控 ()Z 强制返回 false，setter (Z)V 强制写 true
 * 2) AppOps 里安装类 op 一律放行
 */
object InstallIntercept : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true
    override val requireDexKit: Boolean = true

    private const val KEY_INTERCEPT = "permcenter_install_intercept_enabled"
    private const val KEY_ADB = "security_adb_install_enable"
    private const val KEY_PROP = "persist.security.adbinstall"

    private val installOps by lazy {
        listOf(66, 76, 77, 79) // OP_INSTALL_PACKAGES / REQUEST_INSTALL_PACKAGES 等
    }

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.GUARD_INSTALL_INTERCEPT.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        // AppOps 放行
        runCatching {
            AppOpsManager::class.java.resolve().firstMethodOrNull {
                name = "checkOpNoThrow"
                parameters(Int::class, Int::class, String::class)
            }?.hook {
                val op = args[0] as? Int
                if (op != null && installOps.contains(op)) {
                    result(0)
                } else {
                    result(proceed())
                }
            }
        }

        // 手机管家安装拦截门控
        runCatching {
            DexKit.findMethodsWithCache("plus_install_gate") {
                matcher {
                    addUsingString(KEY_INTERCEPT, StringMatchType.Contains)
                }
            }.forEach { m ->
                m.getMethodInstance(classLoader)?.let { met ->
                    when (met.parameterTypes.size) {
                        0 -> if (met.returnType == Boolean::class.javaPrimitiveType) {
                            met.hook { result(false) }
                        }
                        1 -> if (met.parameterTypes[0] == Boolean::class.javaPrimitiveType) {
                            met.hook { result(proceed(arrayOf<Any?>(true))) }
                        }
                    }
                }
            }
        }

        runCatching {
            DexKit.findMethodsWithCache("plus_adb_gate") {
                matcher {
                    addUsingString(KEY_ADB, StringMatchType.Contains)
                }
            }.forEach { m ->
                m.getMethodInstance(classLoader)?.let { met ->
                    when {
                        met.parameterTypes.isEmpty() && met.returnType == Boolean::class.javaPrimitiveType ->
                            met.hook { result(true) }
                        met.parameterTypes.size == 1 && met.parameterTypes[0] == Boolean::class.javaPrimitiveType ->
                            met.hook { result(proceed(arrayOf<Any?>(true))) }
                    }
                }
            }
        }

        runCatching {
            DexKit.findMethodsWithCache("plus_prop_gate") {
                matcher {
                    addUsingString(KEY_PROP, StringMatchType.Contains)
                }
            }.forEach { m ->
                m.getMethodInstance(classLoader)?.let { met ->
                    if (met.parameterTypes.size == 1 && met.parameterTypes[0] == Boolean::class.javaPrimitiveType) {
                        met.hook { result(proceed(arrayOf<Any?>(true))) }
                    }
                }
            }
        }
    }
}
