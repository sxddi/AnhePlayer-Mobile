package com.dd3boh.outertune.lyrics

import org.akanework.gramophone.logic.utils.SemanticLyrics

/**
 * 悬浮歌词使用的单行数据：一行正文 + 可选翻译 + 起止时间。
 */
data class OverlayLyricLine(
    val text: String,
    val translation: String?,
    val startMs: Long,
    val endMs: Long,
)

/**
 * 把解析后的歌词压平为「一行正文 + 可选翻译」的结构。
 *
 * - 同步歌词：`isTranslated` 的行不会单独展示，而是并入上一行作为翻译
 * - 未同步歌词：只当作一段普通文本
 */
fun buildOverlayLyrics(lyrics: SemanticLyrics?): List<OverlayLyricLine> {
    if (lyrics == null) return emptyList()
    return when (lyrics) {
        is SemanticLyrics.SyncedLyrics -> {
            val result = ArrayList<OverlayLyricLine>(lyrics.text.size)
            for (line in lyrics.text) {
                val text = line.text.trim()
                if (line.isTranslated) {
                    val last = result.lastOrNull()
                    if (last != null && text.isNotEmpty() && last.translation == null) {
                        result[result.lastIndex] = last.copy(translation = text)
                    }
                    continue
                }
                if (text.isEmpty()) continue
                result += OverlayLyricLine(
                    text = text,
                    translation = null,
                    startMs = line.start.toLong(),
                    endMs = line.end.toLong(),
                )
            }
            result
        }

        is SemanticLyrics.UnsyncedLyrics -> lyrics.unsyncedText
            .map { it.first.trim() }
            .filter { it.isNotEmpty() }
            .map { OverlayLyricLine(it, null, 0L, 0L) }
    }
}

/**
 * 返回给定播放进度对应的歌词下标，找不到时返回 0（或 -1 表示没有歌词）。
 */
fun List<OverlayLyricLine>.indexAt(positionMs: Long): Int {
    if (isEmpty()) return -1
    val index = indexOfLast { it.startMs <= positionMs }
    return if (index < 0) 0 else index
}
