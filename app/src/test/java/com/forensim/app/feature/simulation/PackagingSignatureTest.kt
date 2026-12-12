package com.forensim.app.feature.simulation

import com.forensim.app.engine.interaction.Tool
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackagingSignatureTest {
    private val tape = BenchRect(100, 200, 500, 230) // 400 x 30 px

    private fun line(vararg uv: Float) = uv.toList().chunked(2).map { floatArrayOf(it[0], it[1]) }

    @Test fun nothingSignedYet() {
        assertNotNull(signatureProblem(emptyList(), tape, Tool.PAPER_BAG))
        assertNotNull(signatureProblem(listOf(line(0.1f, 0.5f, 0.6f, 0.5f)), null, Tool.PAPER_BAG))
    }

    @Test fun tooSmall() {
        assertTrue(signatureProblem(listOf(line(0.4f, 0.4f, 0.45f, 1.6f)), tape, Tool.PAPER_BAG)!!.contains("bigger"))
    }

    @Test fun mustTouchTheSeal() {
        assertTrue(signatureProblem(listOf(line(0.1f, -1f, 0.8f, -1.2f)), tape, Tool.PAPER_BAG)!!.contains("touch the tape"))
    }

    @Test fun mustRunOffTheSealOntoThePackage() {
        val onlyOnTape = listOf(line(0.1f, 0.3f, 0.8f, 0.7f))
        assertTrue(signatureProblem(onlyOnTape, tape, Tool.PAPER_BAG)!!.contains("onto the bag"))
        assertTrue(signatureProblem(onlyOnTape, tape, Tool.EVIDENCE_BOX)!!.contains("onto the box"))
        assertTrue(signatureProblem(onlyOnTape, tape, Tool.PLASTIC_BAG)!!.contains("seal strip"))
    }

    @Test fun initialsAcrossTheSealAreAccepted() {
        // A zig-zag from above the tape, through it, to below it.
        val initials = listOf(line(0.2f, -0.8f, 0.3f, 1.8f, 0.4f, -0.6f), line(0.5f, 0.5f, 0.75f, 0.4f, 0.8f, 1.6f))
        assertNull(signatureProblem(initials, tape, Tool.PAPER_BAG))
    }
}
