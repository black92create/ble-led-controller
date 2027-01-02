package com.example.bleledcontroller

import android.Manifest
import android.graphics.Color as AndroidColor
import android.os.Build
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

private val CockpitBg = Color(0xFF0A0B0E)
private val CockpitCard = Color(0xFF14161C)
private val CockpitCardAlt = Color(0xFF1C1F27)
private val CockpitBorder = Color(0xFF282C36)
private val AccentGold = Color(0xFFE5C491)
private val TextPrimary = Color(0xFFF3F6FA)
private val TextMuted = Color(0xFF8A92A2)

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

    var activeTab by remember { mutableIntStateOf(0) }
    var selectedZone by remember { mutableStateOf("angel_eye") }

    val zoneSaved = remember(selectedZone) { prefs.loadZone(selectedZone) }
    var r by remember(selectedZone) { mutableIntStateOf(zoneSaved.r) }
    var g by remember(selectedZone) { mutableIntStateOf(zoneSaved.g) }
    var b by remember(selectedZone) { mutableIntStateOf(zoneSaved.b) }
    var brightness by remember(selectedZone) { mutableFloatStateOf(zoneSaved.brightness.toFloat()) }

    val slotGroup = if (activeTab == 0) "headlight" else "interior"
    var customColors by remember(activeTab) { mutableStateOf(prefs.loadCustomColors(slotGroup)) }
    val slotBrightness = remember {
        mutableStateListOf(
            prefs.loadSlotBrightness(0, zoneSaved.brightness).toFloat(),
            prefs.loadSlotBrightness(1, zoneSaved.brightness).toFloat(),
            prefs.loadSlotBrightness(2, zoneSaved.brightness).toFloat(),
            prefs.loadSlotBrightness(3, zoneSaved.brightness).toFloat(),
            prefs.loadSlotBrightness(4, zoneSaved.brightness).toFloat()
        )
    }

    var selectedSlotIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(activeTab) {
        for (i in slotBrightness.indices) slotBrightness[i] = prefs.loadSlotBrightness(i, 100, slotGroup).toFloat()
        selectedSlotIndex = null
    }
    var showColorDialog by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
            var showChannels by remember { mutableStateOf(false) }
    var headlightWelcomePattern by remember { mutableIntStateOf(prefs.loadWelcomePattern("headlight")) }
    var interiorWelcomePattern by remember { mutableIntStateOf(prefs.loadWelcomePattern("interior")) }
    var welcomeDelaySeconds by remember { mutableIntStateOf(prefs.loadWelcomeDelaySeconds()) }
    var welcomeDirty by remember { mutableStateOf(false) }
    var saveTargetSlot by remember { mutableIntStateOf(0) }

    val activeColor = Color(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
    fun photoColor(zone: String): Color {
        if (selectedZone == zone || selectedZone == "all" || (selectedZone == "headlight" && (zone == "angel_eye" || zone == "eyeline")) || (zone == "interior" && (selectedZone == "ambient_main" || selectedZone == "ambient_upper" || selectedZone == "ambient_pair"))) return activeColor
        val saved = prefs.loadZone(zone)
        return Color(saved.r, saved.g, saved.b)
    }
    fun photoBrightness(zone: String): Float {
        return if (selectedZone == zone || selectedZone == "all" || (selectedZone == "headlight" && (zone == "angel_eye" || zone == "eyeline")) || (zone == "interior" && (selectedZone == "ambient_main" || selectedZone == "ambient_upper" || selectedZone == "ambient_pair"))) brightness
        else prefs.loadZone(zone).brightness.toFloat()
    }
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

    val headlightZones = listOf(
        Triple("angel_eye", "イカリング", "Angel Eyes"),
        Triple("eyeline", "アイライン", "Eyeline LED"),
        Triple("headlight", "ヘッドライト一括", "Angel Eyes + Eyeline"),
        Triple("all", "一括（全体）", "All Lights")
    )
    val interiorZones = listOf(
        Triple("interior", "車内照明", "Ambient / Starlight"),
        Triple("ambient_main", "アンビエントメイン", "Ambient Main"),
        Triple("ambient_upper", "アンビエント上段", "Ambient Upper"),
        Triple("ambient_pair", "アンビエント一括", "Ambient Main + Upper"),
        Triple("all", "一括（全体）", "All Lights")
    )
    val currentZones = if (activeTab == 0) headlightZones else interiorZones

    val zoneLabelsJa = mapOf(
        "all" to "一括",
        "eyeline" to "アイライン",
        "angel_eye" to "イカリング",
        "interior" to "車内照明",
        "headlight" to "ヘッドライト一括",
        "ambient_main" to "アンビエントメイン",
        "ambient_upper" to "アンビエント上段"
    )

    val presets = listOf(
        "ホワイト" to Triple(255, 255, 255),
        "アンバー" to Triple(255, 165, 0),
        "レッド" to Triple(255, 0, 0),
        "パープル" to Triple(180, 0, 255),
        "ブルー" to Triple(40, 120, 255),
        "アイスブルー" to Triple(0, 210, 255)
    )

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("全設定リセット") },
            text = { Text("色・明るさ・ウェルカム演出・カスタムスロットなど、すべての設定を初期状態に戻します。本当にリセットしますか？") },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirm = false
                    prefs.resetAll()
                    r = 255; g = 255; b = 255; brightness = 100f
                    customColors = prefs.loadCustomColors(slotGroup)
                    for (i in slotBrightness.indices) slotBrightness[i] = 100f
                    headlightWelcomePattern = 1
                    interiorWelcomePattern = 1
                    welcomeDelaySeconds = 0
                    manager.setZonePower("all", true)
                    manager.setZoneColor("all", 255, 255, 255, 100)
                }) { Text("リセットする", color = Color(0xFFFF8A80)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("キャンセル") }
            }
        )
    }

    if (showColorDialog) {
        val initSlotBright = slotBrightness.getOrElse(saveTargetSlot) { brightness }
        var dr by remember(saveTargetSlot) { mutableIntStateOf(r) }
        var dg by remember(saveTargetSlot) { mutableIntStateOf(g) }
        var db by remember(saveTargetSlot) { mutableIntStateOf(b) }
        var dBright by remember(saveTargetSlot) { mutableFloatStateOf(initSlotBright) }

        AlertDialog(
            onDismissRequest = { showColorDialog = false },
            containerColor = CockpitCard,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "カスタムカラー作成（スロット ${saveTargetSlot + 1}）",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (0 until 5).forEach { idx ->
                            val isSelected = saveTargetSlot == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) AccentGold.copy(alpha = 0.25f) else CockpitCardAlt)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) AccentGold else CockpitBorder,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { saveTargetSlot = idx }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${idx + 1}",
                                    color = if (isSelected) TextPrimary else TextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ColorWheelPicker(
                        zoneKey = selectedZone,
                        r = dr, g = dg, b = db,
                        modifier = Modifier.size(210.dp),
                        onColorChanged = { nr, ng, nb -> dr = nr; dg = ng; db = nb; manager.setZoneColor(selectedZone, nr, ng, nb, dBright.toInt()) },
                        onColorCommit = { nr, ng, nb -> dr = nr; dg = ng; db = nb }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        RgbBadge("R", dr, Color(0xFFE53935))
                        RgbBadge("G", dg, Color(0xFF43A047))
                        RgbBadge("B", db, Color(0xFF1E88E5))
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text("明るさ: ${dBright.toInt()}%", color = TextPrimary, fontSize = 12.sp)
                        Slider(
                            value = dBright,
                            onValueChange = { dBright = it; manager.setZoneColor(selectedZone, dr, dg, db, it.toInt()) },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color(dr, dg, db),
                                activeTrackColor = Color(dr, dg, db),
                                inactiveTrackColor = CockpitBorder
                            )
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        r = dr; g = dg; b = db; brightness = dBright
                        if (saveTargetSlot in slotBrightness.indices) {
                            slotBrightness[saveTargetSlot] = dBright
                        }
                        selectedSlotIndex = saveTargetSlot
                        prefs.saveCustomColor(saveTargetSlot, dr, dg, db, slotGroup)
                        prefs.saveSlotBrightness(saveTargetSlot, dBright.toInt(), slotGroup)
                        prefs.saveZone(selectedZone, dr, dg, db, dBright.toInt())
                        customColors = prefs.loadCustomColors(slotGroup)
                        manager.setZoneColor(selectedZone, dr, dg, db, dBright.toInt())
                        showColorDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentGold,
                        contentColor = Color.Black
                    )
                ) {
                    Text("保存して適用", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showColorDialog = false }) {
                    Text("キャンセル", color = TextMuted)
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(CockpitBg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "E92 LIGHT",
                    color = TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CockpitCard)
                        .border(1.dp, CockpitBorder, RoundedCornerShape(50))
                        .clickable { showChannels = true }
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
                        text = "$connectedCount/$totalCount 接続状況",
                        color = TextPrimary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CockpitCard)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("ヘッドライト", "車内照明").forEachIndexed { idx, label ->
                    val isSelected = activeTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (isSelected) AccentGold else Color.Transparent)
                            .clickable {
                                activeTab = idx
                                selectedZone = if (idx == 0) "angel_eye" else "interior"
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color.Black else TextMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, CockpitBorder, RoundedCornerShape(18.dp))
            ) {
                Crossfade(targetState = activeTab, label = "car_visual") { tab ->
                    Image(
                        painter = painterResource(
                            id = if (tab == 0) R.drawable.ic_launcher else R.drawable.interior_bg
                        ),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                PhotoGlowOverlay(
                    isInterior = activeTab != 0,
                    angelColor = photoColor("angel_eye"),
                    eyelineColor = photoColor("eyeline"),
                    interiorColor = photoColor("interior"),
                    angelBrightness = photoBrightness("angel_eye"),
                    eyelineBrightness = photoBrightness("eyeline"),
                    interiorBrightness = photoBrightness("interior"),
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (activeTab == 0) "EXTERIOR" else "INTERIOR",
                        color = TextPrimary.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        letterSpacing = 1.sp
                    )
                }
            }
        }

        items(currentZones) { (zoneId, title, sub) ->
            val saved = prefs.loadZone(zoneId)
            val isSelected = selectedZone == zoneId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CockpitCard)
                    .border(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) AccentGold else CockpitBorder,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { selectedZone = zoneId }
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
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(saved.r, saved.g, saved.b))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    )
                    Column {
                        Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(sub, color = TextMuted, fontSize = 11.sp)
                    }
                }
                Text(
                    text = "${saved.brightness}%",
                    color = if (isSelected) AccentGold else TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        item {
            val currentLabel = zoneLabelsJa[selectedZone] ?: "選択部位"
            val shortLabel = mapOf("ambient_upper" to "上段", "ambient_main" to "メイン")[selectedZone] ?: currentLabel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CockpitCard)
                    .border(1.dp, CockpitBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(currentLabel, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(24.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(activeColor)
                            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                    )
                }

                ColorWheelPicker(
                    zoneKey = selectedZone,
                    r = r, g = g, b = b,
                    modifier = Modifier.size(210.dp),
                    onColorChanged = { nr, ng, nb -> r = nr; g = ng; b = nb; manager.setZoneColor(selectedZone, nr, ng, nb, brightness.toInt()) },
                    onColorCommit = { nr, ng, nb ->
                        r = nr; g = ng; b = nb
                        prefs.saveZone(selectedZone, nr, ng, nb, brightness.toInt())
                        manager.setZoneColor(selectedZone, nr, ng, nb, brightness.toInt())
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    presets.forEach { (_, rgb) ->
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(rgb.first, rgb.second, rgb.third))
                                .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                .clickable {
                                    r = rgb.first; g = rgb.second; b = rgb.third
                                    prefs.saveZone(selectedZone, rgb.first, rgb.second, rgb.third, brightness.toInt())
                                    manager.setZoneColor(selectedZone, rgb.first, rgb.second, rgb.third, brightness.toInt())
                                }
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("明るさ (RGB比)", color = TextMuted, fontSize = 12.sp)
                        Text("${brightness.toInt()}%", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = brightness,
                        onValueChange = { brightness = it; manager.setZoneColor(selectedZone, r, g, b, it.toInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = AccentGold,
                            activeTrackColor = AccentGold,
                            inactiveTrackColor = CockpitBorder
                        ),
                        onValueChangeFinished = {
                            selectedSlotIndex?.let { idx ->
                                if (idx in slotBrightness.indices) {
                                    slotBrightness[idx] = brightness
                                    prefs.saveSlotBrightness(idx, brightness.toInt(), slotGroup)
                                }
                            }
                            prefs.saveZone(selectedZone, r, g, b, brightness.toInt())
                            manager.setZoneColor(selectedZone, r, g, b, brightness.toInt())
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "RGB $r · $g · $b",
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedButton(
                        onClick = {
                            prefs.saveZone("all", r, g, b, brightness.toInt())
                            manager.setZoneColor("all", r, g, b, brightness.toInt())
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = ButtonDefaults.outlinedButtonBorder.copy(
                            width = 1.dp,
                            brush = Brush.horizontalGradient(listOf(CockpitBorder, CockpitBorder))
                        )
                    ) {
                        Text("全ゾーンにコピー", color = TextPrimary, fontSize = 11.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { manager.setZonePower(selectedZone, true) },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentGold.copy(alpha = 0.22f),
                            contentColor = AccentGold
                        )
                    ) {
                        Text("$shortLabel ON", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { manager.setZonePower(selectedZone, false) },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CockpitCardAlt,
                            contentColor = TextMuted
                        )
                    ) {
                        Text("$shortLabel OFF", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
                OutlinedButton(
                    onClick = {
                        r = 255; g = 255; b = 255; brightness = 100f
                        listOf("angel_eye", "eyeline", "headlight", "interior", "ambient_main", "ambient_upper", "ambient_pair", "all").forEach { zone ->
                            prefs.saveZone(zone, 255, 255, 255, 100)
                        }
                        manager.setZonePower("all", true)
                        manager.setZoneColor("all", 255, 255, 255, 100)
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("一括リセット（白）", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        showResetConfirm = true
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("全設定リセット", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CockpitCard)
                    .border(1.dp, CockpitBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(if (activeTab == 0) "CUSTOM SLOTS（ヘッドライト）" else "CUSTOM SLOTS（内装）", color = TextMuted, fontSize = 11.sp, letterSpacing = 1.2.sp)
                    Text("タップで色+明るさ適用 / 長押し・＋で保存", color = TextMuted, fontSize = 10.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    customColors.forEachIndexed { index, c ->
                        val slotBright = slotBrightness.getOrElse(index) { brightness }
                        val isSlotSelected = selectedSlotIndex == index
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(c.r, c.g, c.b))
                                    .border(
                                        width = if (isSlotSelected) 2.dp else 1.5.dp,
                                        color = if (isSlotSelected) AccentGold else Color.White.copy(alpha = 0.4f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            r = c.r; g = c.g; b = c.b
                                            brightness = slotBright
                                            selectedSlotIndex = index
                                            prefs.saveZone(selectedZone, c.r, c.g, c.b, slotBright.toInt())
                                            manager.setZoneColor(selectedZone, c.r, c.g, c.b, slotBright.toInt())
                                        },
                                        onLongClick = {
                                            saveTargetSlot = index
                                            showColorDialog = true
                                        }
                                    )
                            )
                            Text(
                                "${slotBright.toInt()}%",
                                color = if (isSlotSelected) AccentGold else TextMuted,
                                fontSize = 9.sp
                            )
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CockpitCardAlt)
                                .border(1.5.dp, TextMuted, RoundedCornerShape(12.dp))
                                .clickable { showColorDialog = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("+", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Light)
                        }
                        Text("追加", color = TextMuted, fontSize = 9.sp)
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "ウェルカム演出（前回の色）",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier.padding(top = 4.dp, start = 2.dp)
                )
                OutlinedButton(
                    onClick = { manager.playWelcomeNow() },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("ウェルカム演出を今すぐ再生", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { manager.setVendorWelcome(true) },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("純正ウェルカムを登録", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { manager.setVendorWelcome(false) },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("純正ウェルカムを解除", color = TextMuted, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
                Text(
                    text = "登録/解除はLED LAMP系（アイライン・内装アンビエント）とアンビエント上段の純正ウェルカムに効きます",
                    color = TextMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(start = 2.dp)
                )
                listOf(
                    Triple("ヘッドライト", headlightWelcomePattern) { idx: Int ->
                        headlightWelcomePattern = idx
                        welcomeDirty = true
                    },
                    Triple("内装", interiorWelcomePattern) { idx: Int ->
                        interiorWelcomePattern = idx
                        welcomeDirty = true
                    }
                ).forEach { (groupLabel, currentPattern, onSelect) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(groupLabel, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("なし", "フェード", "ゆらぎ", "流れる", "シアター", "流星").forEachIndexed { idx, label ->
                                val selected = currentPattern == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) AccentGold else CockpitCard)
                                        .border(1.dp, CockpitBorder, RoundedCornerShape(10.dp))
                                        .clickable { onSelect(idx) }
                                        .padding(vertical = 9.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        label,
                                        color = if (selected) Color.Black else TextMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        prefs.saveWelcomePattern("headlight", headlightWelcomePattern)
                        prefs.saveWelcomePattern("interior", interiorWelcomePattern)
                        welcomeDirty = false
                    },
                    enabled = welcomeDirty,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentGold,
                        contentColor = Color.Black,
                        disabledContainerColor = CockpitCardAlt,
                        disabledContentColor = TextMuted
                    )
                ) {
                    Text(
                        if (welcomeDirty) "この演出に確定する" else "ウェルカム演出は確定済みです",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("開始遅延（内装）", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0, 2, 4).forEach { seconds ->
                            val selected = welcomeDelaySeconds == seconds
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) AccentGold else CockpitCard)
                                    .border(1.dp, CockpitBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        welcomeDelaySeconds = seconds
                                        prefs.saveWelcomeDelaySeconds(seconds)
                                    }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${seconds}秒",
                                    color = if (selected) Color.Black else TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

    }
        if (showChannels) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { showChannels = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(CockpitCard)
                        .border(1.dp, CockpitBorder, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("DEVICE CHANNELS", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CockpitCardAlt)
                                    .border(1.dp, CockpitBorder, RoundedCornerShape(8.dp))
                                    .clickable { manager.startAutoConnect() }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text("再探索", color = AccentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CockpitCardAlt)
                                    .border(1.dp, CockpitBorder, RoundedCornerShape(8.dp))
                                    .clickable { showChannels = false }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text("閉じる", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                    LedDeviceSpec.TARGETS.forEach { spec ->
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
                                .background(CockpitCardAlt)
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
                                    Text(spec.displayName, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${spec.nameKeyword}  •  " + when (st) {
                                            ConnState.CONNECTED -> "接続済み"
                                            ConnState.CONNECTING -> "接続中"
                                            ConnState.DISCONNECTED -> "未接続"
                                        },
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CockpitCard)
                                        .border(1.dp, CockpitBorder, RoundedCornerShape(8.dp))
                                        .clickable { manager.setSinglePower(spec, true) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("ON", color = Color(0xFF2EE67D), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CockpitCard)
                                        .border(1.dp, CockpitBorder, RoundedCornerShape(8.dp))
                                        .clickable { manager.setSinglePower(spec, false) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("OFF", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }
        }
}

@Composable
private fun RgbBadge(label: String, value: Int, badgeColor: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(badgeColor.copy(alpha = 0.22f))
            .border(1.dp, badgeColor.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, color = badgeColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(value.toString(), color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ColorWheelPicker(
    zoneKey: String,
    r: Int,
    g: Int,
    b: Int,
    modifier: Modifier = Modifier,
    onColorChanged: (Int, Int, Int) -> Unit,
    onColorCommit: (Int, Int, Int) -> Unit
) {
    val hsv = remember(r, g, b) {
        FloatArray(3).also { AndroidColor.RGBToHSV(r, g, b, it) }
    }
    val hueColors = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }

    fun pickColorAt(pos: Offset, width: Float, height: Float): Triple<Int, Int, Int> {
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy)
        val dx = pos.x - cx
        val dy = pos.y - cy
        val dist = sqrt(dx * dx + dy * dy).coerceAtMost(radius)
        val angleRad = atan2(dy, dx)
        var angleDeg = Math.toDegrees(angleRad.toDouble()).toFloat()
        if (angleDeg < 0f) angleDeg += 360f
        val sat = (dist / radius).coerceIn(0f, 1f)
        val cInt = AndroidColor.HSVToColor(floatArrayOf(angleDeg, sat, 1f))
        return Triple(AndroidColor.red(cInt), AndroidColor.green(cInt), AndroidColor.blue(cInt))
    }

    var latestColor by remember(zoneKey) { mutableStateOf(Triple(r, g, b)) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(zoneKey) {
                    detectTapGestures { offset ->
                        val picked = pickColorAt(offset, size.width.toFloat(), size.height.toFloat())
                        latestColor = picked
                        onColorCommit(picked.first, picked.second, picked.third)
                    }
                }
                .pointerInput(zoneKey) {
                    detectDragGestures(
                        onDragEnd = {
                            onColorCommit(latestColor.first, latestColor.second, latestColor.third)
                        }
                    ) { change, _ ->
                        change.consume()
                        val picked = pickColorAt(change.position, size.width.toFloat(), size.height.toFloat())
                        latestColor = picked
                        onColorChanged(picked.first, picked.second, picked.third)
                    }
                }
        ) {
            val radius = min(size.width, size.height) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            drawCircle(
                brush = Brush.sweepGradient(hueColors, center = center),
                radius = radius,
                center = center
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Color.Transparent),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )

            val angleRad = Math.toRadians(hsv[0].toDouble())
            val dist = hsv[1] * radius
            val px = center.x + (cos(angleRad) * dist).toFloat()
            val py = center.y + (sin(angleRad) * dist).toFloat()

            drawCircle(
                color = Color.Black,
                radius = 11f,
                center = Offset(px, py),
                style = Stroke(width = 3f)
            )
            drawLine(
                color = Color.Black,
                start = Offset(px - 16f, py),
                end = Offset(px + 16f, py),
                strokeWidth = 2.5f
            )
            drawLine(
                color = Color.Black,
                start = Offset(px, py - 16f),
                end = Offset(px, py + 16f),
                strokeWidth = 2.5f
            )
        }
    }
}


@Composable
private fun PhotoGlowOverlay(
    isInterior: Boolean,
    angelColor: Color,
    eyelineColor: Color,
    interiorColor: Color,
    angelBrightness: Float,
    eyelineBrightness: Float,
    interiorBrightness: Float,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        if (isInterior) {
            MaskGlow("masks/mask_interior.txt", interiorColor, interiorBrightness)
        } else {
            MaskGlow("masks/mask_angel_eye.txt", angelColor, angelBrightness, suppressAsset = "masks/mask_angel_suppress.txt")
            MaskGlow("masks/mask_eyeline.txt", eyelineColor, eyelineBrightness)
        }
    }
}

@Composable
private fun MaskGlow(maskAsset: String, color: Color, brightness: Float, suppressAsset: String? = null) {
    val context = LocalContext.current
    val maskBitmap = remember(maskAsset) {
        val base64 = context.assets.open(maskAsset).bufferedReader().use { it.readText() }
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
    }
    val strength = (brightness / 100f).coerceIn(0f, 1f)
    if (suppressAsset != null) {
        val suppressBitmap = remember(suppressAsset) {
            val base64 = context.assets.open(suppressAsset).bufferedReader().use { it.readText() }
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
        }
        Image(
            bitmap = suppressBitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.85f,
            colorFilter = ColorFilter.tint(Color.Black),
            modifier = Modifier.fillMaxSize()
        )
    }
    // Suppress the original blue/purple first, then tint the exact LED pixels.
    Image(
        bitmap = maskBitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = 0.68f,
        colorFilter = ColorFilter.tint(Color.Black),
        modifier = Modifier.fillMaxSize()
    )
    Image(
        bitmap = maskBitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = 0.98f * strength,
        colorFilter = ColorFilter.tint(color),
        modifier = Modifier.fillMaxSize()
    )
}
