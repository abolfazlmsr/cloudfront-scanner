package io.github.abolfazlmsr.cloudfrontscanner.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.abolfazlmsr.cloudfrontscanner.R
import io.github.abolfazlmsr.cloudfrontscanner.core.Export
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.Quality
import io.github.abolfazlmsr.cloudfrontscanner.core.ScanMode
import io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Result
import io.github.abolfazlmsr.cloudfrontscanner.core.quality
import io.github.abolfazlmsr.cloudfrontscanner.data.AppSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// v2 design system. Flat, spacious, one accent at a time.
// Amazon navy + CloudFront teal/cyan + Amazon amber for the primary action.
// No glass, no blur, no chip walls: segmented controls, menus and sheets.
// ---------------------------------------------------------------------------

private data class Palette(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val teal: Color,
    val cyan: Color,
    val amber: Color,
    val onAmber: Color,
    val purple: Color,
    val green: Color,
    val red: Color,
)

private val DarkPalette = Palette(
    dark = true,
    bg = Color(0xFF0A0F1E),
    surface = Color(0xFF121A2E),
    surface2 = Color(0xFF1A2440),
    border = Color(0xFF26335A),
    text = Color(0xFFF2F5FA),
    muted = Color(0xFF9AA7BF),
    teal = Color(0xFF2DD4BF),
    cyan = Color(0xFF38BDF8),
    amber = Color(0xFFFF9900),
    onAmber = Color(0xFF1A1206),
    purple = Color(0xFFA78BFA),
    green = Color(0xFF34D399),
    red = Color(0xFFF87171),
)

private val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF3F6FB),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFEAF0F8),
    border = Color(0xFFD8E1EF),
    text = Color(0xFF0E1A2E),
    muted = Color(0xFF5B6B82),
    teal = Color(0xFF0D9488),
    cyan = Color(0xFF0284C7),
    amber = Color(0xFFF59E0B),
    onAmber = Color(0xFF1A1206),
    purple = Color(0xFF7C3AED),
    green = Color(0xFF059669),
    red = Color(0xFFDC2626),
)

private val LocalPalette = staticCompositionLocalOf { DarkPalette }

private val AppFont = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private fun appTypography(): Typography {
    val base = Typography()
    fun style(s: TextStyle, size: Int, line: Int, weight: FontWeight) = s.copy(
        fontFamily = AppFont, fontSize = size.sp, lineHeight = line.sp,
        fontWeight = weight,
    )
    return Typography(
        displaySmall = style(base.displaySmall, 36, 44, FontWeight.Bold),
        headlineMedium = style(base.headlineMedium, 28, 38, FontWeight.Bold),
        headlineSmall = style(base.headlineSmall, 23, 32, FontWeight.Bold),
        titleLarge = style(base.titleLarge, 21, 30, FontWeight.Bold),
        titleMedium = style(base.titleMedium, 17, 26, FontWeight.Bold),
        titleSmall = style(base.titleSmall, 15, 22, FontWeight.Bold),
        bodyLarge = style(base.bodyLarge, 16, 27, FontWeight.Normal),
        bodyMedium = style(base.bodyMedium, 15, 25, FontWeight.Normal),
        bodySmall = style(base.bodySmall, 13, 21, FontWeight.Normal),
        labelLarge = style(base.labelLarge, 15, 21, FontWeight.Medium),
        labelMedium = style(base.labelMedium, 13, 18, FontWeight.Medium),
        labelSmall = style(base.labelSmall, 12, 16, FontWeight.Medium),
    )
}

@Composable
fun ScannerApp(viewModel: ScannerViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val dark = when (state.settings.theme) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    ScannerTheme(state = state, dark = dark) {
        MainScaffold(state, viewModel, initialTab = 0)
    }
}

@Composable
private fun ScannerTheme(state: UiState, dark: Boolean, content: @Composable () -> Unit) {
    val palette = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) darkColorScheme(
        primary = palette.teal, onPrimary = Color(0xFF04211C),
        secondary = palette.amber, background = palette.bg,
        surface = palette.surface, onSurface = palette.text,
        onBackground = palette.text, outline = palette.border,
        error = palette.red,
    ) else lightColorScheme(
        primary = palette.teal, onPrimary = Color.White,
        secondary = palette.amber, background = palette.bg,
        surface = palette.surface, onSurface = palette.text,
        onBackground = palette.text, outline = palette.border,
        error = palette.red,
    )
    val fa = state.settings.language == "fa"
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalLayoutDirection provides
            if (fa) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        MaterialTheme(colorScheme = scheme, typography = appTypography()) {
            Surface(modifier = Modifier.fillMaxSize(), color = palette.bg) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(state: UiState, vm: ScannerActions, initialTab: Int) {
    val palette = LocalPalette.current
    val s = if (state.settings.language == "fa") FaStrings else EnStrings
    var tab by remember { mutableIntStateOf(initialTab) }
    Scaffold(
        containerColor = palette.bg,
        topBar = { TopBar(state, s) },
        bottomBar = {
            Column {
                if (tab == 0) ScanActionBar(state, s, vm)
                NavigationBar(containerColor = palette.surface) {
                    val items = listOf(
                        Triple(Icons.Filled.Radar, s.scan, 0),
                        Triple(Icons.Filled.CheckCircle, s.results, 1),
                        Triple(Icons.AutoMirrored.Filled.List, s.ranges, 2),
                        Triple(Icons.Filled.Settings, s.settings, 3),
                    )
                    for ((icon, label, index) in items) {
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = {
                                Box {
                                    Icon(icon, contentDescription = label)
                                    if (index == 1 && state.results.isNotEmpty()) {
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 10.dp, y = (-5).dp)
                                                .clip(CircleShape)
                                                .background(palette.amber)
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                state.results.size.toString(),
                                                color = palette.onAmber,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = palette.teal,
                                selectedTextColor = palette.teal,
                                indicatorColor = palette.surface2,
                                unselectedIconColor = palette.muted,
                                unselectedTextColor = palette.muted,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> ScanTab(state, s, vm, goResults = { tab = 1 })
                1 -> ResultsTab(state, s, vm, goScan = { tab = 0 })
                2 -> RangesTab(state, s, vm)
                else -> SettingsTab(state, s, vm)
            }
        }
    }
}

@Composable
private fun TopBar(state: UiState, s: Strings) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LogoMark(44)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.appName, style = MaterialTheme.typography.titleLarge, color = palette.text)
            Text(s.appTagline, style = MaterialTheme.typography.bodySmall, color = palette.muted)
        }
        if (state.networkInfo.isNotBlank()) {
            Pill(
                text = "${s.network}: ${state.networkInfo}",
                bg = if (state.vpnActive) palette.amber.copy(alpha = 0.18f)
                else palette.teal.copy(alpha = 0.16f),
                fg = if (state.vpnActive) palette.amber else palette.teal,
            )
        }
    }
}

/** The v2 mark, drawn so the in-app logo always matches the launcher icon:
 *  a bold teal/cyan "C" (CloudFront) around an amber core, with the Amazon
 *  smile-arrow underneath. No cloud shape, legible at 24dp. */
@Composable
private fun LogoMark(size: Int) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(size / 4))
            .background(Color(0xFF0B1226)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size((size * 0.86f).dp)) {
            val w = this.size.width
            val cx = w * 0.5f
            val cy = w * 0.435f
            // Outer C
            drawArc(
                color = Color(0xFF2DD4BF),
                startAngle = 52f, sweepAngle = 256f, useCenter = false,
                topLeft = Offset(cx - w * 0.231f, cy - w * 0.231f),
                size = Size(w * 0.463f, w * 0.463f),
                style = Stroke(width = w * 0.088f, cap = StrokeCap.Butt),
            )
            // Inner C
            drawArc(
                color = Color(0xFF38BDF8),
                startAngle = 52f, sweepAngle = 256f, useCenter = false,
                topLeft = Offset(cx - w * 0.144f, cy - w * 0.144f),
                size = Size(w * 0.287f, w * 0.287f),
                style = Stroke(width = w * 0.056f, cap = StrokeCap.Butt),
            )
            // Amber core
            drawCircle(Color(0xFFFF9900), radius = w * 0.046f, center = Offset(cx, cy))
            // Smile-arrow
            drawArc(
                color = Color(0xFFFF9900),
                startAngle = 35f, sweepAngle = 110f, useCenter = false,
                topLeft = Offset(cx - w * 0.194f, w * 0.537f - w * 0.194f),
                size = Size(w * 0.389f, w * 0.389f),
                style = Stroke(width = w * 0.043f, cap = StrokeCap.Round),
            )
            val tip = Path().apply {
                moveTo(w * 0.713f, w * 0.569f)
                lineTo(w * 0.625f, w * 0.593f)
                lineTo(w * 0.657f, w * 0.681f)
                close()
            }
            drawPath(tip, Color(0xFFFF9900))
        }
    }
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun CardBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    Box(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(20.dp))
            .padding(18.dp)
    ) { content() }
}

@Composable
private fun SectionLabel(text: String) {
    val palette = LocalPalette.current
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = palette.muted,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/** Full-width segmented control: one row, no chip wall. */
@Composable
private fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surface2)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((value, label) in options) {
            val active = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (active) palette.teal else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (active) Color(0xFF04211C) else palette.muted,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Label + value menu row (count, family, sort, settings selectors). */
@Composable
private fun <T> SelectorRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.text,
            modifier = Modifier.weight(1f),
        )
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surface2)
                    .clickable { open = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    options.firstOrNull { it.first == selected }?.second ?: "",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.text,
                )
                Icon(
                    Icons.Filled.ArrowDropDown, contentDescription = null,
                    tint = palette.muted, modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for ((value, text) in options) {
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = { onSelect(value); open = false },
                    )
                }
            }
        }
    }
}

private fun fmt(n: Int): String = "%,d".format(Locale.US, n)
private fun fmtTime(totalSeconds: Int): String {
    val m = totalSeconds / 60
    val sec = totalSeconds % 60
    return if (m > 0) "%d:%02d".format(m, sec) else "${sec}s"
}

private fun ltrStyle(size: Int, weight: FontWeight = FontWeight.Bold) = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = size.sp,
    fontWeight = weight,
    textDirection = TextDirection.Ltr,
)

/** IP on its own line, LTR, never broken mid-number: IPv4 one line,
 *  IPv6 shrinks then wraps at most twice. */
@Composable
private fun IpText(ip: String, size: Int = 17, color: Color) {
    val fontSize = when {
        ip.length <= 15 -> size
        ip.length <= 24 -> size - 2
        ip.length <= 32 -> size - 3
        else -> size - 4
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            ip,
            style = ltrStyle(fontSize),
            color = color,
            maxLines = if (ip.contains(':')) 2 else 1,
            softWrap = ip.contains(':'),
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun copyText(context: Context, text: String, toast: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText("cloudfront-scanner", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, null))
}

// ---------------------------------------------------------------------------
// Scan tab: hero ring first, controls second, config third, best-so-far last.
// The primary action lives in a sticky bar above the nav — always visible.
// ---------------------------------------------------------------------------

@Composable
private fun ScanActionBar(state: UiState, s: Strings, vm: ScannerActions) {
    val palette = LocalPalette.current
    Surface(color = palette.bg) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.scanning) {
                Button(
                    onClick = { vm.startScan() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.amber,
                        contentColor = palette.onAmber,
                    ),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        s.start,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Button(
                    onClick = { if (state.paused) vm.resumeScan() else vm.pauseScan() },
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.teal,
                        contentColor = Color(0xFF04211C),
                    ),
                ) {
                    Icon(
                        if (state.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.paused) s.resume else s.pause,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                OutlinedButton(
                    onClick = { vm.stopScan() },
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, tint = palette.red)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        s.stop,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.red,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanTab(state: UiState, s: Strings, vm: ScannerActions, goResults: () -> Unit) {
    val palette = LocalPalette.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { HeroCard(state, s) }
        if (state.vpnActive) {
            item {
                CardBox(Modifier.fillMaxWidth()) {
                    Text(s.vpnWarning, color = palette.amber, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item { ModeCard(state, s, vm) }
        item { ConfigCard(state, s, vm) }
        if (state.results.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        s.bestSoFar,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.text,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = goResults) { Text(s.results) }
                }
            }
            items(state.results.take(3), key = { it.ip }) { result ->
                ResultCard(state, s, vm, result, rank = state.results.indexOf(result) + 1, compact = true)
            }
            item {
                Text(
                    s.tapToCopy,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (state.error != null) {
            item {
                Text(
                    state.error,
                    color = palette.red,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun HeroCard(state: UiState, s: Strings) {
    val palette = LocalPalette.current
    val progress by animateFloatAsState(
        targetValue = state.progress,
        animationSpec = tween(400),
        label = "progress",
    )
    val title = when {
        state.paused -> s.pausedTitle
        state.scanning -> s.scanningTitle
        state.phase == ScanPhase.DONE -> s.doneTitle
        else -> s.readyTitle
    }
    val phaseText = when {
        state.scanning && state.phase == ScanPhase.NEIGHBOR -> s.phaseNeighbor
        state.scanning && state.phase == ScanPhase.VERIFY -> s.phaseVerify
        state.scanning -> s.phaseSweep
        state.phase == ScanPhase.DONE -> s.phaseDone
        else -> s.readyHint
    }
    CardBox(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(152.dp)) {
                    val stroke = 14.dp.toPx()
                    val inset = stroke / 2
                    drawArc(
                        color = palette.surface2,
                        startAngle = -90f, sweepAngle = 360f, useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    if (progress > 0f) {
                        drawArc(
                            color = palette.teal,
                            startAngle = -90f, sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (state.total > 0) "${(state.progress * 100).toInt()}%"
                        else "—",
                        style = MaterialTheme.typography.displaySmall,
                        color = palette.text,
                    )
                    Text(
                        "${fmt(state.results.size)} ${s.found}",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.teal,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, color = palette.text)
            Text(phaseText, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
            if (state.retrying > 0) {
                Text(
                    "${s.retrying}: ${fmt(state.retrying)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.amber,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth()) {
                HeroStat(
                    label = s.checked,
                    value = if (state.total > 0)
                        "${fmt(state.resolvedDone)}/${fmt(state.total)}" else "—",
                    modifier = Modifier.weight(1f),
                )
                HeroStat(
                    label = s.openPorts,
                    value = fmt(state.sweepOpen),
                    modifier = Modifier.weight(1f),
                )
                HeroStat(
                    label = if (state.scanning) s.eta else s.elapsed,
                    value = when {
                        state.scanning && state.etaSeconds != null ->
                            fmtTime(state.etaSeconds)
                        state.elapsedSeconds > 0 -> fmtTime(state.elapsedSeconds)
                        else -> "—"
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            if (state.neighborTotal > 0 && state.phase == ScanPhase.NEIGHBOR) {
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = {
                        if (state.neighborTotal == 0) 0f
                        else state.neighborDone.toFloat() / state.neighborTotal
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    color = palette.amber,
                    trackColor = palette.surface2,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "${s.phaseNeighbor}: ${fmt(state.neighborDone)}/${fmt(state.neighborTotal)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                )
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = palette.text,
            maxLines = 1,
        )
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ModeCard(state: UiState, s: Strings, vm: ScannerActions) {
    val palette = LocalPalette.current
    val hint = when (state.mode) {
        ScanMode.CALM -> s.modeHintCalm
        ScanMode.MEDIUM -> s.modeHintMedium
        ScanMode.FAST -> s.modeHintFast
        ScanMode.DEEP -> s.modeHintDeep
    }
    CardBox(Modifier.fillMaxWidth()) {
        Column {
            SectionLabel(s.scan)
            Segmented(
                options = listOf(
                    ScanMode.CALM to s.modeCalm,
                    ScanMode.MEDIUM to s.modeMedium,
                    ScanMode.FAST to s.modeFast,
                    ScanMode.DEEP to s.modeDeep,
                ),
                selected = state.mode,
                onSelect = { vm.setMode(it) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(hint, style = MaterialTheme.typography.bodySmall, color = palette.muted)
            Spacer(Modifier.height(16.dp))
            SelectorRow(
                label = s.scanCount,
                options = listOf(
                    0 to "${fmt(state.mode.totalBudget)} (" + when (state.mode) {
                        ScanMode.CALM -> s.modeCalm
                        ScanMode.MEDIUM -> s.modeMedium
                        ScanMode.FAST -> s.modeFast
                        ScanMode.DEEP -> s.modeDeep
                    } + ")",
                    500 to "500",
                    1000 to "1,000",
                    2000 to "2,000",
                    5000 to "5,000",
                    10000 to "10,000",
                    20000 to "20,000",
                ),
                selected = state.settings.scanCount,
                onSelect = { count -> vm.updateSettings { it.copy(scanCount = count) } },
            )
            Spacer(Modifier.height(14.dp))
            SelectorRow(
                label = s.ipFamily,
                options = listOf(
                    "v4" to "IPv4",
                    "v6" to "IPv6",
                    "both" to "IPv4 + IPv6",
                ),
                selected = state.settings.ipFamily,
                onSelect = { vm.setIpFamily(it) },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "${fmt(state.selectedRanges.size)} ${s.rangesSelected}" +
                    if (state.useManual) " · ${s.manualSource}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted,
            )
        }
    }
}

@Composable
private fun ConfigCard(state: UiState, s: Strings, vm: ScannerActions) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    CardBox(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VpnKey, contentDescription = null, tint = palette.amber)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.configTitle, style = MaterialTheme.typography.titleMedium, color = palette.text)
                    Text(
                        when {
                            state.configError != null -> state.configError
                            state.parsedConfig != null -> s.configReady
                            else -> s.configOptional
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            state.configError != null -> palette.red
                            state.parsedConfig != null -> palette.green
                            else -> palette.muted
                        },
                    )
                }
                if (state.configText.isBlank()) {
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val text = clipboard?.primaryClip
                            ?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!text.isNullOrBlank()) vm.setConfigText(text.trim())
                    }) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.paste)
                    }
                } else {
                    TextButton(onClick = { vm.setConfigText("") }) { Text(s.clear) }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = state.configText,
                onValueChange = { vm.setConfigText(it) },
                placeholder = { Text(s.configHint) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.teal,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.surface2,
                    unfocusedContainerColor = palette.surface2,
                ),
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    textDirection = TextDirection.Ltr,
                ),
            )
            Spacer(Modifier.height(8.dp))
            Text(s.configNote, style = MaterialTheme.typography.bodySmall, color = palette.muted)
        }
    }
}

// ---------------------------------------------------------------------------
// Results tab: summary, real-test card, filter/sort/export, roomy cards.
// ---------------------------------------------------------------------------

private enum class ResultFilter { ALL, EXCELLENT, GOOD, USABLE, PROVEN }

@Composable
private fun ResultsTab(state: UiState, s: Strings, vm: ScannerActions, goScan: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    var filter by remember { mutableStateOf(ResultFilter.ALL) }
    var sortByPing by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showCopyTop by remember { mutableStateOf(false) }
    var qrText by remember { mutableStateOf<String?>(null) }

    val provenCount = state.stage2Results.values.count { it.proven }
    val filtered = state.results.filter { result ->
        when (filter) {
            ResultFilter.ALL -> true
            ResultFilter.EXCELLENT -> result.quality() == Quality.EXCELLENT
            ResultFilter.GOOD -> result.quality() == Quality.GOOD ||
                result.quality() == Quality.EXCELLENT
            ResultFilter.USABLE -> result.quality() != Quality.WEAK
            ResultFilter.PROVEN -> state.stage2Results[result.ip]?.proven == true
        }
    }.let { list ->
        if (sortByPing) list.sortedBy { it.pingMs ?: Long.MAX_VALUE }
        else list.sortedByDescending { it.score }
    }

    var pendingExport by remember { mutableStateOf<Pair<String, String>?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val export = pendingExport
        if (uri != null && export != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(export.second.toByteArray(Charsets.UTF_8))
                }
            }
        }
        pendingExport = null
    }
    fun export(name: String, content: String) {
        pendingExport = name to content
        exportLauncher.launch(name)
    }

    if (state.results.isEmpty() && !state.scanning) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            LogoMark(72)
            Spacer(Modifier.height(20.dp))
            Text(s.noResults, style = MaterialTheme.typography.titleLarge, color = palette.text)
            Spacer(Modifier.height(8.dp))
            Text(
                s.noResultsHint,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = goScan,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.amber, contentColor = palette.onAmber,
                ),
                modifier = Modifier.height(52.dp),
            ) { Text(s.goScan, fontWeight = FontWeight.Bold) }
            if (state.sessions.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { showHistory = true }) { Text(s.history) }
            }
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                CardBox(Modifier.fillMaxWidth()) {
                  Column {
                    Row(Modifier.fillMaxWidth()) {
                        HeroStat(s.found, fmt(state.results.size), Modifier.weight(1f))
                        HeroStat(
                            "${s.qualityExcellent}+${s.qualityGood}",
                            fmt(state.results.count {
                                it.quality() == Quality.EXCELLENT ||
                                    it.quality() == Quality.GOOD
                            }),
                            Modifier.weight(1f),
                        )
                        HeroStat(s.filterProven, fmt(provenCount), Modifier.weight(1f))
                        HeroStat(
                            s.rejected,
                            fmt(state.rejectedCounts.values.sum()),
                            Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        s.gradeNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted,
                    )
                    if (state.rejectedCounts.isNotEmpty()) {
                        Text(
                            state.rejectedCounts.entries
                                .sortedByDescending { it.value }
                                .take(4)
                                .joinToString(" · ") { "${it.key.name} ${fmt(it.value)}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted,
                        )
                    }
                  }
                }
            }
            item { Stage2Card(state, s, vm) }
            item {
              Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val filters = listOf(
                            ResultFilter.ALL to s.filterAll,
                            ResultFilter.EXCELLENT to s.qualityExcellent,
                            ResultFilter.GOOD to s.qualityGood,
                            ResultFilter.USABLE to s.qualityUsable,
                            ResultFilter.PROVEN to s.filterProven,
                        )
                        for ((value, label) in filters) {
                            val active = filter == value
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (active) palette.teal else palette.surface2
                                    )
                                    .clickable { filter = value }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    label,
                                    color = if (active) Color(0xFF04211C) else palette.muted,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (active) FontWeight.Bold
                                    else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    var sortOpen by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { sortOpen = true }) {
                            Text(if (sortByPing) s.sortLatency else s.sortScore)
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(s.sortScore) },
                                onClick = { sortByPing = false; sortOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(s.sortLatency) },
                                onClick = { sortByPing = true; sortOpen = false },
                            )
                        }
                    }
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = null, tint = palette.muted)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(s.copyTop) },
                                onClick = { showCopyTop = true; menuOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(s.copyIps) },
                                onClick = {
                                    copyText(context, Export.txt(filtered), s.copied)
                                    menuOpen = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.share) },
                                onClick = {
                                    shareText(context, Export.txt(filtered))
                                    menuOpen = false
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(s.exportTxt) },
                                onClick = {
                                    export("cloudfront-ips.txt", Export.txt(filtered))
                                    menuOpen = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.exportCsv) },
                                onClick = {
                                    export("cloudfront-ips.csv", Export.csv(filtered))
                                    menuOpen = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.exportJson) },
                                onClick = {
                                    export("cloudfront-ips.json", Export.json(filtered))
                                    menuOpen = false
                                },
                            )
                            if (state.parsedConfig != null) {
                                DropdownMenuItem(
                                    text = { Text(s.exportConfigs) },
                                    onClick = {
                                        export(
                                            "cloudfront-configs.txt",
                                            Export.configs(
                                                state.parsedConfig,
                                                filtered.map { it.ip },
                                            ),
                                        )
                                        menuOpen = false
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(s.neighborScan) },
                                onClick = { vm.scanNeighbors(); menuOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(s.history) },
                                onClick = { showHistory = true; menuOpen = false },
                            )
                            DropdownMenuItem(
                                text = { Text(s.clearResults) },
                                onClick = { vm.clearResults(); menuOpen = false },
                            )
                        }
                    }
                }
              }
            }
            itemsIndexed(filtered, key = { _, r -> r.ip }) { index, result ->
                ResultCard(
                    state, s, vm, result,
                    rank = index + 1,
                    compact = false,
                    onQr = { qrText = it },
                )
            }
            item {
                Text(
                    s.candidateNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
    }

    if (showCopyTop) {
        AlertDialog(
            onDismissRequest = { showCopyTop = false },
            title = { Text(s.copyTop) },
            text = {
                Column {
                    for (n in listOf(10, 20, 50, 100)) {
                        TextButton(
                            onClick = {
                                copyText(
                                    context,
                                    Export.txt(filtered.take(n)),
                                    "${s.copied}: $n",
                                )
                                showCopyTop = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("$n", style = MaterialTheme.typography.titleMedium) }
                    }
                    TextButton(
                        onClick = {
                            copyText(context, Export.txt(filtered), s.copied)
                            showCopyTop = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(s.filterAll, style = MaterialTheme.typography.titleMedium) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCopyTop = false }) { Text(s.clear) }
            },
        )
    }
    if (showHistory) {
        HistoryDialog(state, s, vm) { showHistory = false }
    }
    qrText?.let { text ->
        QrDialog(text) { qrText = null }
    }
}

@Composable
private fun HistoryDialog(state: UiState, s: Strings, vm: ScannerActions, onClose: () -> Unit) {
    val palette = LocalPalette.current
    val format = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.history) },
        text = {
            if (state.sessions.isEmpty()) {
                Text(s.noResults, color = palette.muted)
            } else {
                LazyColumn(Modifier.height(360.dp)) {
                    items(state.sessions, key = { it.id }) { session ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.loadSession(session.id); onClose() }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    format.format(Date(session.startedAt)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.text,
                                )
                                Text(
                                    "${session.mode} · ${fmt(session.candidates)} ${s.found} · ${session.status}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted,
                                )
                            }
                            IconButton(onClick = { vm.deleteSession(session.id) }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = s.delete,
                                    tint = palette.red,
                                )
                            }
                        }
                        HorizontalDivider(color = palette.border)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(s.clear) } },
    )
}

@Composable
private fun Stage2Card(state: UiState, s: Strings, vm: ScannerActions) {
    val palette = LocalPalette.current
    CardBox(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VpnKey, contentDescription = null, tint = palette.amber)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.stage2Title, style = MaterialTheme.typography.titleMedium, color = palette.text)
                    Text(s.stage2Hint, style = MaterialTheme.typography.bodySmall, color = palette.muted)
                }
                if (state.stage2Total > 0) {
                    Text(
                        "${state.stage2Done}/${state.stage2Total}",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.teal,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            SelectorRow(
                label = s.stage2Limit,
                options = listOf(
                    10 to "10", 20 to "20", 50 to "50", 100000 to s.filterAll,
                ),
                selected = state.stage2Limit,
                onSelect = { vm.setStage2Limit(it) },
            )
            Spacer(Modifier.height(14.dp))
            if (state.stage2Running) {
                LinearProgressIndicator(
                    progress = {
                        if (state.stage2Total == 0) 0f
                        else state.stage2Done.toFloat() / state.stage2Total
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    color = palette.amber,
                    trackColor = palette.surface2,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { vm.stopStage2() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, tint = palette.red)
                    Spacer(Modifier.width(8.dp))
                    Text(s.stop, color = palette.red, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = { vm.startStage2() },
                    enabled = state.parsedConfig != null &&
                        state.configError == null && state.results.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.amber,
                        contentColor = palette.onAmber,
                        disabledContainerColor = palette.surface2,
                        disabledContentColor = palette.muted,
                    ),
                ) {
                    Text(s.runStage2, fontWeight = FontWeight.Bold)
                }
                if (state.parsedConfig == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        s.configOptional,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted,
                    )
                } else if (state.configError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.configError,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.red,
                    )
                }
            }
        }
    }
}

@Composable
private fun QualityPill(quality: Quality, s: Strings) {
    val palette = LocalPalette.current
    val (label, color) = when (quality) {
        Quality.EXCELLENT -> s.qualityExcellent to palette.green
        Quality.GOOD -> s.qualityGood to palette.teal
        Quality.USABLE -> s.qualityUsable to palette.amber
        Quality.WEAK -> s.qualityWeak to palette.red
        Quality.REJECTED -> s.failed to palette.red
    }
    Pill(label, color.copy(alpha = 0.16f), color)
}

@Composable
private fun ResultCard(
    state: UiState,
    s: Strings,
    vm: ScannerActions,
    result: ProbeResult,
    rank: Int,
    compact: Boolean,
    onQr: ((String) -> Unit)? = null,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val stage2 = state.stage2Results[result.ip]
    CardBox(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(palette.surface2),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        rank.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.muted,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.clickable {
                        copyText(context, result.ip, "${s.copied}: ${result.ip}")
                    }) {
                        IpText(result.ip, size = 18, color = palette.text)
                    }
                    Text(
                        listOfNotNull(
                            result.cfPop,
                            result.region.takeIf { it.isNotBlank() && it != "GLOBAL" },
                            result.cidr,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            result.pingMs?.let { "$it ms" } ?: "—",
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.teal,
                        )
                    }
                    Text(s.ping, style = MaterialTheme.typography.bodySmall, color = palette.muted)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QualityPill(result.quality(), s)
                if (result.neighbor) {
                    Pill(s.neighborBadge, palette.purple.copy(alpha = 0.16f), palette.purple)
                }
                if (stage2?.proven == true) {
                    Pill(s.proven, palette.green.copy(alpha = 0.16f), palette.green)
                }
                Text(
                    buildString {
                        append("${s.score} ${result.score}")
                        result.pingJitterMs?.let { append(" · ${s.jitter} $it ms") }
                        if (result.pingLossPercent > 0) {
                            append(" · ${s.loss} ${result.pingLossPercent}%")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                )
            }
            if (!compact && stage2 != null) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = palette.border)
                Spacer(Modifier.height(12.dp))
                Stage2Block(state, s, vm, result, stage2)
            }
            if (!compact) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    IconButton(onClick = {
                        copyText(context, result.ip, "${s.copied}: ${result.ip}")
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = s.copy, tint = palette.muted)
                    }
                    IconButton(onClick = { shareText(context, result.ip) }) {
                        Icon(Icons.Filled.Share, contentDescription = s.share, tint = palette.muted)
                    }
                    if (state.parsedConfig != null) {
                        val configLink = Export.configs(state.parsedConfig, listOf(result.ip)).trim()
                        IconButton(onClick = {
                            copyText(context, configLink, s.copied)
                        }) {
                            Icon(Icons.Filled.VpnKey, contentDescription = s.copyConfig, tint = palette.amber)
                        }
                        if (onQr != null) {
                            IconButton(onClick = { onQr(configLink) }) {
                                Icon(Icons.Filled.QrCode, contentDescription = "QR", tint = palette.muted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stage2Block(
    state: UiState,
    s: Strings,
    vm: ScannerActions,
    result: ProbeResult,
    stage2: Stage2Result,
) {
    val palette = LocalPalette.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    stage2.proven -> s.proven
                    stage2.wsUpgradeOk -> s.wsOnly
                    else -> s.failed
                },
                style = MaterialTheme.typography.titleSmall,
                color = when {
                    stage2.proven -> palette.green
                    stage2.wsUpgradeOk -> palette.amber
                    else -> palette.red
                },
                modifier = Modifier.weight(1f),
            )
            if (stage2.stats.medianMs != null) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        "${stage2.stats.medianMs} ms",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.text,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            buildString {
                append("${s.success} ${stage2.stats.successes}/${stage2.stats.attempts}")
                stage2.stats.jitterMs?.let { append(" · ${s.jitter} $it ms") }
                append(" · ${s.loss} ${stage2.stats.lossPercent}%")
                stage2.connectMs?.let { append(" · ${s.connectTime} $it ms") }
            },
            style = MaterialTheme.typography.bodySmall,
            color = palette.muted,
        )
        if (stage2.samplesMs.isNotEmpty()) {
            Text(
                "${s.samples}: ${stage2.samplesMs.joinToString(" · ") { "$it" }} ms",
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted,
            )
        }
        if (stage2.bytesIn > 0 || stage2.bytesOut > 0) {
            Text(
                "${s.transferred}: ↓ ${formatBytes(stage2.bytesIn)} · ↑ ${formatBytes(stage2.bytesOut)}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted,
            )
        }
        if (stage2.downloadMbps != null || stage2.uploadMbps != null) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Download, contentDescription = null, tint = palette.teal, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${s.download} ${formatMbps(stage2.downloadMbps)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.text,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Upload, contentDescription = null, tint = palette.amber, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${s.upload} ${formatMbps(stage2.uploadMbps)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.text,
                    )
                }
            }
        }
        if (stage2.lastError != null && !stage2.proven) {
            Text(
                stage2.lastError ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = palette.red,
            )
        }
        if (stage2.speedError != null) {
            Text(
                stage2.speedError ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = palette.red,
            )
        }
        if (stage2.proven) {
            Spacer(Modifier.height(10.dp))
            val running = state.speedRunningIp == result.ip
            OutlinedButton(
                onClick = { vm.speedTest(result.ip) },
                enabled = state.speedRunningIp == null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(46.dp),
            ) {
                if (running) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = palette.teal)
                } else {
                    Icon(Icons.Filled.Speed, contentDescription = null, tint = palette.teal)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "${s.speedTest} (${formatBytes(state.settings.speedSizeKb * 1024L)})",
                    color = palette.text,
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> "%.1f MB".format(Locale.US, bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(Locale.US, bytes / 1024.0)
    else -> "$bytes B"
}

private fun formatMbps(value: Double?): String =
    if (value == null) "—" else "%.1f Mbps".format(Locale.US, value)

@Composable
private fun QrDialog(text: String, onClose: () -> Unit) {
    val bitmap = remember(text) { makeQr(text) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("QR") },
        text = {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "QR",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } },
    )
}

private fun makeQr(text: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 640, 640)
    val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.RGB_565)
    for (x in 0 until 640) {
        for (y in 0 until 640) {
            bitmap.setPixel(
                x, y,
                if (matrix[x, y]) android.graphics.Color.BLACK
                else android.graphics.Color.WHITE,
            )
        }
    }
    bitmap
}.getOrNull()

// ---------------------------------------------------------------------------
// Ranges tab: source switch, search, group shortcuts, grouped CIDR list.
// ---------------------------------------------------------------------------

@Composable
private fun RangesTab(state: UiState, s: Strings, vm: ScannerActions) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val snapshot = state.snapshot
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val text = stream.readBytes().toString(Charsets.UTF_8)
                    vm.setManualText(text.take(2_000_000))
                    vm.setUseManual(true)
                }
            }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Segmented(
                options = listOf(false to s.rangesSource, true to s.manualSource),
                selected = state.useManual,
                onSelect = { vm.setUseManual(it) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.useManual) {
            item {
                CardBox(Modifier.fillMaxWidth()) {
                    Column {
                        SectionLabel(s.manual)
                        OutlinedTextField(
                            value = state.manualText,
                            onValueChange = { vm.setManualText(it) },
                            placeholder = { Text(s.manualHint) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.teal,
                                unfocusedBorderColor = palette.border,
                                focusedContainerColor = palette.surface2,
                                unfocusedContainerColor = palette.surface2,
                            ),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                textDirection = TextDirection.Ltr,
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("text/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, tint = palette.teal)
                            Spacer(Modifier.width(8.dp))
                            Text(s.importFile, color = palette.text)
                        }
                    }
                }
            }
        } else {
            item {
                CardBox(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    s.rangesTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.text,
                                )
                                Text(
                                    if (snapshot == null) s.loading
                                    else "${fmt(state.selectedRanges.size)} ${s.selected} · " +
                                        "IPv4 ${snapshot.ipv4Count} · IPv6 ${snapshot.ipv6Count}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted,
                                )
                                if (snapshot != null) {
                                    Text(
                                        "${s.syncToken}: ${snapshot.syncToken}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.muted,
                                    )
                                }
                                state.rangesMessage?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.teal,
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { vm.updateRanges() },
                                enabled = !state.updatingRanges,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                if (state.updatingRanges) {
                                    CircularProgressIndicator(Modifier.size(16.dp), color = palette.teal)
                                } else {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = palette.teal)
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (state.updatingRanges) s.updating else s.updateRanges,
                                    color = palette.text,
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(s.searchRanges) },
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null, tint = palette.muted)
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.teal,
                                unfocusedBorderColor = palette.border,
                                focusedContainerColor = palette.surface2,
                                unfocusedContainerColor = palette.surface2,
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val groups: List<Pair<String, () -> Unit>> = listOf(
                                s.selectGlobalV4 to {
                                    vm.setRangeGroup({ it.isGlobal && !it.ipv6 }, true)
                                },
                                s.selectAllV4 to {
                                    vm.setRangeGroup({ !it.ipv6 }, true)
                                },
                                s.selectRegional to {
                                    vm.setRangeGroup({ !it.isGlobal }, true)
                                },
                                s.selectV6 to {
                                    vm.setRangeGroup({ it.ipv6 }, true)
                                },
                                s.selectAll to {
                                    vm.setRangeGroup({ true }, true)
                                },
                                s.clearSelection to { vm.clearRangeSelection() },
                            )
                            for ((label, action) in groups) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.surface2)
                                        .clickable { action() }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        label,
                                        color = palette.text,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (snapshot != null) {
                val filtered = snapshot.ranges.filter { range ->
                    query.isBlank() ||
                        range.cidr.contains(query, ignoreCase = true) ||
                        range.region.contains(query, ignoreCase = true)
                }
                val grouped = filtered.groupBy { it.region }
                    .toSortedMap(compareBy { if (it == "GLOBAL") "" else it })
                for ((region, ranges) in grouped) {
                    item(key = "header-$region") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (region == "GLOBAL") s.globalRanges else region,
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.muted,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${ranges.count { it.cidr in state.selectedRanges }}/${ranges.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted,
                            )
                        }
                    }
                    items(ranges, key = { it.cidr }) { range ->
                        val selected = range.cidr in state.selectedRanges
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                .clickable { vm.toggleRange(range.cidr) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = selected,
                                onCheckedChange = { vm.toggleRange(range.cidr) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = palette.teal,
                                    uncheckedColor = palette.muted,
                                    checkmarkColor = Color(0xFF04211C),
                                ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                CompositionLocalProvider(
                                    LocalLayoutDirection provides LayoutDirection.Ltr
                                ) {
                                    Text(
                                        range.cidr,
                                        style = ltrStyle(15, FontWeight.Medium),
                                        color = palette.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    (if (range.ipv6) "IPv6" else "IPv4") +
                                        " · " + range.networkBorderGroup,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted,
                                )
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            s.emptyRanges,
                            color = palette.muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Settings tab: grouped rows, one control per row.
// ---------------------------------------------------------------------------

@Composable
private fun SettingsTab(state: UiState, s: Strings, vm: ScannerActions) {
    val palette = LocalPalette.current
    var showAbout by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            CardBox(Modifier.fillMaxWidth()) {
                Column {
                    SectionLabel(s.appearance)
                    Text(s.language, style = MaterialTheme.typography.bodyLarge, color = palette.text)
                    Spacer(Modifier.height(8.dp))
                    Segmented(
                        options = listOf("fa" to "فارسی", "en" to "English"),
                        selected = state.settings.language,
                        onSelect = { lang -> vm.updateSettings { it.copy(language = lang) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(s.theme, style = MaterialTheme.typography.bodyLarge, color = palette.text)
                    Spacer(Modifier.height(8.dp))
                    Segmented(
                        options = listOf(
                            "system" to s.themeSystem,
                            "dark" to s.themeDark,
                            "light" to s.themeLight,
                        ),
                        selected = state.settings.theme,
                        onSelect = { theme -> vm.updateSettings { it.copy(theme = theme) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            CardBox(Modifier.fillMaxWidth()) {
                Column {
                    SectionLabel(s.scanSettings)
                    SwitchRow(
                        title = s.neighborAuto,
                        subtitle = s.neighborAutoHint,
                        checked = state.settings.neighborAuto,
                        onChecked = { v -> vm.updateSettings { it.copy(neighborAuto = v) } },
                    )
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = s.witnessToggle,
                        subtitle = null,
                        checked = state.settings.witnessEnabled,
                        onChecked = { v -> vm.updateSettings { it.copy(witnessEnabled = v) } },
                    )
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = s.autoUpdate,
                        subtitle = null,
                        checked = state.settings.autoUpdateRanges,
                        onChecked = { v -> vm.updateSettings { it.copy(autoUpdateRanges = v) } },
                    )
                }
            }
        }
        item {
            CardBox(Modifier.fillMaxWidth()) {
                Column {
                    SectionLabel(s.testSettings)
                    SelectorRow(
                        label = s.repeats,
                        options = listOf(3 to "3", 4 to "4", 5 to "5", 6 to "6"),
                        selected = state.settings.stage2Repeats,
                        onSelect = { v -> vm.updateSettings { it.copy(stage2Repeats = v) } },
                    )
                    Spacer(Modifier.height(14.dp))
                    SelectorRow(
                        label = s.stage2Concurrency,
                        options = listOf(2 to "2", 4 to "4", 8 to "8", 12 to "12"),
                        selected = state.settings.stage2Concurrency,
                        onSelect = { v -> vm.updateSettings { it.copy(stage2Concurrency = v) } },
                    )
                    Spacer(Modifier.height(14.dp))
                    SelectorRow(
                        label = s.speedSize,
                        options = listOf(
                            256 to "256 KB", 512 to "512 KB", 1024 to "1 MB",
                            2048 to "2 MB", 5120 to "5 MB",
                        ),
                        selected = state.settings.speedSizeKb,
                        onSelect = { v -> vm.updateSettings { it.copy(speedSizeKb = v) } },
                    )
                }
            }
        }
        item {
            CardBox(Modifier.fillMaxWidth()) {
                Column {
                    SectionLabel(s.advanced)
                    SelectorRow(
                        label = s.domain,
                        options = listOf(
                            AppSettings.DEFAULT_DOMAIN to s.domainPresetAws,
                            "custom" to s.domainPresetCustom,
                        ),
                        selected = if (state.settings.probeDomain ==
                            AppSettings.DEFAULT_DOMAIN
                        ) AppSettings.DEFAULT_DOMAIN else "custom",
                        onSelect = { v ->
                            if (v != "custom") {
                                vm.updateSettings {
                                    it.copy(
                                        probeDomain = AppSettings.DEFAULT_DOMAIN,
                                        probePath = AppSettings.DEFAULT_PATH,
                                    )
                                }
                            }
                        },
                    )
                    if (state.settings.probeDomain != AppSettings.DEFAULT_DOMAIN ||
                        state.settings.probePath != AppSettings.DEFAULT_PATH
                    ) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = state.settings.probeDomain,
                            onValueChange = { v ->
                                vm.updateSettings { it.copy(probeDomain = v.trim()) }
                            },
                            label = { Text(s.domain) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                textDirection = TextDirection.Ltr,
                            ),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = state.settings.probePath,
                            onValueChange = { v ->
                                vm.updateSettings { it.copy(probePath = v.trim()) }
                            },
                            label = { Text(s.path) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                textDirection = TextDirection.Ltr,
                            ),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        s.configDomainNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted,
                    )
                }
            }
        }
        item {
            CardBox(Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { showAbout = !showAbout }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LogoMark(36)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.about, style = MaterialTheme.typography.titleMedium, color = palette.text)
                            Text(
                                "${s.version} 2.0.0",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted,
                            )
                        }
                    }
                    if (showAbout) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            s.aboutText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.muted,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = palette.border)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { showLogs = !showLogs }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            s.logs,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.text,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            state.logs.size.toString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted,
                        )
                    }
                    if (showLogs) {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr
                        ) {
                            Column {
                                for (line in state.logs.takeLast(60)) {
                                    Text(
                                        line,
                                        style = TextStyle(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            textDirection = TextDirection.Ltr,
                                        ),
                                        color = palette.muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = palette.text)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.teal,
                uncheckedThumbColor = palette.muted,
                uncheckedTrackColor = palette.surface2,
                uncheckedBorderColor = palette.border,
            ),
        )
    }
}

/** Screenshot-test entry: renders any tab from a fake state. */
@Composable
internal fun ScannerPreview(state: UiState, dark: Boolean, tab: Int) {
    val fake = remember { FakeActions() }
    ScannerTheme(state = state, dark = dark) {
        CompositionLocalProvider(
            LocalActivityResultRegistryOwner provides PreviewRegistryOwner,
        ) {
            MainScaffold(state, fake, initialTab = tab)
        }
    }
}

private object PreviewRegistryOwner : ActivityResultRegistryOwner {
    override val activityResultRegistry: ActivityResultRegistry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
            }
        }
}

private class FakeActions : ScannerActions {
    override fun updateSettings(transform: (AppSettings) -> AppSettings) {}
    override fun setMode(mode: ScanMode) {}
    override fun setManualText(text: String) {}
    override fun setUseManual(value: Boolean) {}
    override fun setIpFamily(family: String) {}
    override fun toggleRange(cidr: String) {}
    override fun setRangeGroup(
        filter: (io.github.abolfazlmsr.cloudfrontscanner.core.IpRange) -> Boolean,
        selected: Boolean,
    ) {}
    override fun clearRangeSelection() {}
    override fun updateRanges(silent: Boolean) {}
    override fun startScan() {}
    override fun pauseScan(auto: Boolean) {}
    override fun resumeScan() {}
    override fun stopScan() {}
    override fun setConfigText(text: String) {}
    override fun setStage2Limit(limit: Int) {}
    override fun startStage2() {}
    override fun stopStage2() {}
    override fun speedTest(ip: String) {}
    override fun scanNeighbors() {}
    override fun loadSession(sessionId: Long) {}
    override fun deleteSession(sessionId: Long) {}
    override fun clearResults() {}
}
