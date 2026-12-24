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

    val zones = listOf(
        "all" to "一括",
        "eyeline" to "アイライン",
        "angel_eye" to "イカリング",
        "interior" to "内装"
    )
    var selectedZone by remember { mutableStateOf("all") }

    val zoneSaved = remember(selectedZone) { prefs.loadZone(selectedZone) }
    var r by remember(selectedZone) { mutableFloatStateOf(zoneSaved.r.toFloat()) }
    var g by remember(selectedZone) { mutableFloatStateOf(zoneSaved.g.toFloat()) }
    var b by remember(selectedZone) { mutableFloatStateOf(zoneSaved.b.toFloat()) }
    var brightness by remember(selectedZone) { mutableFloatStateOf(zoneSaved.brightness.toFloat()) }

    var customColors by remember { mutableStateOf(prefs.loadCustomColors()) }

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
            .statusBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("BMW E92 BLE LED 統合 v1.1", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { manager.setZonePower("all", true) }, modifier = Modifier.weight(1f)) {
                    Text("一括 ON")
                }
                OutlinedButton(onClick = { manager.setZonePower("all", false) }, modifier = Modifier.weight(1f)) {
                    Text("一括 OFF")
                }
                TextButton(onClick = { manager.startAutoConnect() }) {
                    Text("再探索")
                }
            }
        }

        // 操作対象ゾーンの切り替え
        item {
            Text("操作する場所を選択", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                zones.forEach { (id, label) ->
                    FilterChip(
                        selected = selectedZone == id,
                        onClick = { selectedZone = id },
                        label = { Text(label) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { manager.setZonePower(selectedZone, true) },
                    modifier = Modifier.weight(1f)
                ) {
                    val label = zones.first { it.first == selectedZone }.second
                    Text("$label ON")
                }
                OutlinedButton(
                    onClick = { manager.setZonePower(selectedZone, false) },
                    modifier = Modifier.weight(1f)
                ) {
                    val label = zones.first { it.first == selectedZone }.second
                    Text("$label OFF")
                }
            }
        }

        item {
            val label = zones.first { it.first == selectedZone }.second
            Text("プリセット（$label）", style = MaterialTheme.typography.titleMedium)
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
                                manager.setZoneColor(selectedZone, rgb.first, rgb.second, rgb.third, brightness.toInt())
                            }
                    )
                }
            }
        }

        // カスタムカラー5個保存スロット
        item {
            Text("カスタム保存（タップで適用 / 長押しで保存）", style = MaterialTheme.typography.titleMedium)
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
                                    manager.setZoneColor(selectedZone, c.r, c.g, c.b, brightness.toInt())
                                },
                                onLongClick = {
                                    prefs.saveCustomColor(index, r.toInt(), g.toInt(), b.toInt())
                                    customColors = prefs.loadCustomColors()
                                }
                            )
                    )
                }
            }
        }

        // 明るさバー
        item {
            Text("明るさ: ${brightness.toInt()}%", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = brightness,
                onValueChange = { brightness = it },
                valueRange = 0f..100f,
                onValueChangeFinished = {
                    manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                }
            )
        }

        // RGB調整バー
        item {
            Text("RGB調整: (${r.toInt()}, ${g.toInt()}, ${b.toInt()})", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = r,
                onValueChange = { r = it },
                valueRange = 0f..255f,
                onValueChangeFinished = {
                    manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                }
            )
            Slider(
                value = g,
                onValueChange = { g = it },
                valueRange = 0f..255f,
                onValueChangeFinished = {
                    manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                }
            )
            Slider(
                value = b,
                onValueChange = { b = it },
                valueRange = 0f..255f,
                onValueChangeFinished = {
                    manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                }
            )
        }

        item {
            HorizontalDivider()
            Text("5系統 接続状態（個別ON/OFF）", style = MaterialTheme.typography.titleMedium)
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
