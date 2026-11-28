package com.gunnies.ballistics.engine

import com.gunnies.ballistics.data.ZeroTargetRenderer
import com.gunnies.ballistics.model.Atmosphere
import com.gunnies.ballistics.model.DragModel
import com.gunnies.ballistics.model.RifleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroTargetEngineTest {

    @Test
    fun calculateGridSpacing_matchesTrueMoaAndMilMathAt25_50_100Yd() {
        // MOA: 1.0472" at 100 yd, 0.5236" at 50 yd, 0.2618" at 25 yd (2 MOA major = 0.5236")
        val moa100 = ZeroTargetEngine.calculateGridSpacing(TargetUnit.MOA, 100.0)
        assertEquals(1.0472, moa100.unitInchesAtDistance, 0.0005)
        assertEquals(1.0, moa100.majorStepUnits, 0.001)
        assertEquals(0.5, moa100.subStepUnits, 0.001)

        val moa50 = ZeroTargetEngine.calculateGridSpacing(TargetUnit.MOA, 50.0)
        assertEquals(0.5236, moa50.unitInchesAtDistance, 0.0005)
        assertEquals(2.0, moa50.boldStepUnits, 0.001)

        val moa25 = ZeroTargetEngine.calculateGridSpacing(TargetUnit.MOA, 25.0)
        assertEquals(0.2618, moa25.unitInchesAtDistance, 0.0005)
        assertEquals(2.0, moa25.majorStepUnits, 0.001)
        assertEquals(0.5236, moa25.majorSquareInches, 0.001)

        // MIL: 3.600" at 100 yd, 1.800" at 50 yd, 0.900" at 25 yd
        val mil100 = ZeroTargetEngine.calculateGridSpacing(TargetUnit.MIL, 100.0)
        assertEquals(3.600, mil100.majorSquareInches, 0.001)
        assertEquals(0.2, mil100.subStepUnits, 0.001)

        val mil50 = ZeroTargetEngine.calculateGridSpacing(TargetUnit.MIL, 50.0)
        assertEquals(1.800, mil50.majorSquareInches, 0.001)

        val mil25 = ZeroTargetEngine.calculateGridSpacing(TargetUnit.MIL, 25.0)
        assertEquals(0.900, mil25.majorSquareInches, 0.001)
        assertEquals(0.5, mil25.subStepUnits, 0.001)
    }

    @Test
    fun calculateTurretClicks_computesExactMoaAndMilDialCorrections() {
        // Spec example: Group is 1.35" Low (-1.35), 0.80" Right (+0.80) at 50 yd, 1/4 MOA scope
        // 1.35 / 0.5236 = 2.578 MOA -> 10 clicks (2.50 MOA) UP
        // 0.80 / 0.5236 = 1.528 MOA -> 6 clicks (1.50 MOA) LEFT
        val moaCorr = ZeroTargetEngine.calculateTurretClicks(
            offsetXInches = 0.80,
            offsetYInches = -1.35,
            targetDistanceYards = 50.0,
            unit = TargetUnit.MOA,
            clickValue = 0.25
        )
        assertEquals("UP", moaCorr.dialVertDirection)
        assertEquals(10, moaCorr.clicksY)
        assertEquals(2.50, moaCorr.angularY, 0.001)
        assertEquals("LEFT", moaCorr.dialHorizDirection)
        assertEquals(6, moaCorr.clicksX)
        assertEquals(1.50, moaCorr.angularX, 0.001)

        // MIL check: 3.60" High (+3.60), 1.80" Left (-1.80) at 100 yd, 0.1 MIL scope -> DOWN 10 clicks, RIGHT 5 clicks
        val milCorr = ZeroTargetEngine.calculateTurretClicks(
            offsetXInches = -1.80,
            offsetYInches = 3.60,
            targetDistanceYards = 100.0,
            unit = TargetUnit.MIL,
            clickValue = 0.10
        )
        assertEquals("DOWN", milCorr.dialVertDirection)
        assertEquals(10, milCorr.clicksY)
        assertEquals("RIGHT", milCorr.dialHorizDirection)
        assertEquals(5, milCorr.clicksX)
    }

    @Test
    fun calculateOffsetPoi_andSvgExport_produceValidPhysicalVectorOutput() {
        val profile = RifleProfile(
            id = "zt-223",
            name = ".223 55gr",
            caliber = ".223 Rem",
            dragModel = DragModel.G1,
            ballisticCoefficient = 0.243,
            muzzleVelocityFps = 3100.0,
            sightHeightInches = 2.60,
            zeroRangeYards = 100.0,
            bulletWeightGrains = 55.0,
            bulletDiameterInches = 0.224
        )
        val sameZero = ZeroTargetEngine.calculateOffsetPOI(profile, Atmosphere(), 50.0, 50.0, TargetUnit.MOA)
        assertFalse(sameZero.isOffsetZero)
        assertEquals(0.0, sameZero.poiOffsetInches, 1e-6)

        val offset25For100 = ZeroTargetEngine.calculateOffsetPOI(profile, Atmosphere(), 25.0, 100.0, TargetUnit.MOA)
        assertTrue(offset25For100.isOffsetZero)
        // With 2.60" AR sight height zeroed at 100 yd, bullet impacts ~1.8" LOW at 25 yd
        assertTrue("Expected bullet to impact below POA at 25 yd for 100 yd zero (got ${offset25For100.poiOffsetInches})", offset25For100.poiOffsetInches < -1.0)

        val svg = ZeroTargetRenderer.renderSvg(
            ZeroTargetConfig(
                opticName = "Primary Arms SLx 4-14x44 FFP (MOA)",
                focalPlaneLabel = "FFP",
                unit = TargetUnit.MOA,
                clickValue = 0.25,
                targetDistanceYards = 50.0,
                desiredZeroYards = 100.0,
                paperSize = PaperSize.US_LETTER,
                offsetPoi = offset25For100
            )
        )
        assertTrue(svg.contains("""width="8.5in""""))
        assertTrue(svg.contains("""height="11in""""))
        assertTrue(svg.contains("VERIFY SCALE: Must measure exactly 1.00 inch / 25.4 mm"))
        assertTrue(svg.contains("Primary Arms SLx 4-14x44"))
    }
}
