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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// コックピット用カラーパレット
private val CockpitBg = Color(0xFF07090D)
private val CockpitCard = Color(0xFF11151D)
private val CockpitCardAlt = Color(0xFF171C26)
private val CockpitBorder = Color(0xFF252C3A)
private val TextPrimary = Color(0xFFF3F6FA)
private val TextMuted = Color(0xFF8A95A8)

private val MLightBlue = Color(0xFF00A3E0)
private val MDarkBlue = Color(0xFF1C69D4)
private val MRed = Color(0xFFE31D2B)

class MainActivity : ComponentActivity() {
    private lateinit var manager: LedBleManager
    private lateinit var prefs: LedPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = LedPrefs(this)
        manager = LedBleManager(this, prefs)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = CockpitBg,
                    surface = CockpitBg,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = CockpitBg
                ) {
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
        "all" to "ALL",
        "eyeline" to "EYELINE",
        "angel_eye" to "ANGEL EYE",
        "interior" to "INTERIOR"
    )
    val zoneLabelsJa = mapOf(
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

    val activeColor = Color(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
    val connectedCount = statuses.values.count { it == ConnState.CONNECTED }
    val totalCount = LedDeviceSpec.TARGETS.size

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
            .background(CockpitBg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ヘッダー（タイトル + 接続数バッジ + Mストライプ）
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "BMW E92 335i",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp
                        )
                        Text(
                            text = "LED COCKPIT v1.1",
                            color = TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CockpitCard)
                            .border(1.dp, CockpitBorder, RoundedCornerShape(50))
                            .clickable { manager.startAutoConnect() }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (connectedCount > 0) Color(0xFF2EE67D) else Color(0xFF6B7280))
                        )
                        Text(
                            text = "$connectedCount/$totalCount 接続・再探索",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Mカラー風 3色アクセントライン
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                ) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(MLightBlue))
                    Box(Modifier.weight(1f).fillMaxHeight().background(MDarkBlue))
                    Box(Modifier.weight(1f).fillMaxHeight().background(MRed))
                }
            }
        }

        // マスター電源カード（一括ON / OFF）
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { manager.setZonePower("all", true) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = activeColor.copy(alpha = 0.9f),
                        contentColor = Color.Black
                    )
                ) {
                    Text("一括 ON", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                OutlinedButton(
                    onClick = { manager.setZonePower("all", false) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = CockpitCard,
                        contentColor = TextPrimary
                    ),
                    border = ButtonDefaults.outlinedButtonBorder.copy(
                        width = 1.dp,
                        brush = Brush.horizontalGradient(listOf(CockpitBorder, CockpitBorder))
                    )
                ) {
                    Text("一括 OFF", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }

        // ゾーン選択 & ライブカラーコントローラーカード
        item {
            val currentLabel = zoneLabelsJa[selectedZone] ?: "一括"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CockpitCard)
                    .border(1.dp, CockpitBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ゾーンチップ
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    zones.forEach { (id, shortEn) ->
                        val isSelected = selectedZone == id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) activeColor.copy(alpha = 0.16f) else CockpitCardAlt)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) activeColor else CockpitBorder,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedZone = id }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = zoneLabelsJa[id] ?: shortEn,
                                color = if (isSelected) TextPrimary else TextMuted,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                // ライブ発光プレビューバー
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    activeColor.copy(alpha = 0.25f),
                                    activeColor.copy(alpha = (brightness / 100f).coerceIn(0.15f, 1f)),
                                    activeColor.copy(alpha = 0.25f)
                                )
                            )
                        )
                )

                // 選択ゾーン個別ON/OFF
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { manager.setZonePower(selectedZone, true) },
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CockpitCardAlt,
                            contentColor = activeColor
                        )
                    ) {
                        Text("$currentLabel ON", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { manager.setZonePower(selectedZone, false) },
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CockpitCardAlt,
                            contentColor = TextMuted
                        )
                    ) {
                        Text("$currentLabel OFF", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // 明るさスライダー
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("BRIGHTNESS", color = TextMuted, fontSize = 11.sp, letterSpacing = 1.sp)
                        Text(
                            "${brightness.toInt()}%",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = brightness,
                        onValueChange = { brightness = it },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = activeColor,
                            activeTrackColor = activeColor,
                            inactiveTrackColor = CockpitBorder
                        ),
                        onValueChangeFinished = {
                            manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                        }
                    )
                }

                // RGBスライダー
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("RGB TUNER", color = TextMuted, fontSize = 11.sp, letterSpacing = 1.sp)
                        Text(
                            "(${r.toInt()}, ${g.toInt()}, ${b.toInt()})",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = r,
                        onValueChange = { r = it },
                        valueRange = 0f..255f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFFFF4D4D),
                            activeTrackColor = Color(0xFFFF4D4D),
                            inactiveTrackColor = CockpitBorder
                        ),
                        onValueChangeFinished = {
                            manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                        }
                    )
                    Slider(
                        value = g,
                        onValueChange = { g = it },
                        valueRange = 0f..255f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF39E58C),
                            activeTrackColor = Color(0xFF39E58C),
                            inactiveTrackColor = CockpitBorder
                        ),
                        onValueChangeFinished = {
                            manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                        }
                    )
                    Slider(
                        value = b,
                        onValueChange = { b = it },
                        valueRange = 0f..255f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF3B9CFF),
                            activeTrackColor = Color(0xFF3B9CFF),
                            inactiveTrackColor = CockpitBorder
                        ),
                        onValueChangeFinished = {
                            manager.setZoneColor(selectedZone, r.toInt(), g.toInt(), b.toInt(), brightness.toInt())
                        }
                    )
                }
            }
        }

        // プリセット & カスタム5スロットカード
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CockpitCard)
                    .border(1.dp, CockpitBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("PRESETS", color = TextMuted, fontSize = 11.sp, letterSpacing = 1.2.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    presets.forEach { (_, rgb) ->
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(rgb.first, rgb.second, rgb.third))
                                .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable {
                                    r = rgb.first.toFloat()
                                    g = rgb.second.toFloat()
                                    b = rgb.third.toFloat()
                                    manager.setZoneColor(selectedZone, rgb.first, rgb.second, rgb.third, brightness.toInt())
                                }
                        )
                    }
                }

                HorizontalDivider(color = CockpitBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("CUSTOM SLOTS", color = TextMuted, fontSize = 11.sp, letterSpacing = 1.2.sp)
                    Text("タップで適用 / 長押しで保存", color = TextMuted, fontSize = 10.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    customColors.forEachIndexed { index, c ->
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(c.r, c.g, c.b))
                                .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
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
        }

        // 5系統 接続状態セクション
        item {
            Text(
                text = "DEVICE CHANNELS",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp)
            )
        }

        items(LedDeviceSpec.TARGETS) { spec ->
            val st = statuses[spec.id] ?: ConnState.DISCONNECTED
            val dotColor = when (st) {
                ConnState.CONNECTED -> Color(0xFF2EE67D)
                ConnState.CONNECTING -> Color(0xFFFFC107)
                ConnState.DISCONNECTED -> Color(0xFF4B5563)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CockpitCard)
                    .border(1.dp, CockpitBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Column {
                        Text(
                            text = spec.displayName,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${spec.nameKeyword}  •  $st",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(CockpitCardAlt)
                            .border(1.dp, CockpitBorder, RoundedCornerShape(8.dp))
                            .clickable { manager.setSinglePower(spec, true) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("ON", color = Color(0xFF2EE67D), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(CockpitCardAlt)
                            .border(1.dp, CockpitBorder, RoundedCornerShape(8.dp))
                            .clickable { manager.setSinglePower(spec, false) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("OFF", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
