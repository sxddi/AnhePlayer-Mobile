package com.dd3boh.outertune.playback

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.AlbumEntity
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.FormatEntity
import com.dd3boh.outertune.db.entities.GenreEntity
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.SongAlbumMap
import com.dd3boh.outertune.db.entities.SongArtistMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.db.entities.SongGenreMap
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.utils.scanners.fileFromUri
import com.kyant.taglib.AudioProperties
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** 写标签结果：让每一项成功/失败都可见，不再静默吞掉。 */
data class TagWriteResult(
    val titleOk: Boolean = false,
    val coverOk: Boolean = false,
    val lyricOk: Boolean = false,
    val errors: List<String> = emptyList(),
) {
    val allOk: Boolean get() = titleOk && coverOk && lyricOk
    /** 给用户看的一句话摘要 */
    val summary: String
        get() = if (errors.isEmpty()) {
            "标签写入完成"
        } else {
            "标签未完全写入：" + errors.joinToString("；")
        }
}

/** [nbx v36] 可编辑的标签集合，对齐编辑界面字段。 */
data class EditableTags(
    val title: String = "",
    val artists: String = "",
    val album: String = "",
    val year: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val genre: String = "",
    val albumArtist: String = "",
    val composer: String = "",
    val lyricist: String = "",
    val comment: String = "",
    val lyrics: String = "",
)

/** 将下载歌曲的封面和歌词写入音频文件，失败时不影响已下载文件，但会明确返回结果供上层提示。 */
@Singleton
class DownloadedMetadataWriter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MusicDatabase,
    private val lyricsHelper: LyricsHelper,
) {
    private val httpClient = OkHttpClient()

    /**
     * 分区存储 fd 处理说明：
     * - 必须通过 contentResolver.openFileDescriptor(uri, "rw") 拿可写 fd，
     *   直接 ParcelFileDescriptor.open(File) 对 SAF/MediaStore 文件会被拒绝。
     * - TagLib 原生层用 fdopen(fd, "rb+") 接管 fd，析构时 fclose 会关闭它；
     *   因此每次调用都必须传 pfd.dup().detachFd() 得到的【独立副本】，
     *   绝不能把原始 pfd detach（否则 .use{} 会二次关闭已关闭的 fd 而抛错）。
     * - dup 出的 fd 与原始 pfd 共享文件偏移量；TagLib 读写前需 lseek 归零，
     *   否则连续多次 save 可能从错误偏移开始写，导致标签/封面写入失败。
     */
    private fun dupFdAtStart(pfd: android.os.ParcelFileDescriptor): Int {
        val dup = pfd.dup()
        try {
            Os.lseek(dup.fileDescriptor, 0L, OsConstants.SEEK_SET)
        } catch (e: Exception) {
            Log.w(TAG, "fd 归零失败: ${e.message}")
        }
        // detach 后 TagLib 原生层接管并 fclose 这个 fd；dup 对象本身不再持有它。
        return dup.detachFd()
    }

    suspend fun write(uri: Uri, song: MediaMetadata): TagWriteResult = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        var titleOk = false
        var coverOk = false
        var lyricOk = false

        val cover = fetchCover(song)
        val lyrics = fetchLyrics(song)

        // 关键：必须通过 contentResolver 拿可写 fd（见上方说明）。
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "rw")
        } catch (e: Exception) {
            errors.add("无法以读写方式打开文件（${e.message ?: "分区存储限制"}）")
            Log.w(TAG, "打开 fd 失败: $uri", e)
            null
        }

        if (pfd == null) {
            // fd 都拿不到，封面/歌词也算写入失败，全部可见
            return@withContext TagWriteResult(false, false, false, errors)
        }

        pfd.use { safePfd ->
            try {
                // ---------- 1. 读取现有 propertyMap ----------
                val propertyMap = try {
                    TagLib.getMetadata(dupFdAtStart(safePfd), readPictures = false)?.propertyMap
                        ?: HashMap()
                } catch (e: Throwable) {
                    errors.add("读取现有标签失败（${e.message ?: "未知错误"}）")
                    Log.w(TAG, "getMetadata 失败", e)
                    HashMap()
                }
                propertyMap["TITLE"] = arrayOf(song.title)
                song.artists.joinToString(" / ") { it.name }
                    .takeIf(String::isNotBlank)
                    ?.let { propertyMap["ARTIST"] = arrayOf(it) }
                song.album?.title
                    ?.takeIf(String::isNotBlank)
                    ?.let { propertyMap["ALBUM"] = arrayOf(it) }
                if (lyrics != null) propertyMap["LYRICS"] = arrayOf(lyrics)

                // ---------- 2. 写文本标签（检查 Boolean 返回值）----------
                try {
                    titleOk = TagLib.savePropertyMap(dupFdAtStart(safePfd), propertyMap)
                    if (!titleOk) {
                        errors.add("标题/歌手/专辑/歌词未写入")
                        Log.w(TAG, "savePropertyMap 返回 false: $uri")
                    }
                } catch (e: Throwable) {
                    errors.add("写入文本标签异常（${e.message ?: "未知错误"}）")
                    Log.w(TAG, "savePropertyMap 异常", e)
                }

                // ---------- 3. 写封面（检查 Boolean 返回值）----------
                if (cover != null) {
                    try {
                        coverOk = TagLib.savePictures(dupFdAtStart(safePfd), arrayOf(cover))
                        if (!coverOk) {
                            errors.add("封面未写入")
                            Log.w(TAG, "savePictures 返回 false: $uri")
                        }
                    } catch (e: Throwable) {
                        errors.add("写入封面异常（${e.message ?: "未知错误"}）")
                        Log.w(TAG, "savePictures 异常", e)
                    }
                } else {
                    // 没抓到封面图，明确告知（但歌词仍可能写入成功）
                    errors.add("未获取到封面图")
                }

                lyricOk = lyrics != null && titleOk
                Log.i(TAG, "写标签结果: title=$titleOk cover=$coverOk lyric=$lyricOk uri=$uri")
            } catch (e: Throwable) {
                errors.add("写入过程异常（${e.message ?: "未知错误"}）")
                Log.w(TAG, "写入下载歌曲元数据失败: $uri", e)
            }
        }

        TagWriteResult(titleOk, coverOk, lyricOk, errors)
    }

    /**
     * [nbx v36] 读取音频文件当前的所有文本标签，供编辑对话框回填。
     * TagLib PropertyMap 的 key 在不同格式下大小写/命名略有差异，这里做兼容取值。
     */
    suspend fun readEditableTags(uri: Uri): EditableTags = withContext(Dispatchers.IO) {
        fun get(pm: Map<String, Array<String>>, vararg keys: String): String {
            for (k in keys) {
                pm[k]?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
                // 大小写不敏感兜底
                pm.entries.firstOrNull { it.key.equals(k, ignoreCase = true) }
                    ?.value?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
            }
            return ""
        }
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val pm = TagLib.getMetadata(dupFdAtStart(pfd), readPictures = false)?.propertyMap
                    ?: emptyMap()
                EditableTags(
                    title = get(pm, "TITLE"),
                    artists = get(pm, "ARTIST"),
                    album = get(pm, "ALBUM"),
                    year = get(pm, "DATE", "YEAR"),
                    trackNumber = get(pm, "TRACKNUMBER"),
                    discNumber = get(pm, "DISCNUMBER"),
                    genre = get(pm, "GENRE"),
                    albumArtist = get(pm, "ALBUMARTIST"),
                    composer = get(pm, "COMPOSER"),
                    lyricist = get(pm, "LYRICIST"),
                    comment = get(pm, "COMMENT"),
                    lyrics = get(pm, "LYRICS", "UNSYNCEDLYRICS"),
                )
            }
        } catch (e: Throwable) {
            Log.w(TAG, "读取可编辑标签失败: ${e.message}")
            null
        } ?: EditableTags()
    }

    /**
     * [nbx v36] 将用户编辑后的标签写回音频文件（只写有值的字段，不删除原有其他标签）。
     * 返回写文本标签是否成功。
     */
    /**
     * [nbx v42] 仅把歌词写入音乐文件的 LYRICS 标签，保留其它标签不变。
     * 供歌词页「写入歌曲」使用：把当前在线歌词内嵌到音频文件。
     */
    suspend fun writeLyrics(uri: Uri, lyrics: String): Boolean = withContext(Dispatchers.IO) {
        if (lyrics.isBlank()) return@withContext false
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "rw")
        } catch (e: Exception) {
            Log.w(TAG, "写入歌词：无法以读写方式打开文件: ${e.message}")
            null
        } ?: return@withContext false

        pfd.use { safePfd ->
            try {
                val pm = TagLib.getMetadata(dupFdAtStart(safePfd), readPictures = false)?.propertyMap
                    ?: HashMap()
                pm["LYRICS"] = arrayOf(lyrics)
                val ok = TagLib.savePropertyMap(dupFdAtStart(safePfd), pm)
                Log.i(TAG, "写入歌词结果: $ok uri=$uri")
                ok
            } catch (e: Throwable) {
                Log.w(TAG, "写入歌词异常: ${e.message}")
                false
            }
        }
    }

    suspend fun writeEditableTags(uri: Uri, tags: EditableTags): Boolean = withContext(Dispatchers.IO) {
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "rw")
        } catch (e: Exception) {
            Log.w(TAG, "编辑标签：无法以读写方式打开文件: ${e.message}")
            null
        } ?: return@withContext false

        pfd.use { safePfd ->
            try {
                val pm = TagLib.getMetadata(dupFdAtStart(safePfd), readPictures = false)?.propertyMap
                    ?: HashMap()
                fun put(key: String, value: String) {
                    if (value.isNotBlank()) pm[key] = arrayOf(value)
                }
                put("TITLE", tags.title)
                put("ARTIST", tags.artists)
                put("ALBUM", tags.album)
                put("DATE", tags.year)
                put("TRACKNUMBER", tags.trackNumber)
                put("DISCNUMBER", tags.discNumber)
                put("GENRE", tags.genre)
                put("ALBUMARTIST", tags.albumArtist)
                put("COMPOSER", tags.composer)
                put("LYRICIST", tags.lyricist)
                put("COMMENT", tags.comment)
                put("LYRICS", tags.lyrics)
                val ok = TagLib.savePropertyMap(dupFdAtStart(safePfd), pm)
                Log.i(TAG, "编辑标签写回结果: $ok uri=$uri")
                ok
            } catch (e: Throwable) {
                Log.w(TAG, "编辑标签写回异常: ${e.message}")
                false
            }
        }
    }

    /**
     * [nbx v36] 把编辑后的标签同步到 Room 数据库，使列表/详情页立即显示新值。
     * 仅同步数据库已有的字段（标题/艺术家/专辑/年份/音轨号/碟号/风格/歌词）。
     * 专辑艺术家/作曲/作词/注释数据库无对应列，仅写入文件标签。
     */
    suspend fun updateDatabaseTags(song: SongEntity, tags: EditableTags) = withContext(Dispatchers.IO) {
        database.transaction {
            // 标题等标量与歌词
            update(
                song.copy(
                    title = tags.title.ifBlank { song.title },
                    albumName = tags.album.ifBlank { null },
                    year = tags.year.toIntOrNull(),
                    trackNumber = tags.trackNumber.toIntOrNull(),
                    discNumber = tags.discNumber.toIntOrNull(),
                )
            )
            if (tags.lyrics.isNotBlank()) {
                upsert(LyricsEntity(song.id, tags.lyrics))
            }
            // 艺术家：按 " / " 或 ";" 拆分，重建关联
            val artists = tags.artists.split(Regex("\\s*[;/]\\s*")).map { it.trim() }.filter { it.isNotBlank() }
            if (artists.isNotEmpty()) {
                unlinkSongArtists(song.id)
                artists.forEachIndexed { index, name ->
                    val existing = artistByName(name)
                    val artistId = existing?.id ?: ArtistEntity.generateArtistId().also {
                        insert(ArtistEntity(it, name, isLocal = song.isLocal))
                    }
                    insert(SongArtistMap(song.id, artistId, index))
                }
            }
            // 专辑
            if (tags.album.isNotBlank()) {
                unlinkSongAlbums(song.id)
                val existing = albumsByName(tags.album)
                val albumId = existing?.id ?: AlbumEntity.generateAlbumId().also {
                    upsert(AlbumEntity(it, title = tags.album, songCount = 0, duration = 0, isLocal = song.isLocal))
                }
                upsert(SongAlbumMap(song.id, albumId, 0))
            }
            // 风格
            val genres = tags.genre.split(Regex("\\s*[;/]\\s*")).map { it.trim() }.filter { it.isNotBlank() }
            if (genres.isNotEmpty()) {
                unlinkSongGenres(song.id)
                genres.forEachIndexed { index, name ->
                    val genreId = genreByName(name)?.id ?: GenreEntity.generateGenreId().also {
                        insert(GenreEntity(it, name, isLocal = song.isLocal))
                    }
                    insert(SongGenreMap(song.id, genreId, index))
                }
            }
        }
    }

    /**
     * [nbx v33] 从已下载文件读取音频属性并落库 FormatEntity。
     *
     * 背景：在线歌曲下载完成后原本只登记下载状态，从不写 format 表。播放器内打开详情
     * 靠 liveAudioFormat 实时流兜底（信息齐全），但从歌曲列表长按进详情时走
     * SongMenu 的 database.format(id)，读不到记录，于是 MIME/编码/比特率/采样率/
     * 文件大小全部显示「未知」。下载成功后调用本方法，把真实文件的音频属性落库，
     * 使两个入口都能看到完整信息（与「写入标签」开关无关，标签开关只影响文件 tag）。
     */
    suspend fun recordFormat(uri: Uri, song: MediaMetadata) = withContext(Dispatchers.IO) {
        val file = fileFromUri(context, uri)
        val size = file?.length() ?: 0L
        val extension = file?.extension?.lowercase() ?: "mp3"

        // 方案 A：TagLib 读 fd。分区存储下 SAF uri 的 fd 有时只能读不能 seek，失败即转方案 B。
        val props: AudioProperties? = try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                TagLib.getAudioProperties(dupFdAtStart(pfd))
            }
        } catch (e: Throwable) {
            Log.w(TAG, "TagLib 读取音频属性失败: ${e.message}")
            null
        }

        // 方案 B：MediaMetadataRetriever 直接吃 uri，对 SAF/MediaStore 兼容性最好。
        var bitrateKbps = props?.bitrate ?: 0
        var sampleRateHz = props?.sampleRate ?: 0
        var mimeType = props?.codec?.takeIf { it.isNotBlank() }
        if (bitrateKbps <= 0 || sampleRateHz <= 0) {
            try {
                val retriever = MediaMetadataRetriever().apply { setDataSource(context, uri) }
                try {
                    // 用官方固定 int 值而非常量名：METADATA_KEY_SAMPLE_RATE / MIMETYPE 是 API 28
                    // 才公开，minSdk 24 下引用会编译失败；这些 int 值从 API 1 起就有效。
                    if (bitrateKbps <= 0) {
                        bitrateKbps = retriever.extractMetadata(9)  // METADATA_KEY_BITRATE
                            ?.toIntOrNull()?.div(1000) ?: 0
                    }
                    if (sampleRateHz <= 0) {
                        sampleRateHz = retriever.extractMetadata(15) // METADATA_KEY_SAMPLE_RATE
                            ?.toIntOrNull() ?: 0
                    }
                    if (mimeType.isNullOrBlank()) {
                        mimeType = retriever.extractMetadata(20)     // METADATA_KEY_MIMETYPE
                    }
                } finally {
                    retriever.release()
                }
            } catch (e: Throwable) {
                Log.w(TAG, "MediaMetadataRetriever 读取失败: ${e.message}")
            }
        }

        val mime = when {
            mimeType?.startsWith("audio/") == true -> mimeType
            extension == "flac" -> "audio/flac"
            extension == "m4a" || extension == "mp4" -> "audio/mp4"
            extension == "ogg" || extension == "opus" -> "audio/ogg"
            extension == "wav" -> "audio/wav"
            else -> "audio/mpeg"
        }
        // TagLib 的 bitrate 单位是 kbps，而 FormatEntity 的是 bps（Dialog 展示时 /1000）
        val bitrate = bitrateKbps * 1000
        val entity = FormatEntity(
            id = song.id,
            itag = -1,
            mimeType = mime,
            codecs = mimeType?.takeIf { it.isNotBlank() } ?: "未知",
            bitrate = bitrate,
            sampleRate = sampleRateHz.takeIf { it > 0 },
            contentLength = size,
            extraComment = "来自已下载文件的音频属性",
        )
        database.transaction { upsert(entity) }
        Log.i(TAG, "已落库下载文件格式: ${song.id} mime=$mime bitrate=$bitrate sr=$sampleRateHz size=$size")
    }

    private suspend fun fetchCover(song: MediaMetadata): Picture? {
        val musicInfo = song.sourceData
            ?.let { runCatching { lxJson.decodeFromString<LxMusicInfo>(it) }.getOrNull() }
        val coverUrls = buildList {
            // 在线音源（洛雪 / MusicFree）提供的封面优先
            if (song.source != null) {
                runCatching { com.dd3boh.outertune.source.SourceResolver.resolvePic(song) }.getOrNull()?.let(::add)
            }
            song.thumbnailUrl?.let(::add)
            musicInfo?.let { runCatching { LxSearchClient.loadCover(it) }.getOrNull() }?.let(::add)
            // 兜底：脚本上游失效时用网易云公开接口按歌名+歌手搜 id 再取封面
            neteaseCoverUrl(song)?.let(::add)
        }.distinct()
        for (coverUrl in coverUrls) {
            fetchCover(coverUrl)?.let { return it }
        }
        return null
    }

    /**
     * 不依赖用户音源脚本的兜底：用 gdstudio 网易云接口按「歌名 + 歌手」搜索，
     * 拿到的第一首再取封面地址。偶发 503 限流时重试。
     */
    private fun neteaseCoverUrl(song: MediaMetadata): String? {
        val id = searchNeteaseId(song) ?: return null
        return gdstudioGet("types=pic&source=netease&id=$id")
            ?.let { runCatching { lxJson.parseToJsonElement(it).jsonObject["url"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
    }

    /** 按歌名+歌手搜网易云，返回第一个匹配的歌曲 id。 */
    private fun searchNeteaseId(song: MediaMetadata): String? {
        val artist = song.artists?.firstOrNull()?.name.orEmpty()
        val keyword = if (artist.isBlank()) song.title else "${song.title} $artist"
        val encoded = java.net.URLEncoder.encode(keyword, "UTF-8")
        val body = gdstudioGet("types=search&source=netease&name=$encoded&count=1&page=1") ?: return null
        return runCatching {
            val arr = lxJson.parseToJsonElement(body).jsonArray
            arr.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }

    /** 请求 gdstudio 接口，失败/限流返回 null，最多重试 2 次。 */
    private fun gdstudioGet(query: String): String? {
        val url = "https://music-api.gdstudio.xyz/api.php?" +
            "use_xbridge3=true&loader_name=forest&need_sec_link=1&sec_link_scene=im&theme=light&$query"
        repeat(2) { attempt ->
            try {
                val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        if (attempt == 0) { Thread.sleep(600); return@use }
                        return null
                    }
                    val text = response.body.string()
                    if (text.startsWith("{") || text.startsWith("[")) return text
                    if (attempt == 0) Thread.sleep(600)
                }
            } catch (e: Exception) {
                if (attempt == 0) Thread.sleep(600)
            }
        }
        return null
    }

    private fun fetchCover(coverUrl: String): Picture? {
        val request = Request.Builder()
            .url(coverUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "image/*,*/*")
            .build()
        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val bytes = response.body.bytes()
                if (bytes.isEmpty()) return@use null
                Picture(
                    data = bytes,
                    description = "Front Cover",
                    pictureType = "Front Cover",
                    mimeType = response.header("Content-Type")
                        ?.substringBefore(';')
                        ?.takeIf { it.startsWith("image/") }
                        ?: guessImageMimeType(bytes),
                )
            }
        }.getOrNull()
    }

    private suspend fun fetchLyrics(song: MediaMetadata): String? {
        fun String?.validLyrics() = this?.takeUnless {
            it.isBlank() || it == LyricsEntity.LYRICS_NOT_FOUND
        }

        // 在线音源（洛雪 / MusicFree）优先
        if (song.source != null) {
            runCatching { com.dd3boh.outertune.source.SourceResolver.resolveLyric(song) }
                .getOrNull()
                .validLyrics()
                ?.let { return it }
        }

        database.lyrics(song.id).first()?.lyrics.validLyrics()?.let { return it }

        // 洛雪没结果时再用 LyricsHelper（已去除酷狗源）兜底
        runCatching { lyricsHelper.getLyrics(song) }.getOrNull()

        // LyricsHelper 异步写入远程结果，等待 Room 通知，避免首次下载漏写歌词。
        val fromRoom = withTimeoutOrNull(2_000) {
            database.lyrics(song.id)
                .map { it?.lyrics.validLyrics() }
                .filterNotNull()
                .first()
        }
        if (fromRoom != null) return fromRoom

        // 最终兜底：脚本与 LyricsHelper 都拿不到时，用网易云公开接口按歌名+歌手搜 id 取歌词
        val id = searchNeteaseId(song) ?: return null
        return gdstudioGet("types=lyric&source=netease&id=$id")
            ?.let { runCatching { lxJson.parseToJsonElement(it).jsonObject["lyric"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            .validLyrics()
    }

    private companion object {
        const val TAG = "DownloadedMetadata"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        fun guessImageMimeType(bytes: ByteArray): String = when {
            bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
            bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() -> "image/jpeg"
            else -> "image/jpeg"
        }
    }
}
