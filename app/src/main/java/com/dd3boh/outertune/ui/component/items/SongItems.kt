/*
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */
package com.dd3boh.outertune.ui.component.items

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.GridThumbnailHeight
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.DirectoryTree
import com.dd3boh.outertune.ui.component.PlayingIndicatorBox
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.menu.FolderMenu
import com.dd3boh.outertune.ui.menu.MenuState
import com.dd3boh.outertune.ui.menu.SongMenu
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.makeTimeString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongListItem(
    song: Song,
    albumIndex: Int? = null,
    playlistSong: PlaylistSong? = null,
    playlist: Playlist? = null,
    navController: NavController,
    snackbarHostState: SnackbarHostState? = null,

    isActive: Boolean,
    isPlaying: Boolean,
    inSelectMode: Boolean?,
    isSelected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    swipeEnabled: Boolean,

    showMenu: Boolean = true,
    filter: com.dd3boh.outertune.constants.SongFilter? = null,
    showLikedIcon: Boolean = true,
    showInLibraryIcon: Boolean = true,
    showDownloadIcon: Boolean = true,
    /** [nbx v42] 副标题尾部显示比特率（仅本地歌曲列表开启） */
    showBitrate: Boolean = false,
    /** [nbx v53] 副标题显示在线歌曲的音源（最近播放页开启） */
    showSource: Boolean = false,

    thumbnailSize: Int,
    onPlay: () -> Unit,
    /** 主页面翻页容器：开启后左滑交给父容器原生跟手翻页（右滑仍是加入队列） */
    pagerSwipe: Boolean = false,
    dragHandleModifier: Modifier? = null,
    modifier: Modifier = Modifier,
) {
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current
    val playerConnection = LocalPlayerConnection.current ?: return

    val listItem: @Composable () -> Unit = {
        // [nbx v42] 副标题尾部追加比特率（开关 + 仅本地歌曲生效）
        val bitrateText: String? = if (showBitrate && song.song.isLocal) {
            val format by LocalDatabase.current.format(song.id).collectAsState(initial = null)
            format?.bitrate?.takeIf { it > 0 }?.let { "${it / 1000} Kbps" }
        } else null
        // [nbx v53] 最近播放页：在线歌曲副标题追加音源中文名，本地歌曲不显示
        val sourceText: String? = if (showSource && !song.song.isLocal) {
            val src = song.song.source
            when {
                com.dd3boh.outertune.source.SourceCapabilities.isConcept(src) -> "酷狗概念版"
                src == "kg" -> "酷狗音乐"
                src == "wy" -> "网易云音乐"
                src == "tx" -> "QQ 音乐"
                src == "kw" -> "酷我音乐"
                src == "qs" -> "汽水音乐"
                !src.isNullOrBlank() -> src
                else -> null
            }
        } else null
        ListItem(
            title = song.song.title,
            subtitle = joinByBullet(
                (if (BuildConfig.DEBUG) song.song.id else ""),
                song.artists.joinToString { it.name },
                makeTimeString(song.song.duration * 1000L),
                bitrateText,
                sourceText
            ),
            badges = {
                // [nbx v44] 下载页为在线下载行（isLocal=0），其 liked 与媒体库本地行不同步，
                // 这里按同名已收藏记录补充显示红心，使四页收藏标志一致
                val database = LocalDatabase.current
                val likedByTitle by remember(database, song.song.title, song.song.isLocal) {
                    if (song.song.isLocal) flowOf(false)
                    else database.isTitleLiked(song.song.title)
                }.collectAsState(initial = false)
                if (showLikedIcon && (song.song.liked || (!song.song.isLocal && likedByTitle))) {
                    Icon.Favorite()
                }
                if (showInLibraryIcon && song.song.isLocal) {
                    Icon.FolderCopy()
                } else if (showInLibraryIcon && song.song.inLibrary != null) {
                    Icon.Library()
                }
                if (showDownloadIcon && !song.song.isLocal) {
                    val download by LocalDownloadUtil.current.getDownload(song.id).collectAsState(initial = null)
                    Icon.Download(download)
                }
            },
            thumbnailContent = {
                ItemThumbnail(
                    thumbnailUrl = song.song.thumbnailUrl ?: song.song.localPath,
                    preferredSize = thumbnailSize,
                    albumIndex = albumIndex,
                    isActive = isActive,
                    isPlaying = isPlaying,
                    shape = RoundedCornerShape(ThumbnailCornerRadius),
                    modifier = Modifier.size(ListThumbnailSize)
                )
            },
            trailingContent = {
                if (inSelectMode == true) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = onSelectedChange
                    )
                } else {
                    IconButton(
                        onClick = {
                            if (showMenu) {
                                menuState.show {
                                    SongMenu(
                                        originalSong = song,
                                        playlistSong = playlistSong,
                                        playlist = playlist,
                                        navController = navController,
                                        onDismiss = menuState::dismiss,
                                        fromFilter = filter,
                                    )
                                }
                            }

                            haptic.performHapticFeedback(HapticFeedbackType.Companion.ContextClick)
                        }
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = null
                        )
                    }
                }

                if (dragHandleModifier != null) {
                    IconButton(
                        onClick = { },
                        modifier = dragHandleModifier
                    ) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = null
                        )
                    }
                }
            },
            isSelected = inSelectMode == true && isSelected,
            isActive = isActive,
            modifier = modifier.combinedClickable(
                onClick = {
                    if (inSelectMode == true) {
                        onSelectedChange(!isSelected)
                    } else if (isActive && playerConnection.player.currentMediaItem != null &&
                        playerConnection.player.playbackState != androidx.media3.common.Player.STATE_IDLE
                    ) {
                        // 只有播放器确实装载了媒体项时，点击当前高亮歌曲才是"播放/暂停"。
                        // App 刚启动时队列虽恢复了高亮状态，但播放器可能还是 IDLE（未装载媒体），
                        // 此时 togglePlayPause 只会翻转 playWhenReady 却不发声，改为重新入队播放。
                        playerConnection.player.togglePlayPause()
                    } else {
                        onPlay()
                    }
                },
                onLongClick = {
                    if (inSelectMode == null) {
                        menuState.show {
                            SongMenu(
                                originalSong = song,
                                navController = navController,
                                onDismiss = menuState::dismiss
                            )
                        }
                    } else if (!inSelectMode) {
                        haptic.performHapticFeedback(HapticFeedbackType.Companion.LongPress)
                        onSelectedChange(true)
                    }
                }
            )
        )
    }

    SwipeToQueueBox(
        item = song.toMediaItem(),
        content = { listItem() },
        snackbarHostState = snackbarHostState,
        swipeEnabled = swipeEnabled,
        pagerSwipe = pagerSwipe,
    )
}

@Composable
fun SongFolderItem(
    folderTitle: String,
    modifier: Modifier = Modifier,
) = ListItem(
    title = folderTitle, thumbnailContent = {
        Icon(
            Icons.Rounded.Folder,
            contentDescription = null,
            modifier = modifier.size(48.dp)
        )
    },
    modifier = modifier
)

@Composable
fun SongFolderItem(
    folderTitle: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
) = ListItem(
    title = folderTitle,
    subtitle = subtitle,
    thumbnailContent = {
        Icon(
            Icons.Rounded.Folder,
            contentDescription = null,
            modifier = modifier.size(48.dp)
        )
    },
    modifier = modifier
)

@Composable
fun SongFolderItem(
    folder: DirectoryTree,
    modifier: Modifier = Modifier,
    folderTitle: String? = null,
    menuState: MenuState,
    navController: NavController,
    subtitle: String?,
) {
    val coroutineScope = rememberCoroutineScope()
    val database = LocalDatabase.current
    var subDirSongCount by remember {
        mutableIntStateOf(0)
    }
    LaunchedEffect(Unit) {
        if (subtitle == null) {
            CoroutineScope(Dispatchers.IO).launch {
                database.localSongCountInPath(folder.getFullSquashedDir()).first()
                subDirSongCount = database.localSongCountInPath(folder.getFullSquashedDir()).first()
            }
        }
    }

    ListItem(
        title = folderTitle ?: folder.currentDir,
        subtitle = subtitle ?: pluralStringResource(R.plurals.n_song, subDirSongCount, subDirSongCount),
        thumbnailContent = {
            Icon(
                Icons.Rounded.Folder,
                contentDescription = null,
                modifier = modifier.size(48.dp)
            )
        },
        trailingContent = {
            val haptic = LocalHapticFeedback.current
            IconButton(
                onClick = {
                    menuState.show {
                        FolderMenu(
                            folder = folder,
                            coroutineScope = coroutineScope,
                            navController = navController,
                            onDismiss = menuState::dismiss
                        )
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.Companion.ContextClick)
                }
            ) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = null
                )
            }
        },
        modifier = modifier
    )
}
