package com.dd3boh.outertune.ui.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 播放页是否可见。悬浮歌词/胶囊在播放页打开时可以选择自动隐藏。
 */
object OverlayUiState {
    val playerVisible = MutableStateFlow(false)
}

/**
 * 权限授予、开关切换后通知正在运行的悬浮窗重新读取配置。
 */
object OverlayRefreshBus {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events = _events.asSharedFlow()

    fun ping() {
        _events.tryEmit(Unit)
    }
}

fun Context.canDrawOverlaysCompat(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(this) else true

fun Context.openOverlayPermissionSettings() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
    runCatching {
        startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
