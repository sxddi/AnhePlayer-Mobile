package com.dd3boh.outertune.lyrics

/**
 * [nbx v51] LRC [offset:] 时间偏差工具。
 *
 * LRC 规范里 [offset:N]（毫秒）"正值"表示歌词提前，解析时 ts = timestamp - N
 * （见 SemanticLyrics.parseLrc）。为贴合用户直觉，这里对外统一用 delayMs：
 *   正值 = 歌词延后显示（歌词比唱得慢时往后挪）
 *   负值 = 歌词提前显示
 * 因此写入文件时写 [offset:{-delayMs}]，读取时取反。
 */
object LrcOffset {
    private val offsetRegex = Regex("""\[offset:\s*(-?\d+)\s*]""", RegexOption.IGNORE_CASE)

    /** 读取歌词文本当前的偏差（对外语义，毫秒）。无标签返回 0。 */
    fun read(lyrics: String): Int {
        val match = offsetRegex.find(lyrics) ?: return 0
        val n = match.groupValues[1].toIntOrNull() ?: return 0
        return -n
    }

    /** 把偏差（对外语义，毫秒）写入歌词文本，返回新文本。替换已有 offset 标签，否则插到开头。 */
    fun write(lyrics: String, delayMs: Int): String {
        val tag = "[offset:${-delayMs}]"
        val match = offsetRegex.find(lyrics)
        return if (match != null) {
            lyrics.replaceRange(match.range, tag)
        } else {
            if (lyrics.isBlank()) tag else "$tag\n${lyrics.trimStart()}"
        }
    }
}
