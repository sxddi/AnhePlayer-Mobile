package com.dd3boh.outertune.ui.menu

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreTime
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastSumBy
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.PlaybackParameters
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AudioOffloadKey
import com.dd3boh.outertune.constants.LyricSourceModeKey
import com.dd3boh.outertune.extensions.setOffloadEnabled
import com.dd3boh.outertune.lyrics.LrcOffset
import com.dd3boh.outertune.lyrics.LyricOffsetStore
import com.dd3boh.outertune.lyrics.LyricPreviewOffset
import com.dd3boh.outertune.lyrics.LyricSourceMode
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.component.BigSeekBar
import com.dd3boh.outertune.ui.component.BottomSheetState
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.AddToQueueDialog
import com.dd3boh.outertune.ui.dialog.ArtistDialog
import com.dd3boh.outertune.ui.dialog.DetailsDialog
import com.dd3boh.outertune.ui.utils.albumBrowseRoute
import com.dd3boh.outertune.ui.utils.artistBrowseRoute
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.round
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerMenu(
    mediaMetadata: MediaMetadata?,
    navController: NavController,
    playerBottomSheetState: BottomSheetState,
    onDismiss: () -> Unit,
) {
    mediaMetadata ?: return
    val browseArtists = mediaMetadata.artists.filter { mediaMetadata.artistBrowseRoute(it) != null }
    val albumRoute = mediaMetadata.albumBrowseRoute()
    val context = LocalContext.current
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val clipboardManager = LocalClipboard.current

    val playerConnection = LocalPlayerConnection.current ?: return
    val playerVolume = playerConnection.service.playerVolume.collectAsState()
    val queueBoard by playerConnection.queueBoard.collectAsState()
    // 用服务端 currentFormat：本地歌曲来自数据库，在线歌曲来自播放器实时流信息
    val currentFormat by playerConnection.service.currentFormat.collectAsState(initial = null)
    val librarySong by database.song(mediaMetadata.id).collectAsState(initial = null)
    val coroutineScope = rememberCoroutineScope()

    val download by LocalDownloadUtil.current.getDownload(mediaMetadata.id).collectAsState(initial = null)

    var showChooseQueueDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showChoosePlaylistDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showSelectArtistDialog by rememberSaveable {
        mutableStateOf(false)
    }


    var showPitchTempoDialog by rememberSaveable {
        mutableStateOf(false)
    }

    if (showPitchTempoDialog) {
        AdvancedDialog(
            mediaMetadata = mediaMetadata,
            onDismiss = { showPitchTempoDialog = false }
        )
    }

    val sleepTimerEnabled = remember(
        playerConnection.service.sleepTimer.triggerTime,
        playerConnection.service.sleepTimer.pauseWhenSongEnd
    ) {
        playerConnection.service.sleepTimer.isActive
    }

    var sleepTimerTimeLeft by remember {
        mutableLongStateOf(0L)
    }

    LaunchedEffect(sleepTimerEnabled) {
        if (sleepTimerEnabled) {
            while (isActive) {
                val newSleepTimerTimeLeft = if (playerConnection.service.sleepTimer.pauseWhenSongEnd) {
                    playerConnection.player.duration - playerConnection.player.currentPosition
                } else {
                    playerConnection.service.sleepTimer.triggerTime - System.currentTimeMillis()
                }
                delay(1000L)

                withContext(Dispatchers.Main) {
                    sleepTimerTimeLeft = newSleepTimerTimeLeft
                }
            }
        }
    }

    var showSleepTimerDialog by remember {
        mutableStateOf(false)
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(onDismiss = { showSleepTimerDialog = false })
    }

    var showDetailsDialog by rememberSaveable {
        mutableStateOf(false)
    }

    if (showDetailsDialog) {
        DetailsDialog(
            mediaMetadata = mediaMetadata,
            currentFormat = currentFormat,
            currentPlayCount = librarySong?.playCount?.fastSumBy { it.count } ?: 0,
            clipboardManager = clipboardManager,
            setVisibility = { showDetailsDialog = it }
        )
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(top = 24.dp, bottom = 6.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = null,
            modifier = Modifier.size(28.dp)
        )

        BigSeekBar(
            progressProvider = playerVolume::value,
            onProgressChange = { playerConnection.service.playerVolume.value = it },
            modifier = Modifier.weight(1f)
        )
    }

    GridMenu(
        contentPadding = PaddingValues(
            start = 8.dp,
            top = 8.dp,
            end = 8.dp,
            bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
        )
    ) {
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
        if (com.dd3boh.outertune.source.SourceCapabilities.canDownload(mediaMetadata))
            DownloadGridMenu(
                localDateTime = download,
                onDownload = {
                    database.transaction {
                        insert(mediaMetadata)
                    }
                    downloadUtil.download(mediaMetadata)
                },
                onRemoveDownload = {
                    downloadUtil.delete(mediaMetadata.id)
                    onDismiss()
                }
            )
        if (librarySong?.song?.inLibrary != null && !librarySong!!.song.isLocal) {
            GridMenuItem(
                icon = Icons.Rounded.LibraryAddCheck,
                title = R.string.remove_from_library,
            ) {
                database.query {
                    toggleInLibrary(mediaMetadata.id, null)
                }
            }
        } else if (!mediaMetadata.isLocal) {
            GridMenuItem(
                icon = Icons.Rounded.LibraryAdd,
                title = R.string.add_to_library,
            ) {
                database.transaction {
                    insert(mediaMetadata)
                    toggleInLibrary(mediaMetadata.id, LocalDateTime.now())
                }
            }
        }
        if (browseArtists.isNotEmpty()) {
            GridMenuItem(
                icon = R.drawable.artist,
                title = R.string.view_artist
            ) {
                if (browseArtists.size == 1) {
                    mediaMetadata.artistBrowseRoute(browseArtists[0])?.let(navController::navigate)
                    playerBottomSheetState.collapseSoft()
                    onDismiss()
                } else {
                    showSelectArtistDialog = true
                }
            }
        }
        if (albumRoute != null) {
            GridMenuItem(
                icon = R.drawable.album,
                title = R.string.view_album
            ) {
                navController.navigate(albumRoute)
                playerBottomSheetState.collapseSoft()
                onDismiss()
            }
        }

        GridMenuItem(
            icon = Icons.Rounded.Info,
            title = R.string.details
        ) {
            showDetailsDialog = true
        }
        SleepTimerGridMenu(
            sleepTimerTimeLeft = sleepTimerTimeLeft,
            enabled = sleepTimerEnabled
        ) {
            if (sleepTimerEnabled) playerConnection.service.sleepTimer.clear()
            else showSleepTimerDialog = true
        }
        GridMenuItem(
            icon = Icons.Rounded.Equalizer,
            title = R.string.sound_effects
        ) {
            onDismiss()
            playerBottomSheetState.collapseSoft()
            navController.navigate("settings/equalizer")
        }
        GridMenuItem(
            icon = Icons.Rounded.Tune,
            title = R.string.advanced
        ) {
            showPitchTempoDialog = true
        }
    }

    /**
     * ---------------------------
     * Dialogs
     * ---------------------------
     */

    if (showChooseQueueDialog) {
        AddToQueueDialog(
            onAdd = { queueName ->
                val q = queueBoard.addQueue(
                    queueName,
                    listOf(mediaMetadata),
                    forceInsert = true,
                    delta = false
                )
                q?.let {
                    queueBoard.setCurrQueue(it)
                }
            },
            onDismiss = {
                showChooseQueueDialog = false
                onDismiss() // here we dismiss since we switch to the queue anyways
            }
        )
    }

    if (showChoosePlaylistDialog) {
        AddToPlaylistDialog(
            navController = navController,
            songIds = listOf(mediaMetadata.id),
            onPreAdd = { playlist ->
                database.transaction {
                    insert(mediaMetadata)
                }

                listOf(mediaMetadata.id)
            },
            onDismiss = {
                showChoosePlaylistDialog = false
            }
        )
    }

    if (showSelectArtistDialog) {
        ArtistDialog(
            navController = navController,
            mediaMetadata = mediaMetadata,
            onDismiss = {
                playerBottomSheetState.collapseSoft()
                showSelectArtistDialog = false
                onDismiss()
            }
        )
    }

}

@Composable
fun AdvancedDialog(
    mediaMetadata: MediaMetadata,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val coroutineScope = rememberCoroutineScope()
    val (audioOffloadEnabled, _) = rememberPreference(AudioOffloadKey, defaultValue = false)
    var sourceMode by rememberEnumPreference(LyricSourceModeKey, LyricSourceMode.EMBEDDED)

    var tempo by remember {
        mutableFloatStateOf(playerConnection.player.playbackParameters.speed)
    }
    // [nbx v51] 歌词时间偏差（毫秒）。正值=歌词延后（唱得比词快时往后挪），负值=提前。
    var lyricOffsetMs by remember(mediaMetadata.id) { mutableIntStateOf(0) }
    var initialOffsetMs by remember(mediaMetadata.id) { mutableIntStateOf(0) }
    // 当前歌词原文与来源，供写回；读取是 IO，放 LaunchedEffect
    var loadedText by remember(mediaMetadata.id) { mutableStateOf<String?>(null) }
    var loadedSource by remember(mediaMetadata.id) { mutableStateOf<com.dd3boh.outertune.lyrics.LyricsSource?>(null) }

    LaunchedEffect(mediaMetadata.id) {
        val loaded = withContext(Dispatchers.IO) {
            playerConnection.service.lyricsHelper.getLyricsTextWithSource(mediaMetadata, sourceMode)
        }
        loadedText = loaded?.first
        loadedSource = loaded?.second
        // [nbx v56] 偏差真相源改为 LyricOffsetStore（不再只依赖歌词文本里的 [offset:]），
        // 这样在线歌曲/写文件失败时偏差也能保存并回显。旧数据（v51-v55 写入文件的 offset）自动迁移。
        val stored = withContext(Dispatchers.IO) {
            LyricOffsetStore.get(context, mediaMetadata.id)
        }
        val textOffset = loaded?.first?.let { LrcOffset.read(it) } ?: 0
        val base = if (stored != 0) stored else textOffset
        // 吸附到 100ms 步进，确保落在 ValueAdjuster 的取值列表内（范围 ±30 秒）
        val snapped = (base / 100).coerceIn(-300, 300) * 100
        lyricOffsetMs = snapped
        initialOffsetMs = snapped
        // 打开对话框时以已保存偏差为准，运行时增量清零
        LyricPreviewOffset.deltaMs.value = 0
    }

    // [nbx v50] 变速在 Android 15 + 音频分流(offload)下会让音频 sink 停滞。
    // 只在点「确定/重置」时一次性应用；参数偏离默认时退出 offload，恢复默认时按偏好重开；try-catch 兜底。
    fun applyTempo(targetTempo: Float) {
        try {
            val modified = targetTempo != 1f
            playerConnection.player.setOffloadEnabled(if (modified) false else audioOffloadEnabled)
            playerConnection.player.playbackParameters = PlaybackParameters(targetTempo, 1f)
        } catch (e: Exception) {
            playerConnection.player.playbackParameters = PlaybackParameters(1f, 1f)
            playerConnection.player.setOffloadEnabled(audioOffloadEnabled)
        }
    }

    /** [nbx v51] 把歌词偏差写回文件+数据库并立即重载显示。 */
    fun applyLyricOffset(targetMs: Int) {
        // [nbx v56] 偏差先落到 LyricOffsetStore（App 内显示真相源），不再因在线歌曲/写文件失败而丢失
        coroutineScope.launch(Dispatchers.IO) {
            LyricOffsetStore.set(context, mediaMetadata.id, targetMs)
            val text = loadedText
            var result: Boolean? = null
            if (text != null) {
                val song = database.song(mediaMetadata.id).first()?.song
                // 写文件仅供外部播放器识别；失败不影响 App 内偏差生效
                result = if (song != null) {
                    downloadUtil.applyLyricOffset(song, text, targetMs, loadedSource)
                } else null
            }
            // [nbx v55] 目标偏差已写入；清掉在线歌词内存缓存，避免读到写入前的旧文本导致「失效」
            playerConnection.service.lyricsHelper.clearCache(mediaMetadata.id)
            withContext(Dispatchers.Main) {
                // [nbx v55] 清零运行时预览增量，避免与文件 offset 叠加成双倍偏移
                LyricPreviewOffset.deltaMs.value = 0
                // 重载：走来源偏好重新解析；覆盖歌词清掉，避免显示旧文本
                playerConnection.reloadLyricsForSourceMode(sourceMode)
                val msg = when {
                    text == null -> "歌词偏差已保存（本机）"
                    result == null -> "歌词偏差已保存（无本地文件，仅存本机）"
                    result == true -> "歌词时间偏差已写入歌曲文件"
                    else -> "歌词偏差已保存，但文件写入失败（仅存本机）"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // [nbx v55] 对话框关闭（含返回键/点外部）时清掉运行时预览增量，恢复文件原状
    DisposableEffect(Unit) {
        onDispose { LyricPreviewOffset.deltaMs.value = 0 }
    }

    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onDismiss,
        dismissButton = {
            TextButton(
                onClick = {
                    tempo = 1f
                    applyTempo(1f)
                    if (loadedText != null) applyLyricOffset(0)
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.reset))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    applyTempo(tempo)
                    if (lyricOffsetMs != initialOffsetMs) {
                        applyLyricOffset(lyricOffsetMs)
                    }
                    onDismiss()
                }
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        text = {
            Column {
                ValueAdjuster(
                    icon = Icons.Rounded.SlowMotionVideo,
                    currentValue = tempo,
                    values = (0..35).map { round((0.25f + it * 0.05f) * 100) / 100 },
                    onValueUpdate = { tempo = it },
                    valueText = { "x$it" },
                    label = stringResource(R.string.pitch_tempo_speed),
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                ValueAdjuster(
                    icon = Icons.Rounded.Timelapse,
                    currentValue = lyricOffsetMs,
                    // [nbx v56] 允许范围从 ±5 秒扩大到 ±30 秒
                    values = (-300..300).map { it * 100 },
                    onValueUpdate = {
                        lyricOffsetMs = it
                        // [nbx v55] 实时预览：增量 = 目标 - 文件已有值；歌词立即前后移动
                        LyricPreviewOffset.deltaMs.value = it - initialOffsetMs
                    },
                    valueText = {
                        val seconds = it / 1000f
                        val num = if (seconds == seconds.toInt().toFloat()) seconds.toInt().toString() else seconds.toString()
                        if (it > 0) "+$num" + "s" else if (it < 0) "$num" + "s" else "0"
                    },
                    label = stringResource(R.string.lyric_time_offset)
                )
            }
        }
    )
}

@Composable
fun <T> ValueAdjuster(
    icon: ImageVector,
    currentValue: T,
    values: List<T>,
    onValueUpdate: (T) -> Unit,
    valueText: (T) -> String,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    Column(modifier = modifier) {
    if (label != null) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
        )
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(28.dp)
        )

        IconButton(
            enabled = currentValue != values.first(),
            onClick = {
                onValueUpdate(values[values.indexOf(currentValue) - 1])
            }
        ) {
            Icon(
                imageVector = Icons.Rounded.RemoveCircleOutline,
                contentDescription = null
            )
        }

        Text(
            text = valueText(currentValue),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(80.dp)
        )

        IconButton(
            enabled = currentValue != values.last(),
            onClick = {
                onValueUpdate(values[values.indexOf(currentValue) + 1])
            }
        ) {
            Icon(
                imageVector = Icons.Rounded.AddCircleOutline,
                contentDescription = null
            )
        }
    }
    }
}

data class TimeChip(
    val duration: Float,
    val composable: @Composable () -> Unit
) : Comparable<TimeChip> {
    override fun compareTo(other: TimeChip): Int {
        return duration.compareTo(other.duration)
    }
}

/** 睡眠定时器设置弹窗，播放菜单与播放页工具栏共用。 */
@Composable
fun SleepTimerDialog(
    onDismiss: () -> Unit,
) {
    val playerConnection = LocalPlayerConnection.current ?: return

    var sleepTimerValue by remember {
        mutableFloatStateOf(30f)
    }

    AlertDialog(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onDismiss,
        icon = { Icon(imageVector = Icons.Rounded.Timer, contentDescription = null) },
        title = { Text(stringResource(R.string.sleep_timer)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    playerConnection.service.sleepTimer.start(sleepTimerValue.roundToInt())
                }
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        text = {
            val focusRequester = remember {
                FocusRequester()
            }

            var showDialog by remember {
                mutableStateOf(false)
            }

            LaunchedEffect(showDialog) {
                if (showDialog) {
                    delay(300)
                    focusRequester.requestFocus()
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val pluralString = pluralStringResource(
                    R.plurals.minute,
                    sleepTimerValue.roundToInt(),
                    sleepTimerValue.roundToInt()
                )

                val endTime = System.currentTimeMillis() + (sleepTimerValue.roundToInt() * 60 * 1000).toLong()
                val calendarNow = Calendar.getInstance()
                val calendarEnd = Calendar.getInstance().apply { timeInMillis = endTime }

                // show date if it will span to next day
                val endTimeString =
                    if (calendarNow.get(Calendar.DAY_OF_YEAR) == calendarEnd.get(Calendar.DAY_OF_YEAR) &&
                        calendarNow.get(Calendar.YEAR) == calendarEnd.get(Calendar.YEAR)
                    ) {
                        SimpleDateFormat.getTimeInstance(SimpleDateFormat.SHORT, Locale.getDefault())
                            .format(Date(endTime))
                    } else {
                        SimpleDateFormat.getDateTimeInstance(
                            SimpleDateFormat.SHORT,
                            SimpleDateFormat.SHORT,
                            Locale.getDefault()
                        ).format(Date(endTime))
                    }

                Text(
                    text = "$pluralString\n$endTimeString",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp)
                        .clip(shape = RoundedCornerShape(8.dp))
                        .clickable {
                            showDialog = true
                        }
                )

                // manual input
                if (showDialog) {
                    val initialText = TextFieldValue(
                        text = sleepTimerValue.roundToInt().toString(),
                        selection = TextRange(0, sleepTimerValue.roundToInt().toString().length),
                    )

                    val (textFieldValue, onTextFieldValueChange) = remember {
                        mutableStateOf(initialText)
                    }

                    TextField(
                        value = textFieldValue,
                        onValueChange = onTextFieldValueChange,
                        placeholder = { pluralString },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.MoreTime, null) },
                        colors = OutlinedTextFieldDefaults.colors(),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Done,
                            keyboardType = KeyboardType.Number
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                val text = textFieldValue.text.toFloatOrNull()
                                if (text != null) {
                                    sleepTimerValue = textFieldValue.text.toFloatOrNull() ?: sleepTimerValue
                                }
                            }
                        ),
                        modifier = Modifier
                            .focusRequester(focusRequester)
                    )
                }
                Slider(
                    value = sleepTimerValue,
                    onValueChange = { sleepTimerValue = it },
                    valueRange = 1f..120f,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                FlowRow(
                    horizontalArrangement = Arrangement.Center,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Preset time options
                    val timeIntervals = listOf(15L, 30L, 45L, 60L)

                    // Create time chips for all intervals
                    val timeChips = timeIntervals.map { interval ->
                        val (timeString, duration) = getNextInterval(interval)
                        TimeChip(
                            duration = duration,
                            composable = {
                                OutlinedButton(
                                    onClick = { sleepTimerValue = duration },
                                    modifier = Modifier.height(40.dp)
                                ) {
                                    Text(timeString)
                                }
                            }
                        )
                    }.sortedBy { it.duration } + remember {
                        TimeChip(
                            duration = Float.MAX_VALUE,
                            composable = {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        playerConnection.service.sleepTimer.start(-1)
                                    },
                                    modifier = Modifier.height(40.dp)
                                ) {
                                    Text(stringResource(R.string.end_of_song))
                                }
                            }
                        )
                    }

                    timeChips.forEach { timeChip ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                        ) {
                            timeChip.composable()
                        }
                    }
                }
            }
        }
    )
}

fun getNextInterval(targetMin: Long): Pair<String, Float> {
    require(targetMin in 1..60) { "Interval must be between 1 and 60 minutes" }

    val now = LocalDateTime.now()
    val intervalMinutes = targetMin - now.minute

    val targetTime: LocalDateTime = if (intervalMinutes > 0) {
        // Within this hour
        now.plusMinutes(intervalMinutes)
    } else if (intervalMinutes < 0) {
        // Next hour
        now.plusHours(1).plusMinutes(targetMin - now.minute)
//        now.plusMinutes((60 - now.minute) + targetMin)        // other way to calculate targetTime
    } else {
        // Equal to 0
        now.plusHours(1)
    }

    // Format the time
    val timeString = SimpleDateFormat.getTimeInstance(SimpleDateFormat.SHORT, Locale.getDefault())
        .format(Date(targetTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))

    // Calculate minutes between now and target
    val minutesBetween = ChronoUnit.MINUTES.between(now, targetTime).toFloat()

    return Pair(timeString, minutesBetween)
}
