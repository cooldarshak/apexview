package app.apexview

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.opengl.GLES20 as GL
import android.opengl.GLUtils
import app.apexview.scene.SceneEglDisplays
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** GLES2 compatibility baseline. Overlay only; pbuffer is test-only.
 * Lease registry prevents termination of a display still used by video. */
internal class OverlayGlSprites(surface: SurfaceTexture?, width: Int, height: Int) : AutoCloseable {
    private val lease = SceneEglDisplays.acquire()
    private val display = lease.display
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var vertexShader = 0
    private var fragmentShader = 0
    private var aPosition = -1
    private var aUv = -1
    private var viewport = -1
    // One bounded direct geometry buffer per worker. Six vertices per sprite;
    // adjacent equal textures can be drawn together without reordering alpha.
    private val vertices = ByteBuffer.allocateDirect(OVERLAY_MAX_PLACEMENTS * 6 * 4 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val textures = LinkedHashMap<OverlaySpriteAsset, Int>(128, .75f, true)
    private val textureId = IntArray(1)
    private var bytes = 0L
    private var closed = false
    var uploads = 0L
        private set
    var lastDrawCalls = 0
        private set
    init {
        try {
            require(width > 0 && height > 0)
            check(EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API))
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val attrs = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, if (surface == null) EGL14.EGL_PBUFFER_BIT else EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE)
            check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] > 0)
            val config = checkNotNull(configs[0])
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT)
            window = if (surface == null) EGL14.eglCreatePbufferSurface(display, config,
                intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE), 0)
            else EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(window != EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display, window, window, context))
            vertexShader = shader(GL.GL_VERTEX_SHADER, """
                attribute vec2 aPosition;
                attribute vec2 aUv;
                uniform vec2 uViewport;
                varying vec2 vUv;
                void main() {
                    gl_Position = vec4(aPosition.x / uViewport.x * 2.0 - 1.0,
                        1.0 - aPosition.y / uViewport.y * 2.0, 0.0, 1.0);
                    vUv = aUv;
                }
            """.trimIndent())
            fragmentShader = shader(GL.GL_FRAGMENT_SHADER, """
                precision mediump float;
                uniform sampler2D uTexture;
                varying vec2 vUv;
                void main() { gl_FragColor = texture2D(uTexture, vUv); }
            """.trimIndent())
            program = GL.glCreateProgram()
            GL.glAttachShader(program, vertexShader); GL.glAttachShader(program, fragmentShader)
            GL.glLinkProgram(program)
            val linked = IntArray(1)
            GL.glGetProgramiv(program, GL.GL_LINK_STATUS, linked, 0)
            check(linked[0] == GL.GL_TRUE) { GL.glGetProgramInfoLog(program) }
            aPosition = GL.glGetAttribLocation(program, "aPosition")
            aUv = GL.glGetAttribLocation(program, "aUv")
            viewport = GL.glGetUniformLocation(program, "uViewport")
            check(aPosition >= 0 && aUv >= 0 && viewport >= 0)
            GL.glUseProgram(program)
            GL.glUniform1i(GL.glGetUniformLocation(program, "uTexture"), 0)
            GL.glEnable(GL.GL_BLEND)
            GL.glBlendFunc(GL.GL_ONE, GL.GL_ONE_MINUS_SRC_ALPHA)
            GL.glClearColor(0f, 0f, 0f, 0f)
        } catch (error: Exception) {
            runCatching { close() }; throw error
        }
    }
    private fun shader(type: Int, source: String): Int {
        val id = GL.glCreateShader(type)
        GL.glShaderSource(id, source); GL.glCompileShader(id)
        val status = IntArray(1)
        GL.glGetShaderiv(id, GL.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GL.GL_TRUE) {
            val message = GL.glGetShaderInfoLog(id)
            GL.glDeleteShader(id); error(message)
        }
        return id
    }
    private fun texture(asset: OverlaySpriteAsset): Int {
        textures[asset]?.let { return it }
        GL.glGenTextures(1, textureId, 0)
        val id = textureId[0]
        check(id != 0)
        GL.glBindTexture(GL.GL_TEXTURE_2D, id)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GL.GL_TEXTURE_2D, 0, asset.bitmap(), 0)
        textures[asset] = id; bytes += asset.bytes; uploads++
        while (textures.size > 128 || (textures.size > 1 && bytes > OVERLAY_SPRITE_BYTE_BUDGET)) {
            val iter = textures.entries.iterator()
            val entry = iter.next()
            textureId[0] = entry.value
            GL.glDeleteTextures(1, textureId, 0)
            bytes -= entry.key.bytes; iter.remove()
        }
        return id
    }
    fun draw(frame: OverlaySpriteFrame, swap: Boolean = true) {
        check(!closed)
        GL.glViewport(0, 0, frame.width, frame.height)
        GL.glClear(GL.GL_COLOR_BUFFER_BIT)
        GL.glUseProgram(program)
        GL.glUniform2f(viewport, frame.width.toFloat(), frame.height.toFloat())
        GL.glActiveTexture(GL.GL_TEXTURE0)
        GL.glEnableVertexAttribArray(aPosition); GL.glEnableVertexAttribArray(aUv)
        check(frame.sprites.size <= OVERLAY_MAX_PLACEMENTS)
        lastDrawCalls = 0
        vertices.clear()
        for (sprite in frame.sprites) {
            val x = sprite.x; val y = sprite.y
            val angle = Math.toRadians(sprite.rotationDegrees.toDouble())
            val c = kotlin.math.cos(angle).toFloat(); val s = kotlin.math.sin(angle).toFloat()
            val w = sprite.asset.width * sprite.scaleX; val h = sprite.asset.height * sprite.scaleY
            val ux = w * c; val uy = w * s; val vx = -h * s; val vy = h * c
            vertices.put(x).put(y).put(0f).put(0f)
            vertices.put(x + ux).put(y + uy).put(1f).put(0f)
            vertices.put(x + vx).put(y + vy).put(0f).put(1f)
            vertices.put(x + vx).put(y + vy).put(0f).put(1f)
            vertices.put(x + ux).put(y + uy).put(1f).put(0f)
            vertices.put(x + ux + vx).put(y + uy + vy).put(1f).put(1f)
        }
        if (frame.sprites.isNotEmpty()) {
            vertices.position(0)
            GL.glVertexAttribPointer(aPosition, 2, GL.GL_FLOAT, false, 16, vertices)
            vertices.position(2)
            GL.glVertexAttribPointer(aUv, 2, GL.GL_FLOAT, false, 16, vertices)
            // Never regroup non-adjacent sprites: overlapping premultiplied
            // translucent markers must keep the original painter order.
            var first = 0
            while (first < frame.sprites.size) {
                val asset = frame.sprites[first].asset
                var end = first + 1
                while (end < frame.sprites.size && frame.sprites[end].asset === asset) end++
                GL.glBindTexture(GL.GL_TEXTURE_2D, texture(asset))
                GL.glDrawArrays(GL.GL_TRIANGLES, first * 6, (end - first) * 6)
                lastDrawCalls++
                first = end
            }
        }
        GL.glDisableVertexAttribArray(aPosition); GL.glDisableVertexAttribArray(aUv)
        check(GL.glGetError() == GL.GL_NO_ERROR) { "Overlay GLES draw failed" }
        if (swap) swap()
    }

    fun swap() {
        check(!closed)
        check(EGL14.eglSwapBuffers(display, window))
    }
    override fun close() {
        if (closed) return
        closed = true
        try {
            if (context != EGL14.EGL_NO_CONTEXT && window != EGL14.EGL_NO_SURFACE &&
                EGL14.eglMakeCurrent(display, window, window, context)) {
                textures.values.forEach { textureId[0] = it; GL.glDeleteTextures(1, textureId, 0) }
                textures.clear()
                if (program != 0) GL.glDeleteProgram(program)
                if (vertexShader != 0) GL.glDeleteShader(vertexShader)
                if (fragmentShader != 0) GL.glDeleteShader(fragmentShader)
            }
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        } finally { lease.close() }
    }
}
