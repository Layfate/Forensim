package com.forensim.app.feature.ar

import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The glowing frame round a recognised picture: corner brackets, a fine outline and, when it is
 * first found, brackets closing in and a scan line sweeping down. Drawn in one flat rectangle lying
 * exactly in the picture's plane, with the lines worked out per pixel: they stay straight, thin and
 * smooth at any distance and tilt, and don't float above the paper. GL thread only.
 */
internal class PictureFrame {
    private var program = 0
    private var uMvp = 0
    private var uQuad = 0
    private var uHalf = 0
    private var uArm = 0
    private var uSweep = 0
    private var uOpacity = 0
    private var vao = 0
    private val mvp = FloatArray(16)

    fun onGlCreated() {
        program = HoloCard.buildProgram(VS, FS)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uQuad = GLES30.glGetUniformLocation(program, "uQuad")
        uHalf = GLES30.glGetUniformLocation(program, "uHalf")
        uArm = GLES30.glGetUniformLocation(program, "uArm")
        uSweep = GLES30.glGetUniformLocation(program, "uSweep")
        uOpacity = GLES30.glGetUniformLocation(program, "uOpacity")
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        vao = ids[0]
        GLES30.glBindVertexArray(vao)
        GLES30.glGenBuffers(1, ids, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        val data = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(data).position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /**
     * Draws the frame for a [width] x [height] metre picture placed by [model]. [ageMs]: time since
     * it was found (runs the entrance); [opacity]: lower while the picture is out of view.
     */
    fun draw(viewProj: FloatArray, model: FloatArray, width: Float, height: Float, ageMs: Long, opacity: Float) {
        val enter = (ageMs / ENTER_MS).coerceIn(0f, 1f)
        val eased = 1f - (1f - enter) * (1f - enter) * (1f - enter)
        val out = GAP + START_GAP * (1f - eased)
        val hw = width / 2 + out
        val hh = height / 2 + out
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0)
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES30.glUniform2f(uQuad, hw + MARGIN, hh + MARGIN)
        GLES30.glUniform2f(uHalf, hw, hh)
        GLES30.glUniform1f(uArm, minOf(width, height) * 0.2f)
        // From the top edge to the bottom edge, then off (far outside the picture).
        val sweep = ((ageMs - SWEEP_DELAY_MS) / SWEEP_MS).coerceIn(0f, 1f)
        GLES30.glUniform1f(uSweep, if (sweep <= 0f || sweep >= 1f) 10f else hh - 2f * hh * sweep)
        GLES30.glUniform1f(uOpacity, eased * opacity)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private companion object {
        /** Space between the picture's edge and the frame, metres. */
        const val GAP = 0.001f
        /** Extra space the brackets close in from when the picture is found. */
        const val START_GAP = 0.012f
        /** Room round the frame for its glow. */
        const val MARGIN = 0.008f
        const val ENTER_MS = 380f
        const val SWEEP_DELAY_MS = 220L
        const val SWEEP_MS = 800f

        const val VS = """#version 300 es
layout(location = 0) in vec2 aPos;
uniform mat4 uMvp;
uniform vec2 uQuad;
out highp vec2 vPos;
void main() { vPos = aPos * uQuad; gl_Position = uMvp * vec4(vPos, 0.0, 1.0); }
"""

        // Positions are metres from the picture's centre.
        const val FS = """#version 300 es
precision highp float;
in highp vec2 vPos;
uniform vec2 uHalf;
uniform float uArm;
uniform float uSweep;
uniform float uOpacity;
out vec4 frag;
void main() {
    vec2 d = abs(vPos) - uHalf;
    // Distance to the frame's edge: negative inside, positive outside.
    float edge = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
    // One screen pixel, in metres here.
    float px = max(max(length(dFdx(vPos)), length(dFdy(vPos))), 1e-6);
    float dist = abs(edge);
    // How far along the edge from the nearest corner.
    float along = max(-d.x, -d.y);
    float arm = 1.0 - smoothstep(uArm - px, uArm + px, along);
    // Never thinner than a few pixels, so the frame stays visible from far away.
    float bold = max(0.00075, 1.6 * px);
    float bracket = (1.0 - smoothstep(bold - px, bold + px, dist)) * arm;
    float outline = (1.0 - smoothstep(0.0, 1.4 * px, dist)) * 0.45;
    // Fades out along the arm and before the rectangle's edge, so it never ends in a hard line.
    float glow = exp(-dist / 0.0022) * 0.30 * (1.0 - smoothstep(0.0, uArm, along)) * (1.0 - smoothstep(0.003, 0.0075, dist));
    float inside = 1.0 - smoothstep(-px, px, edge);
    // The scan line with a fading trail above it.
    float behind = vPos.y - uSweep;
    float line = (1.0 - smoothstep(bold * 0.6, bold * 0.6 + px, abs(behind))) * inside;
    float trail = behind > 0.0 ? exp(-behind / 0.012) * 0.28 * inside : 0.0;
    float a = max(max(bracket, outline), max(max(glow, line), trail));
    vec3 cyan = vec3(0.24, 0.89, 0.95);
    frag = vec4(mix(cyan, vec3(0.85, 1.0, 1.0), max(bracket, line) * 0.35), a * uOpacity);
}
"""
    }
}
