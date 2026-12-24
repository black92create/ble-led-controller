package com.example.bleledcontroller

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private lateinit var manager: LedBleManager
    private lateinit var prefs: LedPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = LedPrefs(this)
        manager = LedBleManager(this, prefs)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ControllerScreen(manager, prefs)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        manager.release()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ControllerScreen(manager: LedBleManager, prefs: LedPrefs) {
    val statuses by manager.statuses.collectAsState()
    val saved by manager.ledState.collectAsState()

    var r by remember(saved) { mutableFloatStateOf(saved.r.toFloat()) }
    var g by remember(saved) { mutableFloatStateOf(saved.g.toFloat()) }
    var b by remember(saved) { mutableFloatStateOf(saved.b.toFloat()) }

    var customColors by remember { mutableStateOf(prefs.loadCustomColors()) }

    // グループ定義
    val headlightIds = setOf("eyeline", "angel_eye")
    val interiorIds = setOf("ambient_main", "ambient_upper", "star_mat")

    val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) manager.startAutoConnect()
    }

    LaunchedEffect(Unit) {
        launcher.launch(perms)
    }

    val presets = listOf(
        "イエロー" to Triple(255, 220, 0),
        "ホワイト" to Triple(255, 255, 255),
        "アイスブルー" to Triple(0, 200, 255),
        "レッド" to Triple(255, 0, 0),
        "パープル" to Triple(180, 0, 255)
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding() // ← これで時計との重なりを解消！
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("BMW E92 BLE LED 統合", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { manager.setAllPower(true) }, modifier = Modifier.weight(1f)) {
                    Text("一括 ON")
                }
                OutlinedButton(onClick = { manager.setAllPower(false) }, modifier = Modifier.weight(1f)) {
                    Text("一括 OFF")
                }
                TextButton(onClick = { manager.startAutoConnect() }) {
                    Text("再探索")
                }
            }
        }

        // グループ操作ボタン
        item {
            Text("グループ操作", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        LedDeviceSpec.TARGETS.filter { it.id in headlightIds }
                            .forEach { manager.setSinglePower(it, true) }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("ヘッドライト ON") }
                OutlinedButton(
                    onClick = {
                        LedDeviceSpec.TARGETS.filter { it.id in headlightIds }
                            .forEach { manager.setSinglePower(it, false) }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("OFF") }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        LedDeviceSpec.TARGETS.filter { it.id in interiorIds }
                            .forEach { manager.setSinglePower(it, true) }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("内装 ON") }
                OutlinedButton(
                    onClick = {
                        LedDeviceSpec.TARGETS.filter { it.id in interiorIds }
                            .forEach { manager.setSinglePower(it, false) }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("OFF") }
            }
        }

        item {
            Text("プリセット（一括）", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                presets.forEach { (_, rgb) ->
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(rgb.first, rgb.second, rgb.third))
                            .clickable {
                                r = rgb.first.toFloat()
                                g = rgb.second.toFloat()
                                b = rgb.third.toFloat()
                                manager.setAllColor(rgb.first, rgb.second, rgb.third)
                            }
                    )
                }
            }
        }

        // カスタムカラー5個保存スロット
        item {
            Text("カスタム保存（タップで適用 / 長押しで今の色を保存）", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                customColors.forEachIndexed { index, c ->
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(c.r, c.g, c.b))
                            .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                            .combinedClickable(
                                onClick = {
                                    r = c.r.toFloat()
                                    g = c.g.toFloat()
                                    b = c.b.toFloat()
                                    manager.setAllColor(c.r, c.g, c.b)
                                },
                                onLongClick = {
                                    val ri = r.toInt()
                                    val gi = g.toInt()
                                    val bi = b.toInt()
                                    prefs.saveCustomColor(index, ri, gi, bi)
                                    customColors = prefs.loadCustomColors()
                                }
                            )
                    )
                }
            }
        }

        item {
            Text("RGB調整: (${r.toInt()}, ${g.toInt()}, ${b.toInt()})", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = r,
                onValueChange = { r = it },
                valueRange = 0f..255f,
                onValueChangeFinished = { manager.setAllColor(r.toInt(), g.toInt(), b.toInt()) }
            )
            Slider(
                value = g,
                onValueChange = { g = it },
                valueRange = 0f..255f,
                onValueChangeFinished = { manager.setAllColor(r.toInt(), g.toInt(), b.toInt()) }
            )
            Slider(
                value = b,
                onValueChange = { b = it },
                valueRange = 0f..255f,
                onValueChangeFinished = { manager.setAllColor(r.toInt(), g.toInt(), b.toInt()) }
            )
        }

        item {
            HorizontalDivider()
            Text("5系統 接続状態（個別操作）", style = MaterialTheme.typography.titleMedium)
        }

        items(LedDeviceSpec.TARGETS) { spec ->
            val st = statuses[spec.id] ?: ConnState.DISCONNECTED
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(spec.displayName, style = MaterialTheme.typography.bodyLarge)
                        Text("${spec.nameKeyword} / $st", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { manager.setSinglePower(spec, true) }) { Text("ON") }
                        TextButton(onClick = { manager.setSinglePower(spec, false) }) { Text("OFF") }
                    }
                }
            }
        }
    }
}
