package com.dd3boh.outertune.ui.menu

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastSumBy
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SongFilter
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.db.entities.Event
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.ListItem
import com.dd3boh.outertune.ui.overlay.MediaDeleteBus
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.AddToQueueDialog
import com.dd3boh.outertune.ui.dialog.ArtistDialog
import com.dd3boh.outertune.ui.dialog.DetailsDialog
import com.dd3boh.outertune.ui.dialog.EditTagsDialog
import com.dd3boh.outertune.playback.EditableTags
import com.dd3boh.outertune.ui.utils.albumBrowseRoute
import com.dd3boh.outertune.ui.utils.artistBrowseRoute
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.syncCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun SongMenu(
    originalSong: Song,
    playlistSong: PlaylistSong? = null,
    playlist: Playlist? = null,
    event: Event? = null,
    navController: NavController,
    onDismiss: () -> Unit,
    /** 歌曲所在的列表分类；传入后提供“从列表删除” */
    fromFilter: SongFilter? = null,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val density = LocalDensity.current
    val downloadUtil = LocalDownloadUtil.current
    val clipboardManager = LocalClipboard.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val queueBoard by playerConnection.queueBoard.collectAsState()

    val song = originalSong
    val mediaMetadata = song.toMediaMetadata()
    val browseArtists = mediaMetadata.artists.filter { mediaMetadata.artistBrowseRoute(it) != null }
    val albumRoute = mediaMetadata.albumBrowseRoute()
    val download by LocalDownloadUtil.current.getDownload(originalSong.id).collectAsState(initial = null)
    val coroutineScope =
        CoroutineScope(syncCoroutine) // rememberCoroutineScope has exception "rememberCoroutineScope left the composition"

    val currentFormatState = database.format(originalSong.id).collectAsState(initial = null)
    val currentFormat = currentFormatState.value

    // [nbx v42] 订阅数据库实时歌曲状态：收藏后菜单内的心形与列表同步刷新，
    // 不再因为 originalSong 是静态快照而出现「列表变了、菜单没变」。
    val liveSong by database.song(originalSong.id).collectAsState(initial = originalSong)
    val displaySong = liveSong ?: originalSong

    // [nbx v34] 自愈：已下载的歌曲若 format 表无记录（旧版本下载或当初落库失败），
    // 打开菜单/详情时当场读取本地文件音频属性补录，随后 database.format 会刷新 currentFormat。
    LaunchedEffect(originalSong.id, download) {
        if (download != null && currentFormat == null) {
            downloadUtil.ensureDownloadedFormat(mediaMetadata)
        }
    }

    var showEditDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showChooseQueueDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showChoosePlaylistDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showSelectArtistDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showDetailsDialog by rememberSaveable {
        mutableStateOf(false)
    }

    // [nbx v36] 标签编辑器状态
    var editTags by remember {
        mutableStateOf(EditableTags())
    }
    var editInitialized by remember {
        mutableStateOf(false)
    }

    ListItem(
        title = song.song.title,
        subtitle = joinByBullet(
            song.artists.joinToString { it.name },
            makeTimeString(song.song.duration * 1000L)
        ),
        thumbnailContent = {
            val px = (ListThumbnailSize.value * density.density).roundToInt()
            AsyncImage(
                model = song.song.getThumbnailModel(px, px),
                contentDescription = null,
                modifier = Modifier
                    .size(ListThumbnailSize)
                    .clip(RoundedCornerShape(ThumbnailCornerRadius))
            )
        },
        trailingContent = {
            IconButton(
                onClick = {
                    val s = displaySong.song.toggleLike()
                    database.query {
                        update(s)
                    }
                    // [nbx v42] 收藏后收缩菜单，回到列表即可看到同步后的红心状态
                    onDismiss()
                }
            ) {
                Icon(
                    painter = painterResource(if (displaySong.song.liked) R.drawable.favorite else R.drawable.favorite_border),
                    tint = if (displaySong.song.liked) MaterialTheme.colorScheme.error else LocalContentColor.current,
                    contentDescription = null
                )
            }
        }
    )

    HorizontalDivider()

    GridMenu(
        contentPadding = PaddingValues(
            start = 8.dp,
            top = 8.dp,
            end = 8.dp,
            bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
        )
    ) {
        GridMenuItem(
            icon = Icons.Rounded.PlayArrow,
            title = R.string.play
        ) {
            playerConnection.playQueue(
                queue = ListQueue(
                    title = song.title,
                    items = listOf(song.toMediaMetadata())
                )
            )
            onDismiss()
        }
        GridMenuItem(
            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
            title = R.string.play_next
        ) {
            onDismiss()
            playerConnection.enqueueNext(song.toMediaItem())
        }
        GridMenuItem(
            icon = Icons.Rounded.Edit,
            title = R.string.edit
        ) {
            // [nbx v36] 打开多字段标签编辑器：先从本地文件读现有标签，读不到则用数据库信息兜底。
            coroutineScope.launch {
                val uri = downloadUtil.getLocalFileUri(song.song)
                val fromFile = uri?.let { runCatching { downloadUtil.readTags(it) }.getOrNull() }
                val base = fromFile?.takeIf { it.title.isNotBlank() } ?: EditableTags(
                    title = song.song.title,
                    artists = song.artists.joinToString(" / ") { it.name },
                    album = song.album?.title ?: song.song.albumName.orEmpty(),
                    year = song.song.year?.toString().orEmpty(),
                    trackNumber = song.song.trackNumber?.toString().orEmpty(),
                    discNumber = song.song.discNumber?.toString().orEmpty(),
                )
                editTags = base
                editInitialized = true
                showEditDialog = true
            }
        }
        GridMenuItem(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            title = R.string.add_to_queue
        ) {
            showChooseQueueDialog = true
        }
        GridMenuItem(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            title = R.string.add_to_playlist
        ) {
            showChoosePlaylistDialog = true
        }

        if (playlistSong != null) {
            GridMenuItem(
                icon = Icons.Rounded.PlaylistRemove,
                title = R.string.remove_from_playlist
            ) {
                database.transaction {
                    move(playlistSong.map.playlistId, playlistSong.map.position, Int.MAX_VALUE)
                    delete(playlistSong.map.copy(position = Int.MAX_VALUE))
                }

                onDismiss()
            }
        }

        if (com.dd3boh.outertune.source.SourceCapabilities.canDownload(song.song.source, song.song.isLocal))
            DownloadGridMenu(
                localDateTime = download,
                onDownload = {
                    downloadUtil.download(song.toMediaMetadata())
                },
                onRemoveDownload = {
                    if (song.song.localPath != null) {
                        downloadUtil.delete(song)
                    } else {
                        downloadUtil.delete(song.id)
                    }
                    // [nbx v41] 移除下载后立即关闭歌曲菜单，避免删除成功但弹层停留在原地
                    onDismiss()
                }
            )


        if (browseArtists.isNotEmpty()) {
            GridMenuItem(
                icon = R.drawable.artist,
                title = R.string.view_artist
            ) {
                if (browseArtists.size == 1) {
                    mediaMetadata.artistBrowseRoute(browseArtists[0])?.let(navController::navigate)
                    onDismiss()
                } else {
                    showSelectArtistDialog = true
                }
            }
        }
        if (albumRoute != null) {
            GridMenuItem(
                icon = Icons.Rounded.Album,
                title = R.string.view_album
            ) {
                onDismiss()
                navController.navigate(albumRoute)
            }
        }
        GridMenuItem(
            icon = Icons.Rounded.Info,
            title = R.string.details
        ) {
            showDetailsDialog = true
        }
        if (!song.song.isLocal) {
            if (song.song.inLibrary == null) {
                GridMenuItem(
                    icon = Icons.Rounded.LibraryAdd,
                    title = R.string.add_to_library
                ) {
                    database.query {
                        update(song.song.toggleLibrary())
                    }
                }
            } else {
                GridMenuItem(
                    icon = Icons.Rounded.LibraryAddCheck,
                    title = R.string.remove_from_library
                ) {
                    database.query {
                        update(song.song.toggleLibrary())
                    }
                }
            }
        }
        if (event != null) {
            GridMenuItem(
                icon = Icons.Rounded.Delete,
                title = R.string.remove_from_history
            ) {
                onDismiss()
                database.query {
                    delete(event)
                }
            }
        }

        if (fromFilter != null) {
            GridMenuItem(
                icon = Icons.Rounded.PlaylistRemove,
                title = "从列表删除"
            ) {
                onDismiss()
                database.query {
                    when (fromFilter) {
                        SongFilter.LIKED -> update(song.song.toggleLike())
                        SongFilter.DOWNLOADED ->
                            if (song.song.localPath != null) delete(song.song)
                            else downloadUtil.delete(song.id)
                        SongFilter.LIBRARY ->
                            if (song.song.isLocal) delete(song.song)
                            else update(song.song.toggleLibrary())
                        // [nbx v52] 最近播放由 event 表驱动：删除该歌曲的全部播放事件即可从列表移除，
                        // 不影响它在媒体库/收藏/下载中的状态。
                        SongFilter.RECENT -> deleteEventsBySongId(song.id)
                    }
                }
            }
        }

        // [nbx v35] 仅对「本地歌曲」显示「从存储中删除文件」。
        // 在线已下载歌曲由上方 DownloadGridMenu 的「移除下载」负责删除下载文件，
        // 两者同时出现会删同一个文件，功能重复；且 java.io.File.delete() 在分区存储下常删不掉本地文件。
        // 本地导入的歌曲(isLocal) canDownload=false，没有「移除下载」，保留此项即可。
        if (song.song.isLocal && song.song.localPath != null) {
            GridMenuItem(
                icon = Icons.Rounded.Delete,
                title = "从存储中删除文件"
            ) {
                onDismiss()
                val path = song.song.localPath!!
                val targetSong = song.song
                // 删除成功后删除数据库记录（不做路径黑名单：文件真删由系统保证）。
                fun finishDelete(fileDeleted: Boolean, message: String) {
                    coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        database.query { delete(targetSong) }
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            android.widget.Toast.makeText(
                                context, message, android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }

                // [nbx v62] 两条授权路径之①：MediaStore.createDeleteRequest 弹系统确认框，
                // 由系统真正删除公共目录文件（无需 MANAGE_EXTERNAL_STORAGE）；
                // 之②：已授予「所有文件访问」时直接 File.delete()。
                // 两条都不可用（低版本/查不到 Uri）时退回旧的直删逻辑。
                val uri = if (Build.VERSION.SDK_INT >= 30) downloadUtil.getMediaStoreUriForPath(path) else null
                when {
                    uri != null && !downloadUtil.hasAllFilesAccess() -> {
                        MediaDeleteBus.request(uri) { allowed ->
                            if (allowed) {
                                finishDelete(true, "已从存储中删除文件")
                            } else {
                                // 用户取消授权框：不删除文件，仅提示
                                android.widget.Toast.makeText(
                                    context, "已取消删除", android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }

                    downloadUtil.hasAllFilesAccess() -> {
                        val fileDeleted = downloadUtil.deleteLocalSongFile(path)
                        finishDelete(fileDeleted, if (fileDeleted) "已从存储中删除文件" else "已从列表移除，文件删除失败")
                    }

                    else -> {
                        val fileDeleted = downloadUtil.deleteLocalSongFile(path)
                        finishDelete(fileDeleted, if (fileDeleted) "已从存储中删除文件" else "已从列表移除，文件可能需重启后彻底删除")
                    }
                }
            }
        }
    }

    /**
     * ---------------------------
     * Dialogs
     * ---------------------------
     */

    if (showEditDialog && editInitialized) {
        EditTagsDialog(
            initialTags = editTags,
            onDismiss = {
                showEditDialog = false
                editInitialized = false
            },
            onSave = { newTags ->
                coroutineScope.launch {
                    val uri = downloadUtil.getLocalFileUri(song.song)
                    val success = if (uri != null) {
                        downloadUtil.applyTags(song.song, uri, newTags)
                    } else {
                        // 无本地文件（纯在线未下载）：只同步数据库字段
                        downloadUtil.applyTagsDbOnly(song.song, newTags)
                        true
                    }
                    // [nbx v47] 修复崩溃：coroutineScope 基于 IO，Toast 必须切回主线程
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        android.widget.Toast.makeText(
                            context,
                            if (success) "标签已写入" else "标签写入失败（文件不可写）",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                showEditDialog = false
                editInitialized = false
            }
        )
    }

    if (showChooseQueueDialog) {
        AddToQueueDialog(
            onAdd = { queueName ->
                val q = queueBoard.addQueue(
                    queueName, listOf(song.toMediaMetadata()),
                    forceInsert = true, delta = false
                )
                q?.let {
                    queueBoard.setCurrQueue(it)
                }
            },
            onDismiss = {
                showChooseQueueDialog = false
            }
        )
    }

    if (showChoosePlaylistDialog) {
        AddToPlaylistDialog(
            navController = navController,
            songIds = listOf(song.id),
            onPreAdd = { listOf(song.id) },
            onDismiss = { showChoosePlaylistDialog = false }
        )
    }

    if (showSelectArtistDialog) {
        ArtistDialog(
            navController = navController,
            mediaMetadata = mediaMetadata,
            onDismiss = {
                showSelectArtistDialog = false
                onDismiss()
            }
        )
    }

    if (showDetailsDialog) {
        DetailsDialog(
            mediaMetadata = song.toMediaMetadata(),
            currentFormat = currentFormat,
            currentPlayCount = song.playCount?.fastSumBy { it.count } ?: 0,
            clipboardManager = clipboardManager,
            setVisibility = { showDetailsDialog = it }
        )
    }
}
