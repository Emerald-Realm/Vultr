package voice.core.ui.badge

import android.content.res.AssetManager
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the Blender badges with OpenGL. All badges share one thread and one context, so the
 * models stay in graphics memory while the listener goes from badge to badge.
 */
internal object BadgeRenderer {
  data class Pose(
    val yaw: Float,
    val pitch: Float,
    val color: Float,
    val opacity: Float,
    val size: Float = 1f,
    val glint: Float = 1f,
  )

  class Window(val texture: SurfaceTexture) {
    var surface: EGLSurface? = null
  }

  private class Model(
    val vertices: Int,
    val indices: Int,
    val count: Int,
  )

  private class Gl(
    val display: EGLDisplay,
    val config: EGLConfig,
    val context: EGLContext,
  ) {
    var program = 0
    val models = mutableMapOf<Int, Model>()
  }

  val handler: Handler by lazy { Handler(HandlerThread("Raven badges").apply { start() }.looper) }
  private var gl: Gl? = null

  /** Call on [handler]. False when this phone cannot draw the badge. */
  fun draw(
    window: Window,
    assets: AssetManager,
    badge: Int,
    width: Int,
    height: Int,
    pose: Pose,
  ): Boolean {
    val gl = gl ?: open()?.also { gl = it } ?: return false
    val surface = window.surface ?: EGL14.eglCreateWindowSurface(gl.display, gl.config, window.texture, intArrayOf(EGL14.EGL_NONE), 0)
      .takeIf { it != null && it != EGL14.EGL_NO_SURFACE }
      ?.also { window.surface = it }
      ?: return false
    if (!EGL14.eglMakeCurrent(gl.display, surface, surface, gl.context)) return lost(window)
    if (gl.program == 0) gl.program = program() ?: return false
    val model = gl.models.getOrPut(badge) { load(assets, badge) }
    paint(gl.program, model, badge % 3, width, height, pose)
    return EGL14.eglSwapBuffers(gl.display, surface) || lost(window)
  }

  fun close(window: Window) {
    handler.post {
      release(window)
      window.texture.release()
    }
  }

  private fun release(window: Window) {
    val gl = gl ?: return
    EGL14.eglMakeCurrent(gl.display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
    window.surface?.let { EGL14.eglDestroySurface(gl.display, it) }
    window.surface = null
  }

  /** The system can take the graphics context away. The next frame starts again. */
  private fun lost(window: Window): Boolean {
    val error = EGL14.eglGetError()
    release(window)
    if (error == EGL14.EGL_CONTEXT_LOST) {
      gl?.let { EGL14.eglDestroyContext(it.display, it.context) }
      gl = null
    }
    return true
  }

  private fun open(): Gl? {
    val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    val version = IntArray(2)
    if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) return null
    val config = config(display, samples = 4) ?: config(display, samples = 0) ?: return null
    val context = EGL14.eglCreateContext(
      display,
      config,
      EGL14.EGL_NO_CONTEXT,
      intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
      0,
    )
    if (context == null || context == EGL14.EGL_NO_CONTEXT) return null
    return Gl(display, config, context)
  }

  private fun config(
    display: EGLDisplay,
    samples: Int,
  ): EGLConfig? {
    val found = arrayOfNulls<EGLConfig>(1)
    val count = IntArray(1)
    val wanted = intArrayOf(
      EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
      EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
      EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
      EGL14.EGL_DEPTH_SIZE, 16,
      EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples,
      EGL14.EGL_NONE,
    )
    EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0)
    return found[0].takeIf { count[0] > 0 }
  }

  private fun load(
    assets: AssetManager,
    badge: Int,
  ): Model {
    val bytes = assets.open("badges3d/badge_$badge.badge").use { it.readBytes() }
    val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    check(header.getInt(0) == MAGIC) { "Not a badge file" }
    val vertexBytes = header.getInt(4) * VERTEX_BYTES
    val count = header.getInt(8)
    val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
    val ids = IntArray(2)
    GLES20.glGenBuffers(2, ids, 0)
    buffer.position(HEADER_BYTES)
    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
    GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertexBytes, buffer, GLES20.GL_STATIC_DRAW)
    buffer.position(HEADER_BYTES + vertexBytes)
    GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
    GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, count * 2, buffer, GLES20.GL_STATIC_DRAW)
    return Model(ids[0], ids[1], count)
  }

  private fun paint(
    program: Int,
    model: Model,
    family: Int,
    width: Int,
    height: Int,
    pose: Pose,
  ) {
    GLES20.glViewport(0, 0, width, height)
    GLES20.glClearColor(0f, 0f, 0f, 0f)
    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
    GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    GLES20.glUseProgram(program)
    fun uniform(name: String) = GLES20.glGetUniformLocation(program, name)
    GLES20.glUniform4f(uniform("turn"), cos(pose.yaw), sin(pose.yaw), cos(TILT + pose.pitch), sin(TILT + pose.pitch))
    // The badge is a little higher than wide, so the smaller side of the view sets its size.
    val fit = minOf(width / 0.9f, height.toFloat())
    GLES20.glUniform2f(uniform("zoom"), SIZE * pose.size * fit / width, SIZE * pose.size * fit / height)
    GLES20.glUniform3fv(uniform("palette"), 5, PALETTES[family], 0)
    GLES20.glUniform3f(uniform("look"), pose.color, pose.opacity, pose.glint)

    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, model.vertices)
    GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, model.indices)
    fun attribute(
      name: String,
      size: Int,
      type: Int,
      normalized: Boolean,
      offset: Int,
    ) {
      val index = GLES20.glGetAttribLocation(program, name)
      GLES20.glEnableVertexAttribArray(index)
      GLES20.glVertexAttribPointer(index, size, type, normalized, VERTEX_BYTES, offset)
    }
    attribute("position", 3, GLES20.GL_SHORT, false, 0)
    attribute("part", 1, GLES20.GL_UNSIGNED_BYTE, false, 6)
    attribute("normal", 3, GLES20.GL_BYTE, true, 7)
    GLES20.glDrawElements(GLES20.GL_TRIANGLES, model.count, GLES20.GL_UNSIGNED_SHORT, 0)
  }

  private fun program(): Int? {
    fun shader(
      type: Int,
      source: String,
    ) = GLES20.glCreateShader(type).also {
      GLES20.glShaderSource(it, source)
      GLES20.glCompileShader(it)
    }
    val program = GLES20.glCreateProgram()
    GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
    GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT))
    GLES20.glLinkProgram(program)
    val linked = IntArray(1)
    GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
    return program.takeIf { linked[0] == GLES20.GL_TRUE }
  }

  private const val MAGIC = 0x47444252
  private const val HEADER_BYTES = 12
  private const val VERTEX_BYTES = 12

  /** At rest the badge leans back a little, so light lies across its face. */
  private const val TILT = -0.2f
  private const val SIZE = 0.86f

  // Rim, step, panel, symbol and side, as in scripts/badges/build.py.
  private val PALETTES = listOf(
    palette(0xFF97D5, 0xFDBDE4, 0xFCD0EC, 0xF58FCB, 0xE73BA5),
    palette(0x95DCFF, 0xC4F0FF, 0xD3F5FF, 0x2BB5FF, 0x0085FF),
    palette(0xFFE76B, 0xFFC800, 0xFFD233, 0xFF9A08, 0xF07800),
  )

  private fun palette(vararg colors: Int) =
    colors.flatMap { listOf(it shr 16 and 255, it shr 8 and 255, it and 255) }.map { it / 255f }.toFloatArray()

  private const val VERTEX = """
    attribute vec3 position;
    attribute float part;
    attribute vec3 normal;
    uniform vec4 turn;
    uniform vec2 zoom;
    uniform vec3 palette[5];
    varying vec3 color;
    varying vec3 facing;
    varying vec3 place;
    vec3 rotate(vec3 p) {
      p = vec3(p.x * turn.x + p.z * turn.y, p.y, p.z * turn.x - p.x * turn.y);
      return vec3(p.x, p.y * turn.z - p.z * turn.w, p.z * turn.z + p.y * turn.w);
    }
    void main() {
      place = rotate(position / 24000.0);
      facing = rotate(normal);
      color = palette[int(part + 0.5)];
      float depth = 7.0 - place.z;
      gl_Position = vec4(place.xy * zoom * 7.0, (depth - 7.0) * 0.4 * depth, depth);
    }
  """

  // The stripes of light are those of the flat art. Here they are reflections, so they slide as the badge turns.
  private const val FRAGMENT = """
    precision mediump float;
    varying vec3 color;
    varying vec3 facing;
    varying vec3 place;
    uniform vec3 look;
    void main() {
      vec3 n = normalize(facing);
      vec3 v = normalize(vec3(0.0, 0.0, 3.2) - place);
      vec3 r = reflect(-v, n);
      float light = smoothstep(-0.5, 1.0, dot(n, normalize(vec3(-0.35, 0.6, 0.75))));
      vec3 c = color * mix(0.78, 1.03, light);
      float s = r.x * 0.75 - r.y * 0.65;
      // One pair of stripes lies on the face at rest. The other pair arrives as the badge turns.
      float stripe = smoothstep(-0.37, -0.35, s) * (1.0 - smoothstep(-0.24, -0.22, s));
      stripe += smoothstep(-0.18, -0.16, s) * (1.0 - smoothstep(-0.12, -0.10, s));
      stripe += smoothstep(0.16, 0.18, s) * (1.0 - smoothstep(0.34, 0.36, s));
      stripe += smoothstep(0.42, 0.44, s) * (1.0 - smoothstep(0.49, 0.51, s));
      c = mix(c, vec3(1.0), stripe * 0.26 * smoothstep(-0.1, 0.4, r.z));
      // A wide soft lamp and a small sharp one make the surface look like polished enamel.
      vec3 lamp = normalize(vec3(-0.4, 0.75, 0.6));
      float gloss = max(dot(r, lamp), 0.0);
      c += vec3(pow(gloss, 14.0) * 0.16 + smoothstep(0.955, 0.985, gloss) * 0.5);
      c += vec3(pow(max(dot(r, normalize(vec3(0.7, -0.5, 0.5))), 0.0), 40.0) * 0.22);
      c = mix(c, vec3(1.0), pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.38);
      float band = abs(place.x + place.y * 0.45 - mix(-1.8, 1.8, look.z));
      c = mix(c, vec3(1.0), (1.0 - smoothstep(0.05, 0.3, band)) * 0.55 * step(look.z, 0.999));
      c = mix(vec3(dot(c, vec3(0.299, 0.587, 0.114))), c, look.x);
      gl_FragColor = vec4(min(c, 1.0) * look.y, look.y);
    }
  """
}
