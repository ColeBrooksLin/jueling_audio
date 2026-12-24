package com.jueling.audio.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NasConfigSheet(onDismiss: () -> Unit) {
    val saved = remember { CoreRepository.loadLatestNasProfile() }
    var ip by remember { mutableStateOf(saved?.ip ?: "192.168.5.220") }
    var user by remember { mutableStateOf(saved?.username ?: "admin") }
    var pass by remember { mutableStateOf(saved?.password ?: "") }
    var manualShare by remember { mutableStateOf("") }
    var isScanning by remember { mutableStateOf(false) }
    var scanHint by remember { mutableStateOf<String?>(null) }
    var discoveredShares by remember { mutableStateOf(saved?.lastShares ?: emptyList()) }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    val subpaths = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(Unit) {
        CoreRepository.nasShares.collect { (_, shares) ->
            isScanning = false
            scanHint = null
            discoveredShares = shares
            shares.forEach { if (!selected.containsKey(it)) selected[it] = false }
        }
    }

    LaunchedEffect(isScanning) {
        if (isScanning) {
            kotlinx.coroutines.delay(5000)
            if (isScanning) {
                isScanning = false
                scanHint = "未收到设备端 :NASV: 返回。可在下方手动填写共享卷名（如 data）；若仍无法挂载，请确认 NAS 已开启 SMBv1 且密码不含 # / ^ 等特殊字符。"
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CardDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("添加 / 管理 NAS 播放源", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AmberGold)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("NAS 服务器 IP", color = TextMuted, fontSize = 11.sp)
                CompactTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    placeholder = "例如 192.168.5.220",
                    containerColor = BgObsidian
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("用户名", color = TextMuted, fontSize = 11.sp)
                        CompactTextField(
                            value = user,
                            onValueChange = { user = it },
                            placeholder = "admin",
                            containerColor = BgObsidian
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("密码", color = TextMuted, fontSize = 11.sp)
                        CompactTextField(
                            value = pass,
                            onValueChange = { pass = it },
                            placeholder = "输入密码",
                            isPassword = true,
                            containerColor = BgObsidian
                        )
                    }
                }
                CompactChipButton(
                    text = if (isScanning) "正在扫描共享目录..." else "扫描共享目录",
                    accent = true,
                    enabled = !isScanning,
                    height = 40.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        isScanning = true
                        scanHint = null
                        CoreRepository.scanNasShares(ip, user, pass)
                    }
                )

                scanHint?.let { hint ->
                    Text(hint, fontSize = 11.sp, color = AmberGold)
                }

                if (discoveredShares.isNotEmpty()) {
                    Text("勾选要挂载的共享卷（支持填写子目录如 music）：", fontSize = 12.sp, color = TextMuted)
                    discoveredShares.forEach { share ->
                        val checked = selected[share] ?: false
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selected[share] = !checked }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(share, color = TextPrimary, fontSize = 13.sp)
                                Checkbox(checked = checked, onCheckedChange = { selected[share] = it })
                            }
                            if (checked) {
                                CompactTextField(
                                    value = subpaths[share] ?: "",
                                    onValueChange = { subpaths[share] = it },
                                    placeholder = "子目录（可选，如 music）",
                                    containerColor = BgObsidian,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, bottom = 6.dp)
                                )
                            }
                        }
                    }
                } else {
                    Text("手动输入共享路径", color = TextMuted, fontSize = 11.sp)
                    CompactTextField(
                        value = manualShare,
                        onValueChange = { manualShare = it },
                        placeholder = "如 data 或 data/music",
                        containerColor = BgObsidian
                    )
                }
            }

            Button(
                onClick = {
                    val chosen = discoveredShares.filter { selected[it] == true }.map { share ->
                        val sub = (subpaths[share] ?: "").trim().trim('/', '\\')
                        if (sub.isNotEmpty()) "$share/$sub" else share
                    }.toMutableList()
                    val m = manualShare.trim().trimStart('\\', '/')
                    if (m.isNotEmpty() && !chosen.contains(m)) {
                        chosen.add(m)
                    }
                    if (chosen.isNotEmpty()) {
                        CoreRepository.mountNasShares(ip, user, pass, chosen)
                        onDismiss()
                    } else {
                        scanHint = "请至少勾选一个共享卷（如 data）"
                    }
                },
                modifier = Modifier.fillMaxWidth().height(42.dp),
                shape = RoundedCornerShape(11.dp)
            ) {
                Text("保存并挂载到媒体源", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
