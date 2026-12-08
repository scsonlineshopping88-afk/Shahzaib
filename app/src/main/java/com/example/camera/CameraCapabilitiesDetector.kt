package com.example.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.ExperimentalSessionConfig
import androidx.camera.core.Preview
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.video.ExperimentalHighSpeedVideo
import androidx.camera.video.HighSpeedVideoSessionConfig
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import kotlin.math.max

object CameraCapabilitiesDetector {

    @OptIn(
        ExperimentalCamera2Interop::class,
        ExperimentalHighSpeedVideo::class,
        ExperimentalSessionConfig::class,
    )
    fun detect(
        cameraInfo: CameraInfo,
        cameraSelector: CameraSelector,
        lensFacing: Int,
        extensionsManager: ExtensionsManager?,
    ): CameraHardwareCapabilities {
        val c2Info = runCatching { Camera2CameraInfo.from(cameraInfo) }.getOrNull()

        val hwLevelInt = c2Info?.getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
        val hwLevelLabel = when (hwLevelInt) {
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3 (Full Pro + Multi-Cam)"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL (Manual Sensor & Per-Frame)"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED (Standard Camera2)"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY (Basic HAL)"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "Standard CameraX"
        }

        val capabilities = c2Info?.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?: IntArray(0)
        val supportsManualSensor = capabilities.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        )
        val isMultiCamera = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
        } else {
            false
        }

        val zoomState = cameraInfo.zoomState.value
        val maxScalarDigital = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM
        ) ?: 1.0f
        val minZoom = zoomState?.minZoomRatio ?: 1.0f
        val maxHwZoom = max(zoomState?.maxZoomRatio ?: maxScalarDigital, 1.0f)

        val focalLengths = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
        )?.toList()?.sorted() ?: listOf(4.7f)
        val baseFocal = focalLengths.firstOrNull() ?: 4.7f

        val sensorSize = c2Info?.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val sensorWidthMm = sensorSize?.width ?: 6.4f

        val apertures = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES
        )?.toList()?.sorted() ?: listOf(1.8f)
        val baseAperture = apertures.firstOrNull() ?: 1.8f

        val isoRange = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE
        )
        val exposureTimeRange = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE
        )
        val minFocusDist = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE
        ) ?: 0f
        val supportsManualFocus = minFocusDist > 0f

        val exposureState = cameraInfo.exposureState
        val evRange = exposureState.exposureCompensationRange
        val evStep = exposureState.exposureCompensationStep.toFloat()

        val streamMap = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
        )
        val jpegSizes = runCatching {
            streamMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        }.getOrDefault(emptyList())
        val maxPhotoSize = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }

        val oisModes = c2Info?.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
        )
        val supportsOis = oisModes?.contains(
            CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON
        ) == true

        val supportsHdrExt = extensionsManager?.isExtensionAvailable(
            cameraSelector, ExtensionMode.HDR
        ) == true
        val supportsNightExt = extensionsManager?.isExtensionAvailable(
            cameraSelector, ExtensionMode.NIGHT
        ) == true
        val supportsBokehExt = extensionsManager?.isExtensionAvailable(
            cameraSelector, ExtensionMode.BOKEH
        ) == true

        val videoCapabilities = Recorder.getVideoCapabilities(cameraInfo)
        val supportsVideoStab = videoCapabilities.isStabilizationSupported
        val supportedQualities = videoCapabilities.getSupportedQualities(DynamicRange.SDR)
        val standardFpsRanges = runCatching {
            cameraInfo.supportedFrameRateRanges
        }.getOrDefault(emptySet())
        val supports60FpsStandard = standardFpsRanges.any { it.upper >= 60 && it.lower >= 30 }

        val videoOptions = mutableListOf<VideoQualityOption>()
        val orderedQualities = listOf(
            Quality.UHD to Pair(3840, 2160),
            Quality.FHD to Pair(1920, 1080),
            Quality.HD to Pair(1280, 720),
            Quality.SD to Pair(720, 480),
        )

        for ((quality, dims) in orderedQualities) {
            if (supportedQualities.contains(quality)) {
                val baseName = when (quality) {
                    Quality.UHD -> "4K"
                    Quality.FHD -> "1080p"
                    Quality.HD -> "720p"
                    else -> "480p"
                }
                if (supports60FpsStandard) {
                    videoOptions.add(
                        VideoQualityOption(
                            id = "${baseName}_60",
                            label = "$baseName 60fps",
                            quality = quality,
                            targetFps = 60,
                            isHighSpeed = false,
                            width = dims.first,
                            height = dims.second,
                            supportsStabilization = supportsVideoStab,
                        )
                    )
                }
                videoOptions.add(
                    VideoQualityOption(
                        id = "${baseName}_30",
                        label = "$baseName 30fps",
                        quality = quality,
                        targetFps = 30,
                        isHighSpeed = false,
                        width = dims.first,
                        height = dims.second,
                        supportsStabilization = supportsVideoStab,
                    )
                )
            }
        }

        // Detect genuine High-Speed 120 FPS / 240 FPS hardware support
        val highSpeedCaps = runCatching {
            Recorder.getHighSpeedVideoCapabilities(cameraInfo)
        }.getOrNull()

        if (highSpeedCaps != null) {
            val hsQualities = highSpeedCaps.getSupportedQualities(DynamicRange.SDR)
            for (q in hsQualities) {
                val (baseName, dims) = when (q) {
                    Quality.UHD -> "4K" to Pair(3840, 2160)
                    Quality.FHD -> "1080p" to Pair(1920, 1080)
                    Quality.HD -> "720p" to Pair(1280, 720)
                    else -> continue
                }
                val probeFpsRanges: Set<Range<Int>> = runCatching {
                    val probePreview = Preview.Builder().build()
                    val probeRecorder = Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(q))
                        .build()
                    val probeVideo = VideoCapture.withOutput(probeRecorder)
                    val probeConfig = HighSpeedVideoSessionConfig.Builder(probeVideo)
                        .setPreview(probePreview)
                        .build()
                    cameraInfo.getSupportedFrameRateRanges(probeConfig)
                }.getOrDefault(emptySet())

                val has120 = probeFpsRanges.any { it.upper == 120 }
                val has240 = probeFpsRanges.any { it.upper == 240 }

                if (has120) {
                    videoOptions.add(
                        VideoQualityOption(
                            id = "${baseName}_120_hs",
                            label = "$baseName 120fps",
                            quality = q,
                            targetFps = 120,
                            isHighSpeed = true,
                            width = dims.first,
                            height = dims.second,
                            supportsStabilization = false,
                        )
                    )
                }
                if (has240) {
                    videoOptions.add(
                        VideoQualityOption(
                            id = "${baseName}_240_hs",
                            label = "$baseName 240fps",
                            quality = q,
                            targetFps = 240,
                            isHighSpeed = true,
                            width = dims.first,
                            height = dims.second,
                            supportsStabilization = false,
                        )
                    )
                }
            }
        }

        val sortedVideoOptions = videoOptions.distinctBy { it.id }.sortedWith(
            compareByDescending<VideoQualityOption> { it.width * it.height }
                .thenByDescending { it.targetFps }
        )

        return CameraHardwareCapabilities(
            lensFacing = lensFacing,
            hardwareLevelLabel = hwLevelLabel,
            minHardwareZoom = minZoom,
            maxHardwareZoom = maxHwZoom,
            maxAppZoom = 100.0f,
            availableFocalLengthsMm = focalLengths,
            baseFocalLengthMm = baseFocal,
            sensorWidthMm = sensorWidthMm,
            availableApertures = apertures,
            baseAperture = baseAperture,
            isoRange = isoRange,
            exposureTimeRangeNs = exposureTimeRange,
            minimumFocusDistance = minFocusDist,
            supportsManualSensor = supportsManualSensor,
            supportsManualFocus = supportsManualFocus,
            evRange = evRange,
            evStep = evStep,
            hasFlashUnit = cameraInfo.hasFlashUnit(),
            maxPhotoWidth = maxPhotoSize?.width ?: 0,
            maxPhotoHeight = maxPhotoSize?.height ?: 0,
            supportsHdrExtension = supportsHdrExt,
            supportsNightExtension = supportsNightExt,
            supportsBokehExtension = supportsBokehExt,
            supportedVideoQualities = sortedVideoOptions,
            supportsVideoStabilization = supportsVideoStab,
            supportsOpticalStabilization = supportsOis,
            isMultiCamera = isMultiCamera,
        )
    }
}
