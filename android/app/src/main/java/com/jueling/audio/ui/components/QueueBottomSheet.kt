package com.jueling.audio.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.PlayMode
import uniffi.jueling_core.PlayQueueState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
    queue: PlayQueueState,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = CardDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("当前播放", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text("(${queue.tracks.size})", fontSize = 13.sp, color = TextMuted)
                    Surface(
                        color = BgObsidian,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (queue.isFromPlaylist) "歌单队列接管" else "原机目录播放",
                            fontSize = 10.sp,
                            color = if (queue.isFromPlaylist) AmberGold else TextMuted,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = TextMuted)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val (modeLabel, modeIcon) = when (queue.playMode) {
                    PlayMode.LIST_LOOP -> "列表循环" to Icons.Default.Repeat
                    PlayMode.SHUFFLE -> "随机播放" to Icons.Default.Shuffle
                    PlayMode.SINGLE_LOOP -> "单曲循环" to Icons.Default.RepeatOne
                }
                CompactChipButton(
                    text = modeLabel,
                    icon = modeIcon,
                    onClick = { CoreRepository.cyclePlayMode() },
                    height = 34.dp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactChipButton(
                        text = "收藏全部",
                        icon = Icons.Default.FavoriteBorder,
                        onClick = {
                            val name = "队列_${queue.queueSourceName.ifEmpty { "收藏" }}"
                            val id = CoreRepository.createPlaylist(name)
                            if (id != null) {
                                queue.tracks.forEach { CoreRepository.addTrackToPlaylist(id, it) }
                            }
                        },
                        height = 34.dp
                    )
                    CompactChipButton(
                        text = "清空",
                        icon = Icons.Default.DeleteOutline,
                        onClick = { CoreRepository.clearQueue() },
                        height = 34.dp
                    )
                }
            }

            HorizontalDivider(color = CardBorder)

            if (queue.tracks.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                    Text("当前队列为空，去「媒体源」或「歌单」选歌吧", color = TextMuted, fontSize = 13.sp)
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(queue.tracks) { index, track ->
                        val active = index.toUInt() == queue.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    CoreRepository.playQueueIndex(index.toUInt())
                                    onDismiss()
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (active) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = "${track.title} - ${track.sourceName}",
                                    color = if (active) AmberGold else TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { CoreRepository.removeQueueIndex(index.toUInt()) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "移除", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        HorizontalDivider(color = CardBorder.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}
