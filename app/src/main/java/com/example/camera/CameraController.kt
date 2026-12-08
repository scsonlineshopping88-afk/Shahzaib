package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalSessionConfig
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.ExperimentalHighSpeedVideo
import androidx.camera.video.HighSpeedVideoSessionConfig
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

class CameraController(
    private val context: Context,
    private val mediaStoreRepository: MediaStoreRepository,
    private val scope: CoroutineScope,
) {
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val glZoomProcessor = GlZoomSurfaceProcessor()

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    private var previewView: PreviewView? = null
    private var lifecycleOwner: LifecycleOwner? = null

    private var glEffectAllowed = true
    private var usingHardwareExtension = false

    private val latestStillCaptureResult = AtomicReference<TotalCaptureResult?>(null)
    private val latestPreviewCaptureResult = AtomicReference<TotalCaptureResult?>(null)
    private var lastTelemetryUpdateMs = 0L

    private val _capabilities = MutableStateFlow(CameraHardwareCapabilities())
    val capabilities: StateFlow<CameraHardwareCapabilities> = _capabilities.asStateFlow()

    private val _liveTelemetry = MutableStateFlow(LiveExposureTelemetry())
    val liveTelemetry: StateFlow<LiveExposureTelemetry> = _liveTelemetry.asStateFlow()

    private val _currentZoom = MutableStateFlow(1.0f)
    val currentZoom: StateFlow<Float> = _currentZoom.asStateFlow()

    private val _hardwareZoomApplied = MutableStateFlow(1.0f)
    val hardwareZoomApplied: StateFlow<Float> = _hardwareZoomApplied.asStateFlow()

    private val _extraDigitalZoom = MutableStateFlow(1.0f)
    val extraDigitalZoom: StateFlow<Float> = _extraDigitalZoom.asStateFlow()

    private val _usingGlZoomEffect = MutableStateFlow(false)
    val usingGlZoomEffect: StateFlow<Boolean> = _usingGlZoomEffect.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _isRecordingPaused = MutableStateFlow(false)
    val isRecordingPaused: StateFlow<Boolean> = _isRecordingPaused.asStateFlow()

    private val _recordingDurationNs = MutableStateFlow(0L)
    val recordingDurationNs: StateFlow<Long> = _recordingDurationNs.asStateFlow()

    private val _activeExtensionLabel = MutableStateFlow<String?>(null)
    val activeExtensionLabel: StateFlow<String?> = _activeExtensionLabel.asStateFlow()

    private var currentLensFacing = CameraSelector.LENS_FACING_BACK
    private var currentMode = CameraMode.PHOTO
    private var currentFlash = FlashMode.OFF
    private var currentVideoQuality: VideoQualityOption? = null
    private var currentVideoStabilization = true
    private var currentManualSettings = ManualCameraSettings()

    suspend fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int,
        mode: CameraMode,
        flashMode: FlashMode,
        videoQuality: VideoQualityOption?,
        videoStabilization: Boolean,
        manualSettings: ManualCameraSettings,
    ) {
        this.lifecycleOwner = lifecycleOwner
        this.previewView = previewView
        this.currentLensFacing = lensFacing
        this.currentMode = mode
        this.currentFlash = flashMode
        this.currentVideoQuality = videoQuality
        this.currentVideoStabilization = videoStabilization
        this.currentManualSettings = manualSettings

        val provider = cameraProvider ?: ProcessCameraProvider.getInstance(context).await().also {
            cameraProvider = it
        }
        val extMgr = extensionsManager ?: runCatching {
            ExtensionsManager.getInstanceAsync(context, provider).await()
        }.getOrNull().also {
            extensionsManager = it
        }

        val baseSelector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()

        // Determine if hardware CameraX Extension applies cleanly for Photo HDR / Night / Portrait
        val desiredExtension = when (mode) {
            CameraMode.NIGHT -> ExtensionMode.NIGHT
            CameraMode.HDR -> ExtensionMode.HDR
            CameraMode.PORTRAIT -> ExtensionMode.BOKEH
            else -> ExtensionMode.NONE
        }

        val effectiveSelector = if (
            desiredExtension != ExtensionMode.NONE &&
            extMgr != null &&
            extMgr.isExtensionAvailable(baseSelector, desiredExtension)
        ) {
            usingHardwareExtension = true
            _activeExtensionLabel.value = when (desiredExtension) {
                ExtensionMode.NIGHT -> "HW Night Ext"
                ExtensionMode.HDR -> "HW HDR Ext"
                ExtensionMode.BOKEH -> "HW Portrait Ext"
                else -> null
            }
            extMgr.getExtensionEnabledCameraSelector(baseSelector, desiredExtension)
        } else {
            usingHardwareExtension = false
            _activeExtensionLabel.value = when (mode) {
                CameraMode.NIGHT -> "SW Low-Light"
                CameraMode.HDR -> "SW HDR Tone"
                CameraMode.PORTRAIT -> "SW Portrait"
                else -> null
            }
            baseSelector
        }

        val previewBuilder = Preview.Builder()
        attachPreviewTelemetryCallback(previewBuilder)
        val newPreview = previewBuilder.build().apply {
            surfaceProvider = previewView.surfaceProvider
        }
        preview = newPreview

        provider.unbindAll()

        if (mode == CameraMode.VIDEO) {
            bindVideoUseCases(
                provider = provider,
                lifecycleOwner = lifecycleOwner,
                selector = baseSelector,
                preview = newPreview,
                videoQuality = videoQuality,
                stabilizationEnabled = videoStabilization,
                extMgr = extMgr,
            )
        } else {
            bindPhotoUseCases(
                provider = provider,
                lifecycleOwner = lifecycleOwner,
                selector = effectiveSelector,
                baseSelector = baseSelector,
                preview = newPreview,
                flashMode = flashMode,
                extMgr = extMgr,
            )
        }
    }

    private fun bindPhotoUseCases(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        selector: CameraSelector,
        baseSelector: CameraSelector,
        preview: Preview,
        flashMode: FlashMode,
        extMgr: ExtensionsManager?,
    ) {
        val imageBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setFlashMode(mapFlashMode(flashMode))
        attachStillCaptureCallback(imageBuilder)
        val newImageCapture = imageBuilder.build()
        imageCapture = newImageCapture
        videoCapture = null

        val useGlEffect = glEffectAllowed && !usingHardwareExtension
        val boundCamera = if (useGlEffect) {
            val effect = glZoomProcessor.buildEffect(CameraEffect.PREVIEW) { err ->
                Log.w(TAG, "GL preview effect error, falling back: ${err.message}")
                glEffectAllowed = false
                _usingGlZoomEffect.value = false
            }
            val group = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(newImageCapture)
                .addEffect(effect)
                .build()
            runCatching {
                _usingGlZoomEffect.value = true
                provider.bindToLifecycle(lifecycleOwner, selector, group)
            }.getOrElse {
                _usingGlZoomEffect.value = false
                glEffectAllowed = false
                provider.bindToLifecycle(lifecycleOwner, selector, preview, newImageCapture)
            }
        } else {
            _usingGlZoomEffect.value = false
            provider.bindToLifecycle(lifecycleOwner, selector, preview, newImageCapture)
        }

        onCameraBound(boundCamera, baseSelector, extMgr)
    }

    @OptIn(ExperimentalHighSpeedVideo::class, ExperimentalSessionConfig::class)
    private fun bindVideoUseCases(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        selector: CameraSelector,
        preview: Preview,
        videoQuality: VideoQualityOption?,
        stabilizationEnabled: Boolean,
        extMgr: ExtensionsManager?,
    ) {
        val quality = videoQuality?.quality ?: Quality.UHD
        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.fromOrderedList(
                    listOf(quality, Quality.FHD, Quality.HD, Quality.SD)
                )
            )
            .build()

        val videoBuilder = VideoCapture.Builder(recorder)
        if (stabilizationEnabled && videoQuality?.supportsStabilization != false) {
            videoBuilder.setVideoStabilizationEnabled(true)
        }
        if (videoQuality != null && !videoQuality.isHighSpeed && videoQuality.targetFps == 60) {
            videoBuilder.setTargetFrameRate(Range(60, 60))
        }

        val newVideoCapture = videoBuilder.build()
        videoCapture = newVideoCapture
        imageCapture = null

        val boundCamera = if (videoQuality?.isHighSpeed == true) {
            _usingGlZoomEffect.value = false
            val hsConfigBuilder = HighSpeedVideoSessionConfig.Builder(newVideoCapture)
                .setPreview(preview)
                .setSlowMotionEnabled(false)
            val probeInfo = provider.getCameraInfo(selector)
            val supportedRanges = runCatching {
                probeInfo.getSupportedFrameRateRanges(hsConfigBuilder.build())
            }.getOrDefault(emptySet())
            val targetRange = supportedRanges.firstOrNull { it.upper == videoQuality.targetFps }
                ?: supportedRanges.firstOrNull()
            if (targetRange != null) {
                hsConfigBuilder.setFrameRateRange(targetRange)
            }
            provider.bindToLifecycle(lifecycleOwner, selector, hsConfigBuilder.build())
        } else if (glEffectAllowed) {
            val effect = glZoomProcessor.buildEffect(
                CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE
            ) { err ->
                Log.w(TAG, "GL video effect error, falling back: ${err.message}")
                glEffectAllowed = false
                _usingGlZoomEffect.value = false
            }
            val group = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(newVideoCapture)
                .addEffect(effect)
                .build()
            runCatching {
                _usingGlZoomEffect.value = true
                provider.bindToLifecycle(lifecycleOwner, selector, group)
            }.getOrElse {
                _usingGlZoomEffect.value = false
                glEffectAllowed = false
                provider.bindToLifecycle(lifecycleOwner, selector, preview, newVideoCapture)
            }
        } else {
            _usingGlZoomEffect.value = false
            provider.bindToLifecycle(lifecycleOwner, selector, preview, newVideoCapture)
        }

        onCameraBound(boundCamera, selector, extMgr)
    }

    private fun onCameraBound(
        boundCamera: Camera,
        baseSelector: CameraSelector,
        extMgr: ExtensionsManager?,
    ) {
        camera = boundCamera
        val detected = CameraCapabilitiesDetector.detect(
            cameraInfo = boundCamera.cameraInfo,
            cameraSelector = baseSelector,
            lensFacing = currentLensFacing,
            extensionsManager = extMgr,
        )
        _capabilities.value = detected

        // Re-apply flash torch, zoom, and manual controls
        applyFlashMode(currentFlash)
        setZoom(_currentZoom.value)
        applyManualSettings(currentManualSettings)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun attachPreviewTelemetryCallback(builder: Preview.Builder) {
        Camera2Interop.Extender(builder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult,
                ) {
                    latestPreviewCaptureResult.set(result)
                    val now = System.currentTimeMillis()
                    if (now - lastTelemetryUpdateMs < 140L) return
                    lastTelemetryUpdateMs = now

                    val caps = _capabilities.value
                    val focal = result.get(TotalCaptureResult.LENS_FOCAL_LENGTH)
                        ?: caps.baseFocalLengthMm
                    val iso = result.get(TotalCaptureResult.SENSOR_SENSITIVITY)
                    val expNs = result.get(TotalCaptureResult.SENSOR_EXPOSURE_TIME)
                    val aperture = result.get(TotalCaptureResult.LENS_APERTURE) ?: caps.baseAperture
                    val afState = result.get(TotalCaptureResult.CONTROL_AF_STATE)
                    val aeState = result.get(TotalCaptureResult.CONTROL_AE_STATE)

                    val focusLocked = afState == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                        afState == CameraMetadata.CONTROL_AF_STATE_PASSIVE_FOCUSED
                    val aeConverged = aeState == null ||
                        aeState == CameraMetadata.CONTROL_AE_STATE_CONVERGED ||
                        aeState == CameraMetadata.CONTROL_AE_STATE_LOCKED

                    _liveTelemetry.value = LiveExposureTelemetry(
                        iso = iso,
                        exposureTimeNs = expNs,
                        aperture = aperture,
                        focalLengthMm = focal,
                        equivalent35mmMm = ExifMetadataHelper.compute35mmEquivalent(
                            physicalFocalLengthMm = focal,
                            sensorWidthMm = caps.sensorWidthMm,
                            zoomRatio = _currentZoom.value,
                        ),
                        focusLocked = focusLocked,
                        aeConverged = aeConverged,
                    )
                }
            }
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun attachStillCaptureCallback(builder: ImageCapture.Builder) {
        Camera2Interop.Extender(builder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult,
                ) {
                    latestStillCaptureResult.set(result)
                }
            }
        )
    }

    fun setZoom(targetZoom: Float) {
        val caps = _capabilities.value
        val clamped = targetZoom.coerceIn(caps.minHardwareZoom, caps.maxAppZoom)
        _currentZoom.value = clamped

        val hwZoom = clamped.coerceIn(caps.minHardwareZoom, caps.maxHardwareZoom)
        _hardwareZoomApplied.value = hwZoom
        camera?.cameraControl?.setZoomRatio(hwZoom)

        val extraZoom = (clamped / hwZoom.coerceAtLeast(1.0f)).coerceAtLeast(1.0f)
        _extraDigitalZoom.value = extraZoom
        glZoomProcessor.extraZoom = extraZoom
    }

    fun applyFlashMode(flashMode: FlashMode) {
        currentFlash = flashMode
        imageCapture?.flashMode = mapFlashMode(flashMode)
        val enableTorch = flashMode == FlashMode.TORCH && _capabilities.value.hasFlashUnit
        camera?.cameraControl?.enableTorch(enableTorch)
    }

    private fun mapFlashMode(flashMode: FlashMode): Int = when (flashMode) {
        FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
        FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
        FlashMode.ON, FlashMode.TORCH -> ImageCapture.FLASH_MODE_ON
    }

    fun tapToFocus(x: Float, y: Float, onResult: (Boolean) -> Unit) {
        val cam = camera ?: return
        val pv = previewView ?: return
        val point = pv.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB,
        )
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        val future = cam.cameraControl.startFocusAndMetering(action)
        future.addListener({
            val success = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
            onResult(success)
        }, ContextCompat.getMainExecutor(context))
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualSettings(settings: ManualCameraSettings) {
        currentManualSettings = settings
        glZoomProcessor.sharpenEnabled = settings.enhanceZoomSharpness

        val cam = camera ?: return
        val caps = _capabilities.value

        // Apply exposure compensation when AE is active
        if (settings.isAutoIso && settings.isAutoShutter && caps.evRange.lower < caps.evRange.upper) {
            val clampedEv = settings.exposureCompensationIndex.coerceIn(
                caps.evRange.lower,
                caps.evRange.upper,
            )
            cam.cameraControl.setExposureCompensationIndex(clampedEv)
        }

        if (usingHardwareExtension) return

        val c2Control = runCatching { Camera2CameraControl.from(cam.cameraControl) }.getOrNull() ?: return
        val optionsBuilder = CaptureRequestOptions.Builder()

        if (!settings.isAutoIso || !settings.isAutoShutter) {
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CameraMetadata.CONTROL_AE_MODE_OFF,
            )
            val iso = if (!settings.isAutoIso) {
                caps.isoRange?.let { settings.manualIso.coerceIn(it.lower, it.upper) }
                    ?: settings.manualIso
            } else {
                _liveTelemetry.value.iso ?: 200
            }
            val exposureNs = if (!settings.isAutoShutter) {
                caps.exposureTimeRangeNs?.let { settings.manualShutterNs.coerceIn(it.lower, it.upper) }
                    ?: settings.manualShutterNs
            } else {
                _liveTelemetry.value.exposureTimeNs ?: 16_666_667L
            }
            optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs)
        } else {
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CameraMetadata.CONTROL_AE_MODE_ON,
            )
        }

        if (!settings.isAutoFocus && caps.supportsManualFocus) {
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                CameraMetadata.CONTROL_AF_MODE_OFF,
            )
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.LENS_FOCUS_DISTANCE,
                settings.manualFocusDistance.coerceIn(0f, caps.minimumFocusDistance),
            )
        } else {
            val afMode = if (currentMode == CameraMode.VIDEO) {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            } else {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            }
            optionsBuilder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, afMode)
        }

        c2Control.setCaptureRequestOptions(optionsBuilder.build())
    }

    suspend fun capturePhoto(
        mode: CameraMode,
        manualSettings: ManualCameraSettings,
    ): Result<Pair<Uri, CapturedExifData>> = suspendCancellableCoroutine { cont ->
        val capture = imageCapture
        if (capture == null) {
            cont.resume(Result.failure(IllegalStateException("ImageCapture is not ready")))
            return@suspendCancellableCoroutine
        }

        val requestedZoom = _currentZoom.value
        val hwZoom = _hardwareZoomApplied.value
        val caps = _capabilities.value
        val usingExt = usingHardwareExtension
        latestStillCaptureResult.set(null)

        capture.takePicture(
            cameraExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    scope.launch(Dispatchers.Default) {
                        val tempFile = File(context.cacheDir, "pro_cap_${System.currentTimeMillis()}.jpg")
                        try {
                            val (finalW, finalH) = ImageEnhancer.processAndSaveToTempFile(
                                imageProxy = image,
                                outputFile = tempFile,
                                requestedZoom = requestedZoom,
                                hardwareZoomApplied = hwZoom,
                                enhanceZoomSharpness = manualSettings.enhanceZoomSharpness,
                                mode = mode,
                                usingHardwareExtension = usingExt,
                            )

                            val result = latestStillCaptureResult.get() ?: latestPreviewCaptureResult.get()
                            val telemetry = _liveTelemetry.value

                            val capturedIso = result?.get(TotalCaptureResult.SENSOR_SENSITIVITY)
                                ?: telemetry.iso
                                ?: if (!manualSettings.isAutoIso) manualSettings.manualIso else 100

                            val capturedExposureNs = result?.get(TotalCaptureResult.SENSOR_EXPOSURE_TIME)
                                ?: telemetry.exposureTimeNs
                                ?: if (!manualSettings.isAutoShutter) manualSettings.manualShutterNs else 16_666_667L

                            val capturedAperture = result?.get(TotalCaptureResult.LENS_APERTURE)
                                ?: telemetry.aperture
                                ?: caps.baseAperture

                            val capturedFocalMm = result?.get(TotalCaptureResult.LENS_FOCAL_LENGTH)
                                ?: telemetry.focalLengthMm
                                ?: caps.baseFocalLengthMm

                            val eq35Mm = ExifMetadataHelper.compute35mmEquivalent(
                                physicalFocalLengthMm = capturedFocalMm,
                                sensorWidthMm = caps.sensorWidthMm,
                                zoomRatio = requestedZoom,
                            )

                            val flashState = result?.get(TotalCaptureResult.FLASH_STATE)
                            val flashFired = flashState == CameraMetadata.FLASH_STATE_FIRED ||
                                currentFlash == FlashMode.ON ||
                                currentFlash == FlashMode.TORCH

                            val evBias = manualSettings.exposureCompensationIndex * caps.evStep

                            val exifData = CapturedExifData(
                                iso = capturedIso,
                                exposureTimeNs = capturedExposureNs,
                                aperture = capturedAperture,
                                focalLengthMm = capturedFocalMm,
                                equivalent35mmMm = eq35Mm,
                                digitalZoomRatio = requestedZoom,
                                exposureBiasEv = evBias,
                                isManualExposure = !manualSettings.isAutoIso || !manualSettings.isAutoShutter,
                                flashFired = flashFired,
                                whiteBalanceAuto = true,
                                captureModeLabel = mode.displayName,
                                hardwareZoomUsed = hwZoom,
                                width = finalW,
                                height = finalH,
                                dateTimeFormatted = ExifMetadataHelper.currentExifTimestamp(),
                                make = Build.MANUFACTURER,
                                model = Build.MODEL,
                            )

                            // Write complete EXIF headers into temp JPEG before streaming to MediaStore
                            ExifMetadataHelper.writeExifToFile(tempFile, exifData)
                            val savedUri = mediaStoreRepository.commitPhotoFileToMediaStore(tempFile)
                            cont.resume(Result.success(savedUri to exifData))
                        } catch (t: Throwable) {
                            cont.resume(Result.failure(t))
                        } finally {
                            image.close()
                            tempFile.delete()
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    cont.resume(Result.failure(exception))
                }
            },
        )
    }

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        hasAudioPermission: Boolean,
        onFinalized: (Result<Uri>) -> Unit,
    ) {
        val vc = videoCapture ?: run {
            onFinalized(Result.failure(IllegalStateException("VideoCapture not ready")))
            return
        }
        if (activeRecording != null) return

        val outputOptions = mediaStoreRepository.createVideoOutputOptions()
        var pending = vc.output.prepareRecording(context, outputOptions)
        if (hasAudioPermission) {
            // Reassignment is required per CameraX immutable fluent API rule
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    _isRecording.value = true
                    _isRecordingPaused.value = false
                }
                is VideoRecordEvent.Pause -> {
                    _isRecordingPaused.value = true
                }
                is VideoRecordEvent.Resume -> {
                    _isRecordingPaused.value = false
                }
                is VideoRecordEvent.Status -> {
                    _recordingDurationNs.value = event.recordingStats.recordedDurationNanos
                }
                is VideoRecordEvent.Finalize -> {
                    _isRecording.value = false
                    _isRecordingPaused.value = false
                    _recordingDurationNs.value = 0L
                    activeRecording = null
                    if (event.hasError()) {
                        onFinalized(
                            Result.failure(
                                IllegalStateException("Video error code ${event.error}", event.cause)
                            )
                        )
                    } else {
                        onFinalized(Result.success(event.outputResults.outputUri))
                    }
                }
            }
        }
    }

    fun togglePauseVideoRecording() {
        val rec = activeRecording ?: return
        if (_isRecordingPaused.value) {
            rec.resume()
        } else {
            rec.pause()
        }
    }

    fun stopVideoRecording() {
        activeRecording?.stop()
    }

    fun release() {
        activeRecording?.stop()
        glZoomProcessor.release()
        cameraExecutor.shutdown()
    }

    private suspend fun <T> ListenableFuture<T>.await(): T =
        suspendCancellableCoroutine { cont ->
            addListener(
                {
                    try {
                        cont.resume(get())
                    } catch (t: Throwable) {
                        cont.resumeWithException(t)
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
        }

    companion object {
        private const val TAG = "CameraController"
    }
}
