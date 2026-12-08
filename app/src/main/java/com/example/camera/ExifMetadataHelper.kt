package com.example.camera

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

object ExifMetadataHelper {

    private val exifDateFormat = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)

    fun currentExifTimestamp(): String = exifDateFormat.format(Date())

    fun compute35mmEquivalent(
        physicalFocalLengthMm: Float,
        sensorWidthMm: Float,
        zoomRatio: Float = 1.0f,
    ): Int {
        val safeSensorWidth = if (sensorWidthMm > 0.5f) sensorWidthMm else 6.4f
        val cropFactor = 36.0f / safeSensorWidth
        return (physicalFocalLengthMm * cropFactor * zoomRatio).roundToInt().coerceAtLeast(1)
    }

    /**
     * Writes complete, standards-compliant EXIF metadata directly into a saved JPEG file.
     * Must be called before copying the file bytes to MediaStore so every EXIF tag is preserved.
     */
    fun writeExifToFile(file: File, metadata: CapturedExifData) {
        val exif = ExifInterface(file.absolutePath)

        // Core Photographic Exposure Metadata
        metadata.iso?.let { iso ->
            exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, iso.toString())
            @Suppress("DEPRECATION")
            exif.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, iso.toString())
        }

        metadata.exposureTimeNs?.takeIf { it > 0L }?.let { ns ->
            val seconds = ns / 1_000_000_000.0
            exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, String.format(Locale.US, "%.8f", seconds))
            // APEX ShutterSpeedValue = -log2(exposureTime)
            val apexTv = -ln(seconds) / ln(2.0)
            exif.setAttribute(
                ExifInterface.TAG_SHUTTER_SPEED_VALUE,
                "${(apexTv * 1000).roundToInt()}/1000",
            )
        }

        metadata.aperture?.takeIf { it > 0f }?.let { fNum ->
            exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", fNum))
            // APEX ApertureValue = 2 * log2(fNumber)
            val apexAv = 2.0 * (ln(fNum.toDouble()) / ln(2.0))
            exif.setAttribute(
                ExifInterface.TAG_APERTURE_VALUE,
                "${(apexAv * 1000).roundToInt()}/1000",
            )
        }

        metadata.focalLengthMm?.takeIf { it > 0f }?.let { focalMm ->
            val num = (focalMm * 1000f).roundToInt()
            exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$num/1000")
        }

        metadata.equivalent35mmMm?.takeIf { it > 0 }?.let { eq35 ->
            exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, eq35.toString())
        }

        // Zoom & Exposure Bias
        exif.setAttribute(
            ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
            String.format(Locale.US, "%.2f", metadata.digitalZoomRatio.coerceAtLeast(1.0f)),
        )
        val evNum = (metadata.exposureBiasEv * 100f).roundToInt()
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, "$evNum/100")

        exif.setAttribute(
            ExifInterface.TAG_EXPOSURE_MODE,
            if (metadata.isManualExposure) {
                ExifInterface.EXPOSURE_MODE_MANUAL.toString()
            } else {
                ExifInterface.EXPOSURE_MODE_AUTO.toString()
            },
        )
        exif.setAttribute(
            ExifInterface.TAG_WHITE_BALANCE,
            if (metadata.whiteBalanceAuto) {
                ExifInterface.WHITE_BALANCE_AUTO.toString()
            } else {
                ExifInterface.WHITE_BALANCE_MANUAL.toString()
            },
        )
        exif.setAttribute(
            ExifInterface.TAG_FLASH,
            if (metadata.flashFired) "1" else "0",
        )

        // Device, Dimensions & Orientation (bitmap is already rotated upright)
        exif.setAttribute(ExifInterface.TAG_MAKE, metadata.make.ifBlank { Build.MANUFACTURER })
        exif.setAttribute(ExifInterface.TAG_MODEL, metadata.model.ifBlank { Build.MODEL })
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Android Camera Pro")
        exif.setAttribute(ExifInterface.TAG_DATETIME, metadata.dateTimeFormatted)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, metadata.dateTimeFormatted)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, metadata.dateTimeFormatted)
        exif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, metadata.width.toString())
        exif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, metadata.height.toString())
        exif.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, metadata.width.toString())
        exif.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, metadata.height.toString())
        exif.setAttribute(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL.toString(),
        )

        val comment = metadata.userComment ?: buildString {
            append("Mode: ${metadata.captureModeLabel}")
            append(" | Zoom: ${String.format(Locale.US, "%.1fx", metadata.digitalZoomRatio)}")
            append(" (HW ${String.format(Locale.US, "%.1fx", metadata.hardwareZoomUsed)})")
        }
        exif.setAttribute(ExifInterface.TAG_USER_COMMENT, comment)

        exif.saveAttributes()
    }

    fun readExifFromUri(context: Context, uri: Uri): CapturedExifData? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readExifFromExifInterface(ExifInterface(stream))
            }
        }.getOrNull()
    }

    fun readExifFromFile(file: File): CapturedExifData? {
        return runCatching {
            readExifFromExifInterface(ExifInterface(file.absolutePath))
        }.getOrNull()
    }

    fun readExifFromExifInterface(exif: ExifInterface): CapturedExifData {
        @Suppress("DEPRECATION")
        val iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, -1)
            .takeIf { it > 0 }
            ?: exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, -1).takeIf { it > 0 }

        val exposureSec = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
        val exposureNs = if (exposureSec > 0.0) (exposureSec * 1_000_000_000.0).toLong() else null

        val aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
            .takeIf { it > 0.0 }?.toFloat()

        val focalLength = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
            .takeIf { it > 0.0 }?.toFloat()

        val eq35 = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, -1)
            .takeIf { it > 0 }

        val zoomRatio = exif.getAttributeDouble(ExifInterface.TAG_DIGITAL_ZOOM_RATIO, 1.0)
            .toFloat().coerceAtLeast(1.0f)

        val evBias = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, 0.0).toFloat()

        val expMode = exif.getAttributeInt(
            ExifInterface.TAG_EXPOSURE_MODE,
            ExifInterface.EXPOSURE_MODE_AUTO.toInt(),
        )
        val wbMode = exif.getAttributeInt(
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.WHITE_BALANCE_AUTO.toInt(),
        )
        val flashVal = exif.getAttributeInt(ExifInterface.TAG_FLASH, 0)

        val width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
            .takeIf { it > 0 }
            ?: exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0)
        val height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
            .takeIf { it > 0 }
            ?: exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0)

        val dateStr = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            ?: ""

        val make = exif.getAttribute(ExifInterface.TAG_MAKE) ?: Build.MANUFACTURER
        val model = exif.getAttribute(ExifInterface.TAG_MODEL) ?: Build.MODEL
        val comment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT)

        return CapturedExifData(
            iso = iso,
            exposureTimeNs = exposureNs,
            aperture = aperture,
            focalLengthMm = focalLength,
            equivalent35mmMm = eq35,
            digitalZoomRatio = zoomRatio,
            exposureBiasEv = evBias,
            isManualExposure = expMode == ExifInterface.EXPOSURE_MODE_MANUAL.toInt(),
            flashFired = (flashVal and 0x1) == 1,
            whiteBalanceAuto = wbMode == ExifInterface.WHITE_BALANCE_AUTO.toInt(),
            captureModeLabel = comment?.substringAfter("Mode: ")?.substringBefore(" |") ?: "Photo",
            hardwareZoomUsed = 1.0f,
            width = width,
            height = height,
            dateTimeFormatted = dateStr,
            make = make,
            model = model,
            userComment = comment,
        )
    }

    fun formatShutterSpeed(exposureTimeNs: Long?): String {
        if (exposureTimeNs == null || exposureTimeNs <= 0L) return "Auto"
        val seconds = exposureTimeNs / 1_000_000_000.0
        return if (seconds >= 0.5) {
            String.format(Locale.US, "%.1fs", seconds)
        } else {
            val denominator = (1.0 / seconds).roundToInt().coerceAtLeast(1)
            "1/${denominator}s"
        }
    }

    fun formatAperture(aperture: Float?): String {
        return if (aperture != null && aperture > 0f) {
            String.format(Locale.US, "f/%.1f", aperture)
        } else {
            "f/—"
        }
    }

    fun formatFocalLength(focalLengthMm: Float?, eq35Mm: Int?): String {
        if (focalLengthMm == null || focalLengthMm <= 0f) return "—"
        return if (eq35Mm != null && eq35Mm > 0) {
            String.format(Locale.US, "%.1fmm (%dmm eq.)", focalLengthMm, eq35Mm)
        } else {
            String.format(Locale.US, "%.1fmm", focalLengthMm)
        }
    }
}
