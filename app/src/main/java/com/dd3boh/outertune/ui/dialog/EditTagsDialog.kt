package com.dd3boh.outertune.ui.dialog

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.dd3boh.outertune.R
import com.dd3boh.outertune.playback.EditableTags

/**
 * [nbx v36] 歌曲标签编辑器：对齐常见标签编辑器的字段（标题/艺术家/专辑/年份/音轨号/
 * 碟号/风格/专辑艺术家/作曲/作词/注释/歌词），保存时写回文件内嵌标签并同步数据库。
 */
@Composable
fun EditTagsDialog(
    initialTags: EditableTags,
    onDismiss: () -> Unit,
    onSave: (EditableTags) -> Unit,
) {
    var title by remember { mutableStateOf(initialTags.title) }
    var artists by remember { mutableStateOf(initialTags.artists) }
    var album by remember { mutableStateOf(initialTags.album) }
    var year by remember { mutableStateOf(initialTags.year) }
    var trackNumber by remember { mutableStateOf(initialTags.trackNumber) }
    var discNumber by remember { mutableStateOf(initialTags.discNumber) }
    var genre by remember { mutableStateOf(initialTags.genre) }
    var albumArtist by remember { mutableStateOf(initialTags.albumArtist) }
    var composer by remember { mutableStateOf(initialTags.composer) }
    var lyricist by remember { mutableStateOf(initialTags.lyricist) }
    var comment by remember { mutableStateOf(initialTags.comment) }
    var lyrics by remember { mutableStateOf(initialTags.lyrics) }

    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_song)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                TagField("标题", title) { title = it }
                TagField("艺术家", artists) { artists = it }
                TagField("专辑", album) { album = it }
                // [nbx v37] 年份/音轨号/碟号/风格/专辑艺术家 不再展示，保存时保留原值不改动
                TagField("作曲", composer) { composer = it }
                TagField("作词", lyricist) { lyricist = it }
                TagField("注释", comment) { comment = it }
                TagField("歌词", lyrics) { lyrics = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    EditableTags(
                        title = title,
                        artists = artists,
                        album = album,
                        year = year,
                        trackNumber = trackNumber,
                        discNumber = discNumber,
                        genre = genre,
                        albumArtist = albumArtist,
                        composer = composer,
                        lyricist = lyricist,
                        comment = comment,
                        lyrics = lyrics,
                    )
                )
            }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}

@Composable
private fun TagField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = label != "歌词" && label != "注释",
        // [nbx v37] 歌词框加大，方便编辑长歌词
        minLines = if (label == "歌词") 8 else 1,
        maxLines = if (label == "歌词") 12 else if (label == "注释") 6 else 1,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        textStyle = MaterialTheme.typography.bodyMedium,
    )
}
