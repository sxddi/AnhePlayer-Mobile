package com.dd3boh.outertune.lyrics

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.constants.LyricOffsetMapKey
import com.dd3boh.outertune.utils.dataStore
import kotlinx.coroutines.flow.first

/**
 * [nbx v56] 歌词时间偏差的可靠持久化。
 *
 * v51-v55 只把 [offset:] 写进歌词文件，存在两个致命问题：
 *  - 在线歌曲没有本地 SongEntity，写入链路被整体跳过，偏差根本没保存；
 *  - 内嵌/本地来源重新打开时读的是歌词原文，写文件失败就显示 0。
 *
 * 这里按歌曲 id 单独记录偏差，作为「App 内歌词显示」的真相源：
 * 保存后立即生效、重开仍保留；写文件仅作为「供外部播放器识别」的额外兼容，
 * 其成败不再影响 App 内偏差是否生效。
 *
 * 存储格式："songId=ms;songId=ms"。
 */
object LyricOffsetStore {
    private fun decode(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return buildMap {
            raw.split(';').forEach { entry ->
                val kv = entry.split('=', limit = 2)
                if (kv.size == 2) {
                    kv[1].toIntOrNull()?.let { put(kv[0], it) }
                }
            }
        }
    }

    /** 读取某首歌的偏差（毫秒，用户语义：正=延后）。无记录返回 0。 */
    suspend fun get(context: Context, songId: String): Int =
        decode(context.dataStore.data.first()[LyricOffsetMapKey])[songId] ?: 0

    /** 保存某首歌的偏差；0 表示恢复默认（移除记录）。 */
    suspend fun set(context: Context, songId: String, offsetMs: Int) {
        context.dataStore.edit { prefs ->
            val map = decode(prefs[LyricOffsetMapKey]).toMutableMap()
            if (offsetMs == 0) map.remove(songId) else map[songId] = offsetMs
            prefs[LyricOffsetMapKey] = map.entries.joinToString(";") { "${it.key}=${it.value}" }
        }
    }
}
