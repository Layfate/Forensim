package com.forensim.app.feature.ar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import com.forensim.app.engine.math.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What an evidence file card in the AR scene says. */
data class HoloCardContent(
    val title: String,
    /** Small line under the title, e.g. "EVIDENCE FILE · BALLISTICS". */
    val kicker: String,
    val description: String,
    /** Short caption/value pairs shown side by side (category, size). */
    val facts: List<Pair<String, String>> = emptyList(),
    /** Caption over [bullets], e.g. "Identifying features". */
    val bulletsCaption: String = "Identifying features",
    val bullets: List<String> = emptyList(),
    /** Caption/value pairs shown one under another at the end (how to collect, package). */
    val notes: List<Pair<String, String>> = emptyList(),
)

/**
 * Draws [HoloCardContent] as the forensic HUD card (dark glass, cyan brackets) into a bitmap, to
 * be shown as a texture in the 3D scene. Width is fixed; the height fits the text.
 */
object HoloCardArt {
    private const val W = 900
    private const val PAD = 56f
    /** Bitmap pixels per layout unit (the tallest card, 2400 units, stays within a 4096 px texture). */
    private const val SCALE = 1.6f
    private val CYAN = android.graphics.Color.rgb(61, 227, 242)
    private val MUTED = android.graphics.Color.rgb(143, 179, 186)
    private val WHITE = android.graphics.Color.WHITE

    private fun paint(size: Float, color: Int, bold: Boolean = false, spacing: Float = 0f) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        letterSpacing = spacing
    }

    private fun layout(text: String, p: TextPaint, width: Int) =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.12f).setIncludePad(false).build()

    fun render(c: HoloCardContent): Bitmap {
        val inner = (W - 2 * PAD).toInt()
        val title = layout(c.title.uppercase(), paint(64f, CYAN, bold = true, spacing = 0.04f), inner - 90)
        val kicker = layout(c.kicker.uppercase(), paint(26f, MUTED, bold = true, spacing = 0.12f), inner)
        val captionPaint = paint(25f, CYAN, bold = true, spacing = 0.14f)
        val body = paint(33f, WHITE)
        val bullet = paint(29f, WHITE, bold = true, spacing = 0.02f)

        // Blocks top to bottom: each knows its height and how to draw itself at a y.
        val blocks = ArrayList<Pair<Float, (Canvas, Float) -> Unit>>()
        fun gap(h: Float) { blocks += h to { _, _ -> } }
        fun text(l: StaticLayout, x: Float = PAD) { blocks += l.height.toFloat() to { cv, y -> cv.save(); cv.translate(x, y); l.draw(cv); cv.restore() } }
        fun rule() { blocks += 18f to { cv, y -> dashed(cv, y + 9f) } }
        fun caption(s: String) { text(layout(s.uppercase(), captionPaint, inner)); gap(8f) }

        text(title); gap(10f); text(kicker); gap(24f)
        caption("Description"); text(layout(c.description, body, inner)); gap(6f); rule(); gap(14f)
        if (c.facts.isNotEmpty()) {
            val colW = inner / c.facts.size
            val cols = c.facts.map { (k, v) -> layout(k.uppercase(), captionPaint, colW - 20) to layout(v, body, colW - 20) }
            val h = cols.maxOf { it.first.height + 8 + it.second.height }.toFloat()
            blocks += h to { cv, y ->
                cols.forEachIndexed { i, (cap, value) ->
                    val x = PAD + i * colW
                    cv.save(); cv.translate(x, y); cap.draw(cv); cv.translate(0f, cap.height + 8f); value.draw(cv); cv.restore()
                }
            }
            gap(6f); rule(); gap(14f)
        }
        if (c.bullets.isNotEmpty()) {
            caption(c.bulletsCaption)
            c.bullets.forEach { b -> text(layout(b.uppercase(), bullet, inner)); gap(4f); rule(); gap(8f) }
            gap(6f)
        }
        c.notes.forEach { (k, v) -> caption(k); text(layout(v, body, inner)); gap(6f); rule(); gap(14f) }

        val height = (PAD + blocks.sumOf { it.first.toDouble() }.toFloat() + PAD - 14f).toInt().coerceIn(300, 2400)
        // Drawn at [SCALE]x so the text stays sharp when the card is seen up close or zoomed.
        val bmp = Bitmap.createBitmap((W * SCALE).toInt(), (height * SCALE).toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.scale(SCALE, SCALE)
        frame(cv, height.toFloat())
        icon(cv)
        var y = PAD
        for ((h, draw) in blocks) { if (y + h > height - PAD / 2) break; draw(cv, y); y += h }
        return bmp
    }

    private fun dashed(cv: Canvas, y: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = CYAN; alpha = 90; strokeWidth = 2f; pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
        }
        cv.drawLine(PAD, y, W - PAD, y, p)
    }

    /** Dark glass with a faint cyan outline and bright corner brackets. */
    private fun frame(cv: Canvas, h: Float) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(225, 10, 20, 25) }
        cv.drawRect(0f, 0f, W.toFloat(), h, fill)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN; alpha = 110; style = Paint.Style.STROKE; strokeWidth = 3f }
        cv.drawRect(RectF(1.5f, 1.5f, W - 1.5f, h - 1.5f), line)
        val br = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN; strokeWidth = 8f }
        val t = 60f
        for ((x, y, dx, dy) in listOf(listOf(0f, 0f, 1f, 1f), listOf(W.toFloat(), 0f, -1f, 1f), listOf(0f, h, 1f, -1f), listOf(W.toFloat(), h, -1f, -1f))) {
            cv.drawLine(x, y + 4 * dy, x + t * dx, y + 4 * dy, br)
            cv.drawLine(x + 4 * dx, y, x + 4 * dx, y + t * dy, br)
        }
    }

    /** A small target mark in the top-right corner. */
    private fun icon(cv: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CYAN; style = Paint.Style.STROKE; strokeWidth = 4f }
        val cx = W - PAD - 30f
        val cy = PAD + 32f
        cv.drawCircle(cx, cy, 26f, p)
        cv.drawCircle(cx, cy, 10f, p)
        cv.drawLine(cx - 40f, cy, cx - 14f, cy, p); cv.drawLine(cx + 14f, cy, cx + 40f, cy, p)
        cv.drawLine(cx, cy - 40f, cx, cy - 14f, p); cv.drawLine(cx, cy + 14f, cx, cy + 40f, p)
    }
}

/**
 * A card standing in the AR scene: [HoloCardArt]'s bitmap as a texture on a flat rectangle,
 * unlit (it glows like a hologram), revealed with a bright sweep from the top, with faint scan
 * lines. GL thread only, except [show], which can be called from anywhere.
 */
class HoloCard {
    private var program = 0
    private var uMvp = 0
    private var uTex = 0
    private var uOpacity = 0
    private var uReveal = 0
    private var vao = 0
    private var texture = 0
    private var aspect = 1f
    @Volatile private var pending: Bitmap? = null
    @Volatile private var clearRequested = false
    private var hasImage = false
    private var shownAt = 0L
    private val mvp = FloatArray(16)

    /** Height ÷ width of the current card (1 until one is shown). */
    val heightPerWidth: Float get() = aspect

    /** Whether a card is shown (or about to be, once the GL thread picks it up). */
    val visible: Boolean get() = pending != null || (hasImage && !clearRequested)

    /** Show [bitmap] (it is uploaded, then recycled), or hide the card with null. */
    fun show(bitmap: Bitmap?) {
        if (bitmap == null) { pending?.recycle(); pending = null; clearRequested = true; return }
        aspect = bitmap.height.toFloat() / bitmap.width
        pending = bitmap
        clearRequested = false
    }

    fun onGlCreated() {
        program = buildProgram(VS, FS)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uOpacity = GLES30.glGetUniformLocation(program, "uOpacity")
        uReveal = GLES30.glGetUniformLocation(program, "uReveal")
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        vao = ids[0]
        GLES30.glBindVertexArray(vao)
        GLES30.glGenBuffers(1, ids, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        // Unit square in x/y, centred; v = 0 at the top of the picture.
        val data = floatArrayOf(-0.5f, -0.5f, 0f, 1f, 0.5f, -0.5f, 1f, 1f, -0.5f, 0.5f, 0f, 0f, 0.5f, 0.5f, 1f, 0f)
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(data).position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
        GLES30.glGenTextures(1, ids, 0)
        texture = ids[0]
        // A new GL context lost the old texture: upload again if a card was showing.
        hasImage = false
    }

    /**
     * Draws the card with [model] mapping the unit square to the scene ([model]'s x and y columns
     * are the card's full width and height). [viewProj] = projection × view.
     */
    fun draw(viewProj: FloatArray, model: FloatArray) {
        if (clearRequested) { clearRequested = false; hasImage = false }
        pending?.let { bmp ->
            pending = null
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            bmp.recycle()
            hasImage = true
            shownAt = SystemClock.uptimeMillis()
        }
        if (!hasImage) return
        val t = (SystemClock.uptimeMillis() - shownAt) / 1000f
        val reveal = (t / 0.55f).coerceIn(0f, 1f)
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0)
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES30.glUniform1f(uOpacity, (t / 0.2f).coerceIn(0f, 1f) * 0.97f)
        // Eased: fast at first, slowing at the bottom.
        GLES30.glUniform1f(uReveal, 1f - (1f - reveal) * (1f - reveal))
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glUniform1i(uTex, 0)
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

    companion object {
        /**
         * A card model matrix: centred at [center], [width] along [right], height ([width] ×
         * [heightPerWidth]) along [up]. [right] and [up] must be unit length and perpendicular.
         */
        fun model(out: FloatArray, center: Vec3, right: Vec3, up: Vec3, width: Float, heightPerWidth: Float) {
            val h = width * heightPerWidth
            val n = Vec3(right.y * up.z - right.z * up.y, right.z * up.x - right.x * up.z, right.x * up.y - right.y * up.x)
            out[0] = right.x * width; out[1] = right.y * width; out[2] = right.z * width; out[3] = 0f
            out[4] = up.x * h; out[5] = up.y * h; out[6] = up.z * h; out[7] = 0f
            out[8] = n.x; out[9] = n.y; out[10] = n.z; out[11] = 0f
            out[12] = center.x; out[13] = center.y; out[14] = center.z; out[15] = 1f
        }

        private const val VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uMvp;
out vec2 vUv;
void main() { vUv = aUv; gl_Position = uMvp * vec4(aPos, 0.0, 1.0); }
"""

        private const val FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform float uOpacity;
uniform float uReveal;
out vec4 frag;
void main() {
    if (vUv.y > uReveal + 0.001) discard;
    vec4 c = texture(uTex, vUv);
    // Faint scan lines across the card, and a bright line at the edge being revealed.
    // The scan lines fade out where they would be finer than the pixels: that shows as wavy bands.
    float fine = clamp(1.0 - fwidth(vUv.y) * 300.0, 0.0, 1.0);
    float scan = 1.0 - fine * 0.05 * (1.0 - sin(vUv.y * 900.0));
    float edge = uReveal < 1.0 ? smoothstep(0.06, 0.0, uReveal - vUv.y) : 0.0;
    vec3 cyan = vec3(0.24, 0.89, 0.95);
    vec3 rgb = c.rgb * scan + cyan * edge * 0.8;
    frag = vec4(rgb, max(c.a, edge * 0.8) * uOpacity);
}
"""

        internal fun buildProgram(vs: String, fs: String): Int {
            fun compile(type: Int, src: String): Int {
                val s = GLES30.glCreateShader(type)
                GLES30.glShaderSource(s, src)
                GLES30.glCompileShader(s)
                val ok = IntArray(1)
                GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) Log.e("ForensimAR", "HoloCard shader: " + GLES30.glGetShaderInfoLog(s))
                return s
            }
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
            GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
            GLES30.glLinkProgram(p)
            return p
        }
    }
}
