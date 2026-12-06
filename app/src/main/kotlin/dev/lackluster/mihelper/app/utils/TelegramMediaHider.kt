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
 * 做法：
 *   1. 在两个目录里放 `.nomedia`，阻止后续扫描
 *   2. 删掉已经索引进 MediaStore 的记录（只删数据库行，不动文件）
 *   3. 触发一次 volume 扫描
 *
 * 只影响这两个目录，其他应用、其他目录不受任何影响。
 * 关闭开关时删掉 `.nomedia` 再扫一次，媒体会回到相册。
 */
object TelegramMediaHider {
    private const val TAG = "TelegramMediaHider"

    private const val BASE = "/storage/emulated/0/Android/media/org.telegram.messenger.web/Telegram"

    private val DIRS = listOf(
        "$BASE/Telegram Images",
        "$BASE/Telegram Video",
    )

    private const val IMAGES_URI = "content://media/external/images/media"
    private const val VIDEO_URI = "content://media/external/video/media"
    private const val WHERE = "_data LIKE '%Android/media/org.telegram.messenger.web%'"

    suspend fun apply(hide: Boolean): Boolean = withContext(Dispatchers.IO) {
        val cmds = ArrayList<String>(8)
        if (hide) {
            DIRS.forEach { dir ->
                cmds += "mkdir -p '${dir}'"
                cmds += "touch '${dir}/.nomedia'"
            }
            cmds += "content delete --uri $IMAGES_URI --where \"$WHERE\""
            cmds += "content delete --uri $VIDEO_URI --where \"$WHERE\""
        } else {
            DIRS.forEach { dir -> cmds += "rm -f '${dir}/.nomedia'" }
        }
        cmds += "content call --uri content://media --method scan_volume --arg external_primary"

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
