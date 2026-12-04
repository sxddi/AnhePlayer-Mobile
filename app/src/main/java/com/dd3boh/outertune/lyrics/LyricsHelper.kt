package com.dd3boh.outertune.lyrics

import android.content.Context
import android.util.LruCache
import com.dd3boh.outertune.constants.LyricSourceModeKey
import com.dd3boh.outertune.constants.LyricTrimKey
import com.dd3boh.outertune.constants.MultilineLrcKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.SourceResolver
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.akanework.gramophone.logic.utils.LrcUtils
import org.akanework.gramophone.logic.utils.SemanticLyrics
import org.akanework.gramophone.logic.utils.parseLrc
import javax.inject.Inject

class LyricsHelper @Inject constructor(
    @ApplicationContext private val context: Context,
    val database: MusicDatabase
) {
    // 在线歌词按真实来源路由；国产公开接口与 lrclib 作为脚本取不到词时的兜底。
    private val lyricsProviders = listOf(CnLyricsProvider, LrcLibLyricsProvider)
    private val cache = LruCache<String, List<LyricsResult>>(MAX_CACHE_SIZE)

    /**
     * 获取歌曲歌词。
     *
     * 内嵌歌词始终优先；不存在内嵌歌词时，再根据本地歌词偏好决定同目录歌词、数据库缓存和在线源的顺序。
     *
     * @param mediaMetadata 待获取歌词的歌曲
     */
    suspend fun getLyrics(mediaMetadata: MediaMetadata): SemanticLyrics? =
        getLyricsWithSource(mediaMetadata).lyrics

    /**
     * 与 [getLyrics] 相同，额外返回歌词来源，供播放页显示来源标签。
     */
    suspend fun getLyricsWithSource(
        mediaMetadata: MediaMetadata,
        modeOverride: LyricSourceMode? = null,
    ): LoadedLyrics {
        val trim = context.dataStore.get(LyricTrimKey, defaultValue = false)
        val multiline = context.dataStore.get(MultilineLrcKey, defaultValue = true)

        // [nbx v45] 三态来源偏好：内嵌/本地/在线；新歌默认内嵌→本地→在线，能读出哪个用哪个
        val modeName = context.dataStore[LyricSourceModeKey]
        val mode = modeOverride ?: modeName?.let { runCatching { LyricSourceMode.valueOf(it) }.getOrNull() }
            ?: LyricSourceMode.EMBEDDED

        val parserOptions = LrcUtils.LrcParserOptions(trim, multiline, "Unable to parse lyrics")

        // [nbx v56] 歌词时间偏差的真相源：按歌曲持久化的偏差值。
        // v51-v55 依赖把 offset 写进歌词文件，在线歌曲/写文件失败时偏差丢失。
        // 现在解析前统一把该偏差注入歌词文本（覆盖文件里可能存在的旧 offset），
        // App 内显示不再依赖写文件是否成功；写文件仅作为外部播放器兼容。
        val savedOffset = LyricOffsetStore.get(context, mediaMetadata.id)
        fun parseWithOffset(raw: String): SemanticLyrics? {
            val adjusted = if (savedOffset != 0) LrcOffset.write(raw, savedOffset) else raw
            return parseLrc(adjusted, trim, multiline)
        }

        val path = mediaMetadata.localPath
        // 内嵌/本地：无偏差时走原路径（保留 .ttml/.srt 等增强解析）；有偏差时读原文注入后重解析
        val embedded = if (savedOffset != 0 && path != null) {
            LocalLyricsProvider.getEmbeddedLyricsText(path)?.let { parseWithOffset(it) }
                ?: getEmbeddedLyrics(mediaMetadata, parserOptions)
        } else {
            getEmbeddedLyrics(mediaMetadata, parserOptions)
        }
        val local = if (savedOffset != 0 && path != null) {
            LocalLyricsProvider.getLocalLyricsText(path)?.let { parseWithOffset(it) }
                ?: getLocalLyrics(mediaMetadata, parserOptions)
        } else {
            getLocalLyrics(mediaMetadata, parserOptions)
        }
        val cached = cache.get(mediaMetadata.id)?.firstOrNull()
        val dbLyrics = LyricsCachePolicy.usable(
            mediaMetadata.source,
            database.lyrics(mediaMetadata.id).first()?.lyrics
        )
        // 在线歌词较慢，惰性加载
        var remote: SemanticLyrics? = null
        suspend fun remoteLyrics(): SemanticLyrics? {
            if (remote != null) return remote
            val raw = getRemoteLyrics(mediaMetadata) ?: return null
            database.query {
                upsert(LyricsEntity(id = mediaMetadata.id, lyrics = raw))
            }
            remote = parseWithOffset(raw)
            return remote
        }

        // 在线来源统一封装：内存缓存 > 数据库缓存 > 网络
        suspend fun online(): SemanticLyrics? {
            cached?.let { return parseWithOffset(it.lyrics) }
            dbLyrics?.let { return parseWithOffset(it) }
            return remoteLyrics()
        }

        // [nbx v46] 三态各自独立读取：
        // - 内嵌：默认模式，按内嵌→本地→在线回退，新歌能读出哪个显示哪个
        // - 本地：只读本地 .lrc，找不到即「未找到歌词」，不回退其它来源
        // - 在线：只搜索在线歌词，搜到即显示，没有即「未找到歌词」，不回退其它来源
        val order = when (mode) {
            LyricSourceMode.EMBEDDED -> listOf(LyricsSource.EMBEDDED, LyricsSource.LOCAL, LyricsSource.ONLINE)
            LyricSourceMode.LOCAL -> listOf(LyricsSource.LOCAL)
            LyricSourceMode.ONLINE -> listOf(LyricsSource.ONLINE)
        }
        for (source in order) {
            val result = when (source) {
                LyricsSource.EMBEDDED -> embedded
                LyricsSource.LOCAL -> local
                LyricsSource.ONLINE -> online()
            }
            if (result != null) return LoadedLyrics(result, source)
        }

        database.query {
            upsert(
                LyricsEntity(
                    id = mediaMetadata.id,
                    lyrics = LYRICS_NOT_FOUND
                )
            )
        }
        return LoadedLyrics(null, null)
    }

    /**
     * [nbx v51] 获取当前正在使用的歌词原文（未解析）及其来源，供时间偏差调整写回。
     * 来源顺序与 [getLyricsWithSource] 保持一致；在线歌词返回数据库/网络原文。
     */
    suspend fun getLyricsTextWithSource(
        mediaMetadata: MediaMetadata,
        modeOverride: LyricSourceMode? = null,
    ): Pair<String, LyricsSource>? {
        val modeName = context.dataStore[LyricSourceModeKey]
        val mode = modeOverride ?: modeName?.let { runCatching { LyricSourceMode.valueOf(it) }.getOrNull() }
            ?: LyricSourceMode.EMBEDDED
        val order = when (mode) {
            LyricSourceMode.EMBEDDED -> listOf(LyricsSource.EMBEDDED, LyricsSource.LOCAL, LyricsSource.ONLINE)
            LyricSourceMode.LOCAL -> listOf(LyricsSource.LOCAL)
            LyricSourceMode.ONLINE -> listOf(LyricsSource.ONLINE)
        }
        val path = mediaMetadata.localPath
        for (source in order) {
            val text = when (source) {
                LyricsSource.EMBEDDED -> path?.let { LocalLyricsProvider.getEmbeddedLyricsText(it) }
                LyricsSource.LOCAL -> path?.let { LocalLyricsProvider.getLocalLyricsText(it) }
                LyricsSource.ONLINE -> {
                    cache.get(mediaMetadata.id)?.firstOrNull()?.lyrics
                        ?: database.lyrics(mediaMetadata.id).first()?.lyrics
                            ?.takeUnless { it.isBlank() || it == LYRICS_NOT_FOUND }
                        ?: getRemoteLyrics(mediaMetadata)
                }
            }
            if (!text.isNullOrBlank()) return text to source
        }
        return null
    }

    /**
     * [nbx v55] 清掉某首歌的在线歌词内存缓存。
     * 写入时间偏差后必须调用，否则在线歌词会命中写入前的旧缓存，导致偏差「失效」。
     */
    fun clearCache(songId: String) {
        cache.remove(songId)
    }

    /**
     * Lookup lyrics from remote providers
     */
    private suspend fun getRemoteLyrics(mediaMetadata: MediaMetadata): String? {
        // 概念版和洛雪各自解析，不把账号歌曲参数传给脚本。
        if (mediaMetadata.source != null) {
            runCatching { SourceResolver.resolveLyric(mediaMetadata) }
                .onFailure {
                    if (it is CancellationException) throw it
                    // 歌词失败会回退到其他歌词源，仅记 debug 级便于排查，不挤占错误日志额度。
                    com.dd3boh.outertune.utils.AppLogManager.d("LyricsHelper", "在线歌词解析失败，回退其他歌词源：${it.message ?: "未知原因"}")
                }
                .getOrNull()
                ?.let { return it }
        }
        lyricsProviders.forEach { provider ->
            if (provider.isEnabled(context)) {
                provider.getLyrics(
                    mediaMetadata.id,
                    mediaMetadata.title,
                    mediaMetadata.artists.joinToString { it.name },
                    mediaMetadata.duration
                ).onSuccess { lyrics ->
                    return lyrics
                }.onFailure {
                    reportException(it)
                }
            }
        }
        return null
    }

    /**
     * Lookup lyrics from local disk (.lrc) file
     */
    private fun getLocalLyrics(
        mediaMetadata: MediaMetadata,
        parserOptions: LrcUtils.LrcParserOptions
    ): SemanticLyrics? {
        if (LocalLyricsProvider.isEnabled(context) && mediaMetadata.localPath != null) {
            return LocalLyricsProvider.getLyricsNew(
                mediaMetadata.localPath,
                parserOptions
            )
        }

        return null
    }

    private fun getEmbeddedLyrics(
        mediaMetadata: MediaMetadata,
        parserOptions: LrcUtils.LrcParserOptions
    ): SemanticLyrics? {
        return mediaMetadata.localPath?.let { path ->
            LocalLyricsProvider.getEmbeddedLyrics(path, parserOptions)
        }
    }

    suspend fun getAllLyrics(
        mediaId: String,
        songTitle: String,
        songArtists: String,
        duration: Int,
        callback: (LyricsResult) -> Unit,
    ) {
        val cacheKey = "$songArtists-$songTitle".replace(" ", "")
        cache.get(cacheKey)?.let { results ->
            results.forEach {
                callback(it)
            }
            return
        }
        val allResult = mutableListOf<LyricsResult>()
        lyricsProviders.forEach { provider ->
            if (provider.isEnabled(context)) {
                provider.getAllLyrics(mediaId, songTitle, songArtists, duration) { lyrics ->
                    val result = LyricsResult(provider.name, lyrics)
                    allResult += result
                    callback(result)
                }
            }
        }
        cache.put(cacheKey, allResult)
    }

    companion object {
        private const val MAX_CACHE_SIZE = 3
    }
}

data class LyricsResult(
    val providerName: String,
    val lyrics: String,
)

/** 歌词来源，仅用于界面展示。 */
enum class LyricsSource {
    EMBEDDED, LOCAL, ONLINE
}

/** [nbx v44] 歌词来源优先模式：点击来源标签时按此顺序轮转。 */
enum class LyricSourceMode {
    EMBEDDED, LOCAL, ONLINE;

    fun next(): LyricSourceMode = when (this) {
        EMBEDDED -> LOCAL
        LOCAL -> ONLINE
        ONLINE -> EMBEDDED
    }
}

data class LoadedLyrics(
    val lyrics: SemanticLyrics?,
    val source: LyricsSource?,
)

/**
 * 播放页当前歌词。[mediaId] 用于识别歌词归属，避免切歌瞬间显示上一首的歌词。
 * [lyrics] 为 null 表示未找到歌词。
 */
data class PlayerLyrics(
    val mediaId: String,
    val lyrics: SemanticLyrics?,
    val source: LyricsSource?,
)
