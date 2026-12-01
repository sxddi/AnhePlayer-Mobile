package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND

internal object LyricsCachePolicy {
    fun usable(source: String?, lyrics: String?): String? = lyrics?.takeUnless {
        // "未找到"是历史失败标记，不能当成歌词永久缓存，
        // 否则接入新的歌词接口后，旧歌曲仍会一直显示未找到。
        it == LYRICS_NOT_FOUND
    }
}
