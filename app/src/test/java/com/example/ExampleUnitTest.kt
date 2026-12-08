package com.example

import com.example.camera.CameraViewModel
import com.example.camera.ExifMetadataHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun logarithmicZoomMappingIsAccurate() {
        val minZoom = 0.6f
        val fMin = CameraViewModel.zoomToSliderFraction(minZoom, minZoom)
        val f10 = CameraViewModel.zoomToSliderFraction(10f, minZoom)
        val f100 = CameraViewModel.zoomToSliderFraction(100f, minZoom)

        assertEquals(0f, fMin, 0.001f)
        assertEquals(0.55f, f10, 0.001f)
        assertEquals(1f, f100, 0.001f)

        assertEquals(minZoom, CameraViewModel.sliderFractionToZoom(0f, minZoom), 0.01f)
        assertEquals(10f, CameraViewModel.sliderFractionToZoom(0.55f, minZoom), 0.05f)
        assertEquals(100f, CameraViewModel.sliderFractionToZoom(1f, minZoom), 0.1f)
    }

    @Test
    fun exifFormattingMatchesDslrConventions() {
        assertEquals("1/250s", ExifMetadataHelper.formatShutterSpeed(4_000_000L))
        assertEquals("1.0s", ExifMetadataHelper.formatShutterSpeed(1_000_000_000L))
        assertEquals("f/1.8", ExifMetadataHelper.formatAperture(1.8f))
        assertEquals("5.4mm (135mm eq.)", ExifMetadataHelper.formatFocalLength(5.4f, 135))
        assertEquals(118, ExifMetadataHelper.compute35mmEquivalent(4.7f, 6.4f, 4.46f))
    }
}
