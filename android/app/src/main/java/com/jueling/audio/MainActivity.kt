package com.jueling.audio

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.components.QueueBottomSheet
import com.jueling.audio.ui.player.PlayerScreen
import com.jueling.audio.ui.playlists.PlaylistsScreen
import com.jueling.audio.ui.settings.SettingsScreen
import com.jueling.audio.ui.sources.SourcesScreen
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.ConnectionStatus

enum class MainTab(val label: String) {
    Sources("媒体源"),
    Playlists("歌单"),
    Player("播放"),
    Settings("设置")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            JuelingTheme {
                JuelingMainShell()
            }
        }
    }
}

@Composable
fun JuelingMainShell() {
    val snapshot by CoreRepository.snapshot.collectAsStateWithLifecycle()
    var currentTab by remember { mutableStateOf(MainTab.Sources) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var miniPlayerCollapsed by remember { mutableStateOf(false) }
    var miniOffsetY by remember { mutableFloatStateOf(0f) }
    var containerHeightPx by remember { mutableFloatStateOf(1200f) }

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        CoreRepository.toasts.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        containerColor = BgObsidian,
        topBar = {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF11141B))
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val dotColor = when (snapshot.connection) {
                            is ConnectionStatus.Connected -> EmeraldLive
                            is ConnectionStatus.Connecting -> AmberGold
                            else -> RoseFav
                        }
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(dotColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                        val label = when (val c = snapshot.connection) {
                            is ConnectionStatus.Connected -> "${snapshot.settings.deviceModel.ifEmpty { "JL-Audio" }} · ${c.ip}"
                            is ConnectionStatus.Connecting -> "连接中 · ${c.ip}"
                            is ConnectionStatus.Error -> "连接异常"
                            ConnectionStatus.Disconnected -> "未连接设备"
                        }
                        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    if (snapshot.player.audioSpec.formatName.isNotEmpty()) {
                        Surface(
                            color = AmberGold.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.4f))
                        ) {
                            Text(
                                snapshot.player.audioSpec.formatName,
                                fontSize = 11.sp,
                                color = AmberGold,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
            }
        },
        bottomBar = {
            Column(modifier = Modifier.background(Color(0xFF11141B))) {
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MainTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        val icon = when (tab) {
                            MainTab.Sources -> Icons.Default.Storage
                            MainTab.Playlists -> Icons.Default.Favorite
                            MainTab.Player -> Icons.Default.MusicNote
                            MainTab.Settings -> Icons.Default.Tune
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { currentTab = tab },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                icon,
                                contentDescription = tab.label,
                                tint = if (selected) AmberGold else TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) AmberGold else TextMuted
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .onSizeChanged { containerHeightPx = it.height.toFloat() }
        ) {
            when (currentTab) {
                MainTab.Sources -> SourcesScreen(snapshot = snapshot)
                MainTab.Playlists -> PlaylistsScreen(snapshot = snapshot)
                MainTab.Player -> PlayerScreen(
                    snapshot = snapshot,
                    onOpenQueue = { showQueueSheet = true }
                )
                MainTab.Settings -> SettingsScreen(snapshot = snapshot)
            }

            if ((currentTab == MainTab.Sources || currentTab == MainTab.Playlists) && snapshot.player.trackTitle.isNotEmpty()) {
                val maxUpPx = -(containerHeightPx - 280f).coerceAtLeast(200f)
                FloatingMiniPlayer(
                    snapshot = snapshot,
                    collapsed = miniPlayerCollapsed,
                    onToggleCollapse = { miniPlayerCollapsed = it },
                    onDragY = { dy -> miniOffsetY = (miniOffsetY + dy).coerceIn(maxUpPx, 0f) },
                    onOpenPlayer = { currentTab = MainTab.Player },
                    onOpenQueue = { showQueueSheet = true },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset { IntOffset(0, miniOffsetY.roundToInt()) }
                )
            }
        }
    }

    if (showQueueSheet) {
        QueueBottomSheet(
            queue = snapshot.queue,
            onDismiss = { showQueueSheet = false }
        )
    }
}

@Composable
private fun FloatingMiniPlayer(
    snapshot: uniffi.jueling_core.AppSnapshot,
    collapsed: Boolean,
    onToggleCollapse: (Boolean) -> Unit,
    onDragY: (Float) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPlaying = snapshot.player.isPlaying
    val infiniteTransition = rememberInfiniteTransition(label = "mini_breath")
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_alpha"
    )
    val breathScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_scale"
    )
    val discRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "disc_rotation"
    )

    val borderColor = if (isPlaying) AmberGold.copy(alpha = breathAlpha) else Color(0xFF2E3544)

    AnimatedContent(
        targetState = collapsed,
        modifier = modifier,
        label = "mini_player_collapse"
    ) { isCollapsed ->
        if (isCollapsed) {
            // Right-edge docked semicircle with breathing glow & spinning disc
            Surface(
                color = Color(0xFF1A1E27),
                shape = RoundedCornerShape(topStart = 34.dp, bottomStart = 34.dp, topEnd = 0.dp, bottomEnd = 0.dp),
                border = BorderStroke(1.5.dp, borderColor),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .width(54.dp)
                    .height(68.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            if (dragAmount.x < -18f) onToggleCollapse(false)
                            onDragY(dragAmount.y)
                        }
                    }
                    .clickable { onToggleCollapse(false) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isPlaying) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .scale(breathScale)
                                .clip(CircleShape)
                                .background(AmberGold.copy(alpha = 0.18f * breathAlpha))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (isPlaying) AmberGold else Color(0xFF2B313F)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Album,
                            contentDescription = "展开迷你播放条",
                            tint = if (isPlaying) BgObsidian else TextMuted,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(if (isPlaying) discRotation else 0f)
                        )
                    }
                }
            }
        } else {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            if (dragAmount.x > 20f) onToggleCollapse(true)
                            onDragY(dragAmount.y)
                        }
                    }
                    .clickable { onOpenPlayer() },
                color = Color(0xFF1A1E27),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, borderColor),
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = { onToggleCollapse(true) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowRight,
                            contentDescription = "收起迷你播放条",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            snapshot.player.trackTitle,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${snapshot.player.audioSpec.formatName} · ${snapshot.player.dirName}",
                            color = TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onOpenQueue, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.QueueMusic, contentDescription = "队列", tint = TextMuted, modifier = Modifier.size(20.dp))
                        }
                        Box(contentAlignment = Alignment.Center) {
                            if (isPlaying) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .scale(breathScale)
                                        .clip(CircleShape)
                                        .background(AmberGold.copy(alpha = 0.22f * breathAlpha))
                                )
                            }
                            IconButton(
                                onClick = { CoreRepository.togglePlay() },
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(AmberGold)
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "播放/暂停",
                                    tint = BgObsidian,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        IconButton(onClick = { CoreRepository.nextTrack() }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.SkipNext, contentDescription = "下一曲", tint = TextPrimary, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}
