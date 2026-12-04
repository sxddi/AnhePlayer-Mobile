package com.dd3boh.outertune.ui.screens.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.FloatingLyricsColorKey
import com.dd3boh.outertune.constants.FloatingLyricsBackgroundAlphaKey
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
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.ui.component.ColorPickerDialog
import com.dd3boh.outertune.ui.component.ColumnWithContentPadding
import com.dd3boh.outertune.ui.component.ListPreference
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.overlay.OverlayRefreshBus
import com.dd3boh.outertune.ui.overlay.canDrawOverlaysCompat
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.utils.rememberPreference
import kotlin.math.roundToInt

private val lyricColors = listOf(
    "白色" to 0xFFFFFFFF.toInt(),
    "黑色" to 0xFF000000.toInt(),
    "粉色" to 0xFFFF7AB6.toInt(),
    "红色" to 0xFFFF5B5B.toInt(),
    "橙色" to 0xFFFFA24C.toInt(),
    "黄色" to 0xFFFFE066.toInt(),
    "绿色" to 0xFF7EE787.toInt(),
    "青色" to 0xFF66E0E0.toInt(),
    "蓝色" to 0xFF7FB8FF.toInt(),
    "紫色" to 0xFFB79CFF.toInt(),
    // 深浅背景通用色：亮度居中、饱和度高，白底黑底上都清晰
    "琥珀" to 0xFFFFAB00.toInt(),
    "珊瑚" to 0xFFFF6F61.toInt(),
    "青绿" to 0xFF00BFA5.toInt(),
    "湖蓝" to 0xFF2979FF.toInt(),
    "紫红" to 0xFFD500F9.toInt(),
    "草绿" to 0xFF64DD17.toInt(),
    "深灰" to 0xFF555555.toInt(),
    "亮灰" to 0xFFCCCCCC.toInt(),
)

/**
 * 悬浮窗状态栏歌词设置，条目与桌面歌词工具保持一致：
 * 开关 → 位置 → 样式 → 显示规则。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FloatingLyricsSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val context = LocalContext.current
    var permissionGranted by remember { mutableStateOf(context.canDrawOverlaysCompat()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        permissionGranted = context.canDrawOverlaysCompat()
        OverlayRefreshBus.ping()
    }

    val (enabled, onEnabledChange) = rememberPreference(FloatingLyricsEnabledKey, false)
    val (fontSize, onFontSizeChange) = rememberPreference(FloatingLyricsFontSizeKey, 17f)
    val (color, onColorChange) = rememberPreference(FloatingLyricsColorKey, 0xFFFFFFFF.toInt())
    // [nbx v65] 取色板弹窗状态
    var showColorPicker by remember { mutableStateOf(false) }
    val (xPercent, onXPercentChange) = rememberPreference(FloatingLyricsXPercentKey, 50f)
    val (yPx, onYPxChange) = rememberPreference(FloatingLyricsYPxKey, 0)
    val (bgAlpha, onBgAlphaChange) = rememberPreference(FloatingLyricsBackgroundAlphaKey, 51)
    val (widthDp, onWidthChange) = rememberPreference(FloatingLyricsWidthDpKey, 240)
    val (leftAlign, onLeftAlignChange) = rememberPreference(FloatingLyricsLeftAlignKey, false)
    val (hideTranslation, onHideTranslationChange) = rememberPreference(FloatingLyricsHideTranslationKey, true)
    val (showNextLine, onShowNextLineChange) = rememberPreference(FloatingLyricsShowNextLineKey, true)
    val (scrollAnim, onScrollAnimChange) = rememberPreference(FloatingLyricsScrollAnimKey, false)
    val (hideInPlayer, onHideInPlayerChange) = rememberPreference(FloatingLyricsHideInPlayerKey, true)

    ColumnWithContentPadding(
        modifier = Modifier.fillMaxHeight(),
        columnModifier = Modifier
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        PreferenceGroupTitle(title = "悬浮窗状态栏歌词")

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = { Text("显示悬浮窗状态栏歌词") },
                description = if (enabled) {
                    "播放时在桌面/其他应用上方显示当前歌词，可在设置中随时调整样式"
                } else {
                    "关闭后仅在播放页内显示歌词"
                },
                checked = enabled,
                onCheckedChange = { value ->
                    onEnabledChange(value)
                    if (value && !permissionGranted) {
                        permissionLauncher.launch(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:${context.packageName}"),
                            )
                        )
                    }
                    OverlayRefreshBus.ping()
                },
            )
            if (!permissionGranted) {
                PreferenceEntry(
                    title = { Text("授予「显示在其他应用上层」权限") },
                    description = "系统限制，悬浮歌词需要此权限才能在桌面显示",
                    onClick = {
                        permissionLauncher.launch(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:${context.packageName}"),
                            )
                        )
                    },
                    trailingContent = {
                        Text("去授权", color = MaterialTheme.colorScheme.primary)
                    },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        PreferenceGroupTitle(title = "位置")

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            SliderRow(
                label = "左右位置",
                valueText = "${xPercent.roundToInt()} %",
                value = xPercent,
                valueRange = 0f..100f,
                onValueChange = { onXPercentChange(it); OverlayRefreshBus.ping() },
            )
            SliderRow(
                label = "上下位置",
                valueText = "$yPx px",
                value = yPx.toFloat(),
                valueRange = -40f..320f,
                onValueChange = { onYPxChange(it.roundToInt()); OverlayRefreshBus.ping() },
            )
            SliderRow(
                label = "宽度",
                valueText = "$widthDp dp",
                value = widthDp.toFloat(),
                valueRange = 120f..360f,
                onValueChange = { onWidthChange(it.roundToInt()); OverlayRefreshBus.ping() },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = {
                    onXPercentChange(50f)
                    onYPxChange(0)
                    onWidthChange(240)
                    OverlayRefreshBus.ping()
                }) {
                    Text("恢复默认位置")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        PreferenceGroupTitle(title = "样式")

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            SliderRow(
                label = "大小",
                valueText = "%.1f sp".format(fontSize),
                value = fontSize,
                valueRange = 10f..32f,
                onValueChange = { onFontSizeChange(it); OverlayRefreshBus.ping() },
            )
            SliderRow(
                label = "背景透明度",
                valueText = if (bgAlpha == 0) "无背景" else "${(bgAlpha * 100 / 255)} %",
                value = bgAlpha.toFloat(),
                valueRange = 0f..255f,
                onValueChange = { onBgAlphaChange(it.roundToInt()); OverlayRefreshBus.ping() },
            )

            // [nbx v65] 文字颜色改为全色域取色板入口（Hex/SV/色相/透明度/恢复默认）
            PreferenceEntry(
                title = { Text("文字颜色") },
                description = "点击查看取色板，可选任意颜色与透明度",
                onClick = { showColorPicker = true },
                trailingContent = {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(color))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                    )
                },
            )

            SwitchPreference(
                title = { Text("歌词文本居左对齐") },
                description = "关闭时歌词居中显示",
                checked = leftAlign,
                onCheckedChange = { onLeftAlignChange(it); OverlayRefreshBus.ping() },
            )
            SwitchPreference(
                title = { Text("显示下一句歌词") },
                description = "在当前歌词下方以半透明小字提示下一句",
                checked = showNextLine,
                onCheckedChange = { onShowNextLineChange(it); OverlayRefreshBus.ping() },
            )
            // [nbx v62] 歌词显示方式由开关改为单选选项
            ListPreference(
                title = { Text("歌词显示方式") },
                selectedValue = scrollAnim,
                values = listOf(false, true),
                valueText = { if (it) "整行滚动（上滑消失/滑入）" else "淡入淡出（原效果）" },
                onValueSelected = { onScrollAnimChange(it); OverlayRefreshBus.ping() },
            )
            SwitchPreference(
                title = { Text("不显示翻译") },
                description = "开启后只显示原文歌词",
                checked = hideTranslation,
                onCheckedChange = { onHideTranslationChange(it); OverlayRefreshBus.ping() },
            )
            SwitchPreference(
                title = { Text("在播放界面隐藏") },
                description = "打开播放页时自动收起悬浮歌词，退出后恢复",
                checked = hideInPlayer,
                onCheckedChange = { onHideInPlayerChange(it); OverlayRefreshBus.ping() },
            )
        }

        Spacer(Modifier.height(16.dp))
        PreferenceGroupTitle(title = "预览")

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF20242C))
                    .padding(vertical = 26.dp, horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val base = TextStyle(
                        fontSize = fontSize.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(color),
                    )
                    Box {
                        Text(
                            text = "黄昏伴奏 · 周传雄",
                            style = base,
                        )
                    }
                    if (showNextLine) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "依然记得从你口中说出再见",
                            style = TextStyle(
                                fontSize = (fontSize * 0.86f).sp,
                                color = Color(color).copy(alpha = 0.5f),
                            ),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(48.dp))
    }

    TopAppBar(
        title = { Text("悬浮窗状态栏歌词") },
        navigationIcon = {
            IconButton(
                onClick = navController::navigateUp,
                onLongClick = navController::backToMain,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
            }
        },
        windowInsets = TopBarInsets,
        scrollBehavior = scrollBehavior,
    )

    // [nbx v65] 全色域取色板
    if (showColorPicker) {
        ColorPickerDialog(
            initialColor = color,
            onDismiss = { showColorPicker = false },
            onConfirm = { picked ->
                onColorChange(picked)
                OverlayRefreshBus.ping()
                showColorPicker = false
            },
        )
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
    }
}
