package com.example.camera

import android.net.Uri
import android.util.Range
import androidx.camera.core.CameraSelector
import androidx.camera.video.Quality

enum class CameraMode(val displayName: String) {
    NIGHT("NIGHT"),
    PORTRAIT("PORTRAIT"),
    PHOTO("PHOTO"),
    PRO("PRO"),
    VIDEO("VIDEO"),
    HDR("HDR"),
}

enum class FlashMode(val label: String) {
    OFF("OFF"),
    AUTO("AUTO"),
    ON("ON"),
    TORCH("TORCH"),
}

enum class TimerOption(val seconds: Int, val label: String) {
    OFF(0, "OFF"),
    THREE(3, "3s"),
    FIVE(5, "5s"),
    TEN(10, "10s"),
}

data class VideoQualityOption(
    val id: String,
    val label: String,
    val quality: Quality,
    val targetFps: Int,
    val isHighSpeed: Boolean,
    val width: Int,
    val height: Int,
    val supportsStabilization: Boolean,
)

data class CameraHardwareCapabilities(
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val hardwareLevelLabel: String = "Detecting...",
    val minHardwareZoom: Float = 1.0f,
    val maxHardwareZoom: Float = 1.0f,
    val maxAppZoom: Float = 100.0f,
    val availableFocalLengthsMm: List<Float> = listOf(4.7f),
    val baseFocalLengthMm: Float = 4.7f,
    val sensorWidthMm: Float = 6.4f,
    val availableApertures: List<Float> = listOf(1.8f),
    val baseAperture: Float = 1.8f,
    val isoRange: Range<Int>? = null,
    val exposureTimeRangeNs: Range<Long>? = null,
    val minimumFocusDistance: Float = 0f,
    val supportsManualSensor: Boolean = false,
    val supportsManualFocus: Boolean = false,
    val evRange: Range<Int> = Range(0, 0),
    val evStep: Float = 0f,
    val hasFlashUnit: Boolean = false,
    val maxPhotoWidth: Int = 0,
    val maxPhotoHeight: Int = 0,
    val supportsHdrExtension: Boolean = false,
    val supportsNightExtension: Boolean = false,
    val supportsBokehExtension: Boolean = false,
    val supportedVideoQualities: List<VideoQualityOption> = emptyList(),
    val supportsVideoStabilization: Boolean = false,
    val supportsOpticalStabilization: Boolean = false,
    val isMultiCamera: Boolean = false,
) {
    val maxPhotoMegapixels: String
        get() = if (maxPhotoWidth > 0 && maxPhotoHeight > 0) {
            val mp = (maxPhotoWidth.toLong() * maxPhotoHeight.toLong()) / 1_000_000.0
            String.format("%.1f MP (%dx%d)", mp, maxPhotoWidth, maxPhotoHeight)
        } else {
            "Auto"
        }

    val supports4k: Boolean
        get() = supportedVideoQualities.any { it.quality == Quality.UHD }

    val supports120Fps: Boolean
        get() = supportedVideoQualities.any { it.targetFps >= 120 }
}

data class ManualCameraSettings(
    val isAutoIso: Boolean = true,
    val manualIso: Int = 200,
    val isAutoShutter: Boolean = true,
    val manualShutterNs: Long = 16_666_667L, // ~1/60s
    val isAutoFocus: Boolean = true,
    val manualFocusDistance: Float = 0f, // 0 = infinity, max = minimumFocusDistance
    val exposureCompensationIndex: Int = 0,
    val enhanceZoomSharpness: Boolean = true,
)

data class LiveExposureTelemetry(
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null,
    val equivalent35mmMm: Int? = null,
    val focusLocked: Boolean = false,
    val aeConverged: Boolean = true,
)

data class CapturedExifData(
    val iso: Int?,
    val exposureTimeNs: Long?,
    val aperture: Float?,
    val focalLengthMm: Float?,
    val equivalent35mmMm: Int?,
    val digitalZoomRatio: Float,
    val exposureBiasEv: Float,
    val isManualExposure: Boolean,
    val flashFired: Boolean,
    val whiteBalanceAuto: Boolean,
    val captureModeLabel: String,
    val hardwareZoomUsed: Float,
    val width: Int,
    val height: Int,
    val dateTimeFormatted: String,
    val make: String,
    val model: String,
    val userComment: String? = null,
)

data class MediaItem(
    val uri: Uri,
    val displayName: String,
    val isVideo: Boolean,
    val dateAddedSeconds: Long,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
)
