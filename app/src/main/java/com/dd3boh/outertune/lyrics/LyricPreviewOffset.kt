package com.dd3boh.outertune.lyrics

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * [nbx v55] 歌词时间偏差的「实时预览增量」。
 *
 * 背景：偏差最终以 LRC [offset:] 写进歌词文件（供外部播放器识别），
 * 但写文件+重新解析是「保存型」链路，滑动调整时歌词不会动。
 *
 * 本对象提供一个纯运行时的增量偏差（用户语义，毫秒，正值=歌词延后），
 * 表示「在当前文件已写 offset 基础上，临时再调整多少」：
 *  - 滑动调整时设置本值 → 歌词匹配用 `position - delta`，立即看到歌词前后移动；
 *  - 点「确定」时把最终偏差写进文件、清零本值、重新解析（此时文件 offset 生效，效果一致，不叠加）；
 *  - 点「取消/关闭」时清零本值，恢复文件原状。
 *
 * 用全局单例而非 PlayerConnection 字段，是为了让 Compose 歌词页与 Service 悬浮歌词
 * 都能读取同一个预览值。
 */
object LyricPreviewOffset {
    /** 运行时增量偏差（毫秒，正值=歌词延后显示）。仅在偏差对话框打开期间非零。 */
    val deltaMs = MutableStateFlow(0)

    /** 把原始播放位置换算为用于歌词匹配的位置（减去增量）。 */
    fun apply(positionMs: Long): Long = positionMs - deltaMs.value
}
