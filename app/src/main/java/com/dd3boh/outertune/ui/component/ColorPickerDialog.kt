package com.dd3boh.outertune.ui.component

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * [nbx v65] 全色域取色板：Hex 输入 + SV 拾色面板 + 色相滑块 + 透明度滑块 + 恢复默认。
 * 颜色以 ARGB Int 形式返回，与悬浮歌词颜色偏好（FloatingLyricsColorKey）直接兼容。
 */
@Composable
fun ColorPickerDialog(
    initialColor: Int,
    defaultColor: Int = 0xFFFFFFFF.toInt(),
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    // 拆成 HSV（h:0-360, s:0-1, v:0-1）与 alpha(0-1)
    val hsv = FloatArray(3).also { AndroidColor.colorToHSV(initialColor, it) }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var saturation by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    var alpha by remember { mutableFloatStateOf(AndroidColor.alpha(initialColor) / 255f) }

    var hexText by remember { mutableStateOf(argbToHex(initialColor)) }
    var hexError by remember { mutableStateOf(false) }

    // 由当前 HSV + alpha 合成 ARGB Int
    fun currentColor(): Int {
        val base = AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value))
        return AndroidColor.argb((alpha * 255).roundToInt().coerceIn(0, 255),
            AndroidColor.red(base), AndroidColor.green(base), AndroidColor.blue(base))
    }

    fun syncHexFromState() {
        hexText = argbToHex(currentColor())
        hexError = false
    }

    fun applyHex(text: String): Boolean {
        val parsed = parseHex(text) ?: return false
        val a = AndroidColor.alpha(parsed) / 255f
        val arr = FloatArray(3).also { AndroidColor.colorToHSV(parsed, it) }
        alpha = a
        hue = arr[0]
        saturation = arr[1]
        value = arr[2]
        hexError = false
        return true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("文字颜色") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Hex 输入 + 预览色块
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = hexText,
                        onValueChange = {
                            hexText = it
                            hexError = parseHex(it) == null
                        },
                        label = { Text("Hex") },
                        singleLine = true,
                        isError = hexError,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (!hexError) applyHex(hexText) }),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(currentColor()))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    )
                }

                Spacer(Modifier.height(16.dp))

                // SV 拾色面板：横轴饱和度、纵轴明度（顶部亮、底部暗）
                val pureHueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .pointerInput(hue) {
                            val applySV: (Offset) -> Unit = { offset ->
                                saturation = (offset.x / size.width).coerceIn(0f, 1f)
                                value = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                syncHexFromState()
                            }
                            detectDragGestures(
                                onDragStart = { offset -> applySV(offset) },
                                onDrag = { change, _ ->
                                    change.consume()
                                    applySV(change.position)
                                },
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawSvPanel(pureHueColor)
                        val x = saturation * size.width
                        val y = (1f - value) * size.height
                        drawCircle(Color.White, radius = 10.dp.toPx(), center = Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
                        drawCircle(Color.Black, radius = 8.dp.toPx(), center = Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 色相滑块
                Text("色相", style = MaterialTheme.typography.labelLarge)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset -> hue = (offset.x / size.width * 360f).coerceIn(0f, 360f); syncHexFromState() },
                                onDrag = { change, _ ->
                                    change.consume()
                                    hue = (change.position.x / size.width * 360f).coerceIn(0f, 360f)
                                    syncHexFromState()
                                },
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val hueColors = listOf(
                            Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
                        )
                        drawRect(Brush.horizontalGradient(hueColors))
                        val x = hue / 360f * size.width
                        drawCircle(Color.White, radius = 12.dp.toPx(), center = Offset(x, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 透明度滑块：棋盘底 + 颜色渐变
                Text("透明度", style = MaterialTheme.typography.labelLarge)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset -> alpha = (offset.x / size.width).coerceIn(0f, 1f); syncHexFromState() },
                                onDrag = { change, _ ->
                                    change.consume()
                                    alpha = (change.position.x / size.width).coerceIn(0f, 1f)
                                    syncHexFromState()
                                },
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawCheckerBoard(this)
                        val opaque = Color(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value)))
                        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, opaque)))
                        val x = alpha * size.width
                        drawCircle(Color.White, radius = 12.dp.toPx(), center = Offset(x, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
                    }
                }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = {
                        alpha = 1f
                        val arr = FloatArray(3).also { AndroidColor.colorToHSV(defaultColor, it) }
                        hue = arr[0]; saturation = arr[1]; value = arr[2]
                        syncHexFromState()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("恢复默认")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(currentColor()) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun updateSV(
    offset: Offset,
    size: Size,
    saturationSetter: (Float) -> Unit,
    valueSetter: (Float) -> Unit,
    after: () -> Unit,
) {
    val s = (offset.x / size.width).coerceIn(0f, 1f)
    val v = (1f - offset.y / size.height).coerceIn(0f, 1f)
    saturationSetter(s)
    valueSetter(v)
    after()
}

private fun DrawScope.drawSvPanel(pureHue: Color) {
    drawRect(pureHue)
    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.Transparent)))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
}

private fun DrawScope.drawCheckerBoard(scope: DrawScope) {
    val cell = 8.dp.toPx()
    var row = 0
    var y = 0f
    while (y < size.height) {
        var col = 0
        var x = 0f
        while (x < size.width) {
            val dark = (row + col) % 2 == 0
            drawRect(
                if (dark) Color(0xFFBDBDBD) else Color.White,
                topLeft = Offset(x, y),
                size = Size(cell, cell),
            )
            x += cell
            col++
        }
        y += cell
        row++
    }
}

private fun argbToHex(color: Int): String {
    val a = AndroidColor.alpha(color)
    val r = AndroidColor.red(color)
    val g = AndroidColor.green(color)
    val b = AndroidColor.blue(color)
    return if (a == 255) {
        String.format("#%02X%02X%02X", r, g, b)
    } else {
        String.format("#%02X%02X%02X%02X", a, r, g, b)
    }
}

private fun parseHex(text: String): Int? {
    val raw = text.trim().removePrefix("#")
    return try {
        when (raw.length) {
            6 -> AndroidColor.rgb(
                raw.substring(0, 2).toInt(16),
                raw.substring(2, 4).toInt(16),
                raw.substring(4, 6).toInt(16),
            )
            8 -> AndroidColor.argb(
                raw.substring(0, 2).toInt(16),
                raw.substring(2, 4).toInt(16),
                raw.substring(4, 6).toInt(16),
                raw.substring(6, 8).toInt(16),
            )
            else -> null
        }
    } catch (e: Exception) {
        null
    }
}
