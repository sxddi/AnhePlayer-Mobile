package com.dd3boh.outertune.playback

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.dd3boh.outertune.constants.FloatingLyricsBackgroundAlphaKey
import com.dd3boh.outertune.constants.FloatingLyricsColorKey
import com.dd3boh.outertune.constants.FloatingLyricsEnabledKey
import com.dd3boh.outertune.constants.FloatingLyricsFontSizeKey
import com.dd3boh.outertune.constants.FloatingLyricsHideInPlayerKey
import com.dd3boh.outertune.constants.FloatingLyricsHideTranslationKey
import com.dd3boh.outertune.constants.FloatingLyricsLeftAlignKey
import com.dd3boh.outertune.constants.FloatingLyricsShowNextLineKey
import com.dd3boh.outertune.constants.FloatingLyricsScrollAnimKey
import com.dd3boh.outertune.constants.FloatingLyricsWidthDpKey
import com.dd3boh.outertune.constants.FloatingLyricsXPercentKey
import com.dd3boh.outertune.constants.FloatingLyricsYPxKey
import com.dd3boh.outertune.lyrics.LyricPreviewOffset
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.lyrics.OverlayLyricLine
import com.dd3boh.outertune.lyrics.buildOverlayLyrics
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.overlay.FloatingLyricsView
import com.dd3boh.outertune.ui.overlay.OverlayRefreshBus
import com.dd3boh.outertune.ui.overlay.OverlayUiState
import com.dd3boh.outertune.ui.overlay.canDrawOverlaysCompat
import com.dd3boh.outertune.utils.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 悬浮窗（状态栏歌词 + 流体云胶囊）的运行时。
 *
 * 由 [MusicService] 创建，随播放服务存活，因此退出界面、锁屏后依然可以显示。
 * 所有配置都从 DataStore 实时读取，开关或权限变化后无需重启服务。
 */
class FloatingOverlayController(
    private val context: Context,
    private val player: ExoPlayer,
    private val lyricsHelper: LyricsHelper,
    private val currentMetadata: MutableStateFlow<MediaMetadata?>,
) {
    private val TAG = "FloatingOverlay"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val lyricsView = FloatingLyricsView(context)

    private var prefs: Preferences? = null
    private var lyricsJob: Job? = null
    private var lyricsLines: List<OverlayLyricLine> = emptyList()
    private var lyricsMediaId: String? = null
    private var lastRenderedStyleKey: String? = null
    private var screenReceiver: android.content.BroadcastReceiver? = null

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            refreshNow()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateVisibility()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            updateVisibility()
        }
    }

    fun start() {
        player.addListener(playerListener)

        scope.launch {
            context.dataStore.data.collectLatest { onPrefsChanged(it) }
        }
        scope.launch {
            OverlayRefreshBus.events.collect { updateVisibility() }
        }
        scope.launch {
            OverlayUiState.playerVisible.collect { updateVisibility() }
        }
        scope.launch {
            currentMetadata.collectLatest { metadata ->
                if (metadata == null) {
                    lyricsLines = emptyList()
                    lyricsMediaId = null
                    lyricsView.setLines(emptyList())
                    updateVisibility()
                } else {
                    updateVisibility()
                    loadLyrics(metadata)
                }
            }
        }
        scope.launch {                       // 歌词行跟随 + 窗口存活自检
            while (isActive) {
                val p = prefs
                if (p != null && p[FloatingLyricsEnabledKey] == true) {
                    // 窗口被系统静默移除（长时间后台、内存回收、锁屏切换）后自动重新挂载
                    if (!lyricsView.isShowing()) updateVisibility()
                    // [nbx v55] 悬浮歌词实时跟随偏差预览
                    if (lyricsView.isShowing()) {
                        lyricsView.setPosition(LyricPreviewOffset.apply(player.currentPosition))
                    }
                }
                delay(200)
            }
        }
        // 亮屏/解锁后确保悬浮窗仍在，部分 ROM 会在息屏期间回收悬浮窗
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    updateVisibility()
                }
            }
            screenReceiver = receiver
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    private fun playerReady(): Boolean = player.playbackState == Player.STATE_READY ||
        player.playbackState == Player.STATE_BUFFERING || player.isPlaying

    private suspend fun onPrefsChanged(preferences: Preferences) {
        prefs = preferences
        applyLyricsStyle(preferences)
        updateVisibility()
    }

    private fun applyLyricsStyle(preferences: Preferences) {
        val fontSize = preferences[FloatingLyricsFontSizeKey] ?: 17f
        val color = preferences[FloatingLyricsColorKey] ?: 0xFFFFFFFF.toInt()
        val widthDp = preferences[FloatingLyricsWidthDpKey] ?: 240
        // 默认停靠在挖孔摄像头左侧：歌词右边缘留在摄像头余量内
        val metrics = context.resources.displayMetrics
        val widthPx = (widthDp * metrics.density).toInt()
        val gapPx = (28 * metrics.density).toInt()
        val defaultXPercent = (
            ((metrics.widthPixels / 2f) - gapPx - widthPx) / metrics.widthPixels * 100f
            ).coerceIn(0f, 100f)
        val xPercent = preferences[FloatingLyricsXPercentKey] ?: defaultXPercent
        val yPx = preferences[FloatingLyricsYPxKey] ?: 0
        val bgAlpha = preferences[FloatingLyricsBackgroundAlphaKey] ?: 51
        val styleKey = "$fontSize|$color|$bgAlpha|$widthDp|$xPercent|$yPx|" +
            "${preferences[FloatingLyricsLeftAlignKey]}|" +
            "${preferences[FloatingLyricsHideTranslationKey]}|${preferences[FloatingLyricsShowNextLineKey]}|" +
            "${preferences[FloatingLyricsScrollAnimKey]}"
        if (styleKey == lastRenderedStyleKey) return
        lastRenderedStyleKey = styleKey
        lyricsView.setStyle(
            FloatingLyricsView.Style(
                fontSizeSp = fontSize,
                backgroundAlpha = bgAlpha,
                color = color,
                leftAlign = preferences[FloatingLyricsLeftAlignKey] == true,
                // 状态栏空间有限：默认隐藏翻译、只显示当前一行，均可在设置中开启
                hideTranslation = preferences[FloatingLyricsHideTranslationKey] != false,
                showNextLine = preferences[FloatingLyricsShowNextLineKey] == true,
                widthDp = widthDp,
                xPercent = xPercent,
                yPx = yPx,
                scrollAnim = preferences[FloatingLyricsScrollAnimKey] == true,
            )
        )
    }

    private fun updateVisibility() {
        val p = prefs ?: return
        val hasSong = currentMetadata.value != null
        val playing = playerReady()
        val overlayAllowed = context.canDrawOverlaysCompat()
        val hideInPlayer = p[FloatingLyricsHideInPlayerKey] != false && OverlayUiState.playerVisible.value

        val showLyrics = p[FloatingLyricsEnabledKey] == true && hasSong && playing &&
            overlayAllowed && !hideInPlayer

        if (showLyrics && !lyricsView.isShowing()) {
            lyricsView.setLines(lyricsLines)
            lyricsView.show()
        } else if (!showLyrics && lyricsView.isShowing()) {
            lyricsView.hide()
        }
    }

    private fun refreshNow() {
        scope.launch { updateVisibility() }
    }

    private fun loadLyrics(metadata: MediaMetadata) {
        if (lyricsMediaId == metadata.id && lyricsLines.isNotEmpty()) return
        lyricsMediaId = metadata.id
        lyricsLines = emptyList()
        lyricsView.setLines(emptyList())
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            val lyrics = try {
                withContext(Dispatchers.IO) { lyricsHelper.getLyrics(metadata) }
            } catch (e: Exception) {
                Log.w(TAG, "加载歌词失败: ${e.message}")
                null
            }
            if (lyricsMediaId != metadata.id) return@launch
            lyricsLines = buildOverlayLyrics(lyrics)
            lyricsView.setLines(lyricsLines)
            lyricsView.setPosition(LyricPreviewOffset.apply(player.currentPosition))
        }
    }

    fun release() {
        runCatching { player.removeListener(playerListener) }
        screenReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        screenReceiver = null
        lyricsView.hide()
        scope.cancel()
    }
}
