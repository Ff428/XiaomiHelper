package dev.lackluster.mihelper.hook.rules.securitycenter

import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.DexKit
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/**
 * ADB 安装的联网校验跳过（照 HyperF guard 的 AdbInstallVerifyRule 重写）。
 *
 * 原实现按三个锚点字符串在 dex 里定位 AsyncTask 子类：
 *   https://srv.sec.miui.com/data/adb
 *   start request for adb install!
 *   is_input
 * 评分规则同 HyperF：doInBackground 形态 +30、内部类 +10、构造器 -50。
 * 命中后把该类的 doInBackground 直接返回 null，请求不会再发出去。
 * 另对两个已知 host 类兜底。
 */
object AdbInstallVerifySkip : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true
    override val requireDexKit: Boolean = true

    private const val ANCHOR_URL = "https://srv.sec.miui.com/data/adb"
    private const val ANCHOR_LOG = "start request for adb install!"
    private const val ANCHOR_INPUT = "is_input"

    private val hostCandidates = listOf(
        "com.miui.permcenter.install.AdbInstallVerifyActivity",
        "com.miui.permcenter.install.AdbInstallActivity"
    )

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.GUARD_ADB_VERIFY.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        runCatching {
            val taskClass = locateTaskClass()
            if (taskClass != null) hookTaskLayer(taskClass)
        }
        hostCandidates.forEach { name ->
            runCatching {
                val cls = Class.forName(name, false, classLoader)
                hookTaskLayer(cls)
                cls.declaredClasses.forEach { inner -> runCatching { hookTaskLayer(inner) } }
            }
        }
    }

    private fun hookTaskLayer(cls: Class<*>) {
        cls.declaredMethods
            .filter { it.name == "doInBackground" || it.name == "onPostExecute" || it.name == "onPreExecute" }
            .forEach { met ->
                runCatching {
                    met.isAccessible = true
                    met.hook { result(null) }
                }
            }
    }

    private fun locateTaskClass(): Class<*>? {
        val anchors = mutableListOf<Method>()
        anchors += methodsUsing(ANCHOR_URL)
        anchors += methodsUsing(ANCHOR_LOG)
        val pool = if (anchors.isNotEmpty()) anchors else methodsUsing(ANCHOR_INPUT)
        var best: Class<*>? = null
        var bestScore = 0
        pool.forEach { met ->
            val cls = met.declaringClass
            var score = 0
            val desc = describe(met)
            val returnsString = desc.substringAfter(')') == "Ljava/lang/String;"
            val takesStringArray = desc.substringAfter('(').substringBefore(')').contains("[")
            if (returnsString && takesStringArray) score += 40
            if (android.os.AsyncTask::class.java.isAssignableFrom(cls)) score += 30
            if (cls.name.contains('$')) score += 10
            if (met.name == "<init>") score -= 50
            if (score > bestScore) {
                bestScore = score
                best = cls
            }
        }
        return if (bestScore > 0) best else null
    }

    private fun methodsUsing(key: String): List<Method> = runCatching {
        DexKit.findMethodsWithCache("plus_adb_$key") {
            matcher { addUsingString(key, StringMatchType.Contains) }
        }.mapNotNull { it.getMethodInstance(classLoader) }
    }.getOrDefault(emptyList())

    private fun describe(met: Method): String =
        met.parameterTypes.joinToString("") { descriptor(it) } .let { "($it)${descriptor(met.returnType)}" }

    private fun descriptor(type: Class<*>): String = when {
        type == Void.TYPE -> "V"
        type == Boolean::class.javaPrimitiveType -> "Z"
        type == Int::class.javaPrimitiveType -> "I"
        type == Long::class.javaPrimitiveType -> "J"
        type == Double::class.javaPrimitiveType -> "D"
        type == Float::class.javaPrimitiveType -> "F"
        type == Byte::class.javaPrimitiveType -> "B"
        type == Char::class.javaPrimitiveType -> "C"
        type == Short::class.javaPrimitiveType -> "S"
        type.isArray -> "[" + descriptor(type.componentType!!)
        else -> "L" + type.name.replace('.', '/') + ";"
    }
}
