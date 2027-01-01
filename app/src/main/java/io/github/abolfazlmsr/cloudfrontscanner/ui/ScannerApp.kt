package io.github.abolfazlmsr.cloudfrontscanner.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import io.github.abolfazlmsr.cloudfrontscanner.core.IpRange
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.Quality
import io.github.abolfazlmsr.cloudfrontscanner.core.ScanMode
import io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Result
import io.github.abolfazlmsr.cloudfrontscanner.core.quality
import io.github.abolfazlmsr.cloudfrontscanner.data.AppSettings
import kotlinx.coroutines.launch

// Amazon / CloudFront identity: deep Amazon navy, CloudFront violet,
// cyan edge glow and the Amazon smile amber as a sparing accent.
// Deliberately no Cloudflare orange cloud anywhere.
private val Navy = Color(0xFF0E1420)
private val Navy2 = Color(0xFF161F30)
private val Violet = Color(0xFF7B61FF)
private val VioletDeep = Color(0xFF5B3DF5)
private val Cyan = Color(0xFF22D3EE)
private val Amber = Color(0xFFFF9900)
private val Green = Color(0xFF2ECC71)
private val GlassBorderDark = Color.White.copy(alpha = 0.10f)
private val GlassBorderLight = Color(0xFF0B1220).copy(alpha = 0.08f)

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
        displaySmall = style(base.displaySmall, 34, 42, FontWeight.Bold),
        headlineMedium = style(base.headlineMedium, 27, 36, FontWeight.Bold),
        headlineSmall = style(base.headlineSmall, 23, 32, FontWeight.Bold),
        titleLarge = style(base.titleLarge, 22, 32, FontWeight.Bold),
        titleMedium = style(base.titleMedium, 17, 26, FontWeight.Bold),
        titleSmall = style(base.titleSmall, 14, 21, FontWeight.Bold),
        bodyLarge = style(base.bodyLarge, 16, 26, FontWeight.Normal),
        bodyMedium = style(base.bodyMedium, 16, 26, FontWeight.Normal),
        bodySmall = style(base.bodySmall, 14, 22, FontWeight.Normal),
        labelLarge = style(base.labelLarge, 15, 21, FontWeight.Medium),
        labelMedium = style(base.labelMedium, 12, 17, FontWeight.Medium),
        labelSmall = style(base.labelSmall, 11, 15, FontWeight.Medium),
    )
}

@Composable
fun ScannerApp(viewModel: ScannerViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val strings = if (state.settings.language == "fa") FaStrings else EnStrings
    val dark = when (state.settings.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val colors = if (dark) darkColorScheme(
        primary = Violet, secondary = Cyan, tertiary = Amber,
        background = Navy, surface = Navy2,
        surfaceVariant = Color(0xFF1E2A3F),
        onBackground = Color(0xFFF2F5FA), onSurface = Color(0xFFF2F5FA),
        onSurfaceVariant = Color(0xFFA7B3C7),
    ) else lightColorScheme(
        primary = VioletDeep, secondary = Color(0xFF0891B2), tertiary = Color(0xFFD97A00),
        background = Color(0xFFF5F7FA), surface = Color.White,
        surfaceVariant = Color(0xFFEAEEF4),
        onBackground = Color(0xFF101A2C), onSurface = Color(0xFF101A2C),
        onSurfaceVariant = Color(0xFF51617A),
    )
    MaterialTheme(colorScheme = colors, typography = appTypography()) {
        CompositionLocalProvider(
            LocalLayoutDirection provides
                if (state.settings.language == "fa") LayoutDirection.Rtl
                else LayoutDirection.Ltr
        ) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onBackground
            ) {
                MainScaffold(state, strings, viewModel, dark)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
    state: UiState, s: Strings, vm: ScannerActions, dark: Boolean,
    initialTab: Int = 0,
) {
    var tab by remember { mutableIntStateOf(initialTab) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val onCopy: (String) -> Unit = { text ->
        copyText(context, text)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(s.copied)
        }
    }
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                val items = listOf(
                    Triple(Icons.Filled.Radar, s.scan, 0),
                    Triple(Icons.AutoMirrored.Filled.List, s.ranges, 1),
                    Triple(Icons.Filled.CheckCircle, s.results, 2),
                    Triple(Icons.Filled.Settings, s.settings, 3),
                )
                items.forEach { (icon, label, index) ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Violet,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = Violet.copy(alpha = 0.16f),
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AppBackground(dark)
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                },
                label = "tab",
            ) { current ->
                when (current) {
                    0 -> ScanTab(state, s, vm, dark, onCopy) { tab = 2 }
                    1 -> RangesTab(state, s, vm, dark)
                    2 -> ResultsTab(state, s, vm, dark, onCopy)
                    else -> SettingsTab(state, s, vm, dark)
                }
            }
        }
    }
}

@Composable
private fun AppBackground(dark: Boolean) {
    // Flat solid background. No decorative blobs or gradients behind
    // content: hierarchy comes from spacing and type, not effects.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
}

/**
 * Logo: a rounded-square Amazon-navy tile with a violet-to-cyan edge
 * constellation (nodes = CloudFront edge locations, lines = the paths
 * between them) and the amber Amazon smile underneath. No cloud shape
 * anywhere, so it never reads as Cloudflare.
 */
@Composable
private fun LogoMark(size: Int = 46, scanning: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "radar")
    val angle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(2600, easing = LinearEasing), RepeatMode.Restart
        ),
        label = "angle",
    )
    Canvas(Modifier.size(size.dp)) {
        val w = this.size.width
        val h = this.size.height
        val corner = w * 0.26f
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(Color(0xFF131E33), Color(0xFF1D2B4D), Color(0xFF2A1E5C))
            ),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
        )
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Violet, Cyan)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
            style = Stroke(width = w * 0.045f),
        )
        // constellation nodes (fractions of tile)
        val nodes = listOf(
            Offset(w * 0.28f, h * 0.34f),
            Offset(w * 0.52f, h * 0.22f),
            Offset(w * 0.74f, h * 0.38f),
            Offset(w * 0.40f, h * 0.52f),
            Offset(w * 0.66f, h * 0.58f),
        )
        val links = listOf(0 to 1, 1 to 2, 0 to 3, 3 to 4, 4 to 2, 1 to 3, 1 to 4)
        links.forEach { (a, b) ->
            drawLine(
                Cyan.copy(alpha = 0.55f), nodes[a], nodes[b],
                strokeWidth = w * 0.035f, cap = StrokeCap.Round,
            )
        }
        nodes.forEachIndexed { index, node ->
            drawCircle(
                if (index == 1) Amber else Color.White,
                radius = w * if (index == 1) 0.075f else 0.058f, center = node,
            )
            drawCircle(VioletDeep, radius = w * 0.028f, center = node)
        }
        // Amazon smile arc with arrow head
        drawArc(
            color = Amber,
            startAngle = 20f, sweepAngle = 125f, useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.48f),
            size = Size(w * 0.60f, h * 0.60f),
            style = Stroke(width = w * 0.075f, cap = StrokeCap.Round),
        )
        val tip = Offset(w * 0.79f, h * 0.72f)
        drawLine(Amber, tip, Offset(tip.x - w * 0.17f, tip.y + h * 0.015f),
            strokeWidth = w * 0.075f, cap = StrokeCap.Round)
        drawLine(Amber, tip, Offset(tip.x - w * 0.03f, tip.y - h * 0.16f),
            strokeWidth = w * 0.075f, cap = StrokeCap.Round)
        if (scanning) {
            drawArc(
                color = Cyan,
                startAngle = angle, sweepAngle = 70f, useCenter = false,
                topLeft = Offset(w * 0.04f, h * 0.04f),
                size = Size(w * 0.92f, h * 0.92f),
                style = Stroke(width = w * 0.05f, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * IP address on its own full-width line, always LTR. IPv4 fits one
 * line; long IPv6 is split cleanly at a colon group into two lines —
 * never wrapped mid-number the way the old cramped row did.
 */
@Composable
private fun IpText(ip: String, modifier: Modifier = Modifier, fontSize: Int = 16) {
    val display = remember(ip) {
        if (ip.contains(':') && ip.length > 24) {
            val groups = ip.split(':')
            val half = groups.size / 2
            groups.take(half).joinToString(":") + ":\n" +
                groups.drop(half).joinToString(":")
        } else ip
    }
    Text(
        display,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize.sp,
            lineHeight = (fontSize + 7).sp,
            textDirection = TextDirection.Ltr,
        ),
        fontWeight = FontWeight.Bold,
        modifier = modifier,
        maxLines = 2, softWrap = false, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun GlassCard(
    dark: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                1.dp,
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                shape,
            )
            .padding(contentPadding)
    ) { content() }
}

@Composable
private fun SectionTitle(text: String, hint: String? = null) {
    Column {
        Text(text, style = MaterialTheme.typography.titleMedium)
        if (hint != null) {
            Text(
                hint, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Pill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) VioletDeep
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontFamily = if (label.all { it.isDigit() || it in "/. MBK" }) {
                    FontFamily.SansSerif
                } else AppFont,
                textDirection = if (label.all { it.isDigit() || it in "/. MBK" }) {
                    TextDirection.Ltr
                } else TextDirection.Content,
            ),
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1, softWrap = false,
        )
    }
}

/**
 * Single-row segmented control: one tidy track with equal segments,
 * replacing the old walls of separate pills.
 */
@Composable
private fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) VioletDeep else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = if (label.all { it.isDigit() || it in "/. MBK" }) {
                            FontFamily.SansSerif
                        } else AppFont,
                        textDirection = if (label.all { it.isDigit() || it in "/. MBK" }) {
                            TextDirection.Ltr
                        } else TextDirection.Content,
                    ),
                    color = if (isSelected) Color.White
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** Label + current value that opens a menu; for long option lists. */
@Composable
private fun <T> SelectorRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        }
        Box(if (label.isEmpty()) Modifier.fillMaxWidth() else Modifier) {
            Row(
                Modifier.then(if (label.isEmpty()) Modifier.fillMaxWidth() else Modifier)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .clickable { expanded = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    options.firstOrNull { it.first == selected }?.second ?: "",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    modifier = if (label.isEmpty()) Modifier.weight(1f) else Modifier,
                )
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = label, Modifier.size(20.dp))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = { onSelect(value); expanded = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = if (value.length > 7) 19.sp else 24.sp,
                lineHeight = 30.sp, fontFamily = FontFamily.SansSerif,
            ),
            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        )
        Text(
            label, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
    }
}

private fun ltr(text: String): TextStyle = TextStyle(
    fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanTab(
    state: UiState, s: Strings, vm: ScannerActions, dark: Boolean,
    onCopy: (String) -> Unit, goResults: () -> Unit,
) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = run {
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(65_536)
                        var total = 0
                        while (total <= 2_000_000) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            total += n
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray()
                    }
                    require(bytes.size <= 2_000_000) { "file too large (2 MB max)" }
                    vm.setManualText(String(bytes, Charsets.UTF_8))
                    vm.setUseManual(true)
                }
            }
        }
    }
    var advanced by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header (plain, no card: one clear hierarchy)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(48, scanning = state.scanning)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.appName, style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)
                        Text(
                            s.appTagline, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (state.vpnActive) {
                            MaterialTheme.colorScheme.errorContainer
                        } else Green.copy(alpha = 0.16f),
                    ) {
                        Text(
                            "${s.network}: ${state.networkInfo}",
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                if (state.vpnActive) {
                    Text(
                        s.vpnWarning, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                state.witness?.let {
                    Text(
                        "${s.witness}: $it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Live scan panel
        AnimatedVisibility(state.scanning || state.phase == ScanPhase.DONE) {
            GlassCard(dark, Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Radar, contentDescription = null, tint = Cyan)
                        Spacer(Modifier.width(8.dp))
                        Text(s.liveTitle, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.weight(1f))
                        Text(
                            when (state.phase) {
                                ScanPhase.SWEEP -> s.phaseSweep
                                ScanPhase.VERIFY -> s.phaseVerify
                                ScanPhase.DONE -> s.phaseDone
                                ScanPhase.IDLE -> ""
                            },
                            style = MaterialTheme.typography.labelLarge, color = Cyan,
                        )
                    }
                    val progress by animateFloatAsState(
                        state.progress, spring(), label = "progress"
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(9.dp)
                            .clip(RoundedCornerShape(50)),
                        color = Violet,
                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    )
                    Row(Modifier.fillMaxWidth()) {
                        StatBox(
                            s.checked,
                            "${state.sweepDone}/${state.total}",
                            Modifier.weight(1.4f),
                        )
                        StatBox(s.openPorts, state.sweepOpen.toString(), Modifier.weight(1f))
                        StatBox(s.found, state.results.size.toString(), Modifier.weight(1f))
                        StatBox(
                            s.perSecond,
                            if (state.scanning) state.scanRatePerSec.toString() else "—",
                            Modifier.weight(1f),
                        )
                    }
                    Text(
                        listOfNotNull(
                            state.etaSeconds?.takeIf { state.scanning }
                                ?.let { "${s.eta} $it ${s.seconds}" },
                            state.retrying.takeIf { it > 0 }
                                ?.let { "${s.retrying} $it" },
                            if (state.verifyTotal > 0) {
                                "${s.phaseVerify}: ${state.verifyDone}/${state.verifyTotal}"
                            } else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.results.isNotEmpty()) {
                        Text(s.lastFound, style = MaterialTheme.typography.titleSmall)
                        state.results.take(5).forEach { result ->
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        MaterialTheme.colorScheme.onSurface
                                            .copy(alpha = 0.045f)
                                    )
                                    .clickable { onCopy(result.ip) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    QualityBadge(result.quality(), s)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "${result.pingMs ?: result.tcpMs ?: "-"} ms",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            textDirection = TextDirection.Ltr
                                        ),
                                        color = Cyan, fontWeight = FontWeight.Bold,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        result.cfPop ?: "",
                                        style = TextStyle(
                                            fontSize = 13.sp, lineHeight = 20.sp,
                                            textDirection = TextDirection.Ltr,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, softWrap = false,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = s.copy,
                                        Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IpText(result.ip, Modifier.fillMaxWidth(), 16)
                            }
                        }
                        Text(
                            s.tapToCopy, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Mode + count + port + family
        GlassCard(dark, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(s.scan, s.modeHint)
                Segmented(
                    options = listOf(
                        ScanMode.CALM to s.modeCalm, ScanMode.MEDIUM to s.modeMedium,
                        ScanMode.FAST to s.modeFast, ScanMode.DEEP to s.modeDeep,
                    ),
                    selected = state.mode,
                    onSelect = { vm.setMode(it) },
                    modifier = Modifier.fillMaxWidth(),
                )
                SelectorRow(
                    label = s.scanCount,
                    options = listOf(0, 500, 1000, 2000, 5000, 10000).map { count ->
                        count to if (count == 0) {
                            state.mode.totalBudget.toString()
                        } else count.toString()
                    },
                    selected = state.settings.scanCount,
                    onSelect = { count ->
                        vm.updateSettings { it.copy(scanCount = count) }
                    },
                )
                Text(s.ipFamily, style = MaterialTheme.typography.titleSmall)
                Segmented(
                    options = listOf(
                        "v4" to "IPv4", "v6" to "IPv6",
                        "both" to if (state.settings.language == "fa") "هر دو" else "Both",
                    ),
                    selected = state.settings.ipFamily,
                    onSelect = { vm.setIpFamily(it) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${state.selectedRanges.size} ${s.selected} · ${s.ranges}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.selectedRanges.isEmpty() && !state.useManual) {
                    Text(s.emptyRanges, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // Main action
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!state.scanning) {
                Box(
                    Modifier.weight(1f).height(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(VioletDeep)
                        .clickable {
                            if (Build.VERSION.SDK_INT >= 33) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            vm.startScan()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            s.start, color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            } else {
                if (state.paused) {
                    Button(
                        onClick = { vm.resumeScan() },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VioletDeep),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp)); Text(s.resume)
                    }
                } else {
                    OutlinedButton(
                        onClick = { vm.pauseScan() },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = null)
                        Spacer(Modifier.width(6.dp)); Text(s.pause)
                    }
                }
                Button(
                    onClick = { vm.stopScan() },
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(s.stop)
                }
            }
        }
        Text(
            s.candidateNote, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Config on the first page
        GlassCard(dark, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VpnKey, contentDescription = null, tint = Amber)
                    Spacer(Modifier.width(8.dp))
                    Text(s.configTitle, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val text = clipboard.primaryClip
                            ?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!text.isNullOrBlank()) vm.setConfigText(text.trim())
                    }) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = s.copy)
                    }
                }
                OutlinedTextField(
                    value = state.configText,
                    onValueChange = { vm.setConfigText(it) },
                    placeholder = { Text(s.configHint) },
                    modifier = Modifier.fillMaxWidth().height(96.dp),
                    isError = state.configError != null,
                    supportingText = {
                        state.configError?.let { Text(it) }
                            ?: state.parsedConfig?.let { Text(it.redacted()) }
                    },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                        lineHeight = 17.sp, textDirection = TextDirection.Ltr,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Violet,
                        unfocusedBorderColor =
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f),
                    ),
                )
                Text(
                    if (state.parsedConfig != null) s.configDomainNote else s.configNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.results.isNotEmpty() && state.parsedConfig != null) {
                    Button(
                        onClick = { vm.startStage2(); goResults() },
                        enabled = !state.stage2Running && !state.scanning,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VioletDeep),
                    ) {
                        Icon(Icons.Filled.Speed, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(s.runStage2, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Domain / manual / advanced
        GlassCard(dark, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { advanced = !advanced },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s.advanced, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    Icon(
                        if (advanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = s.advanced,
                    )
                }
                AnimatedVisibility(advanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Segmented(
                            options = listOf(
                                true to s.domainPresetAws,
                                false to s.domainPresetCustom,
                            ),
                            selected = state.settings.probeDomain ==
                                AppSettings.DEFAULT_DOMAIN,
                            onSelect = { aws ->
                                if (aws) {
                                    vm.updateSettings {
                                        it.copy(
                                            probeDomain = AppSettings.DEFAULT_DOMAIN,
                                            probePath = AppSettings.DEFAULT_PATH,
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.settings.probeDomain,
                            onValueChange = { value ->
                                vm.updateSettings { it.copy(probeDomain = value.trim()) }
                            },
                            label = { Text(s.domain) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            textStyle = TextStyle(textDirection = TextDirection.Ltr),
                            shape = RoundedCornerShape(16.dp),
                        )
                        OutlinedTextField(
                            value = state.settings.probePath,
                            onValueChange = { value ->
                                vm.updateSettings { it.copy(probePath = value.trim()) }
                            },
                            label = { Text(s.path) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = TextStyle(textDirection = TextDirection.Ltr),
                            shape = RoundedCornerShape(16.dp),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = VioletDeep,
                                ),
                                checked = state.useManual,
                                onCheckedChange = { vm.setUseManual(it) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(s.useManual)
                        }
                        if (state.useManual) {
                            OutlinedTextField(
                                value = state.manualText,
                                onValueChange = { vm.setManualText(it) },
                                label = { Text(s.manual) },
                                placeholder = { Text(s.manualHint) },
                                modifier = Modifier.fillMaxWidth().height(130.dp),
                                textStyle = TextStyle(
                                    fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                                    textDirection = TextDirection.Ltr,
                                ),
                                shape = RoundedCornerShape(16.dp),
                            )
                            OutlinedButton(
                                onClick = { fileLauncher.launch(arrayOf("text/*")) },
                                shape = RoundedCornerShape(14.dp),
                            ) { Text(s.importFile) }
                        }
                    }
                }
            }
        }

        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun QualityBadge(quality: Quality, s: Strings) {
    val (label, color) = when (quality) {
        Quality.EXCELLENT -> s.qualityExcellent to Green
        Quality.GOOD -> s.qualityGood to Cyan
        Quality.USABLE -> s.qualityUsable to Amber
        Quality.WEAK -> s.qualityWeak to Color(0xFFFF7A59)
        Quality.REJECTED -> s.rejected to Color.Gray
    }
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.16f)) {
        Text(
            label,
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = color, fontWeight = FontWeight.Bold, maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangesTab(state: UiState, s: Strings, vm: ScannerActions, dark: Boolean) {
    val snapshot = state.snapshot
    var query by remember { mutableStateOf("") }
    var familyFilter by remember { mutableStateOf("all") }
    var groupMenu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoMark(40)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.rangesTitle, style = MaterialTheme.typography.titleLarge)
                if (snapshot != null) {
                    Text(
                        "IPv4 ${snapshot.ipv4Count} · IPv6 ${snapshot.ipv6Count} · " +
                            "${state.selectedRanges.size} ${s.selected}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            textDirection = TextDirection.Ltr
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { vm.updateRanges() }, enabled = !state.updatingRanges) {
                if (state.updatingRanges) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = s.updateRanges)
                }
            }
        }
        if (snapshot == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp)); Text(s.loading)
            }
            return@Column
        }
        Text(
            "${s.source}: ip-ranges.amazonaws.com (CLOUDFRONT) · ${s.syncToken}: ${snapshot.syncToken}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.rangesMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Cyan)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(s.searchRanges) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Violet),
        )
        Segmented(
            options = listOf(
                "all" to s.filterAll, "v4" to "IPv4",
                "v6" to "IPv6", "global" to s.globalRanges,
            ),
            selected = familyFilter,
            onSelect = { familyFilter = it },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                OutlinedButton(
                    onClick = { groupMenu = true },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(if (state.settings.language == "fa") "انتخاب گروهی" else "Select group")
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, Modifier.size(20.dp))
                }
                DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(s.selectGlobalV4) },
                        onClick = {
                            vm.setRangeGroup({ it.isGlobal && !it.ipv6 }, true)
                            groupMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(s.selectAllV4) },
                        onClick = {
                            vm.setRangeGroup({ !it.ipv6 }, true)
                            groupMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(s.selectV6) },
                        onClick = {
                            vm.setRangeGroup({ it.ipv6 }, true)
                            groupMenu = false
                        },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.clearRangeSelection() }) {
                Text(s.clearSelection)
            }
        }
        val visible = remember(snapshot, query, familyFilter) {
            snapshot.ranges.filter { range ->
                val familyOk = when (familyFilter) {
                    "v4" -> !range.ipv6
                    "v6" -> range.ipv6
                    "global" -> range.isGlobal
                    else -> true
                }
                val queryOk = query.isBlank() ||
                    range.cidr.contains(query.trim(), ignoreCase = true) ||
                    range.region.contains(query.trim(), ignoreCase = true)
                familyOk && queryOk
            }.sortedWith(
                compareByDescending<IpRange> { it.isGlobal }
                    .thenBy { it.ipv6 }
                    .thenBy { it.region }
                    .thenBy { it.cidr }
            )
        }
        GlassCard(dark, Modifier.fillMaxWidth().weight(1f), PaddingValues(6.dp)) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(
                    visible,
                    key = { it.cidr },
                    contentType = { "range" },
                ) { range ->
                    RangeRow(
                        range = range,
                        selected = range.cidr in state.selectedRanges,
                        globalLabel = s.globalRanges,
                        onToggle = { vm.toggleRange(range.cidr) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RangeRow(
    range: IpRange, selected: Boolean, globalLabel: String, onToggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) Violet.copy(alpha = 0.12f) else Color.Transparent
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = selected,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(checkedColor = VioletDeep),
        )
        Column(Modifier.weight(1f)) {
            Text(
                range.cidr,
                style = TextStyle(
                    fontFamily = FontFamily.Monospace, fontSize = 14.sp,
                    lineHeight = 19.sp, textDirection = TextDirection.Ltr,
                ),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${if (range.isGlobal) globalLabel else range.region} · " +
                    if (range.ipv6) "IPv6" else "IPv4",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = (if (range.ipv6) Cyan else Violet).copy(alpha = 0.15f),
        ) {
            Text(
                if (range.ipv6) "v6" else "v4",
                Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultsTab(
    state: UiState, s: Strings, vm: ScannerActions, dark: Boolean,
    onCopy: (String) -> Unit,
) {
    val context = LocalContext.current
    var qualityFilter by remember { mutableStateOf<Quality?>(null) }
    var sortByLatency by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var qrText by remember { mutableStateOf<String?>(null) }
    var pendingSave by remember { mutableStateOf<Pair<String, String>?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingSave?.second
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(content.toByteArray(Charsets.UTF_8))
                }
            }
        }
        pendingSave = null
    }
    val shown = remember(state.results, qualityFilter, sortByLatency) {
        val filtered = if (qualityFilter == null) state.results
        else state.results.filter { it.quality() == qualityFilter }
        if (sortByLatency) filtered.sortedBy { it.pingMs ?: it.tcpMs ?: Long.MAX_VALUE }
        else filtered.sortedByDescending { it.score }
    }
    val stage2Sorted = remember(state.stage2Results) {
        state.stage2Results.values.sortedWith(
            compareByDescending<Stage2Result> { it.proven }
                .thenBy { it.stats.medianMs ?: Long.MAX_VALUE }
        )
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header", contentType = "header") {
            GlassCard(dark, Modifier.fillMaxWidth(), PaddingValues(20.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LogoMark(44, scanning = state.scanning || state.stage2Running)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.results, style = MaterialTheme.typography.titleLarge)
                            Text(
                                s.gradeNote, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        StatBox(s.found, state.results.size.toString(), Modifier.weight(1f))
                        StatBox(
                            s.qualityExcellent,
                            state.results.count { it.quality() == Quality.EXCELLENT }.toString(),
                            Modifier.weight(1f),
                        )
                        StatBox(
                            s.proven,
                            state.stage2Results.values.count { it.proven }.toString(),
                            Modifier.weight(1f),
                        )
                        StatBox(s.rejected, state.rejectedTotal.toString(), Modifier.weight(1f))
                    }
                    if (state.rejectedCounts.isNotEmpty()) {
                        Text(
                            state.rejectedCounts.entries
                                .sortedByDescending { it.value }
                                .joinToString(" · ") { "${it.key.name} ${it.value}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item(key = "filters", contentType = "filters") {
            var menuExpanded by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1.2f)) {
                    SelectorRow(
                        label = "",
                        options = listOf<Pair<Quality?, String>>(
                            null to s.filterAll,
                            Quality.EXCELLENT to s.qualityExcellent,
                            Quality.GOOD to s.qualityGood,
                            Quality.USABLE to s.qualityUsable,
                            Quality.WEAK to s.qualityWeak,
                        ),
                        selected = qualityFilter,
                        onSelect = { qualityFilter = it },
                    )
                }
                Box(Modifier.weight(1f)) {
                    SelectorRow(
                        label = "",
                        options = listOf(false to s.sortScore, true to s.sortLatency),
                        selected = sortByLatency,
                        onSelect = { sortByLatency = it },
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = s.share)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(s.copyTop) },
                            onClick = {
                                menuExpanded = false
                                onCopy(
                                    state.results.sortedByDescending { it.score }
                                        .take(20).joinToString("\n") { it.ip }
                                )
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("${s.save} ${s.exportTxt}") },
                            onClick = {
                                menuExpanded = false
                                pendingSave = "cloudfront-ips.txt" to Export.txt(state.results)
                                saveLauncher.launch("cloudfront-ips.txt")
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(s.exportCsv) },
                            onClick = {
                                menuExpanded = false
                                pendingSave = "cloudfront-results.csv" to Export.csv(shown)
                                saveLauncher.launch("cloudfront-results.csv")
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(s.exportJson) },
                            onClick = {
                                menuExpanded = false
                                pendingSave = "cloudfront-results.json" to Export.json(shown)
                                saveLauncher.launch("cloudfront-results.json")
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(s.share) },
                            onClick = {
                                menuExpanded = false
                                shareText(context, Export.txt(state.results))
                            },
                        )
                        if (state.parsedConfig != null && state.results.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(s.exportConfigs) },
                                onClick = {
                                    menuExpanded = false
                                    val provenIps = state.stage2Results.values
                                        .filter { it.proven }.map { it.ip }
                                    val ips = provenIps.ifEmpty {
                                        state.results.map { it.ip }
                                    }
                                    pendingSave = "cloudfront-configs.txt" to
                                        Export.configs(state.parsedConfig, ips)
                                    saveLauncher.launch("cloudfront-configs.txt")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.neighborScan) },
                                onClick = {
                                    menuExpanded = false
                                    vm.scanNeighbors()
                                },
                            )
                        }
                    }
                }
            }
        }
        // Stage 2 (real config test) section
        item(key = "stage2-head", contentType = "head") {
            GlassCard(dark, Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.VpnKey, contentDescription = null, tint = Amber)
                        Spacer(Modifier.width(8.dp))
                        Text(s.stage2Title, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.weight(1f))
                        if (state.stage2Total > 0) {
                            Text(
                                "${state.stage2Done}/${state.stage2Total}",
                                style = MaterialTheme.typography.labelLarge, color = Cyan,
                            )
                        }
                    }
                    if (state.parsedConfig == null) {
                        Text(
                            s.configHint, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (state.results.isEmpty()) {
                        Text(s.noCandidates, style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.stage2Running) {
                        LinearProgressIndicator(
                            progress = {
                                if (state.stage2Total == 0) 0f
                                else state.stage2Done.toFloat() / state.stage2Total
                            },
                            modifier = Modifier.fillMaxWidth().height(8.dp)
                                .clip(RoundedCornerShape(50)),
                            color = Violet,
                        )
                    }
                    Text(s.stage2Limit, style = MaterialTheme.typography.titleSmall)
                    Segmented(
                        options = listOf(10, 20, 50, 10_000).map { limit ->
                            limit to if (limit >= 10_000) s.filterAll else limit.toString()
                        },
                        selected = state.stage2Limit,
                        onSelect = { vm.setStage2Limit(it) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { vm.startStage2() },
                            enabled = state.parsedConfig != null &&
                                !state.stage2Running && state.results.isNotEmpty(),
                            modifier = Modifier.weight(1f).height(50.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = VioletDeep),
                        ) {
                            Icon(Icons.Filled.Speed, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(s.runStage2, fontWeight = FontWeight.Bold)
                        }
                        if (state.stage2Running) {
                            OutlinedButton(
                                onClick = { vm.stopStage2() },
                                modifier = Modifier.weight(1f).height(50.dp),
                                shape = RoundedCornerShape(16.dp),
                            ) { Text(s.stop) }
                        }
                    }
                }
            }
        }
        items(stage2Sorted, key = { "s2-" + it.ip }, contentType = { "stage2" }) { result ->
            Stage2Card(
                result = result, s = s, dark = dark,
                speedRunning = state.speedRunningIp == result.ip,
                onCopyIp = { onCopy(result.ip) },
                onCopyConfig = {
                    state.parsedConfig?.let {
                        onCopy(it.withIp(result.ip).toShareLink())
                    }
                },
                onShareConfig = {
                    state.parsedConfig?.let {
                        shareText(context, it.withIp(result.ip).toShareLink())
                    }
                },
                onQr = {
                    state.parsedConfig?.let {
                        qrText = it.withIp(result.ip).toShareLink()
                    }
                },
                onSpeed = { vm.speedTest(result.ip) },
            )
        }
        item(key = "candidates-head", contentType = "head") {
            Text(
                "${s.candidates} (${shown.size})",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (shown.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Text(s.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(
            shown,
            key = { it.ip + "-" + it.port },
            contentType = { "result" },
        ) { result ->
            ResultCard(
                result = result, s = s, dark = dark,
                onCopyIp = { onCopy(result.ip) },
                onShareIp = { shareText(context, result.ip) },
            )
        }
        if (state.sessions.isNotEmpty()) {
            item(key = "history-head", contentType = "head") {
                Text(s.history, style = MaterialTheme.typography.titleMedium)
            }
            items(state.sessions, key = { "session-" + it.id }, contentType = { "session" }) { session ->
                GlassCard(dark, Modifier.fillMaxWidth(), PaddingValues(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "#${session.id} · ${session.mode} · ${session.status}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "${session.candidates} ${s.candidates} · ${session.domain}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { vm.loadSession(session.id) }) {
                            Text(s.results)
                        }
                        IconButton(onClick = { vm.deleteSession(session.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = s.delete)
                        }
                    }
                }
            }
        }
        if (state.logs.isNotEmpty()) {
            item(key = "logs", contentType = "logs") {
                GlassCard(dark, Modifier.fillMaxWidth(), PaddingValues(18.dp)) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().clickable { showLogs = !showLogs },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(s.logs, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.weight(1f))
                            Icon(
                                if (showLogs) Icons.Filled.ExpandLess
                                else Icons.Filled.ExpandMore,
                                contentDescription = s.logs,
                            )
                        }
                        AnimatedVisibility(showLogs) {
                            Text(
                                state.logs.takeLast(60).joinToString("\n"),
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                                    lineHeight = 16.sp, textDirection = TextDirection.Ltr,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        item(key = "tail", contentType = "tail") { Spacer(Modifier.height(10.dp)) }
    }
    qrText?.let { text -> QrDialog(text) { qrText = null } }
}

@Composable
private fun ResultCard(
    result: ProbeResult, s: Strings, dark: Boolean,
    onCopyIp: () -> Unit, onShareIp: () -> Unit,
) {
    GlassCard(dark, Modifier.fillMaxWidth(), PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                QualityBadge(result.quality(), s)
                Spacer(Modifier.width(10.dp))
                Text(
                    "${result.pingMs ?: result.tcpMs ?: "-"} ms",
                    style = MaterialTheme.typography.titleMedium.copy(
                        textDirection = TextDirection.Ltr
                    ),
                    color = Cyan, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${s.score} ${result.score}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = onCopyIp, Modifier.size(38.dp)) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = s.copy,
                        Modifier.size(20.dp))
                }
                IconButton(onClick = onShareIp, Modifier.size(38.dp)) {
                    Icon(Icons.Filled.Share, contentDescription = s.share,
                        Modifier.size(20.dp))
                }
            }
            IpText(
                result.ip,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCopyIp).padding(vertical = 2.dp),
            )
            Text(
                listOfNotNull(
                    result.cfPop,
                    if (result.region == "GLOBAL") s.globalRanges else result.region,
                    result.cidr,
                    "HTTP ${result.httpStatus ?: "-"}",
                ).joinToString(" · "),
                style = TextStyle(
                    fontSize = 13.sp, lineHeight = 20.sp,
                    textDirection = TextDirection.Ltr,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "TCP ${result.tcpMs?.let { "${it}ms" } ?: "-"} · " +
                    "TLS ${result.tlsMs?.let { "${it}ms" } ?: "-"} · " +
                    "TTFB ${result.ttfbMs?.let { "${it}ms" } ?: "-"} · " +
                    listOfNotNull(result.alpn, result.tlsVersion).joinToString(" "),
                style = TextStyle(
                    fontSize = 13.sp, lineHeight = 20.sp,
                    textDirection = TextDirection.Ltr,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Stage2Card(
    result: Stage2Result, s: Strings, dark: Boolean, speedRunning: Boolean,
    onCopyIp: () -> Unit, onCopyConfig: () -> Unit, onShareConfig: () -> Unit,
    onQr: () -> Unit, onSpeed: () -> Unit,
) {
    val statusColor = when {
        result.proven -> Green
        result.wsUpgradeOk -> Amber
        else -> MaterialTheme.colorScheme.error
    }
    GlassCard(dark, Modifier.fillMaxWidth(), PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(50), color = statusColor.copy(alpha = 0.16f)) {
                    Text(
                        when {
                            result.proven -> s.proven
                            result.wsUpgradeOk -> s.wsOnly
                            else -> s.failed
                        },
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor, fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onCopyIp, Modifier.size(38.dp)) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = s.copy,
                        Modifier.size(20.dp))
                }
                IconButton(onClick = onShareConfig, Modifier.size(38.dp)) {
                    Icon(Icons.Filled.Share, contentDescription = s.share,
                        Modifier.size(20.dp))
                }
            }
            IpText(
                result.ip,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCopyIp).padding(vertical = 2.dp),
            )
            Text(
                "${s.success} ${result.stats.successes}/${result.stats.attempts} · " +
                    "${s.latency} ${result.stats.medianMs?.let { "${it}ms" } ?: "-"} · " +
                    "${s.jitter} ${result.stats.jitterMs?.let { "${it}ms" } ?: "-"} · " +
                    "${s.loss} ${result.stats.lossPercent}%",
                style = MaterialTheme.typography.bodySmall,
            )
            if (result.samplesMs.isNotEmpty()) {
                Text(
                    result.samplesMs.joinToString(" · ") { "${it}ms" } +
                        "  :${s.samples}",
                    style = TextStyle(
                        fontSize = 13.sp, lineHeight = 20.sp,
                        textDirection = TextDirection.Ltr,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (result.bytesIn > 0 || result.bytesOut > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${s.transferred}:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "↓ ${formatBytes(result.bytesIn)} · " +
                            "↑ ${formatBytes(result.bytesOut)}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            textDirection = TextDirection.Ltr
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (result.downloadMbps != null || result.uploadMbps != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Download, contentDescription = s.download,
                            Modifier.size(18.dp), tint = Cyan,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "${s.download} ${formatMbps(result.downloadMbps)}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Upload, contentDescription = s.upload,
                            Modifier.size(18.dp), tint = Amber,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "${s.upload} ${formatMbps(result.uploadMbps)}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            result.speedError?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            result.lastError?.let {
                if (!result.proven) {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (result.proven) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onCopyConfig,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VioletDeep),
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.copyConfig, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onShareConfig) {
                        Icon(Icons.Filled.Share, contentDescription = s.share)
                    }
                    IconButton(onClick = onQr) {
                        Icon(Icons.Filled.QrCode, contentDescription = "QR")
                    }
                    OutlinedButton(
                        onClick = onSpeed,
                        enabled = !speedRunning,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (speedRunning) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Speed, contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.speedTest)
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

private fun formatMbps(value: Double?): String =
    if (value == null) "-" else "%.2f Mbps".format(value)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsTab(state: UiState, s: Strings, vm: ScannerActions, dark: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoMark(44)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(s.settings, style = MaterialTheme.typography.titleLarge)
                Text(
                    s.appName + " 1.3.0", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        GlassCard(dark, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.language, style = MaterialTheme.typography.titleSmall)
                Segmented(
                    options = listOf("fa" to "فارسی", "en" to "English"),
                    selected = state.settings.language,
                    onSelect = { lang -> vm.updateSettings { it.copy(language = lang) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(s.theme, style = MaterialTheme.typography.titleSmall)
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
        GlassCard(dark, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.repeats, style = MaterialTheme.typography.titleSmall)
                Segmented(
                    options = (3..6).map { it to it.toString() },
                    selected = state.settings.stage2Repeats,
                    onSelect = { v -> vm.updateSettings { it.copy(stage2Repeats = v) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(s.stage2Concurrency, style = MaterialTheme.typography.titleSmall)
                Segmented(
                    options = listOf(2, 4, 8, 12).map { it to it.toString() },
                    selected = state.settings.stage2Concurrency,
                    onSelect = { v -> vm.updateSettings { it.copy(stage2Concurrency = v) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(s.speedSize, style = MaterialTheme.typography.titleSmall)
                Segmented(
                    options = listOf(256, 512, 1024, 2048, 5120).map { kb -> kb to if (kb >= 1024) "${kb / 1024} MB" else "$kb KB" },
                    selected = state.settings.speedSizeKb,
                    onSelect = { v -> vm.updateSettings { it.copy(speedSizeKb = v) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                var seedText by remember(state.settings.seed) {
                    mutableStateOf(state.settings.seed.toString())
                }
                OutlinedTextField(
                    value = seedText,
                    onValueChange = { value ->
                        seedText = value.filter { it.isDigit() || it == '-' }
                        seedText.toLongOrNull()?.let { seed ->
                            vm.updateSettings { it.copy(seed = seed) }
                        }
                    },
                    label = { Text(s.seed) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )
            }
        }
        GlassCard(dark, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.autoUpdate, Modifier.weight(1f))
                    Switch(
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = VioletDeep,
                        ),
                        checked = state.settings.autoUpdateRanges,
                        onCheckedChange = { v ->
                            vm.updateSettings { it.copy(autoUpdateRanges = v) }
                        },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.witnessToggle, Modifier.weight(1f))
                    Switch(
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = VioletDeep,
                        ),
                        checked = state.settings.witnessEnabled,
                        onCheckedChange = { v ->
                            vm.updateSettings { it.copy(witnessEnabled = v) }
                        },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                OutlinedButton(
                    onClick = { vm.clearResults() },
                    shape = RoundedCornerShape(14.dp),
                ) { Text(s.clearResults) }
            }
        }
        GlassCard(dark, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.about, style = MaterialTheme.typography.titleMedium)
                Text(
                    s.aboutText, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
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

private object PreviewActions : ScannerActions {
    override fun updateSettings(transform: (AppSettings) -> AppSettings) {}
    override fun setMode(mode: ScanMode) {}
    override fun setManualText(text: String) {}
    override fun setUseManual(value: Boolean) {}
    override fun setIpFamily(family: String) {}
    override fun toggleRange(cidr: String) {}
    override fun setRangeGroup(filter: (IpRange) -> Boolean, selected: Boolean) {}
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

/** Renders the real UI with a supplied state; used by screenshot tests. */
@Composable
internal fun ScannerPreview(state: UiState, dark: Boolean, tab: Int) {
    val strings = if (state.settings.language == "fa") FaStrings else EnStrings
    val colors = if (dark) darkColorScheme(
        primary = Violet, secondary = Cyan, tertiary = Amber,
        background = Navy, surface = Navy2,
        surfaceVariant = Color(0xFF1E2A3F),
        onBackground = Color(0xFFF2F5FA), onSurface = Color(0xFFF2F5FA),
        onSurfaceVariant = Color(0xFFA7B3C7),
    ) else lightColorScheme(
        primary = VioletDeep, secondary = Color(0xFF0891B2), tertiary = Color(0xFFD97A00),
        background = Color(0xFFF5F7FA), surface = Color.White,
        surfaceVariant = Color(0xFFEAEEF4),
        onBackground = Color(0xFF101A2C), onSurface = Color(0xFF101A2C),
        onSurfaceVariant = Color(0xFF51617A),
    )
    MaterialTheme(colorScheme = colors, typography = appTypography()) {
        CompositionLocalProvider(
            LocalLayoutDirection provides
                if (state.settings.language == "fa") LayoutDirection.Rtl
                else LayoutDirection.Ltr
        ) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                LocalActivityResultRegistryOwner provides PreviewRegistryOwner,
            ) {
                MainScaffold(state, strings, PreviewActions, dark, initialTab = tab)
            }
        }
    }
}

@Composable
private fun QrDialog(text: String, onClose: () -> Unit) {
    val bitmap = remember(text) { makeQr(text) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("QR") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (bitmap != null) {
                    Image(
                        bitmap.asImageBitmap(), contentDescription = "QR",
                        Modifier.size(260.dp),
                    )
                }
                Text(
                    text, style = TextStyle(
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                        textDirection = TextDirection.Ltr,
                    ),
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

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val clip = ClipData.newPlainText("cloudfront-scanner", text)
    if (Build.VERSION.SDK_INT >= 33) {
        // Configs contain secrets: hide them from clipboard previews.
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, null))
}
