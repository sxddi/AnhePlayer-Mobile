/*
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens.settings.fragments

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.SlimNavBarKey
import com.dd3boh.outertune.constants.ShowBitrateKey
import com.dd3boh.outertune.constants.PullToScanLibraryKey
import com.dd3boh.outertune.constants.SwipeToQueueHomeKey
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.utils.rememberPreference

@Composable
fun ColumnScope.AppearanceMiscFrag() {
    // [nbx v38] 「显示网易云推荐/酷狗专区/电台」已在设置主页的「内容与下载」分组提供，
    // 此处（外观页）原为重复项，故移除，仅保留细长导航栏开关。
    val (slimNav, onSlimNavChange) = rememberPreference(SlimNavBarKey, defaultValue = false)
    val (showBitrate, onShowBitrateChange) = rememberPreference(ShowBitrateKey, defaultValue = false)
    val (pullToScanLibrary, onPullToScanLibraryChange) = rememberPreference(PullToScanLibraryKey, defaultValue = true)
    val (swipeToQueueHome, onSwipeToQueueHomeChange) = rememberPreference(SwipeToQueueHomeKey, defaultValue = true)

    SwitchPreference(
        title = { Text(stringResource(R.string.slim_navbar_title)) },
        description = stringResource(R.string.slim_navbar_description),
        icon = { Icon(Icons.Rounded.MoreHoriz, null) },
        checked = slimNav,
        onCheckedChange = onSlimNavChange
    )

    // [nbx v42] 本地歌曲列表副标题尾部显示比特率
    SwitchPreference(
        title = { Text(stringResource(R.string.show_bitrate_title)) },
        description = stringResource(R.string.show_bitrate_description),
        icon = { Icon(Icons.Rounded.MoreHoriz, null) },
        checked = showBitrate,
        onCheckedChange = onShowBitrateChange
    )

    // [nbx v53] 媒体库页下拉保持 3 秒扫描本地媒体库
    SwitchPreference(
        title = { Text(stringResource(R.string.pull_to_scan_library_title)) },
        description = stringResource(R.string.pull_to_scan_library_description),
        icon = { Icon(Icons.Rounded.MoreHoriz, null) },
        checked = pullToScanLibrary,
        onCheckedChange = onPullToScanLibraryChange
    )

    // [nbx v46] 仅控制四主页的右滑加队列（左滑翻页不受影响）
    SwitchPreference(
        title = { Text(stringResource(R.string.swipe_to_queue_home_title)) },
        description = stringResource(R.string.swipe_to_queue_home_description),
        icon = { Icon(Icons.Rounded.MoreHoriz, null) },
        checked = swipeToQueueHome,
        onCheckedChange = onSwipeToQueueHomeChange
    )
}