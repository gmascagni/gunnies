package com.gunnies.ballistics.engine

import com.gunnies.ballistics.model.Atmosphere
import com.gunnies.ballistics.model.ClickUnit
import com.gunnies.ballistics.model.RifleProfile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class TargetUnit(val label: String) {
    MOA("MOA"),
    MIL("MIL")
}

enum class PaperSize(
    val label: String,
    val widthInches: Double,
    val heightInches: Double,
    val widthPt: Int,
    val heightPt: Int,
    val widthPx300: Int,
    val heightPx300: Int,
    val svgWidthAttr: String,
    val svgHeightAttr: String
) {
    US_LETTER(
        label = "US Letter (8.5\" × 11\")",
        widthInches = 8.5,
        heightInches = 11.0,
        widthPt = 612,
        heightPt = 792,
        widthPx300 = 2550,
        heightPx300 = 3300,
        svgWidthAttr = "8.5in",
        svgHeightAttr = "11in"
    ),
    A4(
        label = "A4 (210 × 297 mm)",
        widthInches = 8.2677,
        heightInches = 11.6929,
        widthPt = 595,
        heightPt = 842,
        widthPx300 = 2480,
        heightPx300 = 3508,
        svgWidthAttr = "210mm",
        svgHeightAttr = "297mm"
    )
}

data class GridSpec(
    val unit: TargetUnit,
    val targetDistanceYards: Double,
    val unitInchesAtDistance: Double,
    val majorStepUnits: Double,
    val subStepUnits: Double,
    val boldStepUnits: Double,
    val majorSquareInches: Double,
    val subSquareInches: Double,
    val axisTickStepUnits: Double
)

data class TurretCorrection(
    val offsetXInches: Double,
    val offsetYInches: Double,
    val angularX: Double,
    val angularY: Double,
    val clicksX: Int,
    val clicksY: Int,
    val dialHorizDirection: String, // "LEFT", "RIGHT", "CENTER"
    val dialVertDirection: String,  // "UP", "DOWN", "CENTER"
    val unit: TargetUnit,
    val clickValue: Double,
    val summary: String
)

data class OffsetPoiResult(
    val targetDistanceYards: Double,
    val desiredZeroYards: Double,
    val poiOffsetInches: Double, // + = impact ABOVE POA, - = impact BELOW POA
    val poiOffsetAngular: Double,
    val unit: TargetUnit,
    val isOffsetZero: Boolean
)

data class ZeroTargetConfig(
    val opticName: String,
    val focalPlaneLabel: String,
    val unit: TargetUnit,
    val clickValue: Double,
    val targetDistanceYards: Double = 50.0,
    val desiredZeroYards: Double = 50.0,
    val paperSize: PaperSize = PaperSize.US_LETTER,
    val rifleLoadLabel: String = "",
    val tempWindLabel: String = "",
    val dateLabel: String = "",
    val offsetPoi: OffsetPoiResult? = null
)

/**
 * Mathematical Grid, Subtension, Turret Click, and Offset-Zero Engine
 * for true-to-scale printable zeroing targets (MOA and MIL/MRAD).
 */
object ZeroTargetEngine {

    const val INCHES_PER_MOA_AT_100YD = 1.0471975512
    const val INCHES_PER_MIL_AT_100YD = 3.600

    fun clickValueFor(clickUnit: ClickUnit): Pair<TargetUnit, Double> = when (clickUnit) {
        ClickUnit.QUARTER_MOA -> TargetUnit.MOA to 0.25
        ClickUnit.EIGHTH_MOA -> TargetUnit.MOA to 0.125
        ClickUnit.HALF_MOA -> TargetUnit.MOA to 0.50
        ClickUnit.TENTH_MRAD -> TargetUnit.MIL to 0.10
        ClickUnit.TWENTIETH_MRAD -> TargetUnit.MIL to 0.05
    }

    /**
     * Computes true physical grid square dimensions (in inches on paper) and readable
     * major/subdivision intervals for the selected angular unit and target distance [D].
     */
    fun calculateGridSpacing(unit: TargetUnit, targetDistanceYards: Double): GridSpec {
        val d = targetDistanceYards.coerceIn(5.0, 1000.0)
        return when (unit) {
            TargetUnit.MOA -> {
                val oneMoaIn = INCHES_PER_MOA_AT_100YD * (d / 100.0)
                when {
                    d >= 75.0 -> GridSpec(
                        unit = TargetUnit.MOA,
                        targetDistanceYards = d,
                        unitInchesAtDistance = oneMoaIn,
                        majorStepUnits = 1.0,
                        subStepUnits = 0.5,
                        boldStepUnits = 2.0,
                        majorSquareInches = oneMoaIn * 1.0,
                        subSquareInches = oneMoaIn * 0.5,
                        axisTickStepUnits = 1.0
                    )
                    d >= 35.0 -> GridSpec(
                        unit = TargetUnit.MOA,
                        targetDistanceYards = d,
                        unitInchesAtDistance = oneMoaIn,
                        majorStepUnits = 1.0,
                        subStepUnits = 0.5,
                        boldStepUnits = 2.0, // Matches ARC-2 MOA 2 MOA major hashes at 50 yd
                        majorSquareInches = oneMoaIn * 1.0,
                        subSquareInches = oneMoaIn * 0.5,
                        axisTickStepUnits = 1.0
                    )
                    else -> GridSpec(
                        unit = TargetUnit.MOA,
                        targetDistanceYards = d,
                        unitInchesAtDistance = oneMoaIn,
                        majorStepUnits = 2.0, // Keeps 25 yd grid crisp (0.5236" squares) with 1 MOA axis ticks
                        subStepUnits = 1.0,
                        boldStepUnits = 4.0,
                        majorSquareInches = oneMoaIn * 2.0,
                        subSquareInches = oneMoaIn * 1.0,
                        axisTickStepUnits = 1.0
                    )
                }
            }

            TargetUnit.MIL -> {
                val oneMilIn = INCHES_PER_MIL_AT_100YD * (d / 100.0)
                val sub = if (d < 35.0) 0.5 else 0.2
                GridSpec(
                    unit = TargetUnit.MIL,
                    targetDistanceYards = d,
                    unitInchesAtDistance = oneMilIn,
                    majorStepUnits = 1.0,
                    subStepUnits = sub,
                    boldStepUnits = 1.0,
                    majorSquareInches = oneMilIn * 1.0,
                    subSquareInches = oneMilIn * sub,
                    axisTickStepUnits = if (d < 35.0) 0.5 else 0.5
                )
            }
        }
    }

    /**
     * Given a 3-shot group center offset from POA in physical inches:
     * - [offsetXInches]: `+` = Right of POA, `-` = Left of POA
     * - [offsetYInches]: `+` = High (above POA), `-` = Low (below POA)
     * Computes exact turret correction in clicks and scope native angular units.
     */
    fun calculateTurretClicks(
        offsetXInches: Double,
        offsetYInches: Double,
        targetDistanceYards: Double,
        unit: TargetUnit,
        clickValue: Double
    ): TurretCorrection {
        val d = targetDistanceYards.coerceIn(5.0, 1000.0)
        val safeClick = clickValue.coerceIn(0.01, 2.0)
        val inchesPerUnit = if (unit == TargetUnit.MOA) {
            INCHES_PER_MOA_AT_100YD * (d / 100.0)
        } else {
            INCHES_PER_MIL_AT_100YD * (d / 100.0)
        }

        val angX = abs(offsetXInches) / inchesPerUnit
        val angY = abs(offsetYInches) / inchesPerUnit
        val clicksX = (angX / safeClick).roundToInt()
        val clicksY = (angY / safeClick).roundToInt()

        val snappedAngX = clicksX * safeClick
        val snappedAngY = clicksY * safeClick

        val dialVert = when {
            clicksY == 0 -> "CENTER"
            offsetYInches < 0.0 -> "UP"
            else -> "DOWN"
        }
        val dialHoriz = when {
            clicksX == 0 -> "CENTER"
            offsetXInches > 0.0 -> "LEFT"
            else -> "RIGHT"
        }

        val impactVertText = if (abs(offsetYInches) < 0.02) "On Elevation" else String.format(
            Locale.US, "%.2f\" %s", abs(offsetYInches), if (offsetYInches < 0.0) "Low" else "High"
        )
        val impactHorizText = if (abs(offsetXInches) < 0.02) "On Windage" else String.format(
            Locale.US, "%.2f\" %s", abs(offsetXInches), if (offsetXInches > 0.0) "Right" else "Left"
        )

        val dialParts = buildList {
            if (clicksY > 0) add(String.format(Locale.US, "Dial %s %d Clicks (%.2f %s)", dialVert, clicksY, snappedAngY, unit.label))
            if (clicksX > 0) add(String.format(Locale.US, "Dial %s %d Clicks (%.2f %s)", dialHoriz, clicksX, snappedAngX, unit.label))
        }
        val actionText = if (dialParts.isEmpty()) "Zeroed! No turret adjustment needed." else dialParts.joinToString(" & ")
        val summary = "Group is $impactVertText, $impactHorizText at ${d.roundToInt()} yd → $actionText"

        return TurretCorrection(
            offsetXInches = offsetXInches,
            offsetYInches = offsetYInches,
            angularX = snappedAngX,
            angularY = snappedAngY,
            clicksX = clicksX,
            clicksY = clicksY,
            dialHorizDirection = dialHoriz,
            dialVertDirection = dialVert,
            unit = unit,
            clickValue = safeClick,
            summary = summary
        )
    }

    /**
     * Calculates the ballistic Point-of-Impact (POI) vertical offset in inches when shooting
     * at [targetDistanceYards] to establish a [desiredZeroYards] zero using the active rifle profile.
     *
     * Example: 25 yd target with a 100 yd zero and 1.85" sight height -> bullet typically impacts
     * ~1.0–1.5" LOW at 25 yd, so the POI Witness Box is plotted below the POA bullseye.
     */
    fun calculateOffsetPOI(
        profile: RifleProfile,
        atmosphere: Atmosphere,
        targetDistanceYards: Double,
        desiredZeroYards: Double,
        unit: TargetUnit
    ): OffsetPoiResult {
        val d = targetDistanceYards.coerceIn(5.0, 1000.0)
        val z = desiredZeroYards.coerceIn(5.0, 1000.0)
        if (abs(d - z) < 0.5) {
            return OffsetPoiResult(
                targetDistanceYards = d,
                desiredZeroYards = z,
                poiOffsetInches = 0.0,
                poiOffsetAngular = 0.0,
                unit = unit,
                isOffsetZero = false
            )
        }

        val zeroedProfile = profile.copy(zeroRangeYards = z)
        val sol = BallisticEngine.solve(
            profile = zeroedProfile,
            atmosphere = atmosphere.copy(windSpeedMph = 0.0, windGustMph = 0.0, windProfile = null),
            rangeYards = d,
            inclinationDeg = 0.0,
            options = BallisticEngine.SolverOptions(
                includeSpinDrift = false,
                includeCoriolis = false,
                includeAeroJump = false
            )
        )
        // sol.dropInches is positive when bullet is ABOVE LOS, negative when BELOW LOS
        val poiIn = sol.dropInches
        val inchesPerUnit = if (unit == TargetUnit.MOA) {
            INCHES_PER_MOA_AT_100YD * (d / 100.0)
        } else {
            INCHES_PER_MIL_AT_100YD * (d / 100.0)
        }
        return OffsetPoiResult(
            targetDistanceYards = d,
            desiredZeroYards = z,
            poiOffsetInches = poiIn,
            poiOffsetAngular = poiIn / inchesPerUnit,
            unit = unit,
            isOffsetZero = true
        )
    }

    fun clicksPerMajorSquare(grid: GridSpec, clickValue: Double): Int =
        (grid.majorStepUnits / clickValue.coerceAtLeast(0.01)).roundToInt().coerceAtLeast(1)

    fun sanitizedFileName(opticName: String, distanceYards: Double, ext: String): String {
        val slug = opticName.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(32).ifBlank { "Optic" }
        return "ZeroTarget_${slug}_${distanceYards.roundToInt()}yd.$ext"
    }
}
