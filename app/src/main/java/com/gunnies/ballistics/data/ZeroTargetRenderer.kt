package com.gunnies.ballistics.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.gunnies.ballistics.engine.GridSpec
import com.gunnies.ballistics.engine.PaperSize
import com.gunnies.ballistics.engine.TargetUnit
import com.gunnies.ballistics.engine.ZeroTargetConfig
import com.gunnies.ballistics.engine.ZeroTargetEngine
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * True-to-scale vector renderer for Gunnies Ballistics Zeroing Targets.
 * Produces:
 * - Pure vector PDF (72 pt/in via Android PdfDocument)
 * - Pure vector SVG (exact physical inches/mm)
 * - 300 DPI PNG raster (2550 x 3300 px for US Letter; 2480 x 3508 px for A4)
 * - Native Android PrintManager 100%-scale print job
 */
object ZeroTargetRenderer {

    private const val PT_PER_INCH = 72f

    // Layout margins in physical inches (printer-safe 0.40" margin)
    private const val MARGIN_IN = 0.40f
    private const val HEADER_H_IN = 1.48f
    private const val FOOTER_H_IN = 0.85f

    /** Renders a pure vector PDF byte array at exact physical 72 pt/in scale. */
    fun renderPdfBytes(config: ZeroTargetConfig): ByteArray {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(
            config.paperSize.widthPt,
            config.paperSize.heightPt,
            1
        ).create()
        val page = doc.startPage(pageInfo)
        drawTargetOnCanvas(page.canvas, config, scale = 1f)
        doc.finishPage(page)

        val baos = ByteArrayOutputStream()
        doc.writeTo(baos)
        doc.close()
        return baos.toByteArray()
    }

    /** Renders a high-resolution 300 DPI PNG byte array (2550x3300 for Letter, 2480x3508 for A4). */
    fun renderPng300DpiBytes(config: ZeroTargetConfig): ByteArray {
        val bmp = Bitmap.createBitmap(
            config.paperSize.widthPx300,
            config.paperSize.heightPx300,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bmp)
        val scale = 300f / PT_PER_INCH
        canvas.save()
        canvas.scale(scale, scale)
        drawTargetOnCanvas(canvas, config, scale = 1f)
        canvas.restore()

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    /** Launches native Android Print dialog streaming the exact 100%-scale vector PDF. */
    fun printTarget(context: Context, config: ZeroTargetConfig) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val jobName = ZeroTargetEngine.sanitizedFileName(config.opticName, config.targetDistanceYards, "pdf")
        val mediaSize = if (config.paperSize == PaperSize.A4) {
            PrintAttributes.MediaSize.ISO_A4
        } else {
            PrintAttributes.MediaSize.NA_LETTER
        }
        val attrs = PrintAttributes.Builder()
            .setMediaSize(mediaSize)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()

        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                runCatching {
                    val bytes = renderPdfBytes(config)
                    FileOutputStream(destination.fileDescriptor).use { it.write(bytes) }
                }.onSuccess {
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure { err ->
                    callback.onWriteFailed(err.message ?: "Print failed")
                }
            }
        }
        printManager.print(jobName, adapter, attrs)
    }

    /** Shared vector Canvas renderer used by both PDF (72 dpi vector) and PNG (300 dpi). */
    fun drawTargetOnCanvas(canvas: Canvas, config: ZeroTargetConfig, scale: Float = 1f) {
        val wIn = config.paperSize.widthInches.toFloat()
        val hIn = config.paperSize.heightInches.toFloat()
        val wPt = wIn * PT_PER_INCH
        val hPt = hIn * PT_PER_INCH
        val grid = ZeroTargetEngine.calculateGridSpacing(config.unit, config.targetDistanceYards)
        val clicksPerMajor = ZeroTargetEngine.clicksPerMajorSquare(grid, config.clickValue)

        // Pure white paper background
        val bgPaint = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        canvas.drawRect(0f, 0f, wPt, hPt, bgPaint)

        val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.0f
        }
        val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        val majorGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(90, 90, 90)
            style = Paint.Style.STROKE
            strokeWidth = 0.75f
        }
        val subGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(185, 185, 185)
            style = Paint.Style.STROKE
            strokeWidth = 0.45f
            pathEffect = DashPathEffect(floatArrayOf(2.5f, 2.5f), 0f)
        }
        val orangeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(234, 88, 12) // High-contrast printer-friendly blaze orange
            style = Paint.Style.FILL
        }
        val orangeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(234, 88, 12)
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        val poiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(22, 101, 52) // Deep forest green for POI Witness Box
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            pathEffect = DashPathEffect(floatArrayOf(5f, 3f), 0f)
        }
        val textTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val textLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(40, 40, 40)
            textSize = 8.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val textBoldSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 8.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val textAxis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 55, 55)
            textSize = 7.2f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val mPt = MARGIN_IN * PT_PER_INCH
        val headerBottomPt = mPt + HEADER_H_IN * PT_PER_INCH
        val footerTopPt = hPt - mPt - FOOTER_H_IN * PT_PER_INCH

        // 1. Scope-Readable High-Contrast Top Banner + Data Header Block
        val headerRect = RectF(mPt, mPt, wPt - mPt, headerBottomPt)
        canvas.drawRect(headerRect, blackPaint)

        // Large bold optic + distance banner readable through a rifle scope at 50-100 yd
        val bannerText = "${config.opticName.uppercase(Locale.US)}  •  ${config.targetDistanceYards.roundToInt()} YD (${config.unit.label})"
        val maxBannerW = (wPt - 2f * mPt) - 16f
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 22f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        while (bannerPaint.measureText(bannerText) > maxBannerW && bannerPaint.textSize > 12f) {
            bannerPaint.textSize -= 1f
        }
        val bannerBarBottom = mPt + 32f
        canvas.drawLine(mPt, bannerBarBottom, wPt - mPt, bannerBarBottom, boldPaint)
        canvas.drawText(bannerText, wPt * 0.5f, mPt + 23f, bannerPaint)

        val unitSummary = String.format(
            Locale.US,
            "1 Grid = %.1f %s = %d Clicks (%.2f %s/clk)",
            grid.majorStepUnits,
            config.unit.label,
            clicksPerMajor,
            config.clickValue,
            config.unit.label
        )
        canvas.drawText("GUNNIES BALLISTICS ZERO TARGET", mPt + 8f, bannerBarBottom + 15f, textBoldSmall)
        textBoldSmall.textAlign = Paint.Align.RIGHT
        canvas.drawText(unitSummary, wPt - mPt - 8f, bannerBarBottom + 15f, textBoldSmall)
        textBoldSmall.textAlign = Paint.Align.LEFT

        val row1Y = bannerBarBottom + 32f
        val row2Y = bannerBarBottom + 49f
        val row3Y = bannerBarBottom + 66f
        val midX = wPt * 0.52f
        canvas.drawText("Optic: ${config.opticName} (${config.focalPlaneLabel})", mPt + 8f, row1Y, textLabel)
        canvas.drawText("Target: ${config.targetDistanceYards.roundToInt()} yd  |  Zero: ${config.desiredZeroYards.roundToInt()} yd", midX, row1Y, textBoldSmall)

        canvas.drawText("Rifle / Load: ${config.rifleLoadLabel.ifBlank { "___________________________" }}", mPt + 8f, row2Y, textLabel)
        canvas.drawText("Date: ${config.dateLabel.ifBlank { "____/____/20__" }}", midX, row2Y, textLabel)

        canvas.drawText("Temp / Wind: ${config.tempWindLabel.ifBlank { "___________________________" }}", mPt + 8f, row3Y, textLabel)
        canvas.drawText("Notes: _____________________________", midX, row3Y, textLabel)

        // 2. Grid Area Bounds (leave 0.30" inside for turret direction callout bars)
        val calloutPad = 0.30f * PT_PER_INCH
        val gridLeft = mPt + calloutPad
        val gridRight = wPt - mPt - calloutPad
        val gridTop = headerBottomPt + calloutPad
        val gridBottom = footerTopPt - calloutPad
        val cx = (gridLeft + gridRight) * 0.5f
        val cy = (gridTop + gridBottom) * 0.5f

        val halfWIn = (gridRight - gridLeft) / (2f * PT_PER_INCH)
        val halfHIn = (gridBottom - gridTop) / (2f * PT_PER_INCH)
        val majorPt = (grid.majorSquareInches * PT_PER_INCH).toFloat()
        val subPt = (grid.subSquareInches * PT_PER_INCH).toFloat()

        // Clip to grid box for crisp lines
        canvas.save()
        canvas.clipRect(gridLeft, gridTop, gridRight, gridBottom)

        // Subdivision lines
        if (subPt >= 6f) {
            val maxSubX = floor((halfWIn / grid.subSquareInches)).toInt()
            val maxSubY = floor((halfHIn / grid.subSquareInches)).toInt()
            for (i in -maxSubX..maxSubX) {
                if (i == 0) continue
                val x = cx + i * subPt
                canvas.drawLine(x, gridTop, x, gridBottom, subGridPaint)
            }
            for (j in -maxSubY..maxSubY) {
                if (j == 0) continue
                val y = cy + j * subPt
                canvas.drawLine(gridLeft, y, gridRight, y, subGridPaint)
            }
        }

        // Major & Bold grid lines
        val maxMajX = floor((halfWIn / grid.majorSquareInches)).toInt()
        val maxMajY = floor((halfHIn / grid.majorSquareInches)).toInt()
        val boldRatio = (grid.boldStepUnits / grid.majorStepUnits).roundToInt().coerceAtLeast(1)

        for (i in -maxMajX..maxMajX) {
            val x = cx + i * majorPt
            val p = when {
                i == 0 -> boldPaint
                boldRatio > 1 && i % boldRatio == 0 -> blackPaint
                else -> majorGridPaint
            }
            canvas.drawLine(x, gridTop, x, gridBottom, p)
        }
        for (j in -maxMajY..maxMajY) {
            val y = cy + j * majorPt
            val p = when {
                j == 0 -> boldPaint
                boldRatio > 1 && j % boldRatio == 0 -> blackPaint
                else -> majorGridPaint
            }
            canvas.drawLine(gridLeft, y, gridRight, y, p)
        }

        // Axis ruler labels outward from (0,0)
        for (i in -maxMajX..maxMajX) {
            if (i == 0) continue
            val valUnits = abs(i) * grid.majorStepUnits
            val lbl = if (config.unit == TargetUnit.MOA) "${valUnits.roundToInt()}" else String.format(Locale.US, "%.0f", valUnits)
            canvas.drawText(lbl, cx + i * majorPt, cy - 4f, textAxis)
        }
        for (j in -maxMajY..maxMajY) {
            if (j == 0) continue
            val valUnits = abs(j) * grid.majorStepUnits
            val lbl = if (config.unit == TargetUnit.MOA) "${valUnits.roundToInt()}" else String.format(Locale.US, "%.0f", valUnits)
            canvas.drawText(lbl, cx + 10f, cy + j * majorPt + 3f, textAxis)
        }

        // 3. Center POA Aiming Diamond (open center so bullet holes remain visible)
        val diamondR = (0.42f * PT_PER_INCH).coerceAtMost(majorPt * 0.85f).coerceAtLeast(16f)
        val innerR = diamondR * 0.34f
        val outerPath = Path().apply {
            moveTo(cx, cy - diamondR)
            lineTo(cx + diamondR, cy)
            lineTo(cx, cy + diamondR)
            lineTo(cx - diamondR, cy)
            close()
        }
        canvas.drawPath(outerPath, orangeFill)
        canvas.drawPath(outerPath, boldPaint)

        // Open white center diamond + crisp black center crosshair tick
        val innerPath = Path().apply {
            moveTo(cx, cy - innerR)
            lineTo(cx + innerR, cy)
            lineTo(cx, cy + innerR)
            lineTo(cx - innerR, cy)
            close()
        }
        canvas.drawPath(innerPath, bgPaint)
        canvas.drawPath(innerPath, blackPaint)
        canvas.drawLine(cx - innerR * 0.6f, cy, cx + innerR * 0.6f, cy, blackPaint)
        canvas.drawLine(cx, cy - innerR * 0.6f, cx, cy + innerR * 0.6f, blackPaint)

        // 4. Optional Offset-Zero POI Witness Box (distinct from POA bullseye!)
        val poi = config.offsetPoi
        if (poi != null && poi.isOffsetZero) {
            // Positive poiOffsetInches = bullet impacts ABOVE POA (-Y on canvas)
            val poiY = cy - (poi.poiOffsetInches.toFloat() * PT_PER_INCH)
            if (poiY in (gridTop + 14f)..(gridBottom - 14f)) {
                val boxHalf = 0.25f * PT_PER_INCH
                canvas.drawRect(cx - boxHalf, poiY - boxHalf, cx + boxHalf, poiY + boxHalf, poiPaint)
                canvas.drawCircle(cx, poiY, 2.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 101, 52) })
                val poiLabel = String.format(
                    Locale.US,
                    "POI (%+.2f\" for %d yd zero)",
                    poi.poiOffsetInches,
                    poi.desiredZeroYards.roundToInt()
                )
                val poiTextPaint = Paint(textBoldSmall).apply { color = Color.rgb(22, 101, 52) }
                canvas.drawText(poiLabel, cx + boxHalf + 6f, poiY + 3f, poiTextPaint)
            }
        }

        canvas.restore()

        // Outer border around grid
        canvas.drawRect(gridLeft, gridTop, gridRight, gridBottom, boldPaint)

        // 5. Turret Direction Callouts on all 4 margins
        textBoldSmall.textAlign = Paint.Align.CENTER
        canvas.drawText(
            "▲ IMPACT HIGH → DIAL DOWN ($clicksPerMajor clks / ${grid.majorStepUnits.roundToInt()} ${config.unit.label}) ▲",
            cx,
            gridTop - 7f,
            textBoldSmall
        )
        canvas.drawText(
            "▼ IMPACT LOW → DIAL UP ($clicksPerMajor clks / ${grid.majorStepUnits.roundToInt()} ${config.unit.label}) ▼",
            cx,
            gridBottom + 14f,
            textBoldSmall
        )
        canvas.save()
        canvas.rotate(-90f, gridLeft - 8f, cy)
        canvas.drawText("◀ IMPACT LEFT → DIAL RIGHT", gridLeft - 8f, cy, textBoldSmall)
        canvas.restore()

        canvas.save()
        canvas.rotate(90f, gridRight + 8f, cy)
        canvas.drawText("IMPACT RIGHT → DIAL LEFT ▶", gridRight + 8f, cy, textBoldSmall)
        canvas.restore()
        textBoldSmall.textAlign = Paint.Align.LEFT

        // 6. Footer: 1.00" / 25.4mm Print Scale Verification Bar + Print Instructions
        val barX = mPt
        val barY = footerTopPt + 14f
        val oneInchPt = 1.0f * PT_PER_INCH
        canvas.drawLine(barX, barY, barX + oneInchPt, barY, boldPaint)
        canvas.drawLine(barX, barY - 6f, barX, barY + 6f, boldPaint)
        canvas.drawLine(barX + oneInchPt * 0.5f, barY - 4f, barX + oneInchPt * 0.5f, barY + 4f, blackPaint)
        canvas.drawLine(barX + oneInchPt, barY - 6f, barX + oneInchPt, barY + 6f, boldPaint)

        canvas.drawText("VERIFY SCALE: Must measure exactly 1.00 inch / 25.4 mm", barX + oneInchPt + 10f, barY + 3f, textBoldSmall)
        canvas.drawText(
            "Print at 100% scale (disable 'Fit to Page'). Grid: ${String.format(Locale.US, "%.4f", grid.majorSquareInches)}\" per major square at ${config.targetDistanceYards.roundToInt()} yd.",
            barX,
            barY + 20f,
            textLabel
        )
    }

    /** Generates a standalone, true-to-scale vector SVG string with physical inch/mm dimensions. */
    fun renderSvg(config: ZeroTargetConfig): String {
        val wPt = config.paperSize.widthPt.toFloat()
        val hPt = config.paperSize.heightPt.toFloat()
        val grid = ZeroTargetEngine.calculateGridSpacing(config.unit, config.targetDistanceYards)
        val clicksPerMajor = ZeroTargetEngine.clicksPerMajorSquare(grid, config.clickValue)

        val mPt = MARGIN_IN * PT_PER_INCH
        val headerBottomPt = mPt + HEADER_H_IN * PT_PER_INCH
        val footerTopPt = hPt - mPt - FOOTER_H_IN * PT_PER_INCH
        val calloutPad = 0.30f * PT_PER_INCH
        val gridLeft = mPt + calloutPad
        val gridRight = wPt - mPt - calloutPad
        val gridTop = headerBottomPt + calloutPad
        val gridBottom = footerTopPt - calloutPad
        val cx = (gridLeft + gridRight) * 0.5f
        val cy = (gridTop + gridBottom) * 0.5f
        val halfWIn = (gridRight - gridLeft) / (2f * PT_PER_INCH)
        val halfHIn = (gridBottom - gridTop) / (2f * PT_PER_INCH)
        val majorPt = (grid.majorSquareInches * PT_PER_INCH).toFloat()
        val subPt = (grid.subSquareInches * PT_PER_INCH).toFloat()
        val diamondR = (0.42f * PT_PER_INCH).coerceAtMost(majorPt * 0.85f).coerceAtLeast(16f)
        val innerR = diamondR * 0.34f

        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun f(v: Float) = String.format(Locale.US, "%.2f", v)

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="${config.paperSize.svgWidthAttr}" height="${config.paperSize.svgHeightAttr}" viewBox="0 0 ${f(wPt)} ${f(hPt)}">""")
            appendLine("""  <rect width="100%" height="100%" fill="#FFFFFF"/>""")
            appendLine("""  <rect x="${f(mPt)}" y="${f(mPt)}" width="${f(wPt - 2 * mPt)}" height="${f(headerBottomPt - mPt)}" fill="none" stroke="#000" stroke-width="1"/>""")
            appendLine("""  <text x="${f(wPt * 0.5f)}" y="${f(mPt + 23f)}" text-anchor="middle" font-family="sans-serif" font-size="18" font-weight="bold">${esc(config.opticName.uppercase(Locale.US))} • ${config.targetDistanceYards.roundToInt()} YD (${config.unit.label})</text>""")
            appendLine("""  <line x1="${f(mPt)}" y1="${f(mPt + 32f)}" x2="${f(wPt - mPt)}" y2="${f(mPt + 32f)}" stroke="#000" stroke-width="1.5"/>""")
            appendLine("""  <text x="${f(mPt + 8f)}" y="${f(mPt + 48f)}" font-family="sans-serif" font-size="8.5" font-weight="bold">GUNNIES BALLISTICS ZERO TARGET | Optic: ${esc(config.opticName)} (${esc(config.focalPlaneLabel)})</text>""")
            appendLine("""  <text x="${f(mPt + 8f)}" y="${f(mPt + 66f)}" font-family="sans-serif" font-size="8.5">Target: ${config.targetDistanceYards.roundToInt()} yd | Zero: ${config.desiredZeroYards.roundToInt()} yd | 1 Grid = ${String.format(Locale.US, "%.1f", grid.majorStepUnits)} ${config.unit.label} = $clicksPerMajor Clicks (${String.format(Locale.US, "%.2f", config.clickValue)} ${config.unit.label}/clk)</text>""")

            // Grid clip
            appendLine("""  <defs><clipPath id="gridClip"><rect x="${f(gridLeft)}" y="${f(gridTop)}" width="${f(gridRight - gridLeft)}" height="${f(gridBottom - gridTop)}"/></clipPath></defs>""")
            appendLine("""  <g clip-path="url(#gridClip)">""")
            if (subPt >= 6f) {
                val maxSubX = floor(halfWIn / grid.subSquareInches).toInt()
                val maxSubY = floor(halfHIn / grid.subSquareInches).toInt()
                for (i in -maxSubX..maxSubX) {
                    if (i == 0) continue
                    val x = cx + i * subPt
                    appendLine("""    <line x1="${f(x)}" y1="${f(gridTop)}" x2="${f(x)}" y2="${f(gridBottom)}" stroke="#B9B9B9" stroke-width="0.45" stroke-dasharray="2.5,2.5"/>""")
                }
                for (j in -maxSubY..maxSubY) {
                    if (j == 0) continue
                    val y = cy + j * subPt
                    appendLine("""    <line x1="${f(gridLeft)}" y1="${f(y)}" x2="${f(gridRight)}" y2="${f(y)}" stroke="#B9B9B9" stroke-width="0.45" stroke-dasharray="2.5,2.5"/>""")
                }
            }
            val maxMajX = floor(halfWIn / grid.majorSquareInches).toInt()
            val maxMajY = floor(halfHIn / grid.majorSquareInches).toInt()
            for (i in -maxMajX..maxMajX) {
                val x = cx + i * majorPt
                val sw = if (i == 0) "1.6" else "0.75"
                val st = if (i == 0) "#000000" else "#5A5A5A"
                appendLine("""    <line x1="${f(x)}" y1="${f(gridTop)}" x2="${f(x)}" y2="${f(gridBottom)}" stroke="$st" stroke-width="$sw"/>""")
            }
            for (j in -maxMajY..maxMajY) {
                val y = cy + j * majorPt
                val sw = if (j == 0) "1.6" else "0.75"
                val st = if (j == 0) "#000000" else "#5A5A5A"
                appendLine("""    <line x1="${f(gridLeft)}" y1="${f(y)}" x2="${f(gridRight)}" y2="${f(y)}" stroke="$st" stroke-width="$sw"/>""")
            }
            // Center POA Diamond
            appendLine("""    <polygon points="${f(cx)},${f(cy - diamondR)} ${f(cx + diamondR)},${f(cy)} ${f(cx)},${f(cy + diamondR)} ${f(cx - diamondR)},${f(cy)}" fill="#EA580C" stroke="#000" stroke-width="1.5"/>""")
            appendLine("""    <polygon points="${f(cx)},${f(cy - innerR)} ${f(cx + innerR)},${f(cy)} ${f(cx)},${f(cy + innerR)} ${f(cx - innerR)},${f(cy)}" fill="#FFFFFF" stroke="#000" stroke-width="1"/>""")

            val poi = config.offsetPoi
            if (poi != null && poi.isOffsetZero) {
                val poiY = cy - (poi.poiOffsetInches.toFloat() * PT_PER_INCH)
                val boxHalf = 0.25f * PT_PER_INCH
                appendLine("""    <rect x="${f(cx - boxHalf)}" y="${f(poiY - boxHalf)}" width="${f(boxHalf * 2)}" height="${f(boxHalf * 2)}" fill="none" stroke="#166534" stroke-width="1.5" stroke-dasharray="5,3"/>""")
            }
            appendLine("""  </g>""")
            appendLine("""  <rect x="${f(gridLeft)}" y="${f(gridTop)}" width="${f(gridRight - gridLeft)}" height="${f(gridBottom - gridTop)}" fill="none" stroke="#000" stroke-width="1.6"/>""")

            // 1.00 inch / 25.4 mm Scale Verification Bar
            val barY = footerTopPt + 14f
            appendLine("""  <line x1="${f(mPt)}" y1="${f(barY)}" x2="${f(mPt + 72f)}" y2="${f(barY)}" stroke="#000" stroke-width="1.6"/>""")
            appendLine("""  <line x1="${f(mPt)}" y1="${f(barY - 6f)}" x2="${f(mPt)}" y2="${f(barY + 6f)}" stroke="#000" stroke-width="1.6"/>""")
            appendLine("""  <line x1="${f(mPt + 72f)}" y1="${f(barY - 6f)}" x2="${f(mPt + 72f)}" y2="${f(barY + 6f)}" stroke="#000" stroke-width="1.6"/>""")
            appendLine("""  <text x="${f(mPt + 82f)}" y="${f(barY + 3f)}" font-family="sans-serif" font-size="8.5" font-weight="bold">VERIFY SCALE: Must measure exactly 1.00 inch / 25.4 mm</text>""")
            appendLine("""</svg>""")
        }
    }
}
