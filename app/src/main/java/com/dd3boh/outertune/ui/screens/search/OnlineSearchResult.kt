package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.ThumbnailCornerRadius
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.viewmodels.SearchTab
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.NavigationTitle
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.items.ItemThumbnail
import com.dd3boh.outertune.ui.component.items.ListItem
import com.dd3boh.outertune.ui.component.shimmer.ListItemPlaceHolder
import com.dd3boh.outertune.ui.component.shimmer.ShimmerHost
import com.dd3boh.outertune.utils.joinByBullet
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.LxSourceState
import com.dd3boh.outertune.viewmodels.OnlineSearchViewModel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

@Composable
fun OnlineSearchResult(
    navController: NavController,
    viewModel: OnlineSearchViewModel = hiltViewModel(),
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val states by viewModel.states.collectAsState()
    val activeMetadata by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val snackbarHostState = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()

    val sources = viewModel.tabs
    val pagerState = rememberPagerState(pageCount = { sources.size })
    val tabListState = rememberLazyListState()

    // 左右滑动切换音源时，让当前音源标签自动滚动到可见区域（居中显示），
    // 避免音源多了之后当前标签被挤出屏幕
    LaunchedEffect(pagerState.currentPage, sources.size) {
        val target = pagerState.currentPage.coerceIn(0, sources.lastIndex)
        // scrollOffset 用负偏移让目标标签尽量居中（LazyRow 的 contentPadding 已含水平 16dp）
        val viewport = tabListState.layoutInfo.viewportSize.width
        tabListState.animateScrollToItem(index = target, scrollOffset = -viewport / 2 + 60)
    }

    Column(Modifier.fillMaxSize()) {
        // 顶部留白与旧版一致（状态栏 + 搜索框高度），让音源标签保持在搜索框下方
        LazyRow(
            state = tabListState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top)
            ),
        ) {
            itemsIndexedSources(sources = sources, selectedPage = pagerState.currentPage) { index, source ->
                FilterChip(
                    selected = pagerState.currentPage == index,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    label = { Text(source.displayName) },
                    trailingIcon = {
                        if (states[source]?.isLoading == true) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    },
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
        ) { page ->
            val source = sources[page]
            val state = states[source] ?: LxSourceState()
            LaunchedEffect(page) { viewModel.ensureLoaded(source) }

            OnlineSourcePage(
                source = source,
                state = state,
                activeMetadata = activeMetadata,
                isPlaying = isPlaying,
                swipeEnabled = swipeEnabled,
                snackbarHostState = snackbarHostState,
                onRetry = { viewModel.retry(source) },
                onPlay = { item ->
                    scope.launch {
                        val playbackItems = viewModel.preparePlaybackQueue(source, item.id)
                        playerConnection.playQueue(
                            ListQueue(
                                // [nbx v56] 固定队列名：避免每次搜索词不同都新建一个队列，堆积在播放队列里
                                title = "在线搜索",
                                items = playbackItems,
                                startIndex = playbackItems.indexOfFirst { it.id == item.id },
                            ),
                            replace = true,
                        )
                    }
                },
                onTogglePlayPause = { playerConnection.player.togglePlayPause() },
                onSearchSong = { keyword ->
                    val encoded = java.net.URLEncoder.encode(keyword, "UTF-8")
                    val srcParam = source.lxSource?.sourceId.orEmpty()
                    navController.navigate("search/$encoded?source=$srcParam")
                },
            )
        }
    }
    Box(Modifier.fillMaxSize()) {
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                .align(Alignment.BottomCenter),
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedSources(
    sources: List<SearchTab>,
    selectedPage: Int,
    content: @Composable (Int, SearchTab) -> Unit,
) {
    items(sources.size, key = { sources[it].key }) { index ->
        content(index, sources[index])
    }
}

@Composable
private fun OnlineSourcePage(
    source: SearchTab,
    state: LxSourceState,
    activeMetadata: MediaMetadata?,
    isPlaying: Boolean,
    swipeEnabled: Boolean,
    snackbarHostState: androidx.compose.material3.SnackbarHostState,
    onRetry: () -> Unit,
    onPlay: (MediaMetadata) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSearchSong: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val downloadUtil = LocalDownloadUtil.current
    // 待选择下载音质的歌曲；null 表示没有弹窗
    var pendingDownloadItem by remember { mutableStateOf<MediaMetadata?>(null) }
    // 长按歌曲弹出操作菜单；null 表示没有弹窗
    var longClickItem by remember { mutableStateOf<MediaMetadata?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            // 顶部留白已由音源标签行承担，列表只保留底部/横向留白
            contentPadding = LocalPlayerAwareWindowInsets.current
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .asPaddingValues(),
        ) {
            if (state.isLoading && state.items.isEmpty()) {
                item {
                    ShimmerHost { repeat(8) { ListItemPlaceHolder() } }
                }
            }

            if (state.items.isNotEmpty()) {
                item(key = "online_header") {
                    NavigationTitle(title = "${source.displayName}歌曲")
                }
            }

            items(state.items, key = { it.id }) { item ->
                val downloadTime by downloadUtil.getDownload(item.id).collectAsState(initial = null)
                // 在线搜索列表关闭行内横滑（加入队列），让横向手势交给父级 HorizontalPager，
                // 这样在列表区域左右滑动即可切换音源；加入队列仍可通过其它入口使用。
                SwipeToQueueBox(
                    item = item.toMediaItem(),
                    swipeEnabled = false,
                    snackbarHostState = snackbarHostState,
                ) {
                    ListItem(
                        title = item.title,
                        subtitle = joinByBullet(
                            item.artists.joinToString { it.name },
                            item.duration.takeIf { it >= 0 }?.let { makeTimeString(it * 1000L) },
                        ),
                        thumbnailContent = {
                            ItemThumbnail(
                                thumbnailUrl = item.thumbnailUrl,
                                isActive = activeMetadata?.id == item.id,
                                isPlaying = isPlaying,
                                shape = RoundedCornerShape(ThumbnailCornerRadius),
                                modifier = Modifier.size(ListThumbnailSize),
                            )
                        },
                        trailingContent = {
                            IconButton(
                                onClick = { pendingDownloadItem = item },
                            ) {
                                // [nbx v42] 已下载的图标用实心亮色圆底 + 反色图标，避免浅色主题下与背景混在一起看不清
                                if (downloadTime != null) {
                                    Icon(
                                        imageVector = Icons.Rounded.FileDownload,
                                        contentDescription = "已下载·更换音质",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                            .padding(5.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.FileDownload,
                                        contentDescription = "下载",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        isActive = activeMetadata?.id == item.id,
                        modifier = Modifier.combinedClickable(
                            onClick = {
                                if (activeMetadata?.id == item.id) {
                                    onTogglePlayPause()
                                } else {
                                    onPlay(item)
                                }
                            },
                            onLongClick = { longClickItem = item },
                        ),
                    )
                }
            }

            if (!state.isLoading && state.items.isEmpty()) {
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyPlaceholder(
                            icon = Icons.Rounded.Search,
                            text = state.error ?: "没有搜索到歌曲",
                        )
                        if (state.error != null) {
                            TextButton(onClick = onRetry) { Text("重试") }
                        }
                    }
                }
            }
        }
        LazyColumnScrollbar(state = listState)

        val target = pendingDownloadItem
        if (target != null) {
            DownloadQualityPickerDialog(
                item = target,
                downloadUtil = downloadUtil,
                onDismiss = { pendingDownloadItem = null },
                onConfirm = { quality ->
                    downloadUtil.download(target, quality)
                    pendingDownloadItem = null
                },
                onDelete = {
                    downloadUtil.delete(target.id)
                    pendingDownloadItem = null
                },
            )
        }

        val longTarget = longClickItem
        if (longTarget != null) {
            AlertDialog(
                onDismissRequest = { longClickItem = null },
                title = { Text(text = longTarget.title) },
                text = {
                    Text(
                        text = joinByBullet(
                            longTarget.artists.joinToString { it.name },
                            source.displayName,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            // 用「歌名」重新搜索，便于在当前音源下不了时快速换其它音源/版本
                            onSearchSong(longTarget.title)
                            longClickItem = null
                        },
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                        Spacer(Modifier.size(8.dp))
                        Text("搜索当前歌曲")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { longClickItem = null }) {
                        Text("取消")
                    }
                },
            )
        }
    }
}

/**
 * 下载音质选择弹窗。
 * 候选音质由当前音源脚本声明（换源自动同步），没有的档位不列出。
 * 大小优先用搜索元数据；缺失时联网解析该音质地址读取真实 Content-Length（异步，失败显示“未知”）。
 * 已下载的档位在行尾标记，切换其它音质会覆盖旧文件。
 */
@Composable
private fun DownloadQualityPickerDialog(
    item: MediaMetadata,
    downloadUtil: DownloadUtil,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val options = remember(item.id) {
        LxSourceRuntime.describeDownloadQualities(item)
    }

    // 已下载状态与当初使用的音质
    val downloadTime by downloadUtil.getDownload(item.id).collectAsState(initial = null)
    val qualityMap by downloadUtil.downloadedQualitiesFlow.collectAsState(emptyMap())
    val downloadedQuality = qualityMap[item.id]
    val isDownloaded = downloadTime != null

    // 各档位探测到的大小；元数据里已有大小的先填入，其余异步探测
    val probedSizes = remember(item.id) {
        mutableStateMapOf<String, Long?>().apply {
            options.forEach { put(it.quality, it.sizeBytes) }
        }
    }
    val probing = remember { mutableStateOf(false) }

    LaunchedEffect(item.id) {
        val needProbe = options.filter { (probedSizes[it.quality] ?: 0L) <= 0L }
        if (needProbe.isNotEmpty()) {
            probing.value = true
            val jobs = needProbe.map { option ->
                launch {
                    val size = LxSourceRuntime.probeQualitySize(item, option.quality)
                    if (size != null && size > 0) probedSizes[option.quality] = size
                }
            }
            jobs.joinAll()
            probing.value = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择下载音质") },
        text = {
            Column {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (probing.value && probedSizes.values.all { (it ?: 0L) <= 0L }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("正在获取文件大小…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (options.isEmpty()) {
                    Text(
                        text = "当前音源未声明可用音质，仍按默认设置下载。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    options.forEach { option ->
                        val alreadyThis = isDownloaded && option.quality.equals(downloadedQuality, ignoreCase = true)
                        TextButton(onClick = { onConfirm(option.quality) }) {
                            Text(
                                text = buildString {
                                    append(qualityDisplayName(option.quality))
                                    append("  ·  ")
                                    append(qualityFormatName(option.quality))
                                    append("  ·  ")
                                    append(formatQualitySize(probedSizes[option.quality]))
                                    if (alreadyThis) append("   ✓已下载")
                                },
                                modifier = Modifier.fillMaxWidth(),
                                color = if (alreadyThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                if (isDownloaded) {
                    Text(
                        text = "提示：选择其它音质会覆盖当前已下载文件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        dismissButton = if (isDownloaded) {
            { TextButton(onClick = onDelete) { Text("删除已下载", color = MaterialTheme.colorScheme.error) } }
        } else null,
    )
}

private fun qualityDisplayName(quality: String): String = when (quality.lowercase()) {
    "128k" -> "标准 128K"
    "320k" -> "高品质 320K"
    "flac" -> "无损 FLAC"
    "flac24bit" -> "Hi-Res 24bit"
    else -> quality
}

private fun qualityFormatName(quality: String): String =
    if (quality.contains("flac", ignoreCase = true)) "FLAC" else "MP3"

private fun formatQualitySize(sizeBytes: Long?): String {
    if (sizeBytes == null || sizeBytes <= 0) return "大小未知"
    val mb = sizeBytes / (1024f * 1024f)
    return if (mb >= 1f) String.format("%.1f MB", mb) else String.format("%.0f KB", sizeBytes / 1024f)
}
