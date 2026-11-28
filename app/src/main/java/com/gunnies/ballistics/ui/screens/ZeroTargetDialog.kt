package com.gunnies.ballistics.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gunnies.ballistics.data.BallisticsCatalog
import com.gunnies.ballistics.data.UnitFormatters
import com.gunnies.ballistics.data.ZeroTargetRenderer
import com.gunnies.ballistics.engine.PaperSize
import com.gunnies.ballistics.engine.TargetUnit
import com.gunnies.ballistics.engine.ZeroTargetConfig
import com.gunnies.ballistics.engine.ZeroTargetEngine
import com.gunnies.ballistics.ui.AppUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Dynamic True-to-Scale Zeroing Target Generator + Interactive "Dial Your Zero" Helper.
 * Supports US Letter / A4, MOA / MIL grids, Offset Zero POI Witness Box, Native Print,
 * Vector PDF, 300 DPI PNG, and Vector SVG export.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZeroTargetGeneratorDialog(
    uiState: AppUiState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val allScopes = remember(uiState.scopes) {
        val ids = uiState.scopes.map { it.id }.toSet()
        uiState.scopes + BallisticsCatalog.scopes.filterNot { it.id in ids }
    }

    var selectedScope by remember { mutableStateOf(uiState.activeScope) }
    var scopeMenuExpanded by remember { mutableStateOf(false) }

    val (initUnit, initClick) = remember(selectedScope) {
        ZeroTargetEngine.clickValueFor(selectedScope.clickUnit)
    }
    var customOverride by remember { mutableStateOf(false) }
    var unit by remember(selectedScope, customOverride) { mutableStateOf(initUnit) }
    var clickValueText by remember(selectedScope, customOverride) { mutableStateOf(initClick.toString()) }

    var targetDistYd by remember { mutableDoubleStateOf(50.0) }
    var targetDistText by remember { mutableStateOf("50") }
    var desiredZeroYd by remember { mutableDoubleStateOf(uiState.activeScope.zeroRangeYards) }
    var desiredZeroText by remember { mutableStateOf(uiState.activeScope.zeroRangeYards.roundToInt().toString()) }
    var paperSize by remember { mutableStateOf(PaperSize.US_LETTER) }

    // Interactive "Dial Your Zero" group offset in physical inches (+X Right, +Y High)
    var groupXIn by remember { mutableDoubleStateOf(0.0) }
    var groupYIn by remember { mutableDoubleStateOf(0.0) }
    var groupXText by remember { mutableStateOf("0.00") }
    var groupYText by remember { mutableStateOf("0.00") }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val activeClickVal = (clickValueText.toDoubleOrNull() ?: initClick).coerceIn(0.01, 2.0)
    val grid = remember(unit, targetDistYd) {
        ZeroTargetEngine.calculateGridSpacing(unit, targetDistYd)
    }
    val offsetPoi = remember(uiState.activeProfile, uiState.solverInput.atmosphere, targetDistYd, desiredZeroYd, unit) {
        ZeroTargetEngine.calculateOffsetPOI(
            profile = uiState.activeProfile,
            atmosphere = uiState.solverInput.atmosphere,
            targetDistanceYards = targetDistYd,
            desiredZeroYards = desiredZeroYd,
            unit = unit
        )
    }
    val turretCorrection = remember(groupXIn, groupYIn, targetDistYd, unit, activeClickVal) {
        ZeroTargetEngine.calculateTurretClicks(groupXIn, groupYIn, targetDistYd, unit, activeClickVal)
    }

    val dateStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val atmo = uiState.solverInput.atmosphere
    val targetConfig = remember(selectedScope, unit, activeClickVal, targetDistYd, desiredZeroYd, paperSize, offsetPoi, uiState.activeFirearm, uiState.activeAmmo, atmo) {
        ZeroTargetConfig(
            opticName = selectedScope.name,
            focalPlaneLabel = if (selectedScope.reticleType.isFfp) "FFP" else "SFP",
            unit = unit,
            clickValue = activeClickVal,
            targetDistanceYards = targetDistYd,
            desiredZeroYards = desiredZeroYd,
            paperSize = paperSize,
            rifleLoadLabel = "${uiState.activeFirearm.name} / ${uiState.activeAmmo.name}",
            tempWindLabel = "${UnitFormatters.formatTemp(atmo.temperatureF, uiState.preferences.temperatureUnit)} • ${UnitFormatters.formatWind(atmo.windSpeedMph, uiState.preferences.windUnit)}",
            dateLabel = dateStr,
            offsetPoi = offsetPoi
        )
    }

    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = ZeroTargetRenderer.renderPdfBytes(targetConfig)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }.onSuccess {
                exportStatus = "Saved Vector PDF (${paperSize.label})"
            }.onFailure {
                exportStatus = "PDF export failed: ${it.message}"
            }
        }
    }

    val pngLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = ZeroTargetRenderer.renderPng300DpiBytes(targetConfig)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }.onSuccess {
                exportStatus = "Saved 300 DPI PNG (${paperSize.widthPx300}×${paperSize.heightPx300} px)"
            }.onFailure {
                exportStatus = "PNG export failed: ${it.message}"
            }
        }
    }

    val svgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/svg+xml")) { uri ->
        if (uri != null) {
            runCatching {
                val svg = ZeroTargetRenderer.renderSvg(targetConfig)
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(svg) }
            }.onSuccess {
                exportStatus = "Saved Vector SVG (${paperSize.svgWidthAttr} × ${paperSize.svgHeightAttr})"
            }.onFailure {
                exportStatus = "SVG export failed: ${it.message}"
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .systemBarsPadding()
                .imePadding()
                .padding(vertical = 10.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Pinned Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Zeroing Target Generator", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "True-to-scale MOA/MIL PDF, PNG & Print",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                // Scrollable Controls + Interactive Preview
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Optic Dropdown
                    Box {
                        OutlinedButton(
                            onClick = { scopeMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "Optic: ${selectedScope.name} (${selectedScope.clickUnit.label})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        DropdownMenu(
                            expanded = scopeMenuExpanded,
                            onDismissRequest = { scopeMenuExpanded = false }
                        ) {
                            allScopes.take(30).forEach { sc ->
                                DropdownMenuItem(
                                    text = { Text("${sc.name} (${sc.clickUnit.label})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        selectedScope = sc
                                        scopeMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Custom Unit/Click Override
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Custom Unit / Click Override", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = customOverride, onCheckedChange = { customOverride = it })
                    }
                    if (customOverride) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                                SegmentedButton(
                                    selected = unit == TargetUnit.MOA,
                                    onClick = { unit = TargetUnit.MOA; clickValueText = "0.25" },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                                ) { Text("MOA") }
                                SegmentedButton(
                                    selected = unit == TargetUnit.MIL,
                                    onClick = { unit = TargetUnit.MIL; clickValueText = "0.1" },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                                ) { Text("MIL") }
                            }
                            OutlinedTextField(
                                value = clickValueText,
                                onValueChange = { clickValueText = it },
                                label = { Text("Click Val") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(0.8f)
                            )
                        }
                    }

                    // 2. Target Distance (25 / 50 / 100 yd + Custom)
                    Text("Target Distance (D)", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(25.0, 50.0, 100.0).forEach { d ->
                            FilterChip(
                                selected = kotlin.math.abs(targetDistYd - d) < 0.5,
                                onClick = { targetDistYd = d; targetDistText = d.roundToInt().toString() },
                                label = { Text("${d.roundToInt()} yd") }
                            )
                        }
                        OutlinedTextField(
                            value = targetDistText,
                            onValueChange = { raw ->
                                targetDistText = raw
                                raw.toDoubleOrNull()?.let { if (it in 5.0..1000.0) targetDistYd = it }
                            },
                            label = { Text("yd") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // 3. Desired Zero Distance (Direct or Offset Zero)
                    Text("Desired Zero Distance (Z)", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = kotlin.math.abs(desiredZeroYd - targetDistYd) < 0.5,
                            onClick = { desiredZeroYd = targetDistYd; desiredZeroText = targetDistYd.roundToInt().toString() },
                            label = { Text("Same (${targetDistYd.roundToInt()} yd)") }
                        )
                        listOf(25.0, 50.0, 100.0, 200.0).forEach { z ->
                            FilterChip(
                                selected = kotlin.math.abs(desiredZeroYd - z) < 0.5,
                                onClick = { desiredZeroYd = z; desiredZeroText = z.roundToInt().toString() },
                                label = { Text("${z.roundToInt()} yd") }
                            )
                        }
                    }
                    if (offsetPoi.isOffsetZero) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Offset Zero POI Witness Box: %+.2f\" (%+.2f %s) at %d yd for a %d yd zero (%s)",
                                    offsetPoi.poiOffsetInches,
                                    offsetPoi.poiOffsetAngular,
                                    unit.label,
                                    targetDistYd.roundToInt(),
                                    desiredZeroYd.roundToInt(),
                                    uiState.activeAmmo.name
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }

                    // 4. Paper Size
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = paperSize == PaperSize.US_LETTER,
                            onClick = { paperSize = PaperSize.US_LETTER },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                        ) { Text("US Letter (8.5×11\")", maxLines = 1) }
                        SegmentedButton(
                            selected = paperSize == PaperSize.A4,
                            onClick = { paperSize = PaperSize.A4 },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                        ) { Text("A4 (210×297mm)", maxLines = 1) }
                    }

                    // 5. Interactive "Dial Your Zero" Tap-to-Plot Target Preview
                    Text(
                        text = "Interactive Preview — Tap where your 3-shot group landed:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    val previewSpanIn = 6.5f // physical inches across preview box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .pointerInput(previewSpanIn) {
                                detectTapGestures { pos ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val dxIn = ((pos.x - w * 0.5f) / w) * previewSpanIn
                                    val dyIn = -((pos.y - h * 0.5f) / h) * previewSpanIn
                                    groupXIn = dxIn.toDouble()
                                    groupYIn = dyIn.toDouble()
                                    groupXText = String.format(Locale.US, "%.2f", dxIn)
                                    groupYText = String.format(Locale.US, "%.2f", dyIn)
                                }
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val cx = w * 0.5f
                            val cy = h * 0.5f
                            val pxPerIn = w / previewSpanIn
                            val majPx = (grid.majorSquareInches * pxPerIn).toFloat()
                            val subPx = (grid.subSquareInches * pxPerIn).toFloat()

                            // Sub grid
                            if (subPx >= 10f) {
                                val maxS = floor(previewSpanIn * 0.5 / grid.subSquareInches).toInt()
                                val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                                for (i in -maxS..maxS) {
                                    if (i == 0) continue
                                    drawLine(Color(0xFFCCCCCC), Offset(cx + i * subPx, 0f), Offset(cx + i * subPx, h), 1f, pathEffect = dash)
                                    drawLine(Color(0xFFCCCCCC), Offset(0f, cy + i * subPx), Offset(w, cy + i * subPx), 1f, pathEffect = dash)
                                }
                            }
                            // Major grid
                            val maxM = floor(previewSpanIn * 0.5 / grid.majorSquareInches).toInt()
                            for (i in -maxM..maxM) {
                                val col = if (i == 0) Color.Black else Color(0xFF666666)
                                val sw = if (i == 0) 2.5f else 1.2f
                                drawLine(col, Offset(cx + i * majPx, 0f), Offset(cx + i * majPx, h), sw)
                                drawLine(col, Offset(0f, cy + i * majPx), Offset(w, cy + i * majPx), sw)
                            }
                            // Center POA Diamond
                            val dR = (0.40f * pxPerIn).coerceIn(16f, 44f)
                            val inR = dR * 0.35f
                            val outer = Path().apply {
                                moveTo(cx, cy - dR); lineTo(cx + dR, cy); lineTo(cx, cy + dR); lineTo(cx - dR, cy); close()
                            }
                            drawPath(outer, Color(0xFFEA580C))
                            drawPath(outer, Color.Black, style = Stroke(2f))
                            val inner = Path().apply {
                                moveTo(cx, cy - inR); lineTo(cx + inR, cy); lineTo(cx, cy + inR); lineTo(cx - inR, cy); close()
                            }
                            drawPath(inner, Color.White)
                            drawPath(inner, Color.Black, style = Stroke(1.5f))

                            // Offset Zero POI Witness Box
                            if (offsetPoi.isOffsetZero) {
                                val poiY = cy - (offsetPoi.poiOffsetInches.toFloat() * pxPerIn)
                                val bHalf = 0.25f * pxPerIn
                                drawRect(
                                    color = Color(0xFF166534),
                                    topLeft = Offset(cx - bHalf, poiY - bHalf),
                                    size = Size(bHalf * 2f, bHalf * 2f),
                                    style = Stroke(2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f)))
                                )
                            }

                            // User tapped 3-shot group marker
                            if (kotlin.math.abs(groupXIn) > 0.01 || kotlin.math.abs(groupYIn) > 0.01) {
                                val gx = cx + (groupXIn.toFloat() * pxPerIn)
                                val gy = cy - (groupYIn.toFloat() * pxPerIn)
                                drawCircle(Color(0xFFDC2626).copy(alpha = 0.25f), radius = 16f, center = Offset(gx, gy))
                                drawCircle(Color(0xFFDC2626), radius = 7f, center = Offset(gx, gy), style = Stroke(3f))
                                drawCircle(Color(0xFFDC2626), radius = 2.5f, center = Offset(gx, gy))
                            }
                        }
                    }

                    // Numeric X/Y offset fields + Dial Your Zero Readout
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = groupXText,
                            onValueChange = { raw ->
                                groupXText = raw
                                raw.toDoubleOrNull()?.let { groupXIn = it.coerceIn(-12.0, 12.0) }
                            },
                            label = { Text("X Offset (+R / -L in)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = groupYText,
                            onValueChange = { raw ->
                                groupYText = raw
                                raw.toDoubleOrNull()?.let { groupYIn = it.coerceIn(-12.0, 12.0) }
                            },
                            label = { Text("Y Offset (+H / -L in)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "DIAL YOUR ZERO (${ZeroTargetEngine.clicksPerMajorSquare(grid, activeClickVal)} clks / ${grid.majorStepUnits.roundToInt()} ${unit.label})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = turretCorrection.summary,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    exportStatus?.let { status ->
                        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Pinned Export / Print Action Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { ZeroTargetRenderer.printTarget(context, targetConfig) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Print", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            pdfLauncher.launch(ZeroTargetEngine.sanitizedFileName(selectedScope.name, targetDistYd, "pdf"))
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("PDF", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            pngLauncher.launch(ZeroTargetEngine.sanitizedFileName(selectedScope.name, targetDistYd, "png"))
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Text("PNG 300", maxLines = 1)
                    }
                    TextButton(
                        onClick = {
                            svgLauncher.launch(ZeroTargetEngine.sanitizedFileName(selectedScope.name, targetDistYd, "svg"))
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Text("SVG", maxLines = 1)
                    }
                }
            }
        }
    }
}
