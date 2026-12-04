package com.dd3boh.outertune.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.DownloadExtraPathKey
import com.dd3boh.outertune.constants.DownloadPathKey
import com.dd3boh.outertune.constants.DownloadQualityKey
import com.dd3boh.outertune.constants.DownloadedQualityMapKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.lyrics.LrcOffset
import com.dd3boh.outertune.lyrics.LyricsSource
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.downloadManager.DownloadDirectoryManagerOt
import com.dd3boh.outertune.playback.downloadManager.DownloadEvent
import com.dd3boh.outertune.playback.downloadManager.DownloadHttpException
import com.dd3boh.outertune.playback.downloadManager.DownloadManagerOt
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.dlCoroutine
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.scanners.InvalidAudioFileException
import com.dd3boh.outertune.utils.scanners.fileFromUri
import com.dd3boh.outertune.utils.scanners.uriListFromString
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** 一次下载失败（带可读原因，用于提示用户） */
data class DownloadFailure(
    val songId: String,
    val title: String,
    val reason: String,
    val retryable: Boolean = true,
)

/** 直接将洛雪解析后的音频写入用户选择的下载目录，不使用 Media3 下载缓存。 */
@Singleton
class DownloadUtil @Inject constructor(
    @ApplicationContext private val context: Context,
    val database: MusicDatabase,
    private val metadataWriter: DownloadedMetadataWriter,
) {
    private val tag = DownloadUtil::class.simpleName.orEmpty()
    val downloads = MutableStateFlow<Map<String, LocalDateTime>>(emptyMap())
    var isProcessingDownloads = MutableStateFlow(false)
    private val pendingDownloadRequests = ConcurrentHashMap<String, PendingDownloadRequest>()

    /** songId -> 该次下载实际使用的音质，供下载弹窗标记「已下载」档位，持久化到 DataStore。 */
    private val downloadedQualities = MutableStateFlow<Map<String, String>>(emptyMap())

    /** 查询某首已下载歌曲当初使用的音质（未记录返回 null）。 */
    fun qualityOf(songId: String): String? = downloadedQualities.value[songId]

    /** 音质映射变化时通知 UI 刷新（下载弹窗据此重新读取）。 */
    val downloadedQualitiesFlow: Flow<Map<String, String>> = downloadedQualities

    private fun parseQualityMap(raw: String): Map<String, String> = buildMap {
        raw.split(';').forEach { entry ->
            if (entry.isBlank()) return@forEach
            val idx = entry.indexOf('=')
            if (idx > 0) put(entry.substring(0, idx), entry.substring(idx + 1))
        }
    }

    private fun persistQualityMap() {
        val raw = downloadedQualities.value.entries.joinToString(";") { "${it.key}=${it.value}" }
        CoroutineScope(dlCoroutine).launch {
            runCatching { context.dataStore.edit { it[DownloadedQualityMapKey] = raw } }
        }
    }

    /** 失败歌曲的歌信息缓存，供「重试」使用（不依赖数据库里一定存在） */
    private val failedDownloadRequests = ConcurrentHashMap<String, MediaMetadata>()

    /** 下载失败提示事件：短时间内的多首失败会被合并成一批 */
    val downloadFailures = MutableSharedFlow<List<DownloadFailure>>(extraBufferCapacity = 8)
    private val failureBuffer = mutableListOf<DownloadFailure>()
    private var failureFlushJob: Job? = null

    var localMgr = DownloadDirectoryManagerOt(
        context,
        context.dataStore.get(DownloadPathKey, "").toUri(),
        uriListFromString(context.dataStore.get(DownloadExtraPathKey, "")),
    )
    val downloadMgr = DownloadManagerOt(localMgr)

    fun getDownload(songId: String): Flow<LocalDateTime?> = downloads.map { it[songId] }

    /**
     * [nbx v36] 取得歌曲对应的本地文件 Uri（本地歌曲用 localPath，下载歌曲走下载目录管理器）。
     * 供「编辑标签」对话框读写文件内嵌标签使用。
     */
    fun getLocalFileUri(song: SongEntity): android.net.Uri? {
        // 下载歌曲：优先下载目录记录（兼容 SAF/分区存储）
        localMgr.getFilePathIfExists(song.id)?.let { return it }
        // 本地歌曲：用文件绝对路径
        song.localPath?.takeIf { it.isNotBlank() }?.let { path ->
            val file = java.io.File(path)
            if (file.exists()) return android.net.Uri.fromFile(file)
        }
        return null
    }

    /**
     * [nbx v61] 真正删除本地歌曲文件。
     * 分区存储下 java.io.File.delete() 删不掉公共目录（Music/Download 等）的文件，
     * 因此优先用 MediaStore 按 DATA 路径查到 _id 再 delete；失败再用 File.delete() 兜底。
     * 返回是否至少有一种方式删除成功。
     */
    fun deleteLocalSongFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        var deleted = false
        // 1) MediaStore：按真实路径查询媒体记录并用 ContentResolver 删除
        try {
            val resolver = context.contentResolver
            val collection = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val selection = "${android.provider.MediaStore.Audio.Media.DATA}=?"
            val cursor = resolver.query(
                collection,
                arrayOf(android.provider.MediaStore.MediaColumns._ID),
                selection,
                arrayOf(path),
                null,
            )
            cursor?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns._ID))
                    val uri = android.content.ContentUris.withAppendedId(collection, id)
                    try {
                        if (resolver.delete(uri, null, null) > 0) deleted = true
                    } catch (_: Exception) {
                        // 个别系统版本禁止删除媒体记录，继续用 File 兜底
                    }
                }
            }
        } catch (_: Exception) {
        }
        // 2) File.delete() 兜底（app 私有目录、旧版、MediaStore 无记录时）
        if (!deleted) {
            deleted = runCatching { java.io.File(path).delete() }.getOrDefault(false)
        }
        return deleted
    }

    /**
     * [nbx v62] 用户是否已授予「所有文件访问权限」(MANAGE_EXTERNAL_STORAGE)。
     * 授予后 java.io.File.delete() 可直接删除公共目录文件，是最可靠的删除路径。
     */
    fun hasAllFilesAccess(): Boolean =
        android.os.Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()

    /**
     * [nbx v62] 按绝对路径查 MediaStore 的媒体 Uri，供系统删除授权框
     * (MediaStore.createDeleteRequest) 使用。查不到返回 null。
     */
    fun getMediaStoreUriForPath(path: String?): android.net.Uri? {
        if (path.isNullOrBlank()) return null
        return try {
            val resolver = context.contentResolver
            val collection = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val cursor = resolver.query(
                collection,
                arrayOf(android.provider.MediaStore.MediaColumns._ID),
                "${android.provider.MediaStore.Audio.Media.DATA}=?",
                arrayOf(path),
                null,
            )
            cursor?.use { c ->
                if (c.moveToNext()) {
                    val id = c.getLong(c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns._ID))
                    android.content.ContentUris.withAppendedId(collection, id)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** [nbx v36] 读取本地文件当前标签；无本地文件时返回空标签。 */
    suspend fun readTags(uri: android.net.Uri): EditableTags = metadataWriter.readEditableTags(uri)

    /**
     * [nbx v36] 写入编辑后的标签：写文件 + 同步数据库。返回文件标签是否写入成功。
     */
    suspend fun applyTags(song: SongEntity, uri: android.net.Uri, tags: EditableTags): Boolean {
        val ok = metadataWriter.writeEditableTags(uri, tags)
        if (ok) {
            metadataWriter.updateDatabaseTags(song, tags)
        }
        return ok
    }

    /** [nbx v36] 无本地文件时仅同步数据库字段（在线未下载歌曲也能改标题/歌手等）。 */
    suspend fun applyTagsDbOnly(song: SongEntity, tags: EditableTags) {
        metadataWriter.updateDatabaseTags(song, tags)
    }

    /**
     * [nbx v42] 把歌词写入歌曲本地文件的 LYRICS 标签（保留其它标签）。
     * 无本地文件（纯在线未下载）时返回 null，调用方据此提示。
     */
    suspend fun writeLyricsToSong(song: SongEntity, lyrics: String): Boolean? {
        val uri = getLocalFileUri(song) ?: return null
        return metadataWriter.writeLyrics(uri, lyrics)
    }

    /**
     * [nbx v51] 把带时间偏差的歌词写回：
     * - 先确定新歌词文本（[LrcOffset.write] 把 delayMs 写成 LRC [offset:] 标签）；
     * - 按来源写文件：内嵌/在线 → 写歌曲文件 LYRICS 标签；本地 .lrc → 写同目录 lrc；
     * - 无论来源都更新数据库 LyricsEntity，使 App 立即重载到带偏差歌词。
     * 返回写文件是否成功（无本地文件时为 null，仅更新了数据库缓存）。
     */
    suspend fun applyLyricOffset(
        song: SongEntity,
        originalText: String,
        delayMs: Int,
        source: LyricsSource?,
    ): Boolean? {
        val newText = LrcOffset.write(originalText, delayMs)
        database.query {
            upsert(LyricsEntity(id = song.id, lyrics = newText))
        }
        val uri = getLocalFileUri(song)
        if (uri == null) {
            Log.i(tag, "歌词偏差：无本地文件，仅更新数据库缓存 song=${song.id}")
            return null
        }
        var fileOk: Boolean
        if (source == LyricsSource.LOCAL && song.localPath?.isNotBlank() == true) {
            // 本地歌曲：改写同目录同名 .lrc 文件，使外部播放器读取本地歌词时同样带偏差
            fileOk = runCatching {
                val audio = java.io.File(song.localPath!!)
                val lrc = java.io.File(audio.parentFile, audio.nameWithoutExtension + ".lrc")
                lrc.writeText(newText, Charsets.UTF_8)
                true
            }.getOrDefault(false)
            if (!fileOk) {
                // 同目录 lrc 不可写时，退而写内嵌标签
                fileOk = metadataWriter.writeLyrics(uri, newText)
            }
        } else {
            // 内嵌歌词 / 在线歌词（已下载）：写回歌曲文件内嵌 LYRICS 标签
            fileOk = metadataWriter.writeLyrics(uri, newText)
        }
        Log.i(tag, "歌词偏差写回结果=$fileOk source=$source song=${song.id}")
        return fileOk
    }

    /**
     * [nbx v34] 详情页自愈补录：若本地文件存在但 format 表没有记录（旧版本下载、或当初落库失败），
     * 当场读取音频属性落库。返回是否补录成功，供 UI 决定是否刷新。
     */
    suspend fun ensureDownloadedFormat(song: MediaMetadata): Boolean {
        if (database.format(song.id).first() != null) return false
        val uri = localMgr.getFilePathIfExists(song.id) ?: return false
        return runCatching {
            metadataWriter.recordFormat(uri, song)
            true
        }.onFailure { Log.w(tag, "详情页补录文件格式失败: ${it.message}") }.getOrDefault(false)
    }

    fun download(songs: List<MediaMetadata>) {
        songs.forEach(::download)
    }

    fun download(song: MediaMetadata) {
        enqueueDownload(song)
    }

    /**
     * 按用户明确选择的音质下载：只使用该档位，不做自动降级，扩展名与音质匹配。
     * 若该歌曲已有下载记录（换音质重下），先删除旧文件，避免同名文件残留导致覆盖失败。
     */
    fun download(song: MediaMetadata, quality: String) {
        if (downloads.value.containsKey(song.id) || localMgr.getFilePathIfExists(song.id) != null) {
            deleteSong(song.id)
        }
        enqueueDownload(song, selectedQuality = quality)
    }

    fun download(song: SongEntity) {
        CoroutineScope(dlCoroutine).launch {
            database.song(song.id).first()?.toMediaMetadata()?.let(::enqueueDownload)
        }
    }

    /** 直接下载无需恢复 Media3 任务；未完成任务由应用本次进程管理。 */
    fun resumeDownloadsOnStart() = Unit

    fun delete(song: PlaylistSong) = deleteSong(song.song.id)

    fun delete(song: Song) = deleteSong(song.song.id)

    fun delete(song: SongEntity) = deleteSong(song.id)

    fun delete(song: MediaMetadata) = deleteSong(song.id)

    fun delete(songId: String) = deleteSong(songId)

    fun clearDownloads() {
        downloadMgr.cancelAll()
        localMgr.getAvailableFiles(false).keys.forEach(localMgr::deleteFile)
        downloads.value = emptyMap()
        downloadedQualities.value = emptyMap()
        persistQualityMap()
        database.transaction {
            removeAllDownloadedSongs()
        }
    }

    fun cd() {
        localMgr.doInit(
            context,
            context.dataStore.get(DownloadPathKey, "").toUri(),
            uriListFromString(context.dataStore.get(DownloadExtraPathKey, "")),
        )
    }

    /** 根据所选目录重新发现离线文件。 */
    suspend fun scanDownloads() {
        if (isProcessingDownloads.value) return
        isProcessingDownloads.value = true
        try {
            val now = LocalDateTime.now()
            val discovered = mutableMapOf<String, LocalDateTime>()
            val availableFiles = localMgr.getAvailableFiles(false)
            val existingBeforeScan = database.downloadedOrQueuedSongs().first()

            // 目录权限暂时失效或目录尚未初始化时不要清空数据库，否则下载列表会瞬间消失。
            if (!localMgr.isReady) return
            // 扫描结果为空通常意味着 SAF 临时权限/IO 异常；保留已有记录等待下次扫描。
            if (availableFiles.isEmpty() && existingBeforeScan.isNotEmpty()) {
                val activeDownloads = downloads.value.filterValues { it == STATE_DOWNLOADING }
                downloads.value = activeDownloads + existingBeforeScan
                    .filter { it.song.dateDownload != null }
                    .associate { it.song.id to it.song.dateDownload!! }
                return
            }

            availableFiles.forEach { (mediaId, uri) ->
                try {
                    val file = fileFromUri(context, uri)
                        ?: throw InvalidAudioFileException("无法访问下载文件")
                    database.registerDownloadSong(mediaId, now, file.absolutePath)
                    discovered[mediaId] = now
                    // [nbx v33] 升级前已下载的歌曲没有 format 记录，补录音频属性，
                    // 否则从歌曲列表打开详情时 MIME/码率/采样率/文件大小全是「未知」。
                    if (database.format(mediaId).first() == null) {
                        val songForFormat = database.song(mediaId).first()?.toMediaMetadata()
                        if (songForFormat != null) {
                            runCatching { metadataWriter.recordFormat(uri, songForFormat) }
                                .onFailure { Log.w(tag, "补录下载文件格式失败: ${it.message}") }
                        }
                    }
                } catch (error: InvalidAudioFileException) {
                    reportException(error)
                }
            }

            val activeDownloads = downloads.value
                .filterValues { it == STATE_DOWNLOADING }
            val existing = database.downloadedOrQueuedSongs().first()
            database.transaction {
                existing
                    .filter { it.song.dateDownload != null && it.song.id !in discovered && it.song.id !in activeDownloads }
                    .forEach { removeDownloadSong(it.song.id) }
            }
            downloads.value = activeDownloads + discovered
        } finally {
            isProcessingDownloads.value = false
        }
    }

    suspend fun rescanDownloads() {
        if (isProcessingDownloads.value) return
        isProcessingDownloads.value = true
        try {
            val activeDownloads = downloads.value.filterValues { it == STATE_DOWNLOADING }
            val databaseDownloads = database.downloadedOrQueuedSongs().first()
            val foundIds = if (!localMgr.isReady) {
                emptySet()
            } else {
                localMgr.getAvailableFiles(false).keys
            }
            if (localMgr.isReady) {
                val missing = databaseDownloads.filter {
                    it.song.dateDownload != null && it.song.id !in foundIds && downloads.value[it.song.id] != STATE_DOWNLOADING
                }
                database.transaction { missing.forEach { removeDownloadSong(it.song.id) } }
            }
            downloads.value = activeDownloads + databaseDownloads
                .filter { it.song.dateDownload != null && (!localMgr.isReady || it.song.id in foundIds) }
                .associate { it.song.id to it.song.dateDownload!! }
        } finally {
            isProcessingDownloads.value = false
        }
    }

    private fun enqueueDownload(song: MediaMetadata, selectedQuality: String? = null) {
        if (com.dd3boh.outertune.source.SourceCapabilities.isConcept(song.source) || song.id.startsWith(com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_ID_PREFIX)) {
            pendingDownloadRequests.remove(song.id)
            failedDownloadRequests.remove(song.id)
            reportDownloadFailure(song.id, song.title, "已跳过：酷狗概念版歌曲仅支持在线播放，不支持下载", retryable = false)
            return
        }
        if (downloads.value.containsKey(song.id)) return
        // 下载目录没设置时直接报错，不然要等解析完、下完才在保存阶段失败
        if (!localMgr.isReady) {
            failedDownloadRequests[song.id] = song
            reportDownloadFailure(
                mediaId = song.id,
                title = song.title,
                reason = context.getString(R.string.download_error_no_directory),
            )
            return
        }
        if (song.source == null) {
            // 没有可用的音源信息：以前这里是静默 return，用户点下载毫无反应
            failedDownloadRequests[song.id] = song
            reportDownloadFailure(
                mediaId = song.id,
                title = song.title,
                reason = context.getString(R.string.download_error_no_source),
            )
            return
        }

        val quality = context.dataStore.get(DownloadQualityKey, DEFAULT_DOWNLOAD_QUALITY)
        // 用户明确选定了音质时只用这一档；否则沿用设置里的默认音质与降级序列。
        val qualities = if (selectedQuality != null) listOf(selectedQuality) else downloadQualityFallbacks(quality)
        failedDownloadRequests.remove(song.id)
        pendingDownloadRequests[song.id] = PendingDownloadRequest(song, qualities)
        downloads.update { it + (song.id to STATE_DOWNLOADING) }
        startDownload(song.id)
    }

    private fun startDownload(mediaId: String) {
        val pending = pendingDownloadRequests[mediaId] ?: return
        CoroutineScope(dlCoroutine).launch {
            try {
                check(com.dd3boh.outertune.source.SourceCapabilities.canDownload(pending.song)) { "该来源不支持下载" }
                database.transaction { insert(pending.song) }
                val quality = pending.currentQuality
                val streamUrl = com.dd3boh.outertune.source.SourceResolver.resolve(pending.song, qualityOverride = quality)
                // [nbx] 下载格式：歌名 / 歌名 - 歌手 / 歌手 - 歌名
                val artistName = pending.song.artists?.firstOrNull()?.name?.takeIf { it.isNotBlank() }
                val format = context.dataStore.get(
                    com.dd3boh.outertune.constants.DownloadFileNameFormatKey, "title"
                )
                val displayName = when (format) {
                    "title_artist" -> if (artistName != null) "${pending.song.title} - $artistName" else pending.song.title
                    "artist_title" -> if (artistName != null) "$artistName - ${pending.song.title}" else pending.song.title
                    else -> pending.song.title
                }
                downloadMgr.enqueue(
                    mediaId = mediaId,
                    url = streamUrl,
                    displayName = displayName,
                    fileExtension = downloadFileExtension(quality),
                )
            } catch (error: Throwable) {
                reportException(error)
                if (!retryDownload(mediaId, error)) markDownloadFailed(mediaId, error)
            }
        }
    }

    /**
     * [nbx] 在音频文件同目录写一个独立 .lrc 歌词文件。
     * 分区存储下 MediaStore 不能直接指定任意文件名/目录，改为写入下载目录（SAF/内置）中同名 .lrc。
     */
    private suspend fun writeLyricsFile(audioUri: android.net.Uri, song: MediaMetadata) {
        val lyrics = database.lyrics(song.id).first()?.lyrics
            ?.takeUnless { it.isBlank() || it == com.dd3boh.outertune.db.entities.LyricsEntity.LYRICS_NOT_FOUND }
            ?: return
        val encoding = context.dataStore.get(
            com.dd3boh.outertune.constants.LyricsEncodingKey, "UTF-8"
        )
        val charset = if (encoding.equals("GBK", true)) Charset.forName("GBK") else StandardCharsets.UTF_8
        val baseName = audioUri.lastPathSegment
            ?.substringBeforeLast('.')
            ?: song.title

        withContext(Dispatchers.IO) {
            val ok = localMgr.writeLyricsFile("$baseName.lrc", lyrics.toByteArray(charset))
            Log.i(tag, "独立歌词文件${if (ok) "已写入" else "写入失败"}: $baseName.lrc")
        }
    }

    private fun deleteSong(id: String): Boolean {
        val wasPending = downloads.value[id] == STATE_DOWNLOADING
        pendingDownloadRequests.remove(id)
        failedDownloadRequests.remove(id)
        downloadMgr.cancel(id)
        val deleted = localMgr.deleteFile(id)
        downloads.update { it - id }
        downloadedQualities.update { it - id }
        persistQualityMap()
        database.transaction { removeDownloadSong(id) }
        return deleted || wasPending
    }

    private suspend fun handleDownloadSuccess(mediaId: String, uri: android.net.Uri) {
        val downloadedAt = LocalDateTime.now()
        val pending = pendingDownloadRequests[mediaId]
        val song = pending?.song ?: database.song(mediaId).first()?.toMediaMetadata()
        // 记录本次下载实际使用的音质，供下载弹窗标记「已下载」档位
        pending?.currentQuality?.let { usedQuality ->
            downloadedQualities.update { it + (mediaId to usedQuality) }
            persistQualityMap()
        }
        if (song != null) {
            // [nbx] 写入标签信息开关：关闭时跳过（文件本身已下载成功）
            val writeTags = context.dataStore.get(
                com.dd3boh.outertune.constants.WriteTagsEnabledKey, true
            )
            if (writeTags) {
                // [nbx修复] 写标签不再静默吞异常：拿到结构化结果，失败时明确提示用户。
                val tagResult = runCatching { metadataWriter.write(uri, song) }
                    .getOrElse { e ->
                        reportException(e)
                        com.dd3boh.outertune.playback.TagWriteResult(errors = listOf(e.message ?: "未知错误"))
                    }
                showTagWriteIssue(tagResult)
            }
            // [nbx v33] 无论写入标签开关是否打开，都把真实音频属性落库 format 表。
            // 否则从歌曲列表长按打开详情时读不到 format，MIME/码率/采样率/文件大小全是「未知」。
            // 这项只失败于日志，不打断下载主流程。
            runCatching { metadataWriter.recordFormat(uri, song) }
                .onFailure { Log.w(tag, "落库下载文件格式失败: ${it.message}") }
            // [nbx] 额外下载独立 .lrc 歌词文件
            val downloadLrc = context.dataStore.get(
                com.dd3boh.outertune.constants.DownloadLyricsFileKey, false
            )
            if (downloadLrc) {
                runCatching { writeLyricsFile(uri, song) }
                    .onFailure { Log.w(tag, "写独立歌词文件失败: ${it.message}") }
            }
        }
        // 标签写入后再取路径，确保登记的是最终文件
        val file = fileFromUri(context, uri)
        pendingDownloadRequests.remove(mediaId)
        database.transaction {
            if (file != null) {
                registerDownloadSong(mediaId, downloadedAt, file.absolutePath)
            } else {
                updateDownloadStatus(mediaId, downloadedAt)
            }
        }
        downloads.update { it + (mediaId to downloadedAt) }
    }

    /**
     * 重新下载一首之前失败的歌曲（供失败提示的「重试」按钮使用）
     */
    fun retryFailedDownload(songId: String) {
        if (downloads.value[songId] == STATE_DOWNLOADING) return
        CoroutineScope(dlCoroutine).launch {
            val metadata = failedDownloadRequests[songId]
                ?: database.song(songId).first()?.toMediaMetadata()
            if (metadata == null) {
                reportDownloadFailure(
                    mediaId = songId,
                    title = songId,
                    reason = context.getString(R.string.download_error_no_song),
                )
            } else {
                enqueueDownload(metadata)
            }
        }
    }

    private fun markDownloadFailed(mediaId: String, error: Throwable?) {
        val pending = pendingDownloadRequests[mediaId]
        val title = pending?.song?.title
        pending?.song?.let { failedDownloadRequests[mediaId] = it }
        pendingDownloadRequests.remove(mediaId)
        downloads.update { it - mediaId }
        database.transaction { updateDownloadStatus(mediaId, null) }

        reportDownloadFailure(
            mediaId = mediaId,
            title = title ?: mediaId,
            reason = describeDownloadError(error),
        )
    }

    /** 把异常翻译成用户能看懂的原因 */
    private fun describeDownloadError(error: Throwable?): String = when {
        error == null -> context.getString(R.string.download_error_unknown)
        error is DownloadHttpException ->
            if (error.responseCode == HTTP_NOT_FOUND) {
                // 已经把所有音质都试过了
                context.getString(R.string.download_error_not_found)
            } else {
                context.getString(R.string.download_error_http, error.responseCode)
            }

        error is TimeoutCancellationException -> context.getString(R.string.download_error_resolve_timeout)
        error is SocketTimeoutException -> context.getString(R.string.download_error_timeout)
        error is UnknownHostException -> context.getString(R.string.download_error_network)
        error is IOException &&
                (error.message?.contains("Invalid directory", true) == true ||
                        error.message?.contains("Failed to initiate download manager", true) == true) ->
            context.getString(R.string.download_error_no_directory)

        error is IOException &&
                error.message?.let { it.contains("save file", true) || it.contains("output stream", true) } == true ->
            context.getString(R.string.download_error_save)

        else -> error.message?.takeIf { it.isNotBlank() }
            ?: error::class.simpleName
            ?: context.getString(R.string.download_error_unknown)
    }

    /** 写标签失败提示：主线程 Toast，短窗口内同类提示合并，避免批量下载刷屏 */
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastTagToastAt = 0L
    private var lastTagToastText: String? = null
    private fun showTagWriteIssue(result: com.dd3boh.outertune.playback.TagWriteResult) {
        if (result.allOk) return
        val text = "「标签写入」${result.summary}"
        mainHandler.post {
            val now = System.currentTimeMillis()
            // 1.5 秒内相同文案不重复弹
            if (now - lastTagToastAt < 1500L && text == lastTagToastText) return@post
            lastTagToastAt = now
            lastTagToastText = text
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    /** 记录一次下载失败，并在短暂延迟后合并成一条提示事件 */
    private fun reportDownloadFailure(mediaId: String, title: String, reason: String, retryable: Boolean = true) {
        Log.w(tag, "下载失败：$title ($mediaId) - $reason")
        synchronized(failureBuffer) {
            failureBuffer.removeAll { it.songId == mediaId }
            failureBuffer.add(DownloadFailure(mediaId, title, reason, retryable))
        }
        failureFlushJob?.cancel()
        failureFlushJob = CoroutineScope(dlCoroutine).launch {
            delay(FAILURE_FLUSH_DELAY_MS)
            val batch = synchronized(failureBuffer) {
                val snapshot = failureBuffer.toList()
                failureBuffer.clear()
                snapshot
            }
            if (batch.isNotEmpty()) downloadFailures.emit(batch)
        }
    }

    /**
     * 失利降级：HTTP 404（某音质没资源）或音源解析失败时换下一档音质重试
     */
    private fun retryDownload(mediaId: String, error: Throwable): Boolean {
        val pending = pendingDownloadRequests[mediaId] ?: return false
        if (!isRetryableDownloadError(error)) return false
        if (!pending.moveToNextQuality()) return false

        Log.w(tag, "下载失败，改用 ${pending.currentQuality} 重试：$mediaId（${error.message}）")
        startDownload(mediaId)
        return true
    }

    private fun isRetryableDownloadError(error: Throwable): Boolean {
        // 配置类错误重试多少次都没用
        val message = error.message.orEmpty()
        if (message.contains("尚未初始化") || message.contains("缺少洛雪")) return false

        return when (error) {
            is SocketTimeoutException -> false
            is DownloadHttpException -> error.responseCode == HTTP_NOT_FOUND
            is IllegalStateException, is IllegalArgumentException -> true
            is IOException -> false
            else -> false
        }
    }

    init {
        CoroutineScope(dlCoroutine).launch {
            runCatching {
                downloadedQualities.value = parseQualityMap(context.dataStore.get(DownloadedQualityMapKey, ""))
            }
        }
        CoroutineScope(dlCoroutine).launch {
            downloadMgr.events.collect { event ->
                when (event) {
                    is DownloadEvent.Progress -> {
                        downloads.update { current ->
                            if (current[event.mediaId] == null) current + (event.mediaId to STATE_DOWNLOADING) else current
                        }
                    }
                    is DownloadEvent.Success -> handleDownloadSuccess(event.mediaId, event.file)
                    is DownloadEvent.Failure -> {
                        if (!retryDownload(event.mediaId, event.error)) {
                            markDownloadFailed(event.mediaId, event.error)
                        }
                    }
                }
            }
        }
        CoroutineScope(dlCoroutine).launch { rescanDownloads() }
    }

    companion object {
        val STATE_DOWNLOADING: LocalDateTime = Instant.ofEpochMilli(1).atZone(ZoneOffset.UTC).toLocalDateTime()
        private const val HTTP_NOT_FOUND = 404

        /** 下载失败提示的合井窗口 */
        private const val FAILURE_FLUSH_DELAY_MS = 800L
    }
}

private const val DEFAULT_DOWNLOAD_QUALITY = "320k"

private class PendingDownloadRequest(
    val song: MediaMetadata,
    private val qualities: List<String>,
) {
    private var qualityIndex = 0

    val currentQuality: String
        get() = qualities[qualityIndex]

    @Synchronized
    fun moveToNextQuality(): Boolean {
        if (qualityIndex >= qualities.lastIndex) return false
        qualityIndex++
        return true
    }
}

private fun downloadQualityFallbacks(quality: String): List<String> = when (quality) {
    "flac24bit" -> listOf("flac24bit", "flac", "320k", "128k")
    "flac" -> listOf("flac", "320k", "128k")
    "320k" -> listOf("320k", "128k")
    else -> listOf("128k")
}

private fun downloadFileExtension(quality: String): String =
    if (quality == "flac" || quality == "flac24bit") ".flac" else ".mp3"
