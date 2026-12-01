/*
 * Copyright (C) 2025 O﻿ute﻿rTu﻿ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.component

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.SNACKBAR_VERY_SHORT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Swipe to perform an action. This supports one or two actions
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeToQueueBox(
    modifier: Modifier = Modifier,
    item: MediaItem,
    swipeEnabled: Boolean,
    snackbarHostState: SnackbarHostState? = null,
    /** 是否处于可翻页容器（主页面）：开启后左滑手势会让给父容器做原生跟手翻页，右滑仍是加入队列 */
    pagerSwipe: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val playerConnection = LocalPlayerConnection.current

    SwipeActionBox(
        firstAction = Pair(Icons.AutoMirrored.Rounded.PlaylistPlay, {
            playerConnection?.enqueueNext(item)
            coroutineScope.launch {
                snackbarHostState?.showSnackbar(
                    message = context.getString(
                        R.string.song_added_to_queue,
                        item.mediaMetadata.title
                    ),
                    withDismissAction = true,
                    duration = SnackbarDuration.Short
                )
            }
        }),
        secondAction = Pair(Icons.AutoMirrored.Rounded.PlaylistAdd, {
            playerConnection?.enqueueEnd(item)
            coroutineScope.launch {
                val job = launch {
                    snackbarHostState?.showSnackbar(
                        message = context.getString(
                            R.string.song_added_to_queue_end,
                            item.mediaMetadata.title
                        ),
                        withDismissAction = true,
                        duration = SnackbarDuration.Indefinite
                    )
                }
                delay(SNACKBAR_VERY_SHORT)
                job.cancel()
            }
        }),
        enabled = swipeEnabled,
        pagerSwipe = pagerSwipe,
        modifier = modifier,
        content = content
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeActionBox(
    firstAction: Pair<ImageVector, () -> Unit>,
    modifier: Modifier = Modifier,
    secondAction: Pair<ImageVector, () -> Unit>? = null,
    enabled: Boolean = true,
    /** 处于主页面翻页容器时开启：左滑手势让给父容器做原生跟手翻页，右滑仍是加入队列 */
    pagerSwipe: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!enabled) {
        Box { content() }
        return
    }

    BoxWithConstraints {
        val haptic = LocalHapticFeedback.current
        val coroutineScope = rememberCoroutineScope()

        val defaultActionSize = 150.dp
        val tightnessFactor = 200f

        val swipeOffset = remember { mutableFloatStateOf(0f) }
        val progress = remember { mutableIntStateOf(0) }
        val screenWidth = maxWidth
        val firstThreshold = (screenWidth * 0.4f).value
        val secondThreshold = (screenWidth * 0.8f).value

        fun fireAction(full: Boolean) {
            if (full) {
                if (secondAction == null) firstAction.second.invoke()
                else secondAction.second.invoke()
            } else {
                firstAction.second.invoke()
            }
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            resetDrag(coroutineScope, swipeOffset)
        }

        // 共享的前景 + 背景渲染
        val render: @Composable BoxScope.() -> Unit = {
            // Background for the swipe actions
            if (swipeOffset.floatValue >= firstThreshold) {
                if (progress.intValue != 1) {
                    if (swipeOffset.floatValue < secondThreshold) {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        progress.intValue = 1
                    }
                }
            }
            if (swipeOffset.floatValue > 0f) {
                if (secondAction != null && swipeOffset.floatValue >= secondThreshold) {
                    if (progress.intValue < 2) {
                        haptic.performHapticFeedback(HapticFeedbackType.Reject)
                    }
                    progress.intValue = 2
                }
                if (swipeOffset.floatValue < firstThreshold) {
                    progress.intValue = 0
                }

                DragActionIcon(
                    color = MaterialTheme.colorScheme.primary,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    icon = firstAction.first,
                    modifier = Modifier
                        .alpha(if (progress.intValue == 1) 1f else 0.6f)
                        .width(defaultActionSize)
                        .fillMaxHeight()
                        .align(Alignment.CenterStart)
                        .offset {
                            IntOffset((-screenWidth.value + swipeOffset.floatValue).roundToInt(), 0)
                        }
                )

                secondAction?.let {
                    DragActionIcon(
                        color = MaterialTheme.colorScheme.secondary,
                        tint = MaterialTheme.colorScheme.onSecondary,
                        icon = it.first,
                        modifier = Modifier
                            .alpha(if (progress.intValue == 2) 1f else 0.6f)
                            .width(defaultActionSize)
                            .fillMaxHeight()
                            .align(Alignment.CenterStart)
                            .offset {
                                val x = -screenWidth.value + swipeOffset.floatValue
                                val size = defaultActionSize.value
                                IntOffset(
                                    ((x - (x * x / tightnessFactor)) - (size * 0.9)
                                        .coerceIn(0.0, size.toDouble())).roundToInt(), 0
                                )
                            }
                    )
                }
            }

            // Foreground content
            Box(
                modifier = Modifier
                    .offset { IntOffset(swipeOffset.floatValue.roundToInt(), 0) }
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
                content = content
            )
        }

        if (pagerSwipe) {
            // 主页面：自定义手势按方向分流
            //  - 右滑（dx>0）：本组件消费，做"加入队列"跟手位移
            //  - 左滑（dx<0）/纵向：不消费，交给父级 HorizontalPager / LazyColumn 原生接管，
            //    从而实现整页跟手滑动的顺滑手感
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var decided = false
                            var rightDrag = false
                            var lastX = down.position.x

                            // 阶段①：越过 touch slop 后判定方向
                            while (!decided) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (kotlin.math.abs(dx) >= viewConfiguration.touchSlop ||
                                    kotlin.math.abs(dy) >= viewConfiguration.touchSlop
                                ) {
                                    decided = true
                                    rightDrag = dx > 0 && kotlin.math.abs(dx) > kotlin.math.abs(dy)
                                    if (rightDrag) {
                                        change.consume()
                                        lastX = change.position.x
                                        swipeOffset.floatValue = dx.coerceAtMost(screenWidth.value)
                                    }
                                }
                            }

                            // 左滑 / 纵向：完全不消费，父容器原生处理
                            if (!rightDrag) return@awaitEachGesture

                            // 阶段②：右滑跟手
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                val dx = change.position.x - lastX
                                lastX = change.position.x
                                if (change.pressed) {
                                    change.consume()
                                    swipeOffset.floatValue =
                                        (swipeOffset.floatValue + dx).coerceIn(0f, screenWidth.value)
                                } else {
                                    break
                                }
                            }

                            // 阶段③：松手后按阈值触发动作
                            when {
                                swipeOffset.floatValue >= secondThreshold -> fireAction(true)
                                swipeOffset.floatValue >= firstThreshold -> fireAction(false)
                                else -> resetDrag(coroutineScope, swipeOffset)
                            }
                        }
                    },
                content = render
            )
        } else {
            // 其它页面：保持原样，仅支持右滑加入队列
            val draggableState = rememberDraggableState { delta ->
                swipeOffset.floatValue = (swipeOffset.floatValue + delta).coerceIn(0f, screenWidth.value)
            }
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .draggable(
                        orientation = Orientation.Horizontal,
                        state = draggableState,
                        onDragStopped = {
                            when {
                                swipeOffset.floatValue >= secondThreshold -> fireAction(true)
                                swipeOffset.floatValue >= firstThreshold -> fireAction(false)
                                else -> resetDrag(coroutineScope, swipeOffset)
                            }
                        }
                    ),
                content = render
            )
        }
    }
}

private fun resetDrag(scope: CoroutineScope, offset: MutableState<Float>) {
    scope.launch {
        animate(
            initialValue = offset.value,
            targetValue = 0f,
            animationSpec = tween<Float>(durationMillis = 500) // slowSnapAnimationSpec
        ) { value, _ ->
            offset.value = value
        }
    }
}


@Composable
fun DragActionIcon(
    modifier: Modifier,
    color: Color,
    tint: Color,
    icon: ImageVector
) {
    Box(
        modifier = modifier.background(color),
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.End,
        ) {
            Icon(
                modifier = Modifier
                    .padding(vertical = 5.dp)
                    .padding(horizontal = 10.dp)
                    .size(50.dp),
                imageVector = icon,
                contentDescription = null,
                tint = tint
            )
        }
    }
}
