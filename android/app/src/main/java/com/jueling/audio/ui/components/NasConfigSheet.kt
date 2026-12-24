package com.jueling.audio.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jueling.audio.bridge.CoreRepository
import com.jueling.audio.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NasConfigSheet(onDismiss: () -> Unit) {
    val saved = remember { CoreRepository.loadLatestNasProfile() }
    var ip by remember { mutableStateOf(saved?.ip ?: "192.168.1.10") }
    var user by remember { mutableStateOf(saved?.username ?: "jialong") }
    var pass by remember { mutableStateOf(saved?.password ?: "1234") }
    var discoveredShares by remember { mutableStateOf(saved?.lastShares ?: emptyList()) }
    val selected = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(Unit) {
        CoreRepository.nasShares.collect { (_, shares) ->
            discoveredShares = shares
            shares.forEach { if (!selected.containsKey(it)) selected[it] = true }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CardDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("添加 / 管理 NAS 播放源", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AmberGold)
            OutlinedTextField(
                value = ip,
                onValueChange = { ip = it },
                label = { Text("NAS 服务器 IP") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("用户名") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedButton(
                onClick = { CoreRepository.scanNasShares(ip, user, pass) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("扫描共享卷 (:NASV:)")
            }

            if (discoveredShares.isNotEmpty()) {
                Text("选择要挂载的共享卷：", fontSize = 12.sp, color = TextMuted)
                discoveredShares.forEach { share ->
                    val checked = selected[share] ?: false
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected[share] = !checked }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(share, color = TextPrimary, fontSize = 13.sp)
                        Checkbox(checked = checked, onCheckedChange = { selected[share] = it })
                    }
                }
            }

            Button(
                onClick = {
                    val chosen = discoveredShares.filter { selected[it] == true }
                    CoreRepository.mountNasShares(ip, user, pass, chosen)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("保存并添加到媒体源 (CMD_NASS)")
            }
        }
    }
}
