/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O﻿ute﻿rTu﻿ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens.settings

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.ENABLE_FFMETADATAEX
import com.dd3boh.outertune.constants.LYRIC_FETCH_TIMEOUT
import com.dd3boh.outertune.constants.MAX_LM_SCANNER_JOBS
import com.dd3boh.outertune.constants.OOBE_VERSION
import com.dd3boh.outertune.constants.SNACKBAR_VERY_SHORT
import com.dd3boh.outertune.ui.component.ColumnWithContentPadding
import com.dd3boh.outertune.ui.component.AppUpdateCard
import com.dd3boh.outertune.ui.component.ContributorCard
import com.dd3boh.outertune.ui.component.ContributorInfo
import com.dd3boh.outertune.ui.component.ContributorType.CUSTOM
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.SettingsClickToReveal
import com.dd3boh.outertune.ui.component.button.IconLabelButton
import com.dd3boh.outertune.utils.scanners.FFmpegScanner
import com.dd3boh.outertune.updates.APP_PROJECT_URL
import com.dd3boh.outertune.viewmodels.AppUpdateViewModel
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    updateViewModel: AppUpdateViewModel,
) {
    val uriHandler = LocalUriHandler.current

    val showDebugInfo = BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "userdebug"

    ColumnWithContentPadding(
        modifier = Modifier.fillMaxHeight(),
        columnModifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.app_logo),
            contentDescription = null,
            modifier = Modifier
                .size(108.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceColorAtElevation(NavigationBarDefaults.Elevation))
                .clickable { }
        )

        Row(
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) | ${BuildConfig.FLAVOR}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.secondary
            )

            Spacer(Modifier.width(4.dp))

            if (showDebugInfo) {
                Spacer(Modifier.width(4.dp))

                Text(
                    text = BuildConfig.BUILD_TYPE.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.secondary,
                            shape = CircleShape
                        )
                        .padding(
                            horizontal = 6.dp,
                            vertical = 2.dp
                        )
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        AppUpdateCard(
            viewModel = updateViewModel,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )

        Row(
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(vertical = 16.dp)
        ) {
            IconLabelButton(
                text = "GitHub",
                painter = painterResource(R.drawable.github),
                onClick = { uriHandler.openUri(APP_PROJECT_URL) },
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            IconLabelButton(
                text = stringResource(R.string.wiki),
                icon = Icons.Outlined.Info,
                onClick = { uriHandler.openUri("$APP_PROJECT_URL/wiki") },
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }

        Spacer(Modifier.height(16.dp))

        Column(
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            // Nbx 自用版说明
            ElevatedCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Nbx 自用版",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "自用版本：${BuildConfig.NBX_VERSION}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "基于 AnhePlayer 开源版二次修改，仅供本人日常使用。主要改动：",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    listOf(
                        "1. 主界面「喜欢/媒体库/已下载/最近播放」四页支持左右滑屏切换",
                        "2. 在线搜索结果与本地曲库分离；多音源结果按音源分页，列表区域左右滑动切换音源；点下载弹出音质选择框，列出当前音源支持的音质/格式/真实大小（联网获取，缺失显示未知），已下载档位带标记，换音质自动覆盖旧文件",
                        "3. 状态栏悬浮歌词：可调大小/颜色/位置/背景透明度/翻译与下一句，支持播放页隐藏，歌词消失自动恢复",
                        "4. 在线歌曲歌词增加国产接口兜底；播放中详情可读取实时音频格式信息",
                        "5. 歌曲菜单新增「从列表删除 / 从存储中删除文件」，曲库页新增定位当前播放歌曲按钮",
                        "6. 取消打开 App 自动扫描本地音乐，改为在媒体库页下拉手动扫描并显示「扫描中」",
                        "7. 修复默认高亮歌曲点击不播放、长时间播放歌词消失、部分机型播放已下载歌曲崩溃等问题",
                        "8. 修复部分音源能搜索但无法下载/播放的问题（兼容 qsvip 等汽水标识、补齐 Promise.any）；音质偏好区分「默认音质（试听）」与「下载音质」并附说明；已移除多余的「清除所有下载」入口",
                        "9. 修复酷狗排行榜/热门歌单连接失败：改用 DoH 动态解析酷狗域名 IPv4（带缓存），不再写死 IP，酷狗换 IP 也能自动适应",
                        "10. 下载歌曲写入文件内嵌标签：标题/艺术家/专辑/封面/歌词；音源脚本取不到封面歌词时改用网易云接口按歌名兜底。歌曲详情补充显示专辑",
                        "11. 在线搜索结果长按歌曲弹出「搜索当前歌曲」，一键把歌名填入搜索框并重新搜索，方便换源找歌；关于页显示自用版本号",
                        "12. 在线搜索切换音源时当前音源标签自动滚动跟随；修复歌曲页边缘左滑误触发系统返回退回桌面",
                        "13. 在线导入音源新增「更新」开关并记住上次填入的地址；音源列表新增按来源地址在线更新按钮；音源新增「导出备份 / 从备份恢复」（含脚本，JSON 文件）",
                        "14. 修复 DNS 兜底失效：DoH 查询改用硬编码公共 DNS（腾讯/阿里），避免在代理污染环境下连 DoH 自身也解析失败；网络请求加超时与失败自动重试",
                        "15. 修复小芸/小枸等网易云 weapi 插件搜索为空（洛雪正常）：根因是 base64 编解码用了 UTF-8，而密文字节转成的是 latin1 字符串，>127 的字节被错误扩成 2 字节，导致 AES params 加密结果错误、服务器不返回 result。现改为 ISO-8859-1 字节安全编码；并串行化插件运行时操作、插件报错时直接显示真实原因",
                        "16. 修复下载写标签：原先 TagLib.savePropertyMap/savePictures 返回 false（失败）未检查、异常被静默吞掉，导致标签/封面写入失败用户毫不知情——现逐项检查结果并弹窗提示；同时修正分区存储下 fd 处理（每次 dup 独立副本并 lseek 归零，避免共享偏移写错位置）",
                        "17. 设置-存储与下载页归类新增：下载记录入口、下载格式（歌名/歌名-歌手/歌手-歌名）、写入标签信息开关、重命名相同文件、下载歌词文件（独立 .lrc，可选 UTF-8/GBK 编码）",
                        "18. 修复下载后歌曲详情信息全是「未知」：下载完成（及扫描到旧下载）时会用 TagLib 读取真实文件的音频属性落库 format 表，从列表打开详情也能看到完整 MIME/编码/比特率/采样率/文件大小，与在线播放详情一致；此前只有播放器入口有实时流兜底、列表入口读不到格式",
                        "19. 修复主页边缘左滑无法返回系统桌面：移除歌曲页 Pager 的 systemGestureExclusion 手势屏蔽，恢复系统返回手势；四分类切换改为点击顶部标签或屏幕中部左右滑动",
                        "20. v34 增强详情页格式落库：读取音频属性改为 TagLib + MediaMetadataRetriever 双通道（兼容 SAF/分区存储），并新增「自愈」——打开已下载歌曲详情时若数据库缺格式记录会当场补读，旧版本下载的歌曲也能显示完整 MIME/码率/采样率/文件大小",
                        "21. v35 去除重复菜单项：在线已下载歌曲原本同时出现「移除下载」与「从存储中删除文件」（删的是同一个文件），现「从存储中删除文件」仅对本地歌曲显示；并收紧歌曲菜单与设置页各项间距，页面更紧凑",
                        "22. v36 详情页精简：去掉采样深度/响度/MIME 类型三项，原「附加信息」改为「文件地址」并显示完整路径；歌曲菜单「编辑」升级为多字段标签编辑器（标题/艺术家/专辑/年份/音轨号/碟号/风格/专辑艺术家/作曲/作词/注释/歌词），保存时写回文件内嵌标签并同步曲库；菜单与设置页间距进一步收紧",
                        "23. v37 标签编辑器隐藏年份/音轨号/碟号/风格/专辑艺术家五项（保存时保留原值不改动），歌词框加大到 8-12 行；修复纯黑模式不生效（纯黑开启时强制深色主题，不再依赖深色主题开关）；搜索页激活态按返回直接回主页面，省去中间空白搜索页那一步",
                        "24. v38 外观页移除与设置主页重复的「显示网易云推荐/酷狗专区/电台」三个开关（保留设置主页的）；「细长导航栏」开关现同时作用于左侧抽屉菜单（开启后各项变矮，效果立即可见）；抽屉菜单各项上下间距整体收紧更紧凑",
                        "25. v39 左侧抽屉「歌单」并入「本地」分组（与本地音乐/下载管理/最近播放归在一起）；修复抽屉打开时从右侧边缘左滑直接退回系统桌面的问题——现返回手势先关闭抽屉回到 App 主界面，再次返回才退出",
                        "26. v40 修复从「设置 > 关于」打开抽屉点「设置」却仍停在关于页的 bug（设置类入口禁用返回栈状态恢复，避免恢复到旧的关于页栈顶）",
                        "27. v41 融合上游 v2.0.43/v2.0.44：排行榜与热门歌单改为免登录公开接口（酷狗/网易云/QQ 音乐）、本地媒体重扫残留与文件大小显示修复；修复「移除下载」后菜单不自动关闭；修复自用版关于页无法检查官网更新（版本名更高即提示，不再被自用版抬高的 versionCode 卡住）",
                        "28. v42 版本号跟随开源更新为 2.0.44；在线搜索已下载歌曲的下载图标改为更醒目的亮色；本地歌曲列表副标题尾部支持显示比特率（设置 > 播放与界面 > 外观 可开关）；修复本地搜索结果中同一首歌「媒体库/喜欢」与「已下载」重复显示两次的问题；修复版本相同仍提示更新（共存版 -coexist 后缀导致的误判）；修复歌曲菜单点收藏后状态不同步且菜单不收缩；歌词页「词」菜单新增「写入歌曲」（把当前歌词内嵌到音乐文件）",
                        "29. v43 修复版本号相同仍误报更新（剥离 -coexist 后缀再比较）",
                        "30. v44 歌词页来源标签接入并显示当前歌词实际来源（内嵌/本地/在线），点击标签按「内嵌→本地→在线」轮转优先来源并即时重载；修复「已下载」页收藏红心不显示（下载行与媒体库行按同名关联）",
                        "31. v45 重做歌词来源标签：「词」字点击恢复为弹出歌词菜单（编辑/写入歌曲/刷新/搜索/删除），右侧来源文字显示当前模式（内嵌/本地/在线）、点击三态轮转并即时重载；新歌默认按内嵌→本地→在线顺序读取，能读出哪个显示哪个；移除播放菜单中多余的「切换歌词」项",
                        "32. v46 三态切歌来源独立化：内嵌模式按内嵌→本地→在线回退，本地模式只读本地歌词、找不到即显示未找到，在线模式只搜在线、搜到即显示否则未找到；设置 > 播放与界面 > 外观 新增「主页右滑加入队列」开关，仅控制四个主页的右滑加队列（左滑翻页不受影响）",
                        "33. v47 修复崩溃：编辑歌曲标签保存后，提示「标签已写入/写入失败」的 Toast 在后台 IO 线程弹出导致闪退（Can't toast on a thread that has not called Looper.prepare），已改为切回主线程显示",
                        "34. v48 修复删除逻辑：在线已下载歌曲「移除下载」时同步清除媒体库标记，删除后不再残留在「媒体库」页；修复媒体库下拉刷新失效（关闭自动扫描时手动下拉也被跳过）；歌词编辑/在线搜索保存时同步写入歌曲文件内嵌歌词标签，saltplayer、音乐标签及列表「编辑」均可读到（此前只存 App 数据库）",
                        "35. v49 彻底修复媒体库下拉刷新：把下拉扫描收集器提前注册并加事件缓冲，避免启动扫描耗时/等权限时下拉事件丢失；设置 > 本地媒体（音乐文件夹）移除进入页面自动全盘扫描，改为仅手动点「重新扫描」或隐藏/取消隐藏文件夹时扫描",
                        "36. v50 修复「高级」面板调整音高后播放卡死：改为点确定/重置时一次性应用，避免频繁重建音频链；参数非默认时退出音频分流(offload)、失败自动恢复默认，规避 Android 15 上变调导致音频 sink 停滞；并为倍速、音高两行加上文字说明",
                        "37. v51 移除「高级」面板音高变调（用不到且易卡死），改为「歌词时间偏差」调整（±5 秒，+延后/−提前，0 为恢复）：按 LRC 标准 [offset:] 标签写入歌词原文——内嵌歌词写回歌曲文件内嵌标签，本地歌词写回同目录 .lrc 文件，在线歌词写本机缓存（有本地文件则一并内嵌）；saltplayer、音乐标签等外部播放器同样识别该偏差，保存后立即重载生效",
                        "38. v52 修复「最近播放」页歌曲菜单「从列表删除」点了没反应：该列表由播放记录驱动，此前删除逻辑遗漏了「最近播放」分类，现按歌曲清除其全部播放记录，删除后立即从最近播放消失（不影响媒体库/收藏/下载中的歌曲）",
                        "39. v53 设置→外观新增「下拉更新媒体库」开关：媒体库页下拉到位后需保持 1 秒才触发本地媒体扫描，期间顶部显示倒计时文字，中途松手取消，防误触；喜欢/已下载/最近播放三页不再响应下拉扫描",
                        "40. v53 最近播放也记录在线试听过的歌曲：在线歌曲只要实际播放过即写入播放历史（本地歌曲仍沿用 30% 播放比例阈值）；最近播放列表中在线歌曲的副标题尾部追加显示音源（网易云/酷狗/QQ 音乐/酷我/汽水/酷狗概念版），本地歌曲副标题保持不变",
                        "41. v54 悬浮歌词设置新增「歌词显示方式」单选：淡入淡出（原效果）/ 整行滚动（当前行上滑消失、下一行从下方滑入，双行舞台交替平滑无闪烁）；并确保任何时刻只有一行可见，消除换句重影",
                        "42. v55/v56 歌词时间偏差实时预览与可靠生效：拖动偏差时歌词立即前后移动、无需重新播放；偏差按歌曲持久化存储（在线歌曲、写文件失败同样生效且重开保留，自动迁移旧数据），范围 ±30 秒；确定后按来源写回文件（内嵌/LRC），清除在线歌词缓存避免双倍偏移；播放页与悬浮歌词均实时跟随",
                        "43. v56 修复播放队列混入搜索记录：在线/酷狗/本地搜索播放改用固定队列名，同名队列替换而非新建，搜索词不再堆积成列表",
                        "44. v62 本地歌曲删除对标 SaltPlayer 双授权：① 新增「所有文件访问权限」(MANAGE_EXTERNAL_STORAGE)，在 设置→存储 一键开启后直接删文件；② 未开启时用系统确认框 MediaStore.createDeleteRequest 由系统真正删除公共目录文件；不依赖路径黑名单，删除由系统保证",
                        "45. v63 从 v52 基线干净重建：仅保留 v53/v54/v56 与歌词偏差实时预览、删除双授权等自用功能，彻底移除此前反复调试的悬浮小播放窗及路径黑名单",
                        "46. v64 修复洛雪音源偶发闪退：音源脚本返回非 JSON 文本(如错误页)时，JSON.parse 抛出的异常不再冲垮音源线程导致整个 App 崩溃；播放/歌词/封面等音源请求失败改为返回错误提示，播放体验更稳",
                        "47. v65 体验整理：① 移除主页面主动弹出的更新检查（仅保留 设置→关于 手动检查）；② 移除 设置→存储 的「下载记录」入口（四大主页已有「已下载」页）；③ 移除歌单页三点菜单的「过滤器」（无效且与滑动切换重复）；④ 悬浮歌词文字颜色改为全色域取色板（Hex/色相/饱和度/透明度/恢复默认）；⑤ 融合上游 WebDAV 备份与多端歌单同步（设置→备份与同步）；⑥ 设置菜单按「在线音源与账号 / 本地媒体与存储 / 显示与行为 / 诊断与支持」重新归类",
                        "48. v65 修复重开 App 点播放跳下一首：系统续播恢复断点越界时改为从头播放当前歌、非播放态的续播索引不再越界，确保接着上次歌曲播放",
                    ).forEach {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))

            ElevatedCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                PreferenceEntry(
                    title = { Text("日志与错误排查") },
                    onClick = {
                        navController.navigate("settings/log")
                    }
                )
                PreferenceEntry(
                    title = { Text(stringResource(R.string.attribution_title)) },
                    onClick = {
                        navController.navigate("settings/about/attribution")
                    }
                )
                PreferenceEntry(
                    title = { Text(stringResource(R.string.oss_licenses_title)) },
                    onClick = {
                        navController.navigate("settings/about/oss_licenses")
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))

            ElevatedCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.help_bug_report_action)) },
                    onClick = {
                        uriHandler.openUri("$APP_PROJECT_URL/issues")
                    }
                )
                PreferenceEntry(
                    title = { Text(stringResource(R.string.help_support_forum)) },
                    onClick = {
                        uriHandler.openUri("$APP_PROJECT_URL/discussions")
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))

            ElevatedCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                SettingsClickToReveal(stringResource(R.string.app_info_title)) {
                    val info = mutableListOf<String>(
                        "FFMetadataEx: $ENABLE_FFMETADATAEX",
                        "LM scanner concurrency: $MAX_LM_SCANNER_JOBS",
                        "LYRIC_FETCH_TIMEOUT: $LYRIC_FETCH_TIMEOUT",
                        "OOBE_VERSION: $OOBE_VERSION",
                        "LYRIC_FETCH_TIMEOUT: $LYRIC_FETCH_TIMEOUT",
                        "SNACKBAR_VERY_SHORT: $SNACKBAR_VERY_SHORT"
                    )
                    if (ENABLE_FFMETADATAEX) {
                        info.add("FFMetadataEx version: ${FFmpegScanner.VERSION_STRING}")
                        info.add("FFmpeg version: ${FfmpegLibrary.getVersion()}")
                        info.add("FFmpeg isAvailable: ${FfmpegLibrary.isAvailable()}")
                    }

                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        info.forEach {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                SettingsClickToReveal(stringResource(R.string.device_info_title)) {
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val info = mutableListOf<String>(
                            "Device: ${Build.BRAND} ${Build.DEVICE} (${Build.MODEL})",
                            "Manufacturer: ${Build.MANUFACTURER}",
                            "HW: ${Build.BOARD} (${Build.HARDWARE})",
                            "ABIs: ${Build.SUPPORTED_ABIS.joinToString()})",
                            "Android: ${Build.VERSION.SDK_INT} (${Build.ID})",
                            Build.DISPLAY,
                            Build.PRODUCT,
                            Build.FINGERPRINT,
                            Build.VERSION.SECURITY_PATCH
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            info.add("SOC: ${Build.SOC_MODEL} (${Build.SOC_MANUFACTURER})")
                            info.add("SKU: ${Build.SKU} (${Build.ODM_SKU})")
                        }

                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {
                            info.forEach {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))

            if (ENABLE_FFMETADATAEX) {
                ContributorCard(
                    contributor = ContributorInfo(
                        name = "FFmpeg",
                        description = stringResource(R.string.ffmpeg_lgpl),
                        type = listOf(CUSTOM),
                        url = "https://github.com/OuterTune/ffMetadataEx/blob/main/Modules.md"
                    )
                )
            }
        }

    }
}
