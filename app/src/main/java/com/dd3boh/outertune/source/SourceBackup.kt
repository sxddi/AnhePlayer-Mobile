package com.dd3boh.outertune.source

import com.dd3boh.outertune.source.lx.LxSourceItem
import com.dd3boh.outertune.source.lx.lxJson

/**
 * [nbx新增] 音源备份工具：把洛雪音源列表导出为 JSON 文本，
 * 或从备份 JSON 还原，方便用户迁移/备份。脚本本体内联在条目里，单个文件即可完整恢复。
 */
object SourceBackup {
    const val MIME = "application/json"

    fun exportLx(sources: List<LxSourceItem>): String = lxJson.encodeToString(sources)

    fun importLx(json: String): List<LxSourceItem> =
        lxJson.decodeFromString(json)
}
