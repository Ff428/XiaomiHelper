package dev.lackluster.mihelper.hook.rules.documentsui

import com.highcapable.kavaref.extension.toClassOrNull
import com.highcapable.kavaref.KavaRef.Companion.resolve
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.utils.RemotePreferences.observe

/**
 * 文件选择器增强：放开「启动到最近文档」等入口限制。
 */
object FilePickerEnhance : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    override fun onInit() {
        registerDisposeCleanup(
            Preferences.Plus.FILE_PICKER.observe {
                updateSelfState(it)
            }
        )
    }

    override fun onStart() {
        runCatching {
            "com.android.documentsui.base.Features\$RuntimeFeatures".toClassOrNull()
                ?.resolve()?.firstMethodOrNull { name = "isLaunchToDocumentEnabled" }
                ?.hook { result(true) }
        }
        runCatching {
            "com.android.documentsui.base.Features\$RuntimeFeatures".toClassOrNull()
                ?.resolve()?.firstMethodOrNull { name = "isLaunchToDocumentDisabled" }
                ?.hook { result(false) }
        }
    }
}
