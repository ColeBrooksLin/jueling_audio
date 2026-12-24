package com.jueling.audio.ui.sources

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import com.jueling.audio.ui.components.CompactChipButton
import com.jueling.audio.ui.components.CompactTextField
import com.jueling.audio.ui.components.FolderAddTarget
import com.jueling.audio.ui.components.NasConfigSheet
import com.jueling.audio.ui.components.SegmentSwitcher
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.AppSnapshot
import uniffi.jueling_core.MediaItem
import uniffi.jueling_core.QueueTrack

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SourcesScreen(snapshot: AppSnapshot) {
    var searchText by remember { mutableStateOf("") }
    var showNasSheet by remember { mutableStateOf(false) }
    var favTarget by remember { mutableStateOf<List<QueueTrack>?>(null) }
    var folderTarget by remember { mutableStateOf<FolderAddTarget?>(null) }
    var deleteTarget by remember { mutableStateOf<MediaItem?>(null) }
    var rootSegment by remember { mutableStateOf(0) } // 0 = 设备目录, 1 = NAS
    var multiSelectMode by remember { mutableStateOf(false) }
    val selectedTracks = remember { mutableStateMapOf<String, QueueTrack>() }
    val pendingNas by CoreRepository.pendingNasTargets.collectAsState()

    val isAtRoot = snapshot.browser.currentDisk < 0 && !snapshot.browser.isSearchMode

    LaunchedEffect(snapshot.browser.currentDisk, snapshot.browser.currentDirIdx, snapshot.browser.isSearchMode) {
        multiSelectMode = false
        selectedTracks.clear()
    }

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
                    SegmentSwitcher(
                        options = listOf("设备目录", "NAS"),
                        selectedIndex = rootSegment,
                        onSelect = { rootSegment = it },
                        height = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                    CompactChipButton(
                        text = "刷新",
                        icon = Icons.Default.Refresh,
                        onClick = { CoreRepository.refreshSources() },
                        height = 36.dp
                    )
                    CompactChipButton(
                        text = "索引",
                        icon = Icons.Default.ManageSearch,
                        accent = true,
                        onClick = { CoreRepository.rebuildTrackIndex() },
                        height = 36.dp
                    )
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
                        if (snapshot.browser.items.any { !it.isDir }) {
                            CompactChipButton(
                                text = if (multiSelectMode) "取消" else "多选",
                                accent = multiSelectMode,
                                onClick = {
                                    multiSelectMode = !multiSelectMode
                                    if (!multiSelectMode) selectedTracks.clear()
                                },
                                height = 30.dp
                            )
                        }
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
            if (multiSelectMode) {
                val allSelected = fileTracks.isNotEmpty() && fileTracks.all {
                    selectedTracks.containsKey("${it.disk}|${it.idx}|${it.title}")
                }
                Surface(
                    color = CardDark,
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "已选 ${selectedTracks.size} 首",
                            color = AmberGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        CompactChipButton(
                            text = if (allSelected) "全不选" else "全选",
                            onClick = {
                                if (allSelected) {
                                    selectedTracks.clear()
                                } else {
                                    fileTracks.forEach { t ->
                                        selectedTracks["${t.disk}|${t.idx}|${t.title}"] = t
                                    }
                                }
                            },
                            height = 32.dp
                        )
                        CompactChipButton(
                            text = "收藏",
                            icon = Icons.Default.FavoriteBorder,
                            enabled = selectedTracks.isNotEmpty(),
                            onClick = {
                                CoreRepository.addTracksToFavorites(selectedTracks.values.toList())
                                multiSelectMode = false
                                selectedTracks.clear()
                            },
                            height = 32.dp
                        )
                        CompactChipButton(
                            text = "加歌单",
                            icon = Icons.Default.PlaylistAdd,
                            accent = true,
                            enabled = selectedTracks.isNotEmpty(),
                            onClick = { favTarget = selectedTracks.values.toList() },
                            height = 32.dp
                        )
                        if (snapshot.browser.isSearchMode) {
                            CompactChipButton(
                                text = "取消",
                                onClick = {
                                    multiSelectMode = false
                                    selectedTracks.clear()
                                },
                                height = 32.dp
                            )
                        }
                    }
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
                    val trackKey = "${item.disk}|${item.idx}|${item.title}"
                    val isSelected = selectedTracks.containsKey(trackKey)
                    Surface(
                        color = if (multiSelectMode && isSelected) AmberGold.copy(alpha = 0.08f) else CardDark,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (multiSelectMode && isSelected) AmberGold.copy(alpha = 0.45f) else CardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (item.isDir) {
                                        if (!multiSelectMode) CoreRepository.openDir(item.disk, item.idx)
                                    } else if (multiSelectMode) {
                                        if (isSelected) selectedTracks.remove(trackKey) else selectedTracks[trackKey] = track
                                    } else {
                                        val idxInFiles = fileTracks.indexOfFirst { it.disk == item.disk && it.idx == item.idx }.coerceAtLeast(0)
                                        CoreRepository.playDirTrack(
                                            snapshot.browser.currentPathLabel.ifEmpty { "目录" },
                                            fileTracks,
                                            idxInFiles.toUInt()
                                        )
                                    }
                                },
                                onLongClick = {
                                    if (!item.isDir) {
                                        multiSelectMode = true
                                        selectedTracks[trackKey] = track
                                    }
                                }
                            )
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
                                    when {
                                        item.isDir -> Icons.Default.Folder
                                        multiSelectMode && isSelected -> Icons.Default.CheckCircle
                                        multiSelectMode -> Icons.Default.RadioButtonUnchecked
                                        else -> Icons.Default.MusicNote
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        item.isDir -> AmberGold
                                        multiSelectMode && isSelected -> AmberGold
                                        else -> TextMuted
                                    }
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
                            if (item.isDir && !multiSelectMode) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            val curPath = snapshot.browser.currentPathLabel
                                            val full = if (curPath.isEmpty() || curPath == "根目录" || curPath == "设备目录") {
                                                item.title
                                            } else {
                                                "$curPath / ${item.title}"
                                            }
                                            folderTarget = FolderAddTarget(item.disk, item.idx, item.title, full)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.PlaylistAdd,
                                            contentDescription = "整个文件夹加入歌单",
                                            tint = TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted)
                                }
                            } else if (!item.isDir && !multiSelectMode) {
                                Row {
                                    IconButton(onClick = { CoreRepository.toggleQuickFavorite(track) }, modifier = Modifier.size(32.dp)) {
                                        Icon(
                                            if (item.isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "收藏",
                                            tint = if (item.isFav) RoseFav else TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { favTarget = listOf(track) }, modifier = Modifier.size(32.dp)) {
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
    favTarget?.let { list ->
        AddToPlaylistSheet(
            tracks = list,
            playlists = snapshot.playlists,
            onDismiss = { favTarget = null },
            onDone = {
                multiSelectMode = false
                selectedTracks.clear()
            }
        )
    }
    folderTarget?.let { folder ->
        AddToPlaylistSheet(
            folderTarget = folder,
            playlists = snapshot.playlists,
            onDismiss = { folderTarget = null }
        )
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
