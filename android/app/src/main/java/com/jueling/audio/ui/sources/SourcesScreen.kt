package com.jueling.audio.ui.sources

import androidx.compose.foundation.BorderStroke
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
import com.jueling.audio.ui.components.CompactTextField
import com.jueling.audio.ui.components.NasConfigSheet
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.AppSnapshot
import uniffi.jueling_core.MediaItem
import uniffi.jueling_core.QueueTrack

@Composable
fun SourcesScreen(snapshot: AppSnapshot) {
    var searchText by remember { mutableStateOf("") }
    var showNasSheet by remember { mutableStateOf(false) }
    var favTarget by remember { mutableStateOf<QueueTrack?>(null) }
    var deleteTarget by remember { mutableStateOf<MediaItem?>(null) }
    var rootSegment by remember { mutableStateOf(0) } // 0 = 设备目录, 1 = NAS
    val pendingNas by CoreRepository.pendingNasTargets.collectAsState()

    val isAtRoot = snapshot.browser.currentDisk < 0 && !snapshot.browser.isSearchMode

    LaunchedEffect(pendingNas) {
        if (pendingNas.isNotEmpty()) {
            rootSegment = 1
            repeat(10) {
                kotlinx.coroutines.delay(3000)
                if (CoreRepository.pendingNasTargets.value.isEmpty()) return@LaunchedEffect
                if (snapshot.browser.currentDisk < 0) {
                    CoreRepository.refreshSources()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Search Bar
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CompactTextField(
                value = searchText,
                onValueChange = {
                    searchText = it
                    if (it.isEmpty() && snapshot.browser.isSearchMode) {
                        CoreRepository.refreshSources()
                    }
                },
                placeholder = "全局搜索曲目 / 专辑...",
                modifier = Modifier.weight(1f),
                trailingContent = if (searchText.isNotEmpty() || snapshot.browser.isSearchMode) {
                    {
                        IconButton(
                            onClick = {
                                searchText = ""
                                if (snapshot.browser.isSearchMode) {
                                    CoreRepository.refreshSources()
                                }
                            },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "清除搜索",
                                tint = TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else null
            )
            Button(
                onClick = {
                    if (searchText.isBlank()) {
                        searchText = ""
                        if (snapshot.browser.isSearchMode) {
                            CoreRepository.refreshSources()
                        }
                    } else {
                        CoreRepository.search(searchText)
                    }
                },
                modifier = Modifier.height(42.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                shape = RoundedCornerShape(11.dp)
            ) {
                Text("搜索", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Top Navigation: Root ("设备目录" | "NAS" + independent action pills) vs Subdirectory Breadcrumb
        if (!snapshot.browser.isSearchMode) {
            if (isAtRoot) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf("设备目录", "NAS").forEachIndexed { idx, label ->
                                val selected = rootSegment == idx
                                Surface(
                                    color = if (selected) AmberGold.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable { rootSegment = idx }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            label,
                                            color = if (selected) AmberGold else TextMuted,
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier
                            .height(42.dp)
                            .clickable { CoreRepository.refreshSources() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "刷新媒体源",
                                tint = TextPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text("刷新", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Surface(
                        color = AmberGold.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .height(42.dp)
                            .clickable { CoreRepository.rebuildTrackIndex() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.ManageSearch,
                                contentDescription = "重建全量索引",
                                tint = AmberGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Text("索引", color = AmberGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                Surface(
                    color = CardDark,
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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
                            Text("设备目录", color = AmberGold, fontSize = 12.sp)
                        }
                        Text(
                            snapshot.browser.currentPathLabel.ifEmpty { "根目录" },
                            color = TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }

        // Directory / Media Items
        val items = snapshot.browser.items
        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (snapshot.browser.isSearchMode) {
                        Text("未找到匹配的曲目", color = TextMuted, fontSize = 13.sp)
                        OutlinedButton(onClick = {
                            searchText = ""
                            CoreRepository.refreshSources()
                        }) {
                            Text("清除搜索")
                        }
                    } else {
                        Text("点击下方按钮加载本机存储与 NAS 源", color = TextMuted, fontSize = 13.sp)
                        OutlinedButton(onClick = { CoreRepository.refreshSources() }) {
                            Text("重新加载媒体源")
                        }
                        if (isAtRoot && rootSegment == 1) {
                            Button(onClick = { showNasSheet = true }) {
                                Text("+ 添加 / 管理 NAS")
                            }
                        }
                    }
                }
            }
        } else if (isAtRoot) {
            val storageItems = items.filter { it.disk != 998 && it.disk != 999 && it.itemType != "n" && !it.title.startsWith("//") }
            val serviceItems = items.filter { it.disk == 998 || it.disk == 999 }
            val nasItems = items.filter { it.itemType == "n" || it.title.startsWith("//") }

            if (rootSegment == 0) {
                // 设备目录: 存储源 + 无线投屏服务卡
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (storageItems.isNotEmpty()) {
                        item {
                            Text("存储目录", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        itemsIndexed(storageItems) { _, item ->
                            Surface(
                                color = CardDark,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { CoreRepository.openDir(item.disk, item.idx) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Storage, contentDescription = null, tint = AmberGold)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        Text("本机 / 外接存储", color = TextMuted, fontSize = 11.sp)
                                    }
                                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted)
                                }
                            }
                        }
                    }
                    if (serviceItems.isNotEmpty()) {
                        item {
                            Text("无线投屏 / 流媒体服务", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                serviceItems.forEach { svc ->
                                    Surface(
                                        color = CardDark,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, CardBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { CoreRepository.openDir(svc.disk, svc.idx) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                if (svc.disk == 998) Icons.Default.Wifi else Icons.Default.Cast,
                                                contentDescription = null,
                                                tint = AmberGold,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Column {
                                                Text(svc.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                Text("无线音频接收", color = TextMuted, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // NAS 分区: 已挂载共享卷 + "+ 添加 / 管理 NAS"
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (pendingNas.isNotEmpty()) {
                        item {
                            Surface(
                                color = AmberGold.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = AmberGold
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "正在挂载并扫描：${pendingNas.joinToString(", ")}",
                                            color = AmberGold,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "首次扫描视目录大小需数秒至数分钟，App 每 3 秒自动刷新，请勿重复添加。",
                                            color = TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                    TextButton(
                                        onClick = { CoreRepository.clearPendingNasTargets() },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Text("收起", color = TextMuted, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (nasItems.isEmpty()) {
                        item {
                            Surface(color = CardDark, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "暂未挂载 NAS 共享卷，点击下方按钮扫描并挂载。",
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        itemsIndexed(nasItems) { _, item ->
                            Surface(
                                color = CardDark,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { CoreRepository.openDir(item.disk, item.idx) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Cloud, contentDescription = null, tint = AmberGold)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        Text("SMB 网络存储", color = TextMuted, fontSize = 11.sp)
                                    }
                                    IconButton(
                                        onClick = { deleteTarget = item },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "移除共享", tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted)
                                }
                            }
                        }
                    }
                    item {
                        Button(
                            onClick = { showNasSheet = true },
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            shape = RoundedCornerShape(11.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加 / 管理 NAS", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            val fileTracks = remember(items) {
                items.filter { !it.isDir }.map {
                    val src = it.subtitle.ifEmpty { snapshot.browser.currentPathLabel.ifEmpty { "设备" } }
                    QueueTrack(
                        title = it.title,
                        sourceName = src,
                        fmtLabel = "",
                        disk = it.disk,
                        idx = it.idx,
                        dirPath = src
                    )
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                itemsIndexed(items) { _, item ->
                    val trackSrc = item.subtitle.ifEmpty { snapshot.browser.currentPathLabel.ifEmpty { "设备" } }
                    val track = QueueTrack(
                        title = item.title,
                        sourceName = trackSrc,
                        fmtLabel = "",
                        disk = item.disk,
                        idx = item.idx,
                        dirPath = trackSrc
                    )
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CardBorder),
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        item.title,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.subtitle.isNotEmpty()) {
                                        Text(
                                            item.subtitle,
                                            color = TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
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
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("移除 NAS 共享") },
            text = { Text("确定从数播媒体源移除「${target.title}」吗？（仅取消挂载，不会删除 NAS 上的文件）") },
            confirmButton = {
                TextButton(onClick = {
                    CoreRepository.deleteSource(target.disk)
                    deleteTarget = null
                }) {
                    Text("移除", color = RoseFav)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("取消")
                }
            }
        )
    }
}
