package com.dd3boh.outertune.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Switch
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.DownloadQualityKey
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxBackupNameKey
import com.dd3boh.outertune.constants.LxImportUpdateKey
import com.dd3boh.outertune.constants.LxLastImportUrlKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceNameKey
import com.dd3boh.outertune.constants.LxSourceQualityKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.source.SourceBackup
import com.dd3boh.outertune.source.lx.LxSourceInstaller
import com.dd3boh.outertune.source.lx.LxSourceItem
import com.dd3boh.outertune.source.lx.LxSourceNameResolver
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.ui.component.ColumnWithContentPadding
import com.dd3boh.outertune.ui.component.ListPreference
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LxSourceSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val context = LocalContext.current
    val snackbarHostState = LocalSnackbarHostState.current
    val coroutineScope = rememberCoroutineScope()

    val (sourceListJson, onSourceListChange) = rememberPreference(LxSourceListKey, "")
    val (activeSourceId, onActiveSourceIdChange) = rememberPreference(LxActiveSourceIdKey, "")
    val (legacyScript, onLegacyScriptChange) = rememberPreference(LxSourceScriptKey, "")
    val (legacyName, onLegacyNameChange) = rememberPreference(LxSourceNameKey, "")
    val (quality, onQualityChange) = rememberPreference(LxSourceQualityKey, "320k")
    val (downloadQuality, onDownloadQualityChange) = rememberPreference(DownloadQualityKey, "320k")

    var showUrlDialog by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }

    // [nbx] 在线导入：保留上次填入的地址 + 更新开关
    val (lastImportUrl, onLastImportUrlChange) = rememberPreference(LxLastImportUrlKey, "")
    val (importUpdate, onImportUpdateChange) = rememberPreference(LxImportUpdateKey, true)
    val (backupName, onBackupNameChange) = rememberPreference(LxBackupNameKey, "lx-sources-backup.json")

    // 内存反序列化多音源列表，兼容旧的单个音源自动迁移
    val sourceList = remember(sourceListJson, legacyScript, legacyName) {
        if (sourceListJson.isNotBlank()) {
            runCatching {
                lxJson.decodeFromString<List<LxSourceItem>>(sourceListJson)
            }.getOrDefault(emptyList())
        } else if (legacyScript.isNotBlank()) {
            val name = legacyName.takeIf { it.isNotBlank() }
                ?: LxSourceNameResolver.resolve(legacyScript)
            listOf(
                LxSourceItem(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    script = legacyScript,
                    version = LxSourceNameResolver.parseMeta(legacyScript).version,
                )
            )
        } else {
            emptyList()
        }
    }

    // [nbx] 备份导出：CreateDocument 让用户选保存位置
    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(SourceBackup.MIME),
    ) { uri ->
        if (uri != null) {
            val json = SourceBackup.exportLx(sourceList)
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(json.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                coroutineScope.launch { snackbarHostState.showSnackbar("已导出 ${sourceList.size} 个音源") }
            }.onFailure { e ->
                coroutineScope.launch { snackbarHostState.showSnackbar("导出失败：${e.message}") }
            }
        }
    }
    // [nbx] 备份恢复：OpenDocument 选择备份 JSON
    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                runCatching { SourceBackup.importLx(text) }
                    .onSuccess { restored ->
                        if (restored.isEmpty()) {
                            coroutineScope.launch { snackbarHostState.showSnackbar("备份文件中没有音源") }
                        } else {
                            val merged = (restored + sourceList)
                                .distinctBy { it.url?.takeIf { u -> u.isNotBlank() } ?: it.script }
                            onSourceListChange(lxJson.encodeToString(merged))
                            coroutineScope.launch { snackbarHostState.showSnackbar("已恢复 ${restored.size} 个音源（合并去重）") }
                        }
                    }
                    .onFailure { e ->
                        coroutineScope.launch { snackbarHostState.showSnackbar("恢复失败：${e.message}") }
                    }
            }
        }
    }

    // 首次迁移旧音源持久化
    LaunchedEffect(sourceList) {
        if (sourceListJson.isBlank() && sourceList.isNotEmpty()) {
            onSourceListChange(lxJson.encodeToString(sourceList))
            if (activeSourceId.isBlank()) {
                onActiveSourceIdChange(sourceList.first().id)
            }
        }
    }

    // 保存/追加新音源（按 id / 地址 / 脚本去重，更新模式复用 id 时不会留下重复项）
    val addOrUpdateSource: (LxSourceItem) -> Unit = { newItem ->
        val updated = sourceList.filter { old ->
            old.id != newItem.id &&
                old.script != newItem.script &&
                (newItem.url.isNullOrBlank() || old.url != newItem.url)
        }.toMutableList()
        updated.add(0, newItem)
        val serialized = lxJson.encodeToString(updated)
        onSourceListChange(serialized)
        onActiveSourceIdChange(newItem.id)
        onLegacyScriptChange(newItem.script)
        onLegacyNameChange(newItem.name)
        coroutineScope.launch {
            snackbarHostState.showSnackbar("已导入并启用音源：${newItem.name}")
        }
    }

    // 切换当前激活音源
    val switchActiveSource: (LxSourceItem) -> Unit = { item ->
        onActiveSourceIdChange(item.id)
        onLegacyScriptChange(item.script)
        onLegacyNameChange(item.name)
        coroutineScope.launch {
            snackbarHostState.showSnackbar("已切换为当前音源：${item.name}")
        }
    }

    // 删除音源
    val deleteSource: (LxSourceItem) -> Unit = { item ->
        val updated = sourceList.filter { it.id != item.id }
        onSourceListChange(lxJson.encodeToString(updated))
        if (activeSourceId == item.id) {
            val nextActive = updated.firstOrNull()
            if (nextActive != null) {
                onActiveSourceIdChange(nextActive.id)
                onLegacyScriptChange(nextActive.script)
                onLegacyNameChange(nextActive.name)
            } else {
                onActiveSourceIdChange("")
                onLegacyScriptChange("")
                onLegacyNameChange("")
            }
        }
        coroutineScope.launch {
            snackbarHostState.showSnackbar("已移除音源：${item.name}")
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val script = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!script.isNullOrBlank()) {
                val resolvedName = LxSourceNameResolver.resolve(script, uri.lastPathSegment.orEmpty())
                val meta = LxSourceNameResolver.parseMeta(script)
                val newItem = LxSourceItem(
                    id = UUID.randomUUID().toString(),
                    name = resolvedName,
                    script = script,
                    version = meta.version,
                )
                addOrUpdateSource(newItem)
            }
        }
    }

    ColumnWithContentPadding(
        modifier = Modifier.fillMaxHeight(),
        columnModifier = Modifier
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        PreferenceGroupTitle(title = "导入音源")

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            PreferenceEntry(
                title = { Text("导入本地音源脚本") },
                description = "选择本地 .js 脚本，名称将自动与检测页面保持一致",
                icon = { Icon(Icons.Rounded.AudioFile, null) },
                onClick = { launcher.launch(arrayOf("application/javascript", "text/javascript", "text/plain", "*/*")) },
            )
            PreferenceEntry(
                title = { Text("从在线链接导入") },
                description = if (isDownloading) "正在下载音源脚本…" else "粘贴指向 .js 音源脚本的 http/https 链接",
                icon = { Icon(Icons.Rounded.Link, null) },
                onClick = { if (!isDownloading) showUrlDialog = true },
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "已导入音源 (${sourceList.size})")

        if (sourceList.isEmpty()) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "尚未导入音源，请通过上方入口导入本地或在线音源脚本",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                sourceList.forEachIndexed { index, item ->
                    val isActive = item.id == activeSourceId || (activeSourceId.isBlank() && index == 0)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (!isActive) switchActiveSource(item) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )

                                if (isActive) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text(
                                            text = "使用中",
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }

                            if (!item.version.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "版本：v${item.version.removePrefix("v").removePrefix("V")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // 切换按钮
                        if (!isActive) {
                            FilledTonalButton(
                                onClick = { switchActiveSource(item) },
                                modifier = Modifier.height(34.dp),
                                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                            ) {
                                Icon(
                                    Icons.Rounded.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("切换", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        // 删除按钮
                        IconButton(
                            onClick = { deleteSource(item) },
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    if (index < sourceList.size - 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "音质偏好")

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            ListPreference(
                title = {
                    Column {
                        Text("默认音质（试听）")
                        Text(
                            text = "在线播放歌曲时使用的音质，仅影响试听；下载不受此项控制",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                icon = { Icon(Icons.Rounded.HighQuality, null) },
                selectedValue = quality,
                values = listOf("128k", "320k", "flac", "flac24bit"),
                valueText = {
                    when (it) {
                        "128k" -> "低品质（128k / MP3）"
                        "320k" -> "标准（320k / MP3）"
                        "flac" -> "高品质（FLAC）"
                        "flac24bit" -> "无损 Hi-Res（FLAC 24bit）"
                        else -> it
                    }
                },
                onValueSelected = onQualityChange,
                isEnabled = true,
            )
            ListPreference(
                title = {
                    Column {
                        Text("下载音质")
                        Text(
                            text = "下载歌曲时的默认音质；在下载弹窗中可为单首歌单独选择其它音质",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                icon = { Icon(Icons.Rounded.HighQuality, null) },
                selectedValue = downloadQuality,
                values = listOf("128k", "320k", "flac", "flac24bit"),
                valueText = {
                    when (it) {
                        "128k" -> "低品质（128k / MP3）"
                        "320k" -> "标准（320k / MP3）"
                        "flac" -> "高品质（FLAC）"
                        "flac24bit" -> "无损 Hi-Res（FLAC 24bit）"
                        else -> it
                    }
                },
                onValueSelected = onDownloadQualityChange,
                isEnabled = true,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "备份与恢复")
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            PreferenceEntry(
                title = { Text("导出音源备份") },
                description = "把当前 ${sourceList.size} 个音源（含脚本）导出为 JSON 文件保存",
                icon = { Icon(Icons.Rounded.Backup, null) },
                onClick = { backupLauncher.launch(backupName) },
            )
            PreferenceEntry(
                title = { Text("从备份恢复") },
                description = "选择之前导出的 JSON 备份文件，合并恢复音源（自动去重）",
                icon = { Icon(Icons.Rounded.Restore, null) },
                onClick = { restoreLauncher.launch(arrayOf(SourceBackup.MIME, "*/*")) },
            )
        }
    }

    if (showUrlDialog) {
        TextFieldDialog(
            icon = { Icon(Icons.Rounded.Link, null) },
            title = { Text("从在线链接导入") },
            placeholder = { Text("https://example.com/lx-source.js") },
            initialTextFieldValue = TextFieldValue(lastImportUrl),
            keyboardType = KeyboardType.Uri,
            isInputValid = { it.isNotBlank() },
            extraContent = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("更新已存在的音源", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "开启后，同一地址已导入音源将被重新下载覆盖；关闭则跳过重复地址",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = importUpdate, onCheckedChange = onImportUpdateChange)
                }
            },
            onDone = { url ->
                val trimmed = url.trim()
                onLastImportUrlChange(trimmed)
                coroutineScope.launch {
                    // 关闭更新且同地址已存在时直接跳过
                    if (!importUpdate && sourceList.any { it.url == trimmed }) {
                        snackbarHostState.showSnackbar("该地址已导入，未更新（可在设置里打开更新开关）")
                        return@launch
                    }
                    isDownloading = true
                    LxSourceInstaller.download(trimmed)
                        .onSuccess { imported ->
                            // 更新模式：复用同一 id，保留原排序位置
                            val existing = sourceList.firstOrNull { it.url == trimmed }
                            val newItem = LxSourceItem(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                name = imported.name,
                                script = imported.script,
                                version = imported.version,
                                url = imported.url,
                            )
                            addOrUpdateSource(newItem)
                        }
                        .onFailure { error ->
                            snackbarHostState.showSnackbar("导入失败：${error.message ?: "未知错误"}")
                        }
                    isDownloading = false
                }
            },
            onDismiss = { showUrlDialog = false },
        )
    }

    TopAppBar(
        title = { Text("洛雪音源") },
        navigationIcon = {
            IconButton(onClick = navController::navigateUp, onLongClick = navController::backToMain) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
            }
        },
        windowInsets = TopBarInsets,
        scrollBehavior = scrollBehavior,
    )
}
