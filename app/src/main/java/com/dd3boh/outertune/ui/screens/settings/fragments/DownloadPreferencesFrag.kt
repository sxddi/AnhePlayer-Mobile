/*
 * [nbx] 下载偏好设置：归类放置下载格式、写入标签、重命名、歌词文件等选项。
 */
package com.dd3boh.outertune.ui.screens.settings.fragments

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.dd3boh.outertune.constants.DownloadFileNameFormatKey
import com.dd3boh.outertune.constants.DownloadLyricsFileKey
import com.dd3boh.outertune.constants.LyricsEncodingKey
import com.dd3boh.outertune.constants.RenameSameFileKey
import com.dd3boh.outertune.constants.WriteTagsEnabledKey
import com.dd3boh.outertune.ui.component.ListPreference
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.utils.rememberPreference

/**
 * 下载相关偏好，统一归类到「设置 → 存储与下载」。
 * 包含：下载记录、下载格式、写入标签信息、重命名相同文件、下载歌词文件、歌词编码。
 */
@Composable
fun DownloadPreferencesFrag(navController: NavController) {
    // 下载格式：歌名 / 歌名 - 歌手 / 歌手 - 歌名
    val (fileNameFormat, onFileNameFormatChange) = rememberPreference(
        DownloadFileNameFormatKey, "title"
    )
    ListPreference(
        title = { Text("下载格式") },
        icon = { Icon(Icons.Rounded.Download, null) },
        selectedValue = fileNameFormat,
        values = listOf("title", "title_artist", "artist_title"),
        valueText = {
            when (it) {
                "title_artist" -> "歌名 - 歌手"
                "artist_title" -> "歌手 - 歌名"
                else -> "歌名"
            }
        },
        onValueSelected = onFileNameFormatChange,
    )

    // 写入标签信息（标题/歌手/专辑/歌词/封面）
    val (writeTags, onWriteTagsChange) = rememberPreference(WriteTagsEnabledKey, true)
    SwitchPreference(
        title = { Text("写入标签信息") },
        description = "下载后写入标题/歌手/专辑/歌词/封面；写入失败会弹窗提示",
        icon = { Icon(Icons.Rounded.Edit, null) },
        checked = writeTags,
        onCheckedChange = onWriteTagsChange,
    )

    // 重命名相同文件：当前下载后端遇同名由系统自动加序号，开关保留以对齐设置项
    val (renameSame, onRenameSameChange) = rememberPreference(RenameSameFileKey, true)
    SwitchPreference(
        title = { Text("重命名相同文件") },
        description = "下载同名歌曲时自动改名保存，避免覆盖已有文件",
        icon = { Icon(Icons.Rounded.Description, null) },
        checked = renameSame,
        onCheckedChange = onRenameSameChange,
    )

    // 下载歌词文件（独立 .lrc）
    val (downloadLrc, onDownloadLrcChange) = rememberPreference(DownloadLyricsFileKey, false)
    SwitchPreference(
        title = { Text("下载歌词文件") },
        description = "同时在下载目录生成同名 .lrc 歌词文件",
        icon = { Icon(Icons.Rounded.TextFields, null) },
        checked = downloadLrc,
        onCheckedChange = onDownloadLrcChange,
    )

    // 歌词编码（仅在下载歌词文件时生效）
    val (lyricsEncoding, onLyricsEncodingChange) = rememberPreference(LyricsEncodingKey, "UTF-8")
    ListPreference(
        title = { Text("歌词编码") },
        icon = { Icon(Icons.Rounded.TextFields, null) },
        selectedValue = lyricsEncoding,
        values = listOf("UTF-8", "GBK"),
        valueText = { it },
        onValueSelected = onLyricsEncodingChange,
        isEnabled = downloadLrc,
    )
}
