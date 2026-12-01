package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Album
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.db.entities.LocalItem
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LocalSearchViewModel @Inject constructor(
    database: MusicDatabase,
) : ViewModel() {
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(LocalFilter.ALL)

    val result = combine(query, filter) { query, filter ->
        query to filter
    }.flatMapLatest { (query, filter) ->
        if (query.isEmpty()) {
            flowOf(LocalSearchResult("", filter, emptyMap()))
        } else {
            when (filter) {
                LocalFilter.ALL -> combine(
                    database.searchSongs(query, PREVIEW_SIZE),
                    database.searchAlbums(query, PREVIEW_SIZE),
                    database.searchArtists(query, PREVIEW_SIZE),
                    database.searchArtistSongs(query, PREVIEW_SIZE),
                    database.searchPlaylists(query, PREVIEW_SIZE),
                ) { songs, albums, artists, artistSongs, playlists ->
                    val list = songs + albums + artists + artistSongs + playlists
                    dedupeLocalItems(list)
                }
                LocalFilter.SONG -> combine(
                    database.searchSongs(query),
                    database.searchArtistSongs(query),
                ) { songs, artistSongs ->
                    val list = songs + artistSongs
                    dedupeLocalItems(list)
                }
                LocalFilter.ALBUM -> database.searchAlbums(query)
                LocalFilter.ARTIST -> database.searchArtists(query)
                LocalFilter.PLAYLIST -> database.searchPlaylists(query)
            }.map { list ->
                LocalSearchResult(
                    query = query,
                    filter = filter,
                    map = list.groupBy {
                        when (it) {
                            is Song -> LocalFilter.SONG
                            is Album -> LocalFilter.ALBUM
                            is Artist -> LocalFilter.ARTIST
                            is Playlist -> LocalFilter.PLAYLIST
                        }
                    })
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Lazily, LocalSearchResult("", filter.value, emptyMap()))

    companion object {
        const val PREVIEW_SIZE = 3

        /**
         * [nbx v42] 本地搜索去重。
         * 同一首歌可能同时存在「媒体库/喜欢」记录（isLocal + localPath）与「在线下载」记录（dateDownload），
         * 两者 id 不同，单纯 distinctBy{id} 去不掉，导致搜索结果里同一首歌显示两次。
         * 这里对 Song 按「标题 + 歌手」归一化去重，并优先保留本地库版本；其余类型仍按 id 去重。
         */
        private fun dedupeLocalItems(items: List<LocalItem>): List<LocalItem> {
            val result = LinkedHashMap<String, LocalItem>()
            for (item in items) {
                val key = when (item) {
                    is Song -> "song:${songKey(item)}"
                    else -> "${item::class.java.simpleName}:${item.id}"
                }
                val existing = result[key]
                if (existing == null) {
                    result[key] = item
                } else if (item is Song && existing is Song && preferSong(item, existing)) {
                    result[key] = item
                }
            }
            return result.values.toList()
        }

        private fun songKey(song: Song): String {
            val title = song.song.title.trim().lowercase()
            val artists = song.artists.joinToString(",") { it.name.trim().lowercase() }
            return "$title|$artists"
        }

        /** 新条目是否比已有条目更值得保留：本地库版本优先，其次 liked */
        private fun preferSong(candidate: Song, current: Song): Boolean {
            fun score(s: Song) = (if (s.song.isLocal || s.song.localPath != null) 2 else 0) +
                (if (s.song.liked) 1 else 0)
            return score(candidate) > score(current)
        }
    }
}

enum class LocalFilter {
    ALL, SONG, ALBUM, ARTIST, PLAYLIST
}

data class LocalSearchResult(
    val query: String,
    val filter: LocalFilter,
    val map: Map<LocalFilter, List<LocalItem>>,
)