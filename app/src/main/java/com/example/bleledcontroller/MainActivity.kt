package com.example.bleledcontroller

import android.Manifest
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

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
    var r by remember(selectedZone) { mutableIntStateOf(zoneSaved.r) }
    var g by remember(selectedZone) { mutableIntStateOf(zoneSaved.g) }
    var b by remember(selectedZone) { mutableIntStateOf(zoneSaved.b) }
    var brightness by remember(selectedZone) { mutableFloatStateOf(zoneSaved.brightness.toFloat()) }

    var customColors by remember { mutableStateOf(prefs.loadCustomColors()) }
    var showColorDialog by remember { mutableStateOf(false) }
    var saveTargetSlot by remember { mutableIntStateOf(0) }

    val activeColor = Color(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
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

    // カラーサークルで色を作ってスロット1〜5に保存するダイアログ
    if (showColorDialog) {
        var dr by remember { mutableIntStateOf(r) }
        var dg by remember { mutableIntStateOf(g) }
        var db by remember { mutableIntStateOf(b) }
        var dBright by remember { mutableFloatStateOf(brightness) }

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
                                    .background(if (isSelected) MLightBlue.copy(alpha = 0.25f) else CockpitCardAlt)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MLightBlue else CockpitBorder,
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
                        r = dr,
                        g = dg,
                        b = db,
                        modifier = Modifier.size(220.dp),
                        onColorChanged = { nr, ng, nb ->
                            dr = nr; dg = ng; db = nb
                        },
                        onColorCommit = { nr, ng, nb ->
                            dr = nr; dg = ng; db = nb
                        }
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
                        Text(
                            "明るさ: ${dBright.toInt()}%",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                        Slider(
                            value = dBright,
                            onValueChange = { dBright = it },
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
                        prefs.saveCustomColor(saveTargetSlot, dr, dg, db)
                        customColors = prefs.loadCustomColors()
                        manager.setZoneColor(selectedZone, dr, dg, db, dBright.toInt())
                        showColorDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MLightBlue,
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
        // ヘッダー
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

        // マスター電源
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { manager.setZonePower("all", true) },
                    modifier = Modifier.weight(1f).height(48.dp),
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
                    modifier = Modifier.weight(1f).height(48.dp),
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

        // ゾーン選択 & カラーサークルカード
        item {
            val currentLabel = zoneLabelsJa[selectedZone] ?: "一括"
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
                // ゾーンチップ
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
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

                // タッチ操作できるカラーサークル
                ColorWheelPicker(
                    r = r,
                    g = g,
                    b = b,
                    modifier = Modifier.size(230.dp),
                    onColorChanged = { nr, ng, nb ->
                        r = nr; g = ng; b = nb
                    },
                    onColorCommit = { nr, ng, nb ->
                        r = nr; g = ng; b = nb
                        manager.setZoneColor(selectedZone, nr, ng, nb, brightness.toInt())
                    }
                )

                // RGB数値バッジ
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    RgbBadge("R", r, Color(0xFFE53935))
                    RgbBadge("G", g, Color(0xFF43A047))
                    RgbBadge("B", b, Color(0xFF1E88E5))
                }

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

                // 明るさバー
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("明るさ", color = TextMuted, fontSize = 12.sp)
                        Text(
                            "${brightness.toInt()}%",
                            color = TextPrimary,
                            fontSize = 13.sp,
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
                            manager.setZoneColor(selectedZone, r, g, b, brightness.toInt())
                        }
                    )
                }
            }
        }

        // プリセット & カスタム保存スロット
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
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(rgb.first, rgb.second, rgb.third))
                                .border(1.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .clickable {
                                    r = rgb.first; g = rgb.second; b = rgb.third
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
                    Text("タップ適用 / 長押し・＋で編集保存", color = TextMuted, fontSize = 10.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    customColors.forEachIndexed { index, c ->
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(c.r, c.g, c.b))
                                .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = {
                                        r = c.r; g = c.g; b = c.b
                                        manager.setZoneColor(selectedZone, c.r, c.g, c.b, brightness.toInt())
                                    },
                                    onLongClick = {
                                        saveTargetSlot = index
                                        showColorDialog = true
                                    }
                                )
                        )
                    }
                    // ＋ボタン（タップでカラーサークル作成ダイアログを開く）
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CockpitCardAlt)
                            .border(1.5.dp, TextMuted, RoundedCornerShape(12.dp))
                            .clickable {
                                showColorDialog = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("+", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Light)
                    }
                }
            }
        }

        // 5系統 接続状態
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

    var latestColor by remember { mutableStateOf(Triple(r, g, b)) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val picked = pickColorAt(offset, size.width.toFloat(), size.height.toFloat())
                        latestColor = picked
                        onColorCommit(picked.first, picked.second, picked.third)
                    }
                }
                .pointerInput(Unit) {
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
