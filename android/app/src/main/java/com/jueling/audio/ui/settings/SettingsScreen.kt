package com.jueling.audio.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.components.CompactChipButton
import com.jueling.audio.ui.components.CompactTextField
import com.jueling.audio.ui.components.HiFiCard
import com.jueling.audio.ui.components.SegmentSwitcher
import com.jueling.audio.ui.theme.*
import uniffi.jueling_core.AppSnapshot
import uniffi.jueling_core.DsdOutputMode

@Composable
fun SettingsScreen(snapshot: AppSnapshot) {
    var manualIp by remember { mutableStateOf("") }
    var confirmAction by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 数播设备连接 (UDP:19505)
        HiFiCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("数播设备连接 (UDP:19505)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                snapshot.devices.forEach { dev ->
                    Surface(
                        color = BgObsidian,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, if (dev.isSelected) AmberGold.copy(alpha = 0.45f) else CardBorder),
                        modifier = Modifier.fillMaxWidth().clickable { CoreRepository.connectDevice(dev.ip) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(dev.ip, color = if (dev.isSelected) AmberGold else TextPrimary, fontSize = 13.sp)
                            Text(if (dev.isSelected) "当前设备" else "点击切换", color = TextMuted, fontSize = 11.sp)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompactTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        placeholder = "手动输入设备 IP",
                        containerColor = BgObsidian,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { if (manualIp.isNotBlank()) CoreRepository.connectDevice(manualIp.trim()) },
                        modifier = Modifier.height(42.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(11.dp)
                    ) {
                        Text("连接", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 2. 设备与版本信息 (:info:)
        HiFiCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("设备与版本信息", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                InfoRow("设备型号", snapshot.settings.deviceModel.ifEmpty { "--" })
                InfoRow("核心版本", snapshot.settings.coreVersion.ifEmpty { "--" })
                InfoRow("音频处理", snapshot.settings.audioVersion.ifEmpty { "--" })
                InfoRow("客户端版本", "2.0.0-alpha")
            }
        }

        // 3. 输出音量 (CMD_SVOL)
        HiFiCard {
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("输出音量", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text("${snapshot.player.volume}%", fontSize = 13.sp, color = AmberGold)
                }
                var vol by remember(snapshot.player.volume) { mutableFloatStateOf(snapshot.player.volume.toFloat()) }
                val volFrac = (vol / 100f).coerceIn(0f, 1f)
                @OptIn(ExperimentalMaterial3Api::class)
                Slider(
                    value = vol,
                    onValueChange = {
                        vol = it
                        CoreRepository.setVolume(it.toInt().toUByte())
                    },
                    valueRange = 0f..100f,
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
                                    .fillMaxWidth(volFrac)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(AmberGold)
                            )
                        }
                    }
                )
            }
        }

        // 4. DSD 输出与播放特性
        HiFiCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("DSD 输出模式", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                val dsdModes = listOf(DsdOutputMode.NATIVE, DsdOutputMode.DO_P, DsdOutputMode.PCM)
                SegmentSwitcher(
                    options = listOf("Native", "DoP", "PCM"),
                    selectedIndex = dsdModes.indexOf(snapshot.settings.dsdOutput).coerceAtLeast(0),
                    onSelect = { idx -> CoreRepository.setDsdOutput(dsdModes[idx]) },
                    height = 38.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("DSD 声道切换", color = TextPrimary, fontSize = 13.sp)
                    Switch(checked = snapshot.settings.dsdChannelSwap, onCheckedChange = { CoreRepository.toggleDsdSwap() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("无缝播放 (Gapless)", color = TextPrimary, fontSize = 13.sp)
                    Switch(checked = snapshot.settings.gaplessPlay, onCheckedChange = { CoreRepository.toggleGapless() })
                }
            }
        }

        // 5. DAC 滤波器 (PCM + DSD)
        HiFiCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("DAC PCM 滤波器", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                val pcmNames = listOf("Sharp", "Slow", "Short Sharp", "Short Slow", "Super Slow", "Low Disp")
                pcmNames.chunked(2).forEachIndexed { rowIdx, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEachIndexed { colIdx, label ->
                            val idx = rowIdx * 2 + colIdx
                            val sel = snapshot.settings.pcmFilterIndex.toInt() == idx
                            CompactChipButton(
                                text = label,
                                selected = sel,
                                onClick = { CoreRepository.setPcmFilter(idx.toUByte()) },
                                height = 36.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Text("DAC DSD 滤波器", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, modifier = Modifier.padding(top = 4.dp))
                SegmentSwitcher(
                    options = listOf("39k~312kHz", "76k~608kHz"),
                    selectedIndex = snapshot.settings.dsdFilterIndex.toInt().coerceIn(0, 1),
                    onSelect = { idx -> CoreRepository.setDsdFilter(idx.toUByte()) },
                    height = 38.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 6. 硬件控制与 App 偏好
        HiFiCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("硬件控制与 App 偏好", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    CompactChipButton(
                        text = "屏显开关",
                        onClick = { CoreRepository.toggleBacklight() },
                        height = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                    CompactChipButton(
                        text = "清除设置",
                        onClick = { confirmAction = "clear" },
                        height = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                    CompactChipButton(
                        text = "数播待机",
                        danger = true,
                        onClick = { confirmAction = "standby" },
                        height = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    confirmAction?.let { act ->
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            title = { Text(if (act == "clear") "清除所有设置" else "待机确认") },
            text = { Text(if (act == "clear") "清除 Wi-Fi、扫描列表等全部设置？" else "确认让数播进入待机状态？") },
            confirmButton = {
                TextButton(onClick = {
                    if (act == "clear") CoreRepository.clearDeviceSettings() else CoreRepository.standbyDevice()
                    confirmAction = null
                }) { Text("确认") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TextMuted, fontSize = 12.sp)
        Text(value, color = TextPrimary, fontSize = 12.sp)
    }
}
