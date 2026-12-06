package dev.lackluster.mihelper.app.utils

import dev.lackluster.mihelper.utils.MLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 把 Telegram 的图片/视频从系统媒体库里摘掉。
 *
 * 真实路径是 `Android/media`（不是 `Android/data`），这个目录属于「应用对外共享媒体」，
 * MediaProvider 会扫描它，所以相册和分享面板（Photo Picker / DocumentsUI）都能看到。
 *
 * 做法**只用 `.nomedia`**：
 *   - 打开：写 `.nomedia` 后触发 volume 扫描，MediaProvider 的 prescan 发现该目录带
 *     `.nomedia`，会把该目录下已索引的记录从数据库里删掉，**文件本身不动**
 *   - 关闭：删掉 `.nomedia` 再扫一次，文件被重新收录
 *
 * 注意：**绝不能**用 `content delete --where ...`。那个走 MediaProvider 的 delete，
 * Android 11+ 会把匹配到的文件一起物理删除，不是只删数据库行。
 *
 * 只影响这两个目录，其他应用、其他目录不受任何影响。
 */
object TelegramMediaHider {
    private const val TAG = "TelegramMediaHider"

    private const val BASE = "/storage/emulated/0/Android/media/org.telegram.messenger.web/Telegram"

    private val DIRS = listOf(
        "$BASE/Telegram Images",
        "$BASE/Telegram Video",
    )

    private const val SCAN = "content call --uri content://media --method scan_volume --arg external_primary"

    suspend fun apply(hide: Boolean): Boolean = withContext(Dispatchers.IO) {
        val cmds = ArrayList<String>(4)
        if (hide) {
            DIRS.forEach { dir ->
                cmds += "mkdir -p '$dir'"
                cmds += "touch '$dir/.nomedia'"
            }
        } else {
            DIRS.forEach { dir -> cmds += "rm -f '$dir/.nomedia'" }
        }
        cmds += SCAN
        // 相册有自己的索引缓存，不会实时跟随 MediaStore；切开关后直接重启它，
        // 用户下次打开相册就是最新状态（MIUI 相册冷启动会重新同步）。
        cmds += "am force-stop com.miui.gallery"

        val script = cmds.joinToString(" >/dev/null 2>&1; ") + " >/dev/null 2>&1"
        val result = runCatching {
            SystemCommander.execAsync(script, useRoot = true, silent = true)
        }.getOrElse { error ->
            MLog.e(TAG) { "exec failed: $error" }
            return@withContext false
        }
        if (!result.isSuccess) {
            MLog.e(TAG) { "cmd failed: ${result.err}" }
        }
        result.isSuccess
    }

    /** 启动时校正：开关开着但 .nomedia 被清了（比如重装 Telegram）就重新写一次。 */
    suspend fun ensureState(hide: Boolean) {
        if (!hide) return
        val probe = DIRS.joinToString(" ") { "'$it/.nomedia'" }
        val exist = runCatching {
            SystemCommander.execAsync(
                "for f in $probe; do [ -f \"\$f\" ] || exit 1; done",
                useRoot = true,
                silent = true
            )
        }.getOrNull()
        if (exist?.isSuccess != true) {
            MLog.i(TAG) { "nomedia missing, re-applying" }
            apply(true)
        }
    }
}
