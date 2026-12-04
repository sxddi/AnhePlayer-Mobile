package com.dd3boh.outertune.constants

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey

/**
 * Appearance
 */
val DynamicThemeKey = booleanPreferencesKey("dynamicTheme")
val HighContrastKey = booleanPreferencesKey("highContrast")
val PlayerBackgroundStyleKey = stringPreferencesKey("playerBackgroundStyle")
val DarkModeKey = stringPreferencesKey("darkMode")
val PureBlackKey = booleanPreferencesKey("pureBlack")
val ShowLikedAndDownloadedPlaylist = booleanPreferencesKey("showLikedAndDownloadedPlaylist")
val SwipeToQueueKey = booleanPreferencesKey("swipeToQueue")
// [nbx v46] 仅控制「喜欢/媒体库/已下载/最近播放」四主页的右滑加队列，与其它页面分开
val SwipeToQueueHomeKey = booleanPreferencesKey("swipeToQueueHome")
val FlatSubfoldersKey = booleanPreferencesKey("flatSubfolders")
val TabletUiKey = booleanPreferencesKey("tabletUi")

val EnabledTabsKey = stringPreferencesKey("enabledTabs")
val EnabledFiltersKey = stringPreferencesKey("enabledFilters")
val DefaultOpenTabKey = stringPreferencesKey("defaultOpenTab")
val SlimNavBarKey = booleanPreferencesKey("slimNavBar")
/** [nbx v42] 本地歌曲列表副标题尾部显示比特率 */
val ShowBitrateKey = booleanPreferencesKey("showBitrate")
/** [nbx v53] 媒体库页下拉更新本地媒体库开关（下拉持续 1 秒触发扫描） */
val PullToScanLibraryKey = booleanPreferencesKey("pullToScanLibrary")
val ShowKugouKey = booleanPreferencesKey("showKugou")
val ShowNeteaseRecommendKey = booleanPreferencesKey("showNeteaseRecommend")
val ShowRadioKey = booleanPreferencesKey("showRadio")

/**
 * Content
 */
const val SYSTEM_DEFAULT = "SYSTEM_DEFAULT"
//val LikedAutoDownloadKey = stringPreferencesKey("likedAutoDownloadKey")
val ProxyEnabledKey = booleanPreferencesKey("proxyEnabled")
val ProxyUrlKey = stringPreferencesKey("proxyUrl")
val ProxyTypeKey = stringPreferencesKey("proxyType")

/**
 * 洛雪音源
 */
val LxSourceScriptKey = stringPreferencesKey("lxSourceScript")
val LxSourceNameKey = stringPreferencesKey("lxSourceName")
val LxSourceListKey = stringPreferencesKey("lxSourceList")
val LxActiveSourceIdKey = stringPreferencesKey("lxActiveSourceId")
val LxSourceQualityKey = stringPreferencesKey("lxSourceQuality")
val DownloadQualityKey = stringPreferencesKey("downloadQuality")
/** 已下载歌曲所使用的音质映射，序列化为 "songId=quality;songId=quality"，用于下载弹窗标记已下载档位 */
val DownloadedQualityMapKey = stringPreferencesKey("downloadedQualityMap")

/**
 * [nbx] 下载设置（设置 → 存储与下载）
 * 下载格式：title=歌名 / title_artist=歌名 - 歌手 / artist_title=歌手 - 歌名
 */
val DownloadFileNameFormatKey = stringPreferencesKey("downloadFileNameFormat")
/** 写入标签信息（标题/歌手/专辑/歌词/封面）总开关 */
val WriteTagsEnabledKey = booleanPreferencesKey("writeTagsEnabled")
/** 下载同名文件时自动重命名（关闭则覆盖同名文件） */
val RenameSameFileKey = booleanPreferencesKey("renameSameFile")
/** 额外下载独立的 .lrc 歌词文件 */
val DownloadLyricsFileKey = booleanPreferencesKey("downloadLyricsFile")
/** 独立歌词文件编码：UTF-8 / GBK */
val LyricsEncodingKey = stringPreferencesKey("lyricsEncoding")
/** [nbx] 洛雪音源在线导入：记住上次填入的地址 */
val LxLastImportUrlKey = stringPreferencesKey("lxLastImportUrl")
/** [nbx] 洛雪音源在线导入：更新开关（同地址已存在时是否覆盖更新） */
val LxImportUpdateKey = booleanPreferencesKey("lxImportUpdate")
/** [nbx] 洛雪音源备份导出：记住上次导出的文件名 */
val LxBackupNameKey = stringPreferencesKey("lxBackupName")

/**
 * 电台 (Radio Browser)
 */
val RadioBitrateKey = stringPreferencesKey("radioBitrate")
val RadioCountryKey = stringPreferencesKey("radioCountry")
val RadioLanguageKey = stringPreferencesKey("radioLanguage")
val RadioLastStationUuidKey = stringPreferencesKey("radioLastStationUuid")
val RadioFavoritesKey = androidx.datastore.preferences.core.stringSetPreferencesKey("radioFavoriteUuids")
val RadioFavoriteStationsKey = stringPreferencesKey("radioFavoriteStations")
val RadioWakeLockKey = booleanPreferencesKey("radioWakeLock")
val RadioAutoReconnectKey = booleanPreferencesKey("radioAutoReconnect")
val RadioKeepAliveOnTaskClearKey = booleanPreferencesKey("radioKeepAliveOnTaskClear")



/**
 * Player & audio
 */
val AudioDecoderKey = intPreferencesKey("audioDecoder")
val AudioQualityKey = stringPreferencesKey("audioQuality")
val AudioOffloadKey = booleanPreferencesKey("enableOffload")
val AudioGaplessOffloadKey = booleanPreferencesKey("enableGaplessOffload")

val MaxQueuesKey = intPreferencesKey("maxQueues")
val PersistentQueueKey = booleanPreferencesKey("persistentQueue")

val SeekIncrementKey = stringPreferencesKey("seekIncrement")
val SkipSilenceKey = booleanPreferencesKey("skipSilence")
val SkipOnErrorKey = booleanPreferencesKey("skipOnError")
val PlaybackErrorDialogDismissedDayKey = longPreferencesKey("playbackErrorDialogDismissedDay")
val AudioNormalizationKey = booleanPreferencesKey("audioNormalization")
val AutoLoadMoreKey = booleanPreferencesKey("autoLoadMore")
val KeepAliveKey = booleanPreferencesKey("keepAlive")
val StopMusicOnTaskClearKey = booleanPreferencesKey("stopMusicOnTaskClear")

val PlayerVolumeKey = floatPreferencesKey("playerVolume")
val EqualizerEnabledKey = booleanPreferencesKey("equalizerEnabled")
val EqualizerPresetKey = stringPreferencesKey("equalizerPreset")
val RepeatModeKey = intPreferencesKey("repeatMode")
// [nbx v68] 随机播放作为全局持久偏好，与 RepeatModeKey 并列；不再只依附于队列对象
val ShuffleModeKey = booleanPreferencesKey("shuffleMode")
val LockQueueKey = booleanPreferencesKey("lockQueue")
val minPlaybackDurKey = intPreferencesKey("minPlaybackDur")


/**
 * Lyrics
 */
val ShowLyricsKey = booleanPreferencesKey("showLyrics")
val LyricsTextPositionKey = stringPreferencesKey("lyricsTextPosition")
val MultilineLrcKey = booleanPreferencesKey("multilineLrc")
val LyricTrimKey = booleanPreferencesKey("lyricTrim")
val LyricSourcePrefKey = booleanPreferencesKey("preferLocalLyrics")
/** [nbx v44] 歌词来源优先模式：内嵌/本地/在线，点击来源标签轮转 */
val LyricSourceModeKey = stringPreferencesKey("lyricSourceMode")
val LyricFontSizeKey = intPreferencesKey("lyricFontSize")
val LyricClickable = booleanPreferencesKey("lyricClickable")
val LyricKaraokeEnable = booleanPreferencesKey("lyricKaraokeEnable")
val LyricUpdateSpeed = stringPreferencesKey("lyricUpdateSpeed")
/** [nbx v56] 每首歌的歌词时间偏差（毫秒），格式 "songId=ms;songId=ms"，与写文件相互独立 */
val LyricOffsetMapKey = stringPreferencesKey("lyricOffsetMap")

/**
 * 悬浮歌词（桌面悬浮窗歌词）
 */
val FloatingLyricsEnabledKey = booleanPreferencesKey("floatingLyricsEnabled")
val FloatingLyricsFontSizeKey = floatPreferencesKey("floatingLyricsFontSize")
val FloatingLyricsColorKey = intPreferencesKey("floatingLyricsColor")
val FloatingLyricsXPercentKey = floatPreferencesKey("floatingLyricsXPercent")
val FloatingLyricsYPxKey = intPreferencesKey("floatingLyricsYPx")
val FloatingLyricsBackgroundAlphaKey = intPreferencesKey("floatingLyricsBackgroundAlpha")
val FloatingLyricsWidthDpKey = intPreferencesKey("floatingLyricsWidthDp")
val FloatingLyricsLeftAlignKey = booleanPreferencesKey("floatingLyricsLeftAlign")
val FloatingLyricsHideTranslationKey = booleanPreferencesKey("floatingLyricsHideTranslation")
val FloatingLyricsHideInPlayerKey = booleanPreferencesKey("floatingLyricsHideInPlayer")
val FloatingLyricsShowNextLineKey = booleanPreferencesKey("floatingLyricsShowNextLine")
/** [nbx v54] 悬浮歌词显示方式：true=整行垂直滚动，false=原淡入淡出 */
val FloatingLyricsScrollAnimKey = booleanPreferencesKey("floatingLyricsScrollAnim")


/**
 * Storage
 */
val DownloadExtraPathKey = stringPreferencesKey("dlExtraPath") // previously "downloadExtraPath"
val DownloadPathKey = stringPreferencesKey("dlPath") // previously "downloadPath"
val MaxImageCacheSizeKey = intPreferencesKey("maxImageCacheSize")
val MaxSongCacheSizeKey = intPreferencesKey("maxSongCacheSize")


/**
 * Privacy
 */
val PauseListenHistoryKey = booleanPreferencesKey("pauseListenHistory")
val PauseSearchHistoryKey = booleanPreferencesKey("pauseSearchHistory")
val EnableLrcLibKey = booleanPreferencesKey("enableLrcLib")


/**
 * Local library
 */
val LocalLibraryEnableKey = booleanPreferencesKey("localLibraryEnable")


/**
 * Local media scanner
 */
val AutomaticScannerKey = booleanPreferencesKey("autoLocalScanner")
val ScannerSensitivityKey = stringPreferencesKey("scannerSensitivity")
val ScannerImplKey = stringPreferencesKey("scannerImpl")
val ScannerStrictFilePathsKey = booleanPreferencesKey("scannerStrictFilePaths")
val ScannerStrictExtKey = booleanPreferencesKey("scannerStrictExt")

val ScanPathsKey = stringPreferencesKey("inclScanPaths") // previously "scanPaths"
val ExcludedScanPathsKey = stringPreferencesKey("exclScanPaths") // previously "excludedScanPaths"
// 隐藏的扫描文件夹（换行分隔的 SAF 目录 URI），由「隐藏文件夹」界面维护，扫描时整棵子树被跳过
val LastLocalScanKey = longPreferencesKey("lastLocalScan")

/**
 * Experimental settings
 */
val SwipeToSkipKey = booleanPreferencesKey("swipeToSkip")


/**
 * Non-settings UI preferences
 */
val SongSortTypeKey = stringPreferencesKey("songSortType")
val SongSortDescendingKey = booleanPreferencesKey("songSortDescending")
val FolderSortTypeKey = stringPreferencesKey("folderSortType")
val FolderSongSortTypeKey = stringPreferencesKey("folderSongSortType")
val FolderSongSortDescendingKey = booleanPreferencesKey("folderSongSortDescending")
val PlaylistSongSortTypeKey = stringPreferencesKey("playlistSongSortType")
val PlaylistSongSortDescendingKey = booleanPreferencesKey("playlistSongSortDescending")
val ArtistSortTypeKey = stringPreferencesKey("artistSortType")
val ArtistSortDescendingKey = booleanPreferencesKey("artistSortDescending")
val AlbumSortTypeKey = stringPreferencesKey("albumSortType")
val AlbumSortDescendingKey = booleanPreferencesKey("albumSortDescending")
val PlaylistSortTypeKey = stringPreferencesKey("playlistSortType")
val PlaylistSortDescendingKey = booleanPreferencesKey("playlistSortDescending")
val LibrarySortTypeKey = stringPreferencesKey("librarySortType")
val LibrarySortDescendingKey = booleanPreferencesKey("librarySortDescending")
val ArtistSongSortTypeKey = stringPreferencesKey("artistSongSortType")
val ArtistSongSortDescendingKey = booleanPreferencesKey("artistSongSortDescending")

val SongFilterKey = stringPreferencesKey("songFilter")
val ArtistFilterKey = stringPreferencesKey("artistFilter")
val ArtistViewTypeKey = stringPreferencesKey("artistViewType")
val AlbumFilterKey = stringPreferencesKey("albumFilter")
val PlaylistFilterKey = stringPreferencesKey("playlistFilter")
val AlbumViewTypeKey = stringPreferencesKey("albumViewType")
val PlaylistViewTypeKey = stringPreferencesKey("playlistViewType")
val LibraryFilterKey = stringPreferencesKey("libraryFilter")
val LibraryViewTypeKey = stringPreferencesKey("libraryViewType")

val PlaylistEditLockKey = booleanPreferencesKey("playlistEditLock")

val SearchSourceKey = stringPreferencesKey("searchSource")



/**
 * Misc
 */

// 更新检查独立保存缓存、弹窗与已读状态，不复用旧更新器的布尔标记。
val AppUpdateReleaseKey = stringPreferencesKey("appUpdateRelease")
val AppUpdateLastAttemptKey = longPreferencesKey("appUpdateLastAttempt")
val AppUpdateLastSuccessKey = longPreferencesKey("appUpdateLastSuccess")
val AppUpdatePromptedVersionKey = stringPreferencesKey("appUpdatePromptedVersion")
val AppUpdateViewedVersionKey = stringPreferencesKey("appUpdateViewedVersion")

/**
 * [nbx v65] WebDAV 备份与歌单同步
 */
val WebDavUrlKey = stringPreferencesKey("webdavUrl")
val WebDavUsernameKey = stringPreferencesKey("webdavUsername")
val WebDavAutoSyncKey = booleanPreferencesKey("webdavAutoSync")
val WebDavResumeModeKey = stringPreferencesKey("webdavResumeMode")
