package com.forensim.app.feature.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

class ScanTargetsTest {
    /** Unit tests run in the app module folder. */
    private fun asset(path: String) = File("src/main/assets/$path")

    @Test
    fun everyTargetHasItsPictureAndAFullCard() {
        assertEquals(ScanTargets.all.size, ScanTargets.all.map { it.key }.toSet().size)
        for (t in ScanTargets.all) {
            val file = asset(t.asset)
            assertTrue("${t.asset} missing", file.exists())
            val img = ImageIO.read(file)
            // Big enough for ORB to find plenty of features at the 480 px working size.
            assertTrue("${t.key} too small", maxOf(img.width, img.height) >= 480)
            with(t.content) {
                assertTrue(title.isNotBlank() && description.isNotBlank())
                assertTrue("${t.key} needs features to show", bullets.size >= 2)
            }
        }
    }
}
