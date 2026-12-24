package com.jueling.audio.ui.playlists

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.components.CompactChipButton
import com.jueling.audio.ui.components.CompactTextField
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.AppSnapshot
import uniffi.jueling_core.PlaylistSummary
import uniffi.jueling_core.QueueTrack

@Composable
fun PlaylistsScreen(snapshot: AppSnapshot) {
    var selectedPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var tracks by remember { mutableStateOf<List<QueueTrack>>(emptyList()) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<PlaylistSummary?>(null) }

    if (selectedPlaylist != null) {
        val pl = snapshot.playlists.find { it.id == selectedPlaylist!!.id } ?: selectedPlaylist!!
        LaunchedEffect(pl.id, snapshot.playlists) {
            tracks = CoreRepository.getPlaylistTracks(pl.id)
        }
        val invalidCount = tracks.count { t ->
            snapshot.invalidTrackKeys.contains("${pl.id}|${t.title}|${t.disk}|${t.idx}")
        }
        Column(modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                CompactChipButton(
                    text = "← 全部歌单",
                    accent = true,
                    onClick = { selectedPlaylist = null },
                    height = 34.dp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompactChipButton(
                        text = "校验路径",
                        accent = true,
                        enabled = tracks.isNotEmpty(),
                        onClick = { CoreRepository.validatePlaylist(pl.id) },
                        height = 34.dp
                    )
                    CompactChipButton(
                        text = if (invalidCount > 0) "清除失效 ($invalidCount)" else "清除失效",
                        danger = invalidCount > 0,
                        enabled = invalidCount > 0,
                        onClick = { CoreRepository.clearInvalidTracks(pl.id) },
                        height = 34.dp
                    )
                    if (!pl.isSystemFav) {
                        CompactChipButton(
                            text = "删除",
                            danger = true,
                            onClick = { deleteTarget = pl },
                            height = 34.dp
                        )
                    }
                }
            }
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.32f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(AmberGold.copy(alpha = 0.18f), CardDark)))
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pl.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text("本地歌单 · 支持 USB / CD / NAS 混排", fontSize = 11.sp, color = TextMuted)
                    }
                    Button(
                        onClick = { CoreRepository.playPlaylist(pl.id, 0u) },
                        enabled = tracks.isNotEmpty(),
                        modifier = Modifier.height(36.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("▶ 播放全部", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(tracks) { index, track ->
                    val isInvalid = snapshot.invalidTrackKeys.contains("${pl.id}|${track.title}|${track.disk}|${track.idx}")
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isInvalid) { CoreRepository.playPlaylist(pl.id, index.toUInt()) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        track.title,
                                        color = if (isInvalid) TextMuted else TextPrimary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isInvalid) {
                                        Surface(color = RoseFav.copy(alpha = 0.2f), shape = RoundedCornerShape(6.dp)) {
                                            Text("已失效", color = RoseFav, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                        }
                                    }
                                }
                                val rawPath = track.dirPath.ifEmpty { track.sourceName }
                                val displayPath = rawPath.replace(Regex("^\\d{6,12}"), "").ifEmpty { rawPath }
                                Text(displayPath, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = {
                                CoreRepository.removeTrackFromPlaylist(pl.id, index.toUInt())
                                tracks = CoreRepository.getPlaylistTracks(pl.id)
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "移除", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    } else {
        val favPlaylist = snapshot.playlists.firstOrNull { it.isSystemFav } ?: snapshot.playlists.firstOrNull()
    val customPlaylists = snapshot.playlists.filter { it.id != favPlaylist?.id }

    Column(modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("我的歌单", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            CompactChipButton(
                text = "+ 新建歌单",
                accent = true,
                onClick = { showCreateDialog = true },
                height = 34.dp
            )
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            favPlaylist?.let { fav ->
                item {
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, RoseFav.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(listOf(RoseFav.copy(alpha = 0.2f), CardDark, CardDark)))
                            .clickable { selectedPlaylist = fav }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(RoseFav.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Favorite, contentDescription = null, tint = RoseFav, modifier = Modifier.size(22.dp))
                                }
                                Column {
                                    Text(fav.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${fav.trackCount} 首收藏曲目 · 跨源混排", color = TextMuted, fontSize = 11.sp)
                                }
                            }
                            Surface(
                                color = if (fav.trackCount > 0u) RoseFav else Color(0xFF272B36),
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.clickable(enabled = fav.trackCount > 0u) {
                                    CoreRepository.playPlaylist(fav.id, 0u)
                                }
                            ) {
                                Text(
                                    "▶ 播放",
                                    color = if (fav.trackCount > 0u) Color.White else TextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (customPlaylists.isNotEmpty()) {
                item {
                    Text(
                        "自建歌单 (${customPlaylists.size})",
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }

            itemsIndexed(customPlaylists) { _, pl ->
                Surface(
                    color = CardDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth().clickable { selectedPlaylist = pl }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(AmberGold.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.QueueMusic, contentDescription = null, tint = AmberGold, modifier = Modifier.size(20.dp))
                            }
                            Column {
                                Text(pl.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("${pl.trackCount} 首曲目", color = TextMuted, fontSize = 11.sp)
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CompactChipButton(
                                text = "▶ 播放",
                                accent = pl.trackCount > 0u,
                                enabled = pl.trackCount > 0u,
                                onClick = { CoreRepository.playPlaylist(pl.id, 0u) },
                                height = 34.dp
                            )
                            IconButton(
                                onClick = { deleteTarget = pl },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "删除歌单",
                                    tint = TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("新建歌单") },
            text = {
                CompactTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = "输入歌单名称",
                    containerColor = BgObsidian
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newPlaylistName.isNotBlank()) CoreRepository.createPlaylist(newPlaylistName.trim())
                    newPlaylistName = ""
                    showCreateDialog = false
                }) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("取消") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除歌单") },
            text = { Text("确定删除歌单「${target.name}」吗？（不会删除设备上的音频文件）") },
            confirmButton = {
                TextButton(onClick = {
                    CoreRepository.deletePlaylist(target.id)
                    if (selectedPlaylist?.id == target.id) {
                        selectedPlaylist = null
                    }
                    deleteTarget = null
                }) { Text("删除", color = RoseFav) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}
