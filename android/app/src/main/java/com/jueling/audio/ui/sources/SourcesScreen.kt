package com.jueling.audio.ui.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.components.AddToPlaylistSheet
import com.jueling.audio.ui.components.NasConfigSheet
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.AppSnapshot
import uniffi.jueling_core.QueueTrack

@Composable
fun SourcesScreen(snapshot: AppSnapshot) {
    var searchText by remember { mutableStateOf("") }
    var showNasSheet by remember { mutableStateOf(false) }
    var favTarget by remember { mutableStateOf<QueueTrack?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Search Bar
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                placeholder = { Text("全局搜索曲目 / 专辑...", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            )
            Button(
                onClick = { CoreRepository.search(searchText) },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("搜索")
            }
        }

        // Current Path & Actions
        Surface(color = CardDark, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (snapshot.browser.currentDisk >= 0) {
                    TextButton(
                        onClick = { CoreRepository.goParentOrRefresh() },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text("← 返回", color = AmberGold, fontSize = 12.sp)
                    }
                }
                TextButton(
                    onClick = { CoreRepository.refreshSources() },
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("全部源", color = AmberGold, fontSize = 12.sp)
                }
                Text(
                    snapshot.browser.currentPathLabel.ifEmpty { "设备根目录" },
                    color = TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                )
                TextButton(
                    onClick = { showNasSheet = true },
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("+ NAS", color = AmberGold, fontSize = 12.sp)
                }
            }
        }

        // Directory / Media Items
        val items = snapshot.browser.items
        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("点击下方按钮加载本机存储与 NAS 源", color = TextMuted, fontSize = 13.sp)
                    OutlinedButton(onClick = { CoreRepository.refreshSources() }) {
                        Text("加载媒体源 (CMD_PDIR0000)")
                    }
                }
            }
        } else {
            val fileTracks = remember(items) {
                items.filter { !it.isDir }.map {
                    QueueTrack(
                        title = it.title,
                        sourceName = snapshot.browser.currentPathLabel.ifEmpty { "设备" },
                        fmtLabel = "",
                        disk = it.disk,
                        idx = it.idx,
                        dirPath = snapshot.browser.currentPathLabel
                    )
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                itemsIndexed(items) { _, item ->
                    val track = QueueTrack(
                        title = item.title,
                        sourceName = snapshot.browser.currentPathLabel.ifEmpty { "设备" },
                        fmtLabel = "",
                        disk = item.disk,
                        idx = item.idx,
                        dirPath = snapshot.browser.currentPathLabel
                    )
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (item.isDir) {
                                    CoreRepository.openDir(item.disk, item.idx)
                                } else {
                                    val idxInFiles = fileTracks.indexOfFirst { it.disk == item.disk && it.idx == item.idx }.coerceAtLeast(0)
                                    CoreRepository.playDirTrack(
                                        snapshot.browser.currentPathLabel.ifEmpty { "目录" },
                                        fileTracks,
                                        idxInFiles.toUInt()
                                    )
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    if (item.isDir) Icons.Default.Folder else Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = if (item.isDir) AmberGold else TextMuted
                                )
                                Text(
                                    item.title,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!item.isDir) {
                                Row {
                                    IconButton(onClick = { CoreRepository.toggleQuickFavorite(track) }, modifier = Modifier.size(32.dp)) {
                                        Icon(
                                            if (item.isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "收藏",
                                            tint = if (item.isFav) RoseFav else TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { favTarget = track }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.PlaylistAdd, contentDescription = "加入歌单", tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNasSheet) {
        NasConfigSheet(onDismiss = { showNasSheet = false })
    }
    favTarget?.let { t ->
        AddToPlaylistSheet(track = t, playlists = snapshot.playlists, onDismiss = { favTarget = null })
    }
}
