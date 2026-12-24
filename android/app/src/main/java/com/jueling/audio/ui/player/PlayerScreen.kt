package com.jueling.audio.ui.player

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.components.AddToPlaylistSheet
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.AppSnapshot
import uniffi.jueling_core.PlayMode
import uniffi.jueling_core.QueueTrack

@Composable
fun PlayerScreen(
    snapshot: AppSnapshot,
    onOpenQueue: () -> Unit
) {
    val player = snapshot.player
    var showLyrics by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }

    val currentQueueTrack = QueueTrack(
        title = player.trackTitle.ifEmpty { "未在播放" },
        sourceName = player.sourceLabel.ifEmpty { player.dirName },
        fmtLabel = player.audioSpec.formatName,
        disk = player.disk,
        idx = player.idx,
        dirPath = player.dirName
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Cover <-> Lyrics Stage
        Surface(
            color = CardDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clickable { showLyrics = !showLyrics }
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (showLyrics) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(player.trackTitle.ifEmpty { "暂无曲目" }, color = AmberGold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("LRC 歌词同步视图（点击切回封面）", color = TextMuted, fontSize = 12.sp)
                    }
                } else {
                    val coverBitmap = remember(player.coverFilePath) {
                        player.coverFilePath?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() }
                    }
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = "专辑封面",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF78350F).copy(alpha = 0.72f), Color(0xFF242124), Color(0xFF13161E))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(136.dp)
                                    .clip(CircleShape)
                                    .border(4.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(AmberGold.copy(alpha = 0.9f))
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.align(Alignment.TopStart).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.52f),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(
                                if (snapshot.queue.isFromPlaylist) "歌单队列接管" else "原机目录播放",
                                color = if (snapshot.queue.isFromPlaylist) AmberGold else TextMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        if (player.dirName.isNotEmpty()) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.52f),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Text(
                                    "目录: ${player.dirName}",
                                    color = AmberGold,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.52f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp)
                            .clickable { CoreRepository.toggleCoverFace() }
                    ) {
                        Text(
                            "正反面",
                            color = TextPrimary.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.52f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(14.dp)
                ) {
                    Text(
                        if (showLyrics) "封面" else "词",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Track Title + Spec + Favorite
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    player.trackTitle.ifEmpty { "等待连接数播..." },
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val spec = player.audioSpec
                val specText = if (spec.sampleRateHz > 0u) {
                    "${spec.formatName} · ${spec.bitsPerSample} bit · ${spec.sampleRateHz} Hz"
                } else {
                    "未获取到音频规格"
                }
                Text(specText, color = AmberGold, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = CardDark,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.size(38.dp).clickable { CoreRepository.toggleQuickFavorite(currentQueueTrack) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (player.isCurrentFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "收藏",
                            tint = if (player.isCurrentFav) RoseFav else TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                Surface(
                    color = CardDark,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.height(38.dp).clickable { showAddSheet = true }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text("+ 歌单", fontSize = 12.sp, color = TextPrimary)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Sleek Hi-Fi SeekBar
        val dur = player.durationSec.toFloat().coerceAtLeast(1f)
        var draggingPos by remember(player.positionSec) { mutableFloatStateOf(player.positionSec.toFloat()) }
        val progress = (draggingPos.coerceIn(0f, dur) / dur).coerceIn(0f, 1f)
        @OptIn(ExperimentalMaterial3Api::class)
        Slider(
            value = draggingPos.coerceIn(0f, dur),
            onValueChange = { draggingPos = it },
            onValueChangeFinished = { CoreRepository.seek(draggingPos.toUInt()) },
            valueRange = 0f..dur,
            thumb = {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(AmberGold)
                )
            },
            track = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFF272C3A))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AmberGold)
                    )
                }
            }
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatSec(player.positionSec), color = TextMuted, fontSize = 11.sp)
            Text(formatSec(player.durationSec), color = TextMuted, fontSize = 11.sp)
        }

        Spacer(Modifier.height(8.dp))

        // Transport Row
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { CoreRepository.cyclePlayMode() }) {
                val icon = when (player.playMode) {
                    PlayMode.LIST_LOOP -> Icons.Default.Repeat
                    PlayMode.SHUFFLE -> Icons.Default.Shuffle
                    PlayMode.SINGLE_LOOP -> Icons.Default.RepeatOne
                }
                Icon(icon, contentDescription = "循环模式", tint = TextMuted)
            }
            IconButton(onClick = { CoreRepository.prevTrack() }) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "上一曲", tint = TextPrimary, modifier = Modifier.size(32.dp))
            }
            IconButton(
                onClick = { CoreRepository.togglePlay() },
                modifier = Modifier.size(60.dp).clip(CircleShape).background(AmberGold)
            ) {
                Icon(
                    if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "播放/暂停",
                    tint = BgObsidian,
                    modifier = Modifier.size(32.dp)
                )
            }
            IconButton(onClick = { CoreRepository.nextTrack() }) {
                Icon(Icons.Default.SkipNext, contentDescription = "下一曲", tint = TextPrimary, modifier = Modifier.size(32.dp))
            }
            IconButton(onClick = onOpenQueue) {
                Icon(Icons.Default.QueueMusic, contentDescription = "当前队列", tint = TextPrimary)
            }
        }
    }

    if (showAddSheet) {
        AddToPlaylistSheet(
            tracks = listOf(currentQueueTrack),
            playlists = snapshot.playlists,
            onDismiss = { showAddSheet = false }
        )
    }
}

private fun formatSec(sec: UInt): String {
    val s = sec.toInt()
    return "%02d:%02d".format(s / 60, s % 60)
}
