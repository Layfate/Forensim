package com.forensim.app.engine

import com.forensim.app.engine.math.Aabb
import com.forensim.app.engine.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.sqrt

class PhotoFramingTest {
    // A 10 cm item on the floor 1.5 m in front of the camera (the camera looks toward -z at yaw 0).
    private val item = Aabb.onSurface(0f, 0f, -1.5f, 0.1f, 0.03f, 0.1f)
    private val marker = Aabb.onSurface(0.14f, 0f, -1.5f, 0.07f, 0.1f, 0.05f)
    private val eye = Vec3(0f, 1.6f, 0f)
    private val pitchAtItem = atan2(item.center.y - eye.y, 1.5f)

    private fun subject(kind: ShotKind) = PhotoSubject("e1", kind, "Item 1 · Knife", item,
        if (kind == ShotKind.SCALE) PhotoScale.bounds(item) else marker, 1)

    private fun frame(kind: ShotKind, zoom: Float, yaw: Float = 0f, pitch: Float = pitchAtItem) =
        PhotoFraming.evaluate(eye, yaw, pitch, 90f / zoom, 16f / 9f, subject(kind))

    @Test fun lookingAwayIsNotInView() {
        val f = frame(ShotKind.OVERALL, 1f, yaw = Math.PI.toFloat())
        assertEquals(listOf(FramingIssue.NOT_IN_VIEW), f.issues)
        assertFalse(f.usable)
    }

    @Test fun zoomingInMakesTheOverallShotGood() {
        val wide = frame(ShotKind.OVERALL, 1f)
        assertTrue(wide.usable)
        assertTrue(FramingIssue.TOO_FAR in wide.issues)
        assertTrue(frame(ShotKind.OVERALL, 3f).good)
    }

    @Test fun tooMuchZoomCutsTheItemOff() {
        // A 60 cm item (e.g. a crowbar) doesn't fit the frame at 8x from 1.5 m.
        val wide = Aabb.onSurface(0f, 0f, -1.5f, 0.6f, 0.03f, 0.1f)
        val s = PhotoSubject("e2", ShotKind.OVERALL, "Item 2", wide, null, null)
        val f = PhotoFraming.evaluate(eye, 0f, pitchAtItem, 90f / 8f, 16f / 9f, s)
        assertTrue(FramingIssue.CUT_OFF in f.issues)
        assertFalse(f.usable)
        assertTrue(PhotoFraming.evaluate(eye, 0f, pitchAtItem, 90f, 16f / 9f, s).usable)
    }

    @Test fun closeUpNeedsZoomAndTheScale() {
        assertFalse(frame(ShotKind.SCALE, 1f).usable) // too small for a close-up
        val zoomed = (2..16).map { frame(ShotKind.SCALE, it / 2f) }.firstOrNull { it.usable }
        assertTrue(zoomed != null)
    }

    @Test fun offCentreIsAdviceNotABlock() {
        val f = frame(ShotKind.OVERALL, 3f, yaw = 0.12f)
        if (FramingIssue.OFF_CENTRE in f.issues) assertTrue(f.usable || f.issues.any { it.blocking && it != FramingIssue.OFF_CENTRE })
    }

    @Test fun scaleSitsBesideTheItemNotUnderIt() {
        val s = PhotoScale.bounds(item)
        assertTrue(s.min.x < item.min.x && s.max.z > item.max.z)
        assertTrue(PhotoScale.parts(item).count { it.dark } > 20)
    }

    @Test fun anUnusableShotIsNotRecorded() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val template = json.decodeFromString(com.forensim.app.engine.scene.ScenarioTemplate.serializer(),
            javaClass.getResource("/templates/tutorial_residence.json")!!.readText())
        val manifest = listOf(com.forensim.app.core.model.ManifestItem("ev_1", "cartridge_case"))
        val game = SimulationGame(com.forensim.app.engine.scene.SceneGenerator.generate(template, manifest, 1001), SimMode.PRACTICE, "T")
        val ev = game.layout.evidence.first()
        // Walk up to it and aim.
        repeat(400) {
            val dx = ev.bounds.center.x - game.player.x; val dz = ev.bounds.center.z - game.player.z
            if (sqrt(dx * dx + dz * dz) < 1.1f) return@repeat
            game.input.addLook(atan2(dx, -dz) - game.player.yaw, -game.player.pitch)
            game.input.moveY = 1f; game.step(0.05f); game.input.moveY = 0f
        }
        val d = ev.bounds.center - game.player.eye
        game.input.addLook(atan2(d.x, -d.z) - game.player.yaw, atan2(d.y, sqrt(d.x * d.x + d.z * d.z)) - game.player.pitch)
        game.step(0.016f)
        game.post(GameAction.SelectTool(com.forensim.app.engine.interaction.Tool.CAMERA)); game.post(GameAction.Interact); game.step(0.016f)
        assertTrue(game.photoActive)
        // Turn away and shoot: doesn't count, the viewfinder stays open.
        game.input.addLook(Math.PI.toFloat(), 0f); game.step(0.016f)
        game.post(GameAction.TakePhoto(null)); game.step(0.016f)
        assertTrue(game.photoActive)
        assertFalse(game.hud.value.lastShot!!.recorded)
        assertTrue(game.eventLog().none { it.action == "photograph" })
        // Closing the camera leaves the item unphotographed.
        game.post(GameAction.CancelPhoto); game.step(0.016f)
        assertFalse(game.photoActive)
        assertFalse(game.recordsSnapshot().first().photographed)
    }
}
