package dev.lackluster.mihelper.hook.scopes

import dev.lackluster.mihelper.hook.base.BaseHooker
import dev.lackluster.mihelper.hook.rules.intentresolver.RerankTargets
import dev.lackluster.mihelper.hook.rules.intentresolver.SharePin
import dev.lackluster.mihelper.hook.rules.intentresolver.SharePanelStyle

object MiIntentResolver : BaseHooker() {
    override val supportsHotReload: Boolean = true
    override val supportsRuntimeToggle: Boolean = true

    override fun onInit() {
        attach(SharePanelStyle)
        // 系统分享改由 HyperF 原始字节码（hf.ns2）负责，避免两套 hook 互相覆盖
        // attach(SharePin)
        attach(RerankTargets)
    }
}