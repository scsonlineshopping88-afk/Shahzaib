package com.example.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor

/**
 * Real-time OpenGL ES 2.0 SurfaceProcessor for CameraX [CameraEffect].
 * Applies smooth digital crop + subtle luminance edge-sharpening when [extraZoom] > 1.0f
 * simultaneously to both Preview and VideoCapture streams.
 */
class GlZoomSurfaceProcessor : SurfaceProcessor {

    @Volatile
    var extraZoom: Float = 1.0f

    @Volatile
    var sharpenEnabled: Boolean = true

    private val glThread = HandlerThread("CameraProGLThread").apply { start() }
    private val glHandler = Handler(glThread.looper)
    val glExecutor: Executor = Executor { command ->
        if (!released) {
            glHandler.post(command)
        }
    }

    @Volatile
    private var released = false

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var tempPbufferSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId: Int = 0
    private var externalTexId: Int = 0
    private var aPositionLoc: Int = -1
    private var aTexCoordLoc: Int = -1
    private var uTexMatrixLoc: Int = -1
    private var uExtraZoomLoc: Int = -1
    private var uTexelSizeLoc: Int = -1
    private var uSharpenLoc: Int = -1

    private var inputSurfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var inputSize: Size = Size(1920, 1080)

    private val outputSurfaces = mutableMapOf<SurfaceOutput, OutputTarget>()

    private val textureMatrix = FloatArray(16)
    private val updatedMatrix = FloatArray(16)

    private data class OutputTarget(
        val surface: Surface,
        val eglSurface: EGLSurface,
        val size: Size,
    )

    private val quadVertices: FloatBuffer = ByteBuffer
        .allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            // x, y, u, v
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 0f,
                    1f, -1f, 1f, 0f,
                    -1f, 1f, 0f, 1f,
                    1f, 1f, 1f, 1f,
                )
            )
            position(0)
        }

    init {
        glHandler.post { initEglAndProgram() }
    }

    override fun onInputSurface(request: SurfaceRequest) {
        if (released) {
            request.willNotProvideSurface()
            return
        }
        glExecutor.execute {
            if (released) {
                request.willNotProvideSurface()
                return@execute
            }
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                initEglAndProgram()
            }
            inputSize = request.resolution
            inputSurface?.release()
            inputSurfaceTexture?.release()

            val st = SurfaceTexture(externalTexId).apply {
                setDefaultBufferSize(request.resolution.width, request.resolution.height)
                setOnFrameAvailableListener({ renderLatestFrame() }, glHandler)
            }
            val surface = Surface(st)
            inputSurfaceTexture = st
            inputSurface = surface

            request.provideSurface(surface, glExecutor) {
                surface.release()
                st.release()
                if (inputSurface === surface) inputSurface = null
                if (inputSurfaceTexture === st) inputSurfaceTexture = null
            }
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        if (released) {
            surfaceOutput.close()
            return
        }
        glExecutor.execute {
            if (released || eglDisplay == EGL14.EGL_NO_DISPLAY) {
                surfaceOutput.close()
                return@execute
            }
            val surface = surfaceOutput.getSurface(glExecutor) {
                glExecutor.execute {
                    outputSurfaces.remove(surfaceOutput)?.let { target ->
                        if (target.eglSurface != EGL14.EGL_NO_SURFACE) {
                            EGL14.eglDestroySurface(eglDisplay, target.eglSurface)
                        }
                    }
                    surfaceOutput.close()
                }
            }
            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            val eglSurface = EGL14.eglCreateWindowSurface(
                eglDisplay,
                eglConfig,
                surface,
                surfaceAttribs,
                0,
            )
            if (eglSurface != null && eglSurface != EGL14.EGL_NO_SURFACE) {
                outputSurfaces[surfaceOutput] = OutputTarget(
                    surface = surface,
                    eglSurface = eglSurface,
                    size = surfaceOutput.size,
                )
            } else {
                surfaceOutput.close()
            }
        }
    }

    private fun renderLatestFrame() {
        val st = inputSurfaceTexture ?: return
        if (released || eglDisplay == EGL14.EGL_NO_DISPLAY) return

        runCatching {
            EGL14.eglMakeCurrent(eglDisplay, tempPbufferSurface, tempPbufferSurface, eglContext)
            st.updateTexImage()
            st.getTransformMatrix(textureMatrix)
        }.onFailure { return }

        val timestampNs = st.timestamp
        val zoom = extraZoom.coerceAtLeast(1.0f)
        val sharpAmount = if (sharpenEnabled && zoom > 1.25f) {
            ((zoom - 1.0f) * 0.06f).coerceAtMost(0.45f)
        } else {
            0f
        }

        val entries = outputSurfaces.entries.toList()
        for ((surfaceOutput, target) in entries) {
            if (!target.surface.isValid) continue
            if (!EGL14.eglMakeCurrent(eglDisplay, target.eglSurface, target.eglSurface, eglContext)) {
                continue
            }

            surfaceOutput.updateTransformMatrix(updatedMatrix, textureMatrix)
            GLES20.glViewport(0, 0, target.size.width, target.size.height)
            GLES20.glUseProgram(programId)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, externalTexId)

            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, updatedMatrix, 0)
            GLES20.glUniform1f(uExtraZoomLoc, zoom)
            GLES20.glUniform2f(
                uTexelSizeLoc,
                1f / inputSize.width.coerceAtLeast(1),
                1f / inputSize.height.coerceAtLeast(1),
            )
            GLES20.glUniform1f(uSharpenLoc, sharpAmount)

            quadVertices.position(0)
            GLES20.glEnableVertexAttribArray(aPositionLoc)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)

            quadVertices.position(2)
            GLES20.glEnableVertexAttribArray(aTexCoordLoc)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            EGLExt.eglPresentationTimeANDROID(eglDisplay, target.eglSurface, timestampNs)
            EGL14.eglSwapBuffers(eglDisplay, target.eglSurface)
        }
    }

    private fun initEglAndProgram() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) return

        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        eglConfig = configs[0]

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE,
        )
        eglContext = EGL14.eglCreateContext(
            eglDisplay,
            eglConfig,
            EGL14.EGL_NO_CONTEXT,
            contextAttribs,
            0,
        )

        val pbufferAttribs = intArrayOf(
            EGL14.EGL_WIDTH, 1,
            EGL14.EGL_HEIGHT, 1,
            EGL14.EGL_NONE,
        )
        tempPbufferSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, pbufferAttribs, 0)
        EGL14.eglMakeCurrent(eglDisplay, tempPbufferSurface, tempPbufferSurface, eglContext)

        programId = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uTexMatrixLoc = GLES20.glGetUniformLocation(programId, "uTexMatrix")
        uExtraZoomLoc = GLES20.glGetUniformLocation(programId, "uExtraZoom")
        uTexelSizeLoc = GLES20.glGetUniformLocation(programId, "uTexelSize")
        uSharpenLoc = GLES20.glGetUniformLocation(programId, "uSharpen")

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        externalTexId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, externalTexId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE,
        )
    }

    fun release() {
        if (released) return
        released = true
        glHandler.post {
            outputSurfaces.values.forEach { target ->
                if (target.eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, target.eglSurface)
                }
            }
            outputSurfaces.clear()
            inputSurface?.release()
            inputSurfaceTexture?.release()

            if (externalTexId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(externalTexId), 0)
                externalTexId = 0
            }
            if (programId != 0) {
                GLES20.glDeleteProgram(programId)
                programId = 0
            }
            if (tempPbufferSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, tempPbufferSurface)
                tempPbufferSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglTerminate(eglDisplay)
                eglDisplay = EGL14.EGL_NO_DISPLAY
            }
            glThread.quitSafely()
        }
    }

    private fun createProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        return GLES20.glCreateProgram().also { program ->
            GLES20.glAttachShader(program, vShader)
            GLES20.glAttachShader(program, fShader)
            GLES20.glLinkProgram(program)
            GLES20.glDeleteShader(vShader)
            GLES20.glDeleteShader(fShader)
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        return GLES20.glCreateShader(type).also { shader ->
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
        }
    }

    fun buildEffect(
        targets: Int = CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,
        onError: Consumer<Throwable>,
    ): CameraEffect {
        return ZoomCameraEffect(targets, glExecutor, this, onError)
    }

    private class ZoomCameraEffect(
        targets: Int,
        executor: Executor,
        processor: SurfaceProcessor,
        onError: Consumer<Throwable>,
    ) : CameraEffect(targets, executor, processor, onError)

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vec2 baseCoord = (uTexMatrix * aTexCoord).xy;
                vTexCoord = baseCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            uniform float uExtraZoom;
            uniform vec2 uTexelSize;
            uniform float uSharpen;
            varying vec2 vTexCoord;

            void main() {
                vec2 centered = (vTexCoord - vec2(0.5)) / max(uExtraZoom, 1.0) + vec2(0.5);
                vec4 centerCol = texture2D(uTexture, centered);
                if (uSharpen <= 0.001) {
                    gl_FragColor = centerCol;
                    return;
                }
                vec2 stepUv = uTexelSize / max(uExtraZoom, 1.0);
                vec3 n = texture2D(uTexture, centered + vec2(0.0, stepUv.y)).rgb;
                vec3 s = texture2D(uTexture, centered - vec2(0.0, stepUv.y)).rgb;
                vec3 e = texture2D(uTexture, centered + vec2(stepUv.x, 0.0)).rgb;
                vec3 w = texture2D(uTexture, centered - vec2(stepUv.x, 0.0)).rgb;
                vec3 blur = (n + s + e + w) * 0.25;
                vec3 diff = centerCol.rgb - blur;
                float lumaDiff = dot(diff, vec3(0.299, 0.587, 0.114));
                vec3 sharpened = clamp(centerCol.rgb + vec3(lumaDiff * uSharpen), 0.0, 1.0);
                gl_FragColor = vec4(sharpened, centerCol.a);
            }
        """
    }
}
