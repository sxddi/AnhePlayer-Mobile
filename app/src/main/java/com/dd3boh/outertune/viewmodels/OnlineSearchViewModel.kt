package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxMusicInfo
import com.dd3boh.outertune.source.lx.LxSearchClient
import com.dd3boh.outertune.source.lx.LxSearchSource
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.source.lx.toMediaMetadata
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URLDecoder
import javax.inject.Inject

/**
 * 在线搜索的一个标签页：洛雪固定平台。
 */
data class SearchTab(
    val key: String,
    val displayName: String,
    val lxSource: LxSearchSource? = null,
)

/**
 * 在线搜索：每个音源/插件各自维护一份结果，界面按标签分页左右滑动。
 * 首次进入时只请求当前页，其余在翻到对应页时按需加载。
 */
@HiltViewModel
class OnlineSearchViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    val query = URLDecoder.decode(savedStateHandle.get<String>("query").orEmpty(), "UTF-8")

    /** 固定洛雪平台标签。 */
    val tabs: List<SearchTab> = buildTabs()

    private val _states = MutableStateFlow(
        tabs.associateWith { LxSourceState() }
    )
    val states = _states.asStateFlow()

    private val jobs = mutableMapOf<String, Job>()

    private fun buildTabs(): List<SearchTab> {
        return LxSearchSource.entries.map { src ->
            SearchTab(key = "lx:${src.sourceId}", displayName = src.displayName, lxSource = src)
        }
    }

    fun stateOf(tab: SearchTab): LxSourceState = states.value[tab] ?: LxSourceState()

    /** 页面可见时调用；已加载或正在加载则忽略。 */
    fun ensureLoaded(tab: SearchTab) {
        val state = stateOf(tab)
        if (state.isLoading || state.loaded || jobs[tab.key]?.isActive == true) return
        load(tab)
    }

    fun retry(tab: SearchTab) {
        update(tab) { it.copy(items = emptyList(), error = null) }
        load(tab)
    }

    private fun load(tab: SearchTab) {
        jobs[tab.key]?.cancel()
        update(tab) { it.copy(isLoading = true, error = null) }
        jobs[tab.key] = viewModelScope.launch {
            val result = tab.lxSource?.let { source ->
                LxSearchClient.search(query, source).map { songs -> songs.map { it.toMediaMetadata() } }
            }
            if (result == null) {
                update(tab) { it.copy(isLoading = false, loaded = true, error = "没有可用的音源") }
                return@launch
            }
            result.onSuccess { songs ->
                update(tab) {
                    it.copy(items = songs, isLoading = false, loaded = true, error = null)
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                update(tab) {
                    it.copy(
                        isLoading = false,
                        loaded = true,
                        error = error.message ?: "搜索失败",
                    )
                }
            }
        }
    }

    suspend fun preparePlaybackQueue(tab: SearchTab, selectedId: String): List<MediaMetadata> {
        val items = stateOf(tab).items
        val selectedIndex = items.indexOfFirst { it.id == selectedId }
        if (selectedIndex == -1) return items

        val preparedItems = items.toMutableList()
        preparedItems[selectedIndex] = ensureCover(tab, items[selectedIndex])
        update(tab) { it.copy(items = preparedItems) }
        return preparedItems
    }

    private suspend fun ensureCover(tab: SearchTab, item: MediaMetadata): MediaMetadata {
        if (!item.thumbnailUrl.isNullOrBlank()) return item
        return when {
            tab.lxSource != null -> {
                val musicInfo = item.sourceData?.let { sourceData ->
                    runCatching { lxJson.decodeFromString<LxMusicInfo>(sourceData) }.getOrNull()
                } ?: return item
                LxSearchClient.loadCover(musicInfo)?.let { item.copy(thumbnailUrl = it) } ?: item
            }
            else -> item
        }
    }

    private fun update(tab: SearchTab, block: (LxSourceState) -> LxSourceState) {
        _states.update { map ->
            map + (tab to block(map[tab] ?: LxSourceState()))
        }
    }
}

data class LxSourceState(
    val items: List<MediaMetadata> = emptyList(),
    val isLoading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)
