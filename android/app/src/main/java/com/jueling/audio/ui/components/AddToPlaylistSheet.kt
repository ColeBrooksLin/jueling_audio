package com.jueling.audio.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.PlaylistSummary
import uniffi.jueling_core.QueueTrack

data class FolderAddTarget(
    val disk: Int,
    val idx: Int,
    val folderName: String,
    val fullPath: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    tracks: List<QueueTrack> = emptyList(),
    folderTarget: FolderAddTarget? = null,
    playlists: List<PlaylistSummary>,
    onDismiss: () -> Unit,
    onDone: () -> Unit = {}
) {
    var newName by remember { mutableStateOf("") }
    val subtitleText = when {
        folderTarget != null -> "整个文件夹：${folderTarget.folderName}"
        tracks.size > 1 -> "已选 ${tracks.size} 首曲目"
        else -> tracks.firstOrNull()?.title.orEmpty()
    }

    fun applyToPlaylist(playlistId: Long) {
        when {
            folderTarget != null -> CoreRepository.addFolderToPlaylist(
                playlistId,
                folderTarget.disk,
                folderTarget.idx,
                folderTarget.folderName,
                folderTarget.fullPath
            )
            tracks.size == 1 -> CoreRepository.addTrackToPlaylist(playlistId, tracks[0])
            tracks.isNotEmpty() -> CoreRepository.addTracksToPlaylist(playlistId, tracks)
        }
        onDone()
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CardDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("添加到歌单", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AmberGold)
            if (subtitleText.isNotEmpty()) {
                Text(subtitleText, fontSize = 12.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            playlists.forEach { pl ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { applyToPlaylist(pl.id) },
                    color = BgObsidian,
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(pl.name, color = TextPrimary, fontSize = 13.sp)
                        Text("${pl.trackCount} 首", color = TextMuted, fontSize = 12.sp)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = "新建歌单名称",
                    containerColor = BgObsidian,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            val id = CoreRepository.createPlaylist(newName.trim())
                            if (id != null) {
                                applyToPlaylist(id)
                            } else {
                                onDismiss()
                            }
                        }
                    },
                    modifier = Modifier.height(42.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(11.dp)
                ) {
                    Text("新建", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
