package com.example.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

object ImageEnhancer {

    /**
     * Decodes [ImageProxy] JPEG bytes, applies upright rotation, optional software ultra-zoom crop,
     * edge-aware noise reduction, luminance unsharp-mask sharpening, and software HDR/Night/Portrait
     * tone processing when hardware extensions aren't active. Writes JPEG to [outputFile].
     */
    fun processAndSaveToTempFile(
        imageProxy: ImageProxy,
        outputFile: File,
        requestedZoom: Float,
        hardwareZoomApplied: Float,
        enhanceZoomSharpness: Boolean,
        mode: CameraMode,
        usingHardwareExtension: Boolean,
    ): Pair<Int, Int> {
        val buffer = imageProxy.planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)

        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("Failed to decode captured JPEG")

        var working = if (rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            val rotated = Bitmap.createBitmap(
                decoded, 0, 0, decoded.width, decoded.height, matrix, true
            )
            if (rotated != decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }

        // Apply digital ultra-zoom crop if requestedZoom exceeds hardware zoom
        val softwareZoomFactor = (requestedZoom / hardwareZoomApplied.coerceAtLeast(1.0f))
            .coerceAtLeast(1.0f)

        if (softwareZoomFactor > 1.03f) {
            val cropW = max((working.width / softwareZoomFactor).roundToInt(), 96)
                .coerceAtMost(working.width)
            val cropH = max((working.height / softwareZoomFactor).roundToInt(), 96)
                .coerceAtMost(working.height)
            val left = ((working.width - cropW) / 2).coerceAtLeast(0)
            val top = ((working.height - cropH) / 2).coerceAtLeast(0)

            val cropped = Bitmap.createBitmap(working, left, top, cropW, cropH)
            if (cropped != working) working.recycle()

            // Progressive 2x upscaling to reduce jagged interpolation artifacts
            val targetMaxDim = 2400
            val aspect = cropW.toFloat() / cropH.toFloat()
            val (finalW, finalH) = if (cropW >= cropH) {
                val w = max(cropW, min(targetMaxDim, working.width.coerceAtLeast(1920)))
                w to (w / aspect).roundToInt().coerceAtLeast(1)
            } else {
                val h = max(cropH, min(targetMaxDim, working.height.coerceAtLeast(1920)))
                (h * aspect).roundToInt().coerceAtLeast(1) to h
            }

            var upscaled = cropped
            if (enhanceZoomSharpness) {
                // Denoise the smaller cropped bitmap BEFORE upscaling so noise isn't enlarged
                val denoised = applyEdgeAwareDenoise(upscaled, strength = min(0.65f, 0.25f + softwareZoomFactor * 0.04f))
                if (denoised != upscaled) upscaled.recycle()
                upscaled = denoised
            }

            while (upscaled.width * 2 < finalW && upscaled.height * 2 < finalH) {
                val step = Bitmap.createScaledBitmap(
                    upscaled,
                    upscaled.width * 2,
                    upscaled.height * 2,
                    true,
                )
                if (step != upscaled) upscaled.recycle()
                upscaled = step
            }

            if (upscaled.width != finalW || upscaled.height != finalH) {
                val finalScaled = Bitmap.createScaledBitmap(upscaled, finalW, finalH, true)
                if (finalScaled != upscaled) upscaled.recycle()
                upscaled = finalScaled
            }

            working = if (enhanceZoomSharpness) {
                val sharpStrength = (0.45f + min(0.65f, softwareZoomFactor * 0.05f))
                val sharpened = applyLuminanceUnsharpMask(upscaled, amount = sharpStrength)
                if (sharpened != upscaled) upscaled.recycle()
                sharpened
            } else {
                upscaled
            }
        } else if (enhanceZoomSharpness && requestedZoom >= 2.0f) {
            // Subtle clarity enhancement on optical/HW zoomed shots too
            val sharpened = applyLuminanceUnsharpMask(working, amount = 0.28f)
            if (sharpened != working) working.recycle()
            working = sharpened
        }

        // Software computational enhancement when vendor hardware extensions aren't available
        if (!usingHardwareExtension) {
            working = when (mode) {
                CameraMode.NIGHT -> {
                    val boosted = applyNightBoostAndDenoise(working)
                    if (boosted != working) working.recycle()
                    boosted
                }
                CameraMode.HDR -> {
                    val hdr = applyHdrToneCurve(working)
                    if (hdr != working) working.recycle()
                    hdr
                }
                CameraMode.PORTRAIT -> {
                    val portrait = applyPortraitSubjectFalloff(working)
                    if (portrait != working) working.recycle()
                    portrait
                }
                else -> working
            }
        }

        val finalWidth = working.width
        val finalHeight = working.height

        FileOutputStream(outputFile).use { out ->
            working.compress(Bitmap.CompressFormat.JPEG, 96, out)
            out.flush()
        }
        working.recycle()

        return finalWidth to finalHeight
    }

    /**
     * Fast 3x3 edge-preserving bilateral-style denoise in RGB space.
     * Smooths flat/noisy pixels while preserving high-contrast edges.
     */
    private fun applyEdgeAwareDenoise(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 4 || h < 4) return src
        val pixels = IntArray(w * h)
        val out = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val lumaThreshold = (18 + (strength * 34)).roundToInt()

        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    out[rowOffset + x] = pixels[rowOffset + x]
                    continue
                }
                val center = pixels[rowOffset + x]
                val cR = (center shr 16) and 0xFF
                val cG = (center shr 8) and 0xFF
                val cB = center and 0xFF
                val cLuma = (cR * 77 + cG * 150 + cB * 29) shr 8

                var sumR = cR * 2
                var sumG = cG * 2
                var sumB = cB * 2
                var weightSum = 2

                for (dy in -1..1) {
                    val nRow = (y + dy) * w
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val n = pixels[nRow + x + dx]
                        val nR = (n shr 16) and 0xFF
                        val nG = (n shr 8) and 0xFF
                        val nB = n and 0xFF
                        val nLuma = (nR * 77 + nG * 150 + nB * 29) shr 8
                        if (abs(nLuma - cLuma) <= lumaThreshold) {
                            sumR += nR
                            sumG += nG
                            sumB += nB
                            weightSum++
                        }
                    }
                }

                val r = (sumR / weightSum).coerceIn(0, 255)
                val g = (sumG / weightSum).coerceIn(0, 255)
                val b = (sumB / weightSum).coerceIn(0, 255)
                out[rowOffset + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Luminance-only Unsharp Mask: sharpens detail without amplifying chromatic noise.
     */
    private fun applyLuminanceUnsharpMask(src: Bitmap, amount: Float): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 4 || h < 4) return src
        val pixels = IntArray(w * h)
        val out = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = (r * 77 + g * 150 + b * 29) shr 8
        }

        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    out[idx] = pixels[idx]
                    continue
                }
                val blurLuma = (
                    luma[idx - w - 1] + luma[idx - w] * 2 + luma[idx - w + 1] +
                        luma[idx - 1] * 2 + luma[idx] * 4 + luma[idx + 1] * 2 +
                        luma[idx + w - 1] + luma[idx + w] * 2 + luma[idx + w + 1]
                    ) shr 4

                val diff = luma[idx] - blurLuma
                // Threshold tiny diffs (noise floor) while boosting true edge contrast
                val delta = if (abs(diff) > 3) (diff * amount).roundToInt() else 0

                val p = pixels[idx]
                val r = (((p shr 16) and 0xFF) + delta).coerceIn(0, 255)
                val g = (((p shr 8) and 0xFF) + delta).coerceIn(0, 255)
                val b = ((p and 0xFF) + delta).coerceIn(0, 255)
                out[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyNightBoostAndDenoise(src: Bitmap): Bitmap {
        val denoised = applyEdgeAwareDenoise(src, strength = 0.75f)
        val w = denoised.width
        val h = denoised.height
        val pixels = IntArray(w * h)
        denoised.getPixels(pixels, 0, w, 0, 0, w, h)

        val lut = IntArray(256) { i ->
            val norm = i / 255.0
            // Shadow-lifting gamma curve preserving highlights
            val lifted = norm.pow(0.76) * 255.0
            lifted.roundToInt().coerceIn(0, 255)
        }

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = lut[(p shr 16) and 0xFF]
            val g = lut[(p shr 8) and 0xFF]
            val b = lut[p and 0xFF]
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val result = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        if (denoised != src) denoised.recycle()
        return result
    }

    private fun applyHdrToneCurve(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // Filmic S-curve + shadow lift for balanced dynamic range
        val lut = IntArray(256) { i ->
            val x = i / 255.0
            val shadowLift = x + 0.10 * x * (1.0 - x) * (1.0 - x)
            val sCurve = shadowLift * shadowLift * (3.0 - 2.0 * shadowLift)
            val blended = 0.65 * shadowLift + 0.35 * sCurve
            (blended * 255.0).roundToInt().coerceIn(0, 255)
        }

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = lut[(p shr 16) and 0xFF]
            val g = lut[(p shr 8) and 0xFF]
            val b = lut[p and 0xFF]
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyPortraitSubjectFalloff(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        val out = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val cx = w / 2f
        val cy = h / 2f
        val maxR = sqrt(cx * cx + cy * cy).coerceAtLeast(1f)

        // Downscaled box blur copy for fast background bokeh blend
        val small = Bitmap.createScaledBitmap(src, max(w / 10, 8), max(h / 10, 8), true)
        val blurred = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()
        val blurPixels = IntArray(w * h)
        blurred.getPixels(blurPixels, 0, w, 0, 0, w, h)
        blurred.recycle()

        for (y in 0 until h) {
            val rowOffset = y * w
            val dy = (y - cy) / maxR
            for (x in 0 until w) {
                val dx = (x - cx) / maxR
                val dist = sqrt(dx * dx + dy * dy)
                // Keep center crisp (dist <= 0.38), smoothly blend outer perimeter
                val blurFactor = ((dist - 0.36f) / 0.48f).coerceIn(0f, 0.85f)
                val idx = rowOffset + x
                val p = pixels[idx]
                if (blurFactor <= 0.01f) {
                    out[idx] = p
                } else {
                    val bp = blurPixels[idx]
                    val inv = 1f - blurFactor
                    val vignette = 1f - blurFactor * 0.12f
                    val r = ((((p shr 16) and 0xFF) * inv + ((bp shr 16) and 0xFF) * blurFactor) * vignette)
                        .roundToInt().coerceIn(0, 255)
                    val g = ((((p shr 8) and 0xFF) * inv + ((bp shr 8) and 0xFF) * blurFactor) * vignette)
                        .roundToInt().coerceIn(0, 255)
                    val b = (((p and 0xFF) * inv + (bp and 0xFF) * blurFactor) * vignette)
                        .roundToInt().coerceIn(0, 255)
                    out[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
