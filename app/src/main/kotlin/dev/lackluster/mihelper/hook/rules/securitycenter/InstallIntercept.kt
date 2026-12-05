package dev.lackluster.mihelper.hook.rules.securitycenter

import android.app.AppOpsManager
import com.highcapable.kavaref.KavaRef.Companion.resolve
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.DexKit
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/**
 * 关闭手机管家的安装拦截（照 HyperF guard 的 InstallInterceptRule 算法重写）。
 *
 * HyperF 的做法不是硬编码类名，而是：
 * 1) 在 dex 里找「用到 permcenter_install_intercept_enabled」且返回 Z 的无参方法，记录其所在类 A；
 * 2) 同样处理 security_adb_install_enable，得到类集合 B；
 * 3) A ∩ B 作为候选，按「(Z)V 方法数量×10 + 是否用到 persist.security.adbinstall×15 + (Z)V≥2 加 5」评分取最高；
 * 4) 门控 ()Z → false；所有 (Z)V setter → 用 true 再执行。
 */
object InstallIntercept : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true
    override val requireDexKit: Boolean = true

    private const val KEY_INTERCEPT = "permcenter_install_intercept_enabled"
    private const val KEY_ADB = "security_adb_install_enable"
    private const val KEY_PROP = "persist.security.adbinstall"
    private const val KEY_DEBUG = "perm_install_debug_package"

    private val installOps = listOf(66, 76, 77, 79)

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.GUARD_INSTALL_INTERCEPT.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        // AppOps：安装相关 op 一律放行
        runCatching {
            AppOpsManager::class.java.resolve().firstMethodOrNull {
                name = "checkOpNoThrow"
                parameters(Int::class, Int::class, String::class)
            }?.hook {
                val op = args.getOrNull(0) as? Int
                if (op != null && installOps.contains(op)) result(0) else result(proceed())
            }
        }

        runCatching { hookManager() }
            .onFailure { MLogCompat.log("[InstallIntercept] manager hook failed", it) }
    }

    private fun hookManager() {
        val interceptOwners = ownersOf(KEY_INTERCEPT)
        val adbOwners = ownersOf(KEY_ADB)
        val candidates = interceptOwners.intersect(adbOwners).toMutableList()
        if (candidates.isEmpty()) {
            // 单锚点兜底：只要有 (Z)V setter 就当作管理器
            interceptOwners.firstOrNull { zeroArgBoolSetters(it).isNotEmpty() }?.let { candidates.add(it) }
        }
        val chosen = candidates.maxByOrNull { score(it) } ?: return

        pickGate(chosen)?.let { gate ->
            runCatching {
                gate.isAccessible = true
                gate.hook { result(false) }
            }
        }

        zeroArgBoolSetters(chosen).forEach { setter ->
            runCatching {
                setter.isAccessible = true
                setter.hook {
                    val argsList = args.toMutableList()
                    if (argsList.isNotEmpty()) argsList[0] = true
                    result(proceed(*argsList.toTypedArray()))
                }
            }
        }
    }

    /** 用到指定字符串、且是无参 boolean 返回值的方法，其声明类。 */
    private fun ownersOf(key: String): Set<Class<*>> =
        methodsUsing(key)
            .filter { it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType }
            .mapNotNull { it.declaringClass }
            .toSet()

    private fun methodsUsing(key: String): List<Method> = runCatching {
        DexKit.findMethodsWithCache("plus_ic_$key") {
            matcher { addUsingString(key, StringMatchType.Contains) }
        }.mapNotNull { it.getMethodInstance(classLoader) }
    }.getOrDefault(emptyList())

    private fun zeroArgBoolSetters(cls: Class<*>): List<Method> {
        val fromAnchors = listOf(KEY_ADB, KEY_INTERCEPT, KEY_PROP, KEY_DEBUG)
            .flatMap { methodsUsing(it) }
            .filter {
                it.parameterCount == 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                    it.declaringClass.name == cls.name
            }
        if (fromAnchors.isNotEmpty()) return fromAnchors.distinct()
        return runCatching {
            cls.declaredMethods.filter {
                it.parameterCount == 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                    it.returnType == Void.TYPE
            }.toList()
        }.getOrDefault(emptyList())
    }

    private fun score(cls: Class<*>): Int {
        val setters = zeroArgBoolSetters(cls)
        var value = setters.size * 10
        if (methodsUsing(KEY_PROP).any { it.declaringClass.name == cls.name }) value += 15
        if (setters.size >= 2) value += 5
        return value
    }

    /** 门控：优先「用到 KEY_INTERCEPT 的 ()Z」，其次名为 t 的 ()Z，最后唯一的 ()Z。 */
    private fun pickGate(cls: Class<*>): Method? {
        methodsUsing(KEY_INTERCEPT).firstOrNull {
            it.declaringClass.name == cls.name && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType
        }?.let { return it }
        runCatching {
            cls.declaredMethods.firstOrNull {
                it.name == "t" && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType
            }
        }.getOrNull()?.let { return it }
        return runCatching {
            cls.declaredMethods.filter {
                it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType
            }.singleOrNull()
        }.getOrNull()
    }
}

internal object MLogCompat {
    fun log(tag: String, t: Throwable) {
        runCatching { android.util.Log.w("MiHelper", tag, t) }
    }
}
