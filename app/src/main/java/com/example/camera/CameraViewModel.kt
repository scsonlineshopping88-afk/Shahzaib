package com.example.camera

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.pow

data class FocusReticleState(
    val x: Float,
    val y: Float,
    val locked: Boolean? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class CameraUiState(
    val mode: CameraMode = CameraMode.PHOTO,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val flashMode: FlashMode = FlashMode.OFF,
    val timerOption: TimerOption = TimerOption.OFF,
    val countdownRemaining: Int = 0,
    val showGridAndLevel: Boolean = true,
    val showProControls: Boolean = false,
    val showHardwareSheet: Boolean = false,
    val showVideoQualitySheet: Boolean = false,
    val selectedVideoQuality: VideoQualityOption? = null,
    val videoStabilizationEnabled: Boolean = true,
    val manualSettings: ManualCameraSettings = ManualCameraSettings(),
    val isCapturing: Boolean = false,
    val shutterFlashTrigger: Long = 0L,
    val focusReticle: FocusReticleState? = null,
    val latestMediaItem: MediaItem? = null,
    val capturedToastMessage: String? = null,
    val errorMessage: String? = null,
    val horizonAngleDeg: Float = 0f,
)

class CameraViewModel(application: Application) : AndroidViewModel(application), SensorEventListener {

    val mediaStoreRepository = MediaStoreRepository(application)
    val controller = CameraController(application, mediaStoreRepository, viewModelScope)

    private val sensorManager = application.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    val capabilities: StateFlow<CameraHardwareCapabilities> = controller.capabilities
    val liveTelemetry: StateFlow<LiveExposureTelemetry> = controller.liveTelemetry
    val currentZoom: StateFlow<Float> = controller.currentZoom
    val hardwareZoomApplied: StateFlow<Float> = controller.hardwareZoomApplied
    val extraDigitalZoom: StateFlow<Float> = controller.extraDigitalZoom
    val usingGlZoomEffect: StateFlow<Boolean> = controller.usingGlZoomEffect
    val isRecording: StateFlow<Boolean> = controller.isRecording
    val isRecordingPaused: StateFlow<Boolean> = controller.isRecordingPaused
    val recordingDurationNs: StateFlow<Long> = controller.recordingDurationNs
    val activeExtensionLabel: StateFlow<String?> = controller.activeExtensionLabel

    val effectiveVideoQuality: StateFlow<VideoQualityOption?> = combine(
        _uiState,
        capabilities,
    ) { state, caps ->
        state.selectedVideoQuality?.takeIf { sel ->
            caps.supportedVideoQualities.any { it.id == sel.id }
        } ?: caps.supportedVideoQualities.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var timerJob: Job? = null
    private var rebindJob: Job? = null
    private var lastLifecycleOwner: LifecycleOwner? = null
    private var lastPreviewView: PreviewView? = null

    init {
        refreshLatestMedia()
    }

    fun startLevelSensor() {
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stopLevelSensor() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val angleRad = atan2(x.toDouble(), y.toDouble())
        val angleDeg = Math.toDegrees(angleRad).toFloat()
        val smoothed = _uiState.value.horizonAngleDeg * 0.8f + angleDeg * 0.2f
        _uiState.update { it.copy(horizonAngleDeg = smoothed) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        lastLifecycleOwner = lifecycleOwner
        lastPreviewView = previewView
        rebindJob?.cancel()
        rebindJob = viewModelScope.launch {
            val state = _uiState.value
            runCatching {
                controller.bindCamera(
                    lifecycleOwner = lifecycleOwner,
                    previewView = previewView,
                    lensFacing = state.lensFacing,
                    mode = state.mode,
                    flashMode = state.flashMode,
                    videoQuality = effectiveVideoQuality.value,
                    videoStabilization = state.videoStabilizationEnabled,
                    manualSettings = state.manualSettings,
                )
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Failed to open camera") }
            }
        }
    }

    private fun rebindIfReady() {
        val owner = lastLifecycleOwner ?: return
        val pv = lastPreviewView ?: return
        bindCamera(owner, pv)
    }

    fun selectMode(mode: CameraMode) {
        if (_uiState.value.mode == mode || isRecording.value) return
        val showPro = mode == CameraMode.PRO
        val updatedFlash = if (mode != CameraMode.VIDEO && _uiState.value.flashMode == FlashMode.TORCH) {
            FlashMode.OFF
        } else {
            _uiState.value.flashMode
        }
        _uiState.update {
            it.copy(
                mode = mode,
                showProControls = showPro,
                flashMode = updatedFlash,
                errorMessage = null,
            )
        }
        rebindIfReady()
    }

    fun switchCamera() {
        if (isRecording.value) return
        val newFacing = if (_uiState.value.lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        controller.setZoom(1.0f)
        _uiState.update {
            it.copy(
                lensFacing = newFacing,
                flashMode = FlashMode.OFF,
                selectedVideoQuality = null,
                errorMessage = null,
            )
        }
        rebindIfReady()
    }

    fun cycleFlash() {
        val isVideo = _uiState.value.mode == CameraMode.VIDEO
        val next = if (isVideo) {
            if (_uiState.value.flashMode == FlashMode.TORCH) FlashMode.OFF else FlashMode.TORCH
        } else {
            when (_uiState.value.flashMode) {
                FlashMode.OFF -> FlashMode.AUTO
                FlashMode.AUTO -> FlashMode.ON
                FlashMode.ON -> FlashMode.TORCH
                FlashMode.TORCH -> FlashMode.OFF
            }
        }
        _uiState.update { it.copy(flashMode = next) }
        controller.applyFlashMode(next)
    }

    fun cycleTimer() {
        val next = when (_uiState.value.timerOption) {
            TimerOption.OFF -> TimerOption.THREE
            TimerOption.THREE -> TimerOption.FIVE
            TimerOption.FIVE -> TimerOption.TEN
            TimerOption.TEN -> TimerOption.OFF
        }
        _uiState.update { it.copy(timerOption = next) }
    }

    fun toggleGridAndLevel() {
        _uiState.update { it.copy(showGridAndLevel = !it.showGridAndLevel) }
    }

    fun toggleProControls() {
        _uiState.update { it.copy(showProControls = !it.showProControls) }
    }

    fun setShowHardwareSheet(show: Boolean) {
        _uiState.update { it.copy(showHardwareSheet = show) }
    }

    fun setShowVideoQualitySheet(show: Boolean) {
        _uiState.update { it.copy(showVideoQualitySheet = show) }
    }

    fun selectVideoQuality(option: VideoQualityOption) {
        if (isRecording.value) return
        _uiState.update {
            it.copy(
                selectedVideoQuality = option,
                showVideoQualitySheet = false,
            )
        }
        rebindIfReady()
    }

    fun toggleVideoStabilization() {
        if (isRecording.value) return
        _uiState.update { it.copy(videoStabilizationEnabled = !it.videoStabilizationEnabled) }
        rebindIfReady()
    }

    fun setZoom(zoomRatio: Float) {
        controller.setZoom(zoomRatio)
    }

    fun onPinchZoom(scaleFactor: Float) {
        val next = (currentZoom.value * scaleFactor)
            .coerceIn(capabilities.value.minHardwareZoom, capabilities.value.maxAppZoom)
        controller.setZoom(next)
    }

    fun tapToFocus(x: Float, y: Float) {
        _uiState.update { it.copy(focusReticle = FocusReticleState(x, y, locked = null)) }
        controller.tapToFocus(x, y) { success ->
            _uiState.update {
                val current = it.focusReticle
                if (current != null) {
                    it.copy(focusReticle = current.copy(locked = success))
                } else {
                    it
                }
            }
            viewModelScope.launch {
                delay(1800)
                _uiState.update { state ->
                    val current = state.focusReticle
                    if (current != null && System.currentTimeMillis() - current.timestampMs >= 1600) {
                        state.copy(focusReticle = null)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun updateManualSettings(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        val updated = transform(_uiState.value.manualSettings)
        _uiState.update { it.copy(manualSettings = updated) }
        controller.applyManualSettings(updated)
    }

    fun resetManualSettings() {
        val reset = ManualCameraSettings(enhanceZoomSharpness = _uiState.value.manualSettings.enhanceZoomSharpness)
        _uiState.update { it.copy(manualSettings = reset) }
        controller.applyManualSettings(reset)
    }

    fun onShutterPressed(hasAudioPermission: Boolean, onRequestAudioPermission: () -> Unit) {
        val state = _uiState.value
        if (state.mode == CameraMode.VIDEO) {
            if (isRecording.value) {
                controller.stopVideoRecording()
            } else {
                if (!hasAudioPermission) {
                    onRequestAudioPermission()
                }
                startVideoRecordingInternal(hasAudioPermission)
            }
            return
        }

        if (state.isCapturing) return
        if (timerJob?.isActive == true) {
            timerJob?.cancel()
            _uiState.update { it.copy(countdownRemaining = 0) }
            return
        }

        val timerSeconds = state.timerOption.seconds
        if (timerSeconds > 0) {
            timerJob = viewModelScope.launch {
                for (sec in timerSeconds downTo 1) {
                    _uiState.update { it.copy(countdownRemaining = sec) }
                    delay(1000L)
                }
                _uiState.update { it.copy(countdownRemaining = 0) }
                executePhotoCapture()
            }
        } else {
            viewModelScope.launch { executePhotoCapture() }
        }
    }

    fun startVideoRecordingWithAudioResult(hasAudioPermission: Boolean) {
        if (!isRecording.value && _uiState.value.mode == CameraMode.VIDEO) {
            startVideoRecordingInternal(hasAudioPermission)
        }
    }

    private fun startVideoRecordingInternal(hasAudioPermission: Boolean) {
        controller.startVideoRecording(hasAudioPermission) { result ->
            result.onSuccess {
                refreshLatestMedia()
                val qualityLabel = effectiveVideoQuality.value?.label ?: "Video"
                _uiState.update {
                    it.copy(capturedToastMessage = "Saved $qualityLabel video to Gallery")
                }
                scheduleToastClear()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Video recording failed")
                }
            }
        }
    }

    fun togglePauseRecording() {
        controller.togglePauseVideoRecording()
    }

    private suspend fun executePhotoCapture() {
        _uiState.update {
            it.copy(
                isCapturing = true,
                shutterFlashTrigger = System.currentTimeMillis(),
                errorMessage = null,
            )
        }

        val result = controller.capturePhoto(
            mode = _uiState.value.mode,
            manualSettings = _uiState.value.manualSettings,
        )

        result.onSuccess { (_, exif) ->
            refreshLatestMedia()
            val isoStr = exif.iso?.let { "ISO $it" } ?: "ISO Auto"
            val shutterStr = ExifMetadataHelper.formatShutterSpeed(exif.exposureTimeNs)
            val apertureStr = ExifMetadataHelper.formatAperture(exif.aperture)
            val focalStr = exif.equivalent35mmMm?.let { "${it}mm" } ?: ""
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    capturedToastMessage = "EXIF Saved • $isoStr • $shutterStr • $apertureStr • $focalStr",
                )
            }
            scheduleToastClear()
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    errorMessage = err.message ?: "Photo capture failed",
                )
            }
        }
    }

    private fun scheduleToastClear() {
        viewModelScope.launch {
            delay(3200L)
            _uiState.update { it.copy(capturedToastMessage = null) }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun refreshLatestMedia() {
        viewModelScope.launch {
            val items = mediaStoreRepository.loadCapturedMedia()
            _uiState.update { it.copy(latestMediaItem = items.firstOrNull()) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopLevelSensor()
        controller.release()
    }

    companion object {
        /**
         * Piecewise logarithmic mapping between [minZoom..100f] and slider [0f..1f]:
         * 0.0 -> minZoom, 0.55 -> 10.0x, 1.0 -> 100.0x
         */
        fun zoomToSliderFraction(zoom: Float, minZoom: Float): Float {
            val safeMin = minZoom.coerceIn(0.4f, 1.0f)
            val clamped = zoom.coerceIn(safeMin, 100f)
            return if (clamped <= 10f) {
                val ratio = ln((clamped / safeMin).toDouble()) / ln((10f / safeMin).toDouble())
                (ratio * 0.55).toFloat().coerceIn(0f, 0.55f)
            } else {
                val ratio = ln((clamped / 10f).toDouble()) / ln(10.0)
                (0.55 + ratio * 0.45).toFloat().coerceIn(0.55f, 1f)
            }
        }

        fun sliderFractionToZoom(fraction: Float, minZoom: Float): Float {
            val safeMin = minZoom.coerceIn(0.4f, 1.0f)
            val f = fraction.coerceIn(0f, 1f)
            return if (f <= 0.55f) {
                val t = f / 0.55f
                (safeMin * (10f / safeMin).toDouble().pow(t.toDouble())).toFloat()
            } else {
                val t = (f - 0.55f) / 0.45f
                (10f * 10.0.pow(t.toDouble())).toFloat()
            }
        }
    }
}
