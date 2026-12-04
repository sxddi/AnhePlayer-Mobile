package com.dd3boh.outertune.ui.screens.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.LocalScanState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SongFilter
import com.dd3boh.outertune.constants.SongFilterKey
import com.dd3boh.outertune.constants.SongSortDescendingKey
import com.dd3boh.outertune.constants.ShowBitrateKey
import com.dd3boh.outertune.constants.PullToScanLibraryKey
import com.dd3boh.outertune.constants.SongSortType
import com.dd3boh.outertune.constants.SongSortTypeKey
import com.dd3boh.outertune.constants.SwipeToQueueHomeKey
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.ChipsRow
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.FloatingFooter
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SelectHeader
import com.dd3boh.outertune.ui.component.SortHeader
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.menu.ActionDropdown
import com.dd3boh.outertune.ui.menu.DropdownItem
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.SongsPagerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val songsPages = listOf(
    SongFilter.LIKED,
    SongFilter.LIBRARY,
    SongFilter.DOWNLOADED,
    SongFilter.RECENT,
)

/**
 * 歌曲页：喜欢 / 媒体库 / 已下载 / 最近播放 四个分类支持左右滑屏切换。
 *
 * 顶部胶囊按钮与页面双向联动：点按钮平滑滚动，滑动页面时按钮跟随高亮。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SongsPagerScreen(
    navController: NavController,
    viewModel: SongsPagerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val snackbarHostState = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()

    val (sortType, onSortTypeChange) = rememberEnumPreference(SongSortTypeKey, SongSortType.CREATE_DATE)
    val (sortDescending, onSortDescendingChange) = rememberPreference(SongSortDescendingKey, true)
    val swipeEnabledGlobal by rememberPreference(SwipeToQueueKey, true)
    // [nbx v46] 外观页开关仅控制四主页右滑加队列，与全局开关取交集
    val swipeToQueueHome by rememberPreference(SwipeToQueueHomeKey, true)
    val swipeEnabled = swipeEnabledGlobal && swipeToQueueHome
    val showBitrate by rememberPreference(ShowBitrateKey, false)
    // [nbx v53] 媒体库页下拉保持 3 秒扫描开关
    val pullToScanEnabled by rememberPreference(PullToScanLibraryKey, true)
    var filter by rememberEnumPreference(SongFilterKey, SongFilter.LIBRARY)

    val likedSongs by viewModel.likedSongs.collectAsState()
    val librarySongs by viewModel.librarySongs.collectAsState()
    val downloadedSongs by viewModel.downloadedSongs.collectAsState()
    val recentSongs by viewModel.recentSongs.collectAsState()

    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    // 媒体库页下拉手动扫描状态（Nbx 自用版：打开 App 不再自动扫描）
    val isScanning by LocalScanState.scanning.collectAsState()

    val pageCount = songsPages.size
    // 循环滑动：虚拟页数放大很多倍，初始定位到中间段，左右都能一直滑（取模映射回真实分类）。
    val virtualPageCount = pageCount * 1000
    val initialRealPage = songsPages.indexOf(filter).takeIf { it >= 0 } ?: 1
    val initialVirtualPage = (virtualPageCount / 2 / pageCount) * pageCount + initialRealPage
    val pagerState = rememberPagerState(initialPage = initialVirtualPage) { virtualPageCount }
    // 真实分类索引
    val currentRealPage = pagerState.currentPage % pageCount

    // 定位按钮：跨页定位待处理标记 + 正在播放歌曲所在的分类页
    // 原先只用"当前页能否找到"判断，播放在线/下载歌曲时本地当前页找不到，按钮就消失了。
    var pendingLocateSongId by remember { mutableStateOf<String?>(null) }
    val playingSongId = mediaMetadata?.id
    val playingPageIndex = when {
        playingSongId == null -> -1
        likedSongs?.any { it.id == playingSongId } == true -> 0
        librarySongs?.any { it.id == playingSongId } == true -> 1
        downloadedSongs?.any { it.id == playingSongId } == true -> 2
        recentSongs?.any { it.id == playingSongId } == true -> 3
        else -> -1
    }

    // 滑动结束后同步保存分类，下次进入仍停留在该页
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            val real = page % pageCount
            if (filter != songsPages[real]) filter = songsPages[real]
        }
    }

    // 多选只在当前页生效
    var inSelectMode by rememberSaveable { mutableStateOf(false) }
    val selection = rememberSaveable(
        saver = listSaver<MutableList<String>, String>(
            save = { it.toList() },
            restore = { it.toMutableStateList() },
        )
    ) { mutableStateListOf() }
    val onExitSelectionMode = {
        inSelectMode = false
        selection.clear()
    }
    if (inSelectMode) {
        BackHandler(onBack = onExitSelectionMode)
    }
    LaunchedEffect(pagerState.currentPage) {
        if (inSelectMode) onExitSelectionMode()
    }

    val currentSongs: List<Song>? = when (songsPages[currentRealPage]) {
        SongFilter.LIKED -> likedSongs
        SongFilter.LIBRARY -> librarySongs
        SongFilter.DOWNLOADED -> downloadedSongs
        SongFilter.RECENT -> recentSongs
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top)
            )
    ) {
        Box(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
            ChipsRow(
                chips = listOf(
                    SongFilter.LIKED to stringResource(R.string.filter_liked),
                    SongFilter.LIBRARY to stringResource(R.string.filter_library),
                    SongFilter.DOWNLOADED to stringResource(R.string.filter_downloaded),
                    SongFilter.RECENT to stringResource(R.string.filter_recently_played),
                ),
                currentValue = songsPages[currentRealPage],
                onValueUpdate = { target ->
                    val index = songsPages.indexOf(target)
                    if (index >= 0) {
                        // 移到离当前最近的、realIndex==index 的虚拟页，保证点标签走最短路径
                        val current = pagerState.currentPage
                        val currentReal = current % pageCount
                        var diff = index - currentReal
                        if (diff > pageCount / 2) diff -= pageCount
                        if (diff < -pageCount / 2) diff += pageCount
                        scope.launch { pagerState.animateScrollToPage(current + diff) }
                    }
                },
            )
        }

        // [nbx v33] 移除 systemGestureExclusion：此前把 Pager 中部整条排除出系统手势区，
        // 导致主页边缘左滑（系统「返回」手势）失效、无法退回桌面。
        // 现恢复系统返回手势：主页是 root 页，边缘左滑即可返回系统桌面；
        // 四分类切换仍可通过顶部标签点击、或在屏幕中部左右滑动实现。
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 0,
            key = { (it % pageCount).toString() },
        ) { page ->
            val pageFilter = songsPages[page % pageCount]
            val songs = when (pageFilter) {
                SongFilter.LIKED -> likedSongs
                SongFilter.LIBRARY -> librarySongs
                SongFilter.DOWNLOADED -> downloadedSongs
                SongFilter.RECENT -> recentSongs
            }
            val lazyListState = rememberLazyListState()

            // [nbx v53] 媒体库页下拉保持 3 秒才触发扫描；其它页不启用下拉扫描
            val enablePull = pageFilter == SongFilter.LIBRARY && pullToScanEnabled
            val pullState = rememberPullToRefreshState()
            var pullAtThreshold by remember { mutableStateOf(false) }
            var holdSeconds by remember { mutableIntStateOf(0) }
            var pullArmed by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                snapshotFlow { pullState.distanceFraction >= 1f }
                    .collect { pullAtThreshold = it }
            }
            LaunchedEffect(pullAtThreshold) {
                // 松手回落后重新武装，允许下一次下拉
                if (!pullAtThreshold) pullArmed = true
            }
            LaunchedEffect(pullAtThreshold, enablePull, isScanning, pullArmed) {
                if (!enablePull || isScanning || !pullAtThreshold || !pullArmed) {
                    holdSeconds = 0
                    return@LaunchedEffect
                }
                // [nbx v62] 下拉触发时间改为 1 秒（500ms × 2 步进），超出 1 秒才触发扫描
                for (left in 2 downTo 1) {
                    holdSeconds = left
                    delay(500)
                }
                if (pullAtThreshold && !isScanning && pullArmed && enablePull) {
                    pullArmed = false
                    LocalScanState.requests.tryEmit(Unit)
                }
                holdSeconds = 0
            }

            // 跨页定位：从别的分类切过来后，自动滚动到正在播放的歌（+1 因为有 header item）
            LaunchedEffect(pendingLocateSongId, page) {
                val target = pendingLocateSongId
                if (target != null && page % pageCount == playingPageIndex) {
                    val idx = songs?.indexOfFirst { it.id == target } ?: -1
                    if (idx >= 0) {
                        runCatching { lazyListState.animateScrollToItem(idx + 1) }
                        pendingLocateSongId = null
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                ScrollToTopManager(navController, lazyListState)
                // [nbx v53] 仅媒体库页启用下拉；下拉到位后需保持 3 秒才触发扫描
                val listContent: @Composable () -> Unit = {
                LazyColumn(
                    state = lazyListState,
                    contentPadding = LocalPlayerAwareWindowInsets.current
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        .asPaddingValues(),
                    modifier = Modifier.padding(bottom = if (inSelectMode) 64.dp else 0.dp),
                ) {
                    item(key = "header_${pageFilter.name}") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            SortHeader(
                                sortType = sortType,
                                sortDescending = sortDescending,
                                onSortTypeChange = onSortTypeChange,
                                onSortDescendingChange = onSortDescendingChange,
                                sortTypeText = { type ->
                                    when (type) {
                                        SongSortType.CREATE_DATE ->
                                            if (pageFilter == SongFilter.LIKED) R.string.sort_by_like_date
                                            else R.string.sort_by_create_date

                                        SongSortType.MODIFIED_DATE -> R.string.sort_by_date_modified
                                        SongSortType.RELEASE_DATE -> R.string.sort_by_date_released
                                        SongSortType.NAME -> R.string.sort_by_name
                                        SongSortType.ARTIST -> R.string.sort_by_artist
                                        SongSortType.PLAY_COUNT -> R.string.sort_by_play_count
                                    }
                                },
                            )
                            Spacer(Modifier.weight(1f))
                            songs?.let { list ->
                                Text(
                                    text = pluralStringResource(R.plurals.n_song, list.size, list.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                                Spacer(Modifier.width(4.dp))
                                ActionDropdown(
                                    actions = listOf(
                                        DropdownItem(
                                            title = stringResource(R.string.queue_all_songs),
                                            leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                                            action = {
                                                playerConnection.playQueue(
                                                    ListQueue(
                                                        title = context.getString(R.string.queue_all_songs),
                                                        items = list.map { it.toMediaMetadata() },
                                                        startShuffled = false,
                                                    )
                                                )
                                            },
                                        ),
                                        DropdownItem(
                                            title = stringResource(R.string.shuffle),
                                            leadingIcon = { Icon(Icons.Rounded.Shuffle, null) },
                                            action = {
                                                playerConnection.playQueue(
                                                    ListQueue(
                                                        title = context.getString(R.string.queue_all_songs),
                                                        items = list.map { it.toMediaMetadata() },
                                                        startShuffled = true,
                                                    )
                                                )
                                            },
                                        ),
                                    ),
                                )
                            }
                        }
                    }

                    if (songs.isNullOrEmpty()) {
                        item {
                            EmptyPlaceholder(
                                icon = Icons.Rounded.MusicNote,
                                text = when (pageFilter) {
                                    SongFilter.LIKED -> "还没有喜欢的歌曲"
                                    SongFilter.DOWNLOADED -> "还没有下载的歌曲"
                                    SongFilter.RECENT -> "还没有播放记录"
                                    else -> stringResource(R.string.library_song_empty)
                                },
                            )
                        }
                    } else {
                        val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
                        itemsIndexed(
                            items = songs,
                            key = { _, item -> item.id },
                        ) { index, song ->
                            SongListItem(
                                song = song,
                                navController = navController,
                                snackbarHostState = snackbarHostState,
                                filter = pageFilter,
                                isActive = song.song.id == mediaMetadata?.id,
                                isPlaying = isPlaying,
                                inSelectMode = inSelectMode,
                                isSelected = selection.contains(song.id),
                                onSelectedChange = {
                                    inSelectMode = true
                                    if (it) selection.add(song.id) else selection.remove(song.id)
                                },
                                swipeEnabled = swipeEnabled,
                                showBitrate = showBitrate,
                                // [nbx v53] 最近播放页：在线歌曲副标题追加音源
                                showSource = pageFilter == SongFilter.RECENT,
                                thumbnailSize = thumbnailSize,
                                onPlay = {
                                    playerConnection.playQueue(
                                        ListQueue(
                                            title = context.getString(R.string.queue_all_songs),
                                            items = songs.map { it.toMediaMetadata() },
                                            startIndex = index,
                                        )
                                    )
                                },
                                // 左滑交给父容器原生跟手翻页；右滑仍是加入队列
                                pagerSwipe = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(),
                            )
                        }
                    }
                }
                } // listContent lambda
                if (enablePull) {
                    PullToRefreshBox(
                        state = pullState,
                        isRefreshing = isScanning,
                        onRefresh = {
                            // [nbx v53] 由上面的 3 秒倒计时触发扫描；快速下拉松手不触发
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        listContent()
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        listContent()
                    }
                }
                LazyColumnScrollbar(state = lazyListState)

                // [nbx v53] 下拉保持倒计时提示：距到位后还需保持的秒数
                if (holdSeconds > 0 && enablePull) {
                    androidx.compose.material3.Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                        shadowElevation = 4.dp,
                    ) {
                        Text(
                            // [nbx v62] holdSeconds 2/1 对应剩余 1.0/0.5 秒
                            text = stringResource(R.string.pull_to_scan_hint, "%.1f".format(holdSeconds * 0.5f)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }

                // "扫描中"文字提示：屏幕顶部居中显示，松开即开始扫描时可见
                if (isScanning && pageFilter == SongFilter.LIBRARY) {
                    androidx.compose.material3.Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                        shadowElevation = 4.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(end = 8.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = "扫描中...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                // 定位到当前播放歌曲的悬浮小按钮：任意分类页都显示（只要四个分类里有这首歌）
                if (!inSelectMode && playingPageIndex >= 0) {
                    SmallFloatingActionButton(
                        onClick = {
                            scope.launch {
                                val target = mediaMetadata?.id ?: return@launch
                                if (currentRealPage == playingPageIndex) {
                                    // 就在当前页，直接滚动定位（+1 跳过 header）
                                    val idx = songs?.indexOfFirst { it.id == target } ?: -1
                                    if (idx >= 0) runCatching { lazyListState.animateScrollToItem(idx + 1) }
                                } else {
                                    // 不在当前页：先记住目标，切过去后由该页的 LaunchedEffect 完成滚动
                                    pendingLocateSongId = target
                                    // 计算离当前最近的、realIndex==playingPageIndex 的虚拟页
                                    val current = pagerState.currentPage
                                    var diff = playingPageIndex - current % pageCount
                                    if (diff > pageCount / 2) diff -= pageCount
                                    if (diff < -pageCount / 2) diff += pageCount
                                    pagerState.animateScrollToPage(current + diff)
                                }
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(
                                bottom = LocalPlayerAwareWindowInsets.current
                                    .only(WindowInsetsSides.Bottom)
                                    .asPaddingValues()
                                    .calculateBottomPadding() + 16.dp,
                                end = 16.dp,
                            ),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Icon(
                            Icons.Rounded.MyLocation,
                            contentDescription = "定位到正在播放的歌曲",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        FloatingFooter(visible = inSelectMode && currentSongs != null) {
            val s = currentSongs.orEmpty()
            SelectHeader(
                navController = navController,
                selectedItems = selection.mapNotNull { id -> s.find { it.id == id } }
                    .map { it.toMediaMetadata() },
                totalItemCount = s.size,
                onSelectAll = {
                    selection.clear()
                    selection.addAll(s.map { it.id })
                },
                onDeselectAll = { selection.clear() },
                menuState = menuState,
                onDismiss = onExitSelectionMode,
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                .align(Alignment.BottomCenter),
        )
    }
}
