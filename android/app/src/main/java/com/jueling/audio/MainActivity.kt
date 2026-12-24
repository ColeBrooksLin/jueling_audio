package com.jueling.audio

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        CoreRepository.toasts.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        containerColor = BgObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val connected = snapshot.connection is ConnectionStatus.Connected
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (connected) EmeraldLive else TextMuted)
                    )
                    val label = when (val c = snapshot.connection) {
                        is ConnectionStatus.Connected -> "${snapshot.settings.deviceModel.ifEmpty { "JL-Audio" }} · ${c.ip}"
                        is ConnectionStatus.Connecting -> "连接中 · ${c.ip}"
                        is ConnectionStatus.Error -> "连接异常"
                        ConnectionStatus.Disconnected -> "未连接设备"
                    }
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                }
                if (snapshot.player.audioSpec.formatName.isNotEmpty()) {
                    Text(
                        snapshot.player.audioSpec.formatName,
                        fontSize = 11.sp,
                        color = AmberGold,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        bottomBar = {
            Column {
                if (currentTab != MainTab.Player && snapshot.player.trackTitle.isNotEmpty()) {
                    if (miniPlayerCollapsed) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Surface(
                                color = Color(0xFF1D212A),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.clickable { miniPlayerCollapsed = false }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowLeft,
                                        contentDescription = "展开迷你播放条",
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    IconButton(
                                        onClick = { CoreRepository.togglePlay() },
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(AmberGold)
                                    ) {
                                        Icon(
                                            if (snapshot.player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "播放/暂停",
                                            tint = BgObsidian,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .clickable { currentTab = MainTab.Player },
                            color = Color(0xFF1D212A),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IconButton(
                                    onClick = { miniPlayerCollapsed = true },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowRight,
                                        contentDescription = "收起迷你播放条",
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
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
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { showQueueSheet = true }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.QueueMusic, contentDescription = "队列", tint = TextMuted)
                                    }
                                    IconButton(
                                        onClick = { CoreRepository.togglePlay() },
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(AmberGold)
                                    ) {
                                        Icon(
                                            if (snapshot.player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "播放/暂停",
                                            tint = BgObsidian
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                NavigationBar(containerColor = Color(0xFF14171D)) {
                    MainTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            MainTab.Sources -> Icons.Default.Storage
                            MainTab.Playlists -> Icons.Default.Favorite
                            MainTab.Player -> Icons.Default.MusicNote
                            MainTab.Settings -> Icons.Default.Tune
                        }
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AmberGold,
                                selectedTextColor = AmberGold,
                                unselectedIconColor = TextMuted,
                                unselectedTextColor = TextMuted,
                                indicatorColor = AmberGold.copy(alpha = 0.14f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (currentTab) {
                MainTab.Sources -> SourcesScreen(snapshot = snapshot)
                MainTab.Playlists -> PlaylistsScreen(snapshot = snapshot)
                MainTab.Player -> PlayerScreen(
                    snapshot = snapshot,
                    onOpenQueue = { showQueueSheet = true }
                )
                MainTab.Settings -> SettingsScreen(snapshot = snapshot)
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
