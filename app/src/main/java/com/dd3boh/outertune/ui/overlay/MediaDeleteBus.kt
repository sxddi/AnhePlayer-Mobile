package com.dd3boh.outertune.ui.overlay

import android.net.Uri
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * [nbx v62] 请求系统「删除媒体文件」授权框（MediaStore.createDeleteRequest）。
 *
 * 菜单项点击后 composable 通常立即 dismiss，若把 ActivityResultLauncher 挂在 composable 上，
 * 回调可能因 composition 销毁而丢失。因此：
 * 由 MainActivity 在 Activity 级注册 launcher，通过本总线接收请求，保证回调可靠执行。
 */
object MediaDeleteBus {
    data class Request(
        val uri: Uri,
        /** true=用户在系统框中点了允许（文件已被系统删除）；false=用户取消 */
        val onResult: (Boolean) -> Unit,
    )

    private val _requests = MutableSharedFlow<Request>(extraBufferCapacity = 4)
    val requests = _requests.asSharedFlow()

    fun request(uri: Uri, onResult: (Boolean) -> Unit) {
        _requests.tryEmit(Request(uri, onResult))
    }
}
