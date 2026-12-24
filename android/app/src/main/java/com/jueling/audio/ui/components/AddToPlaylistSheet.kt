package com.jueling.audio.ui.components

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    track: QueueTrack,
    playlists: List<PlaylistSummary>,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CardDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("添加到歌单", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AmberGold)
            Text(track.title, fontSize = 12.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)

            playlists.forEach { pl ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            CoreRepository.addTrackToPlaylist(pl.id, track)
                            onDismiss()
                        },
                    color = BgObsidian,
                    shape = RoundedCornerShape(12.dp)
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
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("新建歌单名称") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            val id = CoreRepository.createPlaylist(newName.trim())
                            if (id != null) CoreRepository.addTrackToPlaylist(id, track)
                            onDismiss()
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("新建")
                }
            }
        }
    }
}
