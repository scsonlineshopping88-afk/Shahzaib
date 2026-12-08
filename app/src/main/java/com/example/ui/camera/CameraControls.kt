package com.example.ui.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Hardware
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.camera.CameraHardwareCapabilities
import com.example.camera.CameraViewModel
import com.example.camera.ExifMetadataHelper
import com.example.camera.LiveExposureTelemetry
import com.example.camera.ManualCameraSettings
import com.example.camera.VideoQualityOption
import com.example.ui.theme.AmberGold
import com.example.ui.theme.DarkroomSurface
import com.example.ui.theme.ElevatedSlate
import com.example.ui.theme.EmeraldLock
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.SubtleBorder
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun LiveExposureTelemetryStrip(
    telemetry: LiveExposureTelemetry,
    currentZoom: Float,
    maxHardwareZoom: Float,
    activeExtensionLabel: String?,
    modifier: Modifier = Modifier,
) {
    val isoText = telemetry.iso?.let { "ISO $it" } ?: "ISO —"
    val shutterText = ExifMetadataHelper.formatShutterSpeed(telemetry.exposureTimeNs)
    val apertureText = ExifMetadataHelper.formatAperture(telemetry.aperture)
    val focalText = telemetry.equivalent35mmMm?.let { "${it}mm" } ?: "—"
    val zoomTypeLabel = if (currentZoom <= maxHardwareZoom + 0.05f) "HW" else "ULTRA"

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianBlack.copy(alpha = 0.68f),
        border = BorderStroke(1.dp, SubtleBorder.copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TelemetryDatum(label = isoText, highlight = false)
            TelemetryDot()
            TelemetryDatum(label = shutterText, highlight = false)
            TelemetryDot()
            TelemetryDatum(label = apertureText, highlight = false)
            TelemetryDot()
            TelemetryDatum(label = focalText, highlight = true)
            if (activeExtensionLabel != null) {
                TelemetryDot()
                Text(
                    text = activeExtensionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = OpticalCyan,
                )
            } else {
                TelemetryDot()
                Text(
                    text = zoomTypeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (zoomTypeLabel == "HW") EmeraldLock else AmberGold,
                )
            }
        }
    }
}

@Composable
private fun TelemetryDatum(label: String, highlight: Boolean) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (highlight) AmberGold else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun TelemetryDot() {
    Box(
        modifier = Modifier
            .size(3.dp)
            .clip(CircleShape)
            .background(MutedSilver.copy(alpha = 0.6f))
    )
}

@Composable
fun ZoomMinimapPip(
    currentZoom: Float,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(width = 74.dp, height = 94.dp),
        shape = RoundedCornerShape(10.dp),
        color = ObsidianBlack.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.7f)),
    ) {
        Box(modifier = Modifier.padding(6.dp)) {
            Canvas(modifier = Modifier.matchParentSize()) {
                // Outer 1x frame
                drawRect(
                    color = Color.White.copy(alpha = 0.25f),
                    style = Stroke(width = 1.5f),
                )
                // Crosshair guides
                drawLine(
                    color = Color.White.copy(alpha = 0.15f),
                    start = Offset(size.width / 2f, 0f),
                    end = Offset(size.width / 2f, size.height),
                    strokeWidth = 1f,
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.15f),
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 1f,
                )

                val boxRatio = (1f / currentZoom.coerceAtLeast(1f)).coerceIn(0.06f, 0.9f)
                val bw = size.width * boxRatio
                val bh = size.height * boxRatio
                val left = (size.width - bw) / 2f
                val top = (size.height - bh) / 2f

                drawRect(
                    color = AmberGold,
                    topLeft = Offset(left, top),
                    size = Size(bw, bh),
                    style = Stroke(width = 2.5f),
                )
            }
            Text(
                text = String.format(Locale.US, "%.0fx", currentZoom),
                style = MaterialTheme.typography.labelSmall,
                color = AmberGold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .background(ObsidianBlack.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
fun UltraZoomControlDeck(
    currentZoom: Float,
    minHardwareZoom: Float,
    maxHardwareZoom: Float,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val sliderFraction = CameraViewModel.zoomToSliderFraction(currentZoom, minHardwareZoom)

    val presets = buildList {
        if (minHardwareZoom < 0.85f) add(minHardwareZoom)
        add(1.0f)
        add(2.0f)
        add(5.0f)
        add(10.0f)
        add(30.0f)
        add(100.0f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Preset optical & ultra-zoom pills
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .background(ObsidianBlack.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                .border(1.dp, SubtleBorder, RoundedCornerShape(24.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            presets.forEach { preset ->
                val isSelected = kotlin.math.abs(currentZoom - preset) < (if (preset >= 10f) 1.5f else 0.25f)
                val label = if (preset < 1f) {
                    String.format(Locale.US, "%.1fx", preset)
                } else {
                    "${preset.roundToInt()}x"
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isSelected) AmberGold else Color.Transparent)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectZoom(preset)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected) ObsidianBlack else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Logarithmic 1X - 100X Zoom Slider + Honest HW vs Digital indicator
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ObsidianBlack.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, SubtleBorder.copy(alpha = 0.7f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.width(72.dp)) {
                    Text(
                        text = String.format(Locale.US, "%.1fx", currentZoom),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (currentZoom > maxHardwareZoom + 0.05f) AmberGold else OpticalCyan,
                    )
                    Text(
                        text = if (currentZoom <= maxHardwareZoom + 0.05f) {
                            "HW Zoom"
                        } else {
                            "HW ${String.format(Locale.US, "%.0f", maxHardwareZoom)}x+Crop"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedSilver,
                    )
                }

                Slider(
                    value = sliderFraction,
                    onValueChange = { frac ->
                        val nextZoom = CameraViewModel.sliderFractionToZoom(frac, minHardwareZoom)
                        onSelectZoom(nextZoom)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("zoom_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = AmberGold,
                        activeTrackColor = AmberGold,
                        inactiveTrackColor = ElevatedSlate,
                    ),
                )
            }
        }
    }
}

@Composable
fun ProManualControlsPanel(
    capabilities: CameraHardwareCapabilities,
    settings: ManualCameraSettings,
    onUpdate: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        shape = RoundedCornerShape(18.dp),
        color = DarkroomSurface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = AmberGold,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "PRO MANUAL CONTROLS",
                        style = MaterialTheme.typography.labelLarge,
                        color = AmberGold,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Sharpen+Denoise",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedSilver,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Switch(
                        checked = settings.enhanceZoomSharpness,
                        onCheckedChange = { checked ->
                            onUpdate { it.copy(enhanceZoomSharpness = checked) }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBlack,
                            checkedTrackColor = OpticalCyan,
                        ),
                    )
                    IconButton(
                        onClick = onReset,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Reset manual controls",
                            tint = MutedSilver,
                        )
                    }
                }
            }

            // EV Brightness / Exposure Compensation
            if (capabilities.evRange.lower < capabilities.evRange.upper) {
                val evValue = settings.exposureCompensationIndex * capabilities.evStep
                val evEnabled = settings.isAutoIso && settings.isAutoShutter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = String.format(Locale.US, "EV %+.1f", evValue),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (evEnabled) MaterialTheme.colorScheme.onSurface else MutedSilver,
                        modifier = Modifier.width(74.dp),
                    )
                    Slider(
                        value = settings.exposureCompensationIndex.toFloat(),
                        onValueChange = { v ->
                            onUpdate { it.copy(exposureCompensationIndex = v.roundToInt()) }
                        },
                        valueRange = capabilities.evRange.lower.toFloat()..capabilities.evRange.upper.toFloat(),
                        enabled = evEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ev_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = OpticalCyan,
                            activeTrackColor = OpticalCyan,
                        ),
                    )
                }
            }

            // Manual ISO
            val isoRange = capabilities.isoRange
            if (isoRange != null && capabilities.supportsManualSensor) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AutoToggleChip(
                        label = if (settings.isAutoIso) "ISO AUTO" else "ISO ${settings.manualIso}",
                        isAuto = settings.isAutoIso,
                        onClick = { onUpdate { it.copy(isAutoIso = !it.isAutoIso) } },
                    )
                    Slider(
                        value = settings.manualIso.toFloat(),
                        onValueChange = { v ->
                            onUpdate { it.copy(isAutoIso = false, manualIso = v.roundToInt()) }
                        },
                        valueRange = isoRange.lower.toFloat()..isoRange.upper.toFloat(),
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
                            .testTag("iso_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = AmberGold,
                            activeTrackColor = AmberGold,
                        ),
                    )
                }
            }

            // Manual Shutter Speed (logarithmic scale over exposureTimeRangeNs)
            val expRange = capabilities.exposureTimeRangeNs
            if (expRange != null && capabilities.supportsManualSensor) {
                val minNs = expRange.lower.coerceAtLeast(50_000L)
                val maxNs = expRange.upper.coerceAtMost(2_000_000_000L)
                if (maxNs > minNs) {
                    val currentFrac = (
                        ln(settings.manualShutterNs.coerceIn(minNs, maxNs).toDouble() / minNs) /
                            ln(maxNs.toDouble() / minNs)
                        ).toFloat().coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AutoToggleChip(
                            label = if (settings.isAutoShutter) {
                                "SHUTTER A"
                            } else {
                                ExifMetadataHelper.formatShutterSpeed(settings.manualShutterNs)
                            },
                            isAuto = settings.isAutoShutter,
                            onClick = { onUpdate { it.copy(isAutoShutter = !it.isAutoShutter) } },
                        )
                        Slider(
                            value = currentFrac,
                            onValueChange = { frac ->
                                val ns = (minNs * (maxNs.toDouble() / minNs).pow(frac.toDouble())).toLong()
                                onUpdate { it.copy(isAutoShutter = false, manualShutterNs = ns) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 8.dp)
                                .testTag("shutter_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = AmberGold,
                                activeTrackColor = AmberGold,
                            ),
                        )
                    }
                }
            }

            // Manual Focus
            if (capabilities.supportsManualFocus) {
                val maxFocus = capabilities.minimumFocusDistance
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AutoToggleChip(
                        label = if (settings.isAutoFocus) {
                            "FOCUS AF"
                        } else if (settings.manualFocusDistance < 0.3f) {
                            "MF ∞"
                        } else {
                            String.format(Locale.US, "MF %.1fm", 1f / settings.manualFocusDistance)
                        },
                        isAuto = settings.isAutoFocus,
                        onClick = { onUpdate { it.copy(isAutoFocus = !it.isAutoFocus) } },
                    )
                    Slider(
                        value = settings.manualFocusDistance.coerceIn(0f, maxFocus),
                        onValueChange = { v ->
                            onUpdate { it.copy(isAutoFocus = false, manualFocusDistance = v) }
                        },
                        valueRange = 0f..maxFocus,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
                            .testTag("focus_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = OpticalCyan,
                            activeTrackColor = OpticalCyan,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoToggleChip(
    label: String,
    isAuto: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .width(88.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (isAuto) ElevatedSlate else AmberGold.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, if (isAuto) SubtleBorder else AmberGold),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isAuto) MaterialTheme.colorScheme.onSurface else AmberGold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HardwareCapabilitiesSheet(
    capabilities: CameraHardwareCapabilities,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Hardware, contentDescription = null, tint = AmberGold)
                    Text(
                        text = "Detected Camera Hardware",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            Text(
                text = "All capabilities below are queried directly from this device's Camera2 & CameraX hardware profile.",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedSilver,
            )

            HorizontalDivider(color = SubtleBorder)

            CapabilityRow("Hardware Level", capabilities.hardwareLevelLabel)
            CapabilityRow("Max Photo Resolution", capabilities.maxPhotoMegapixels)
            CapabilityRow(
                "Hardware Optical/Digital Zoom",
                String.format(
                    Locale.US,
                    "%.1fx – %.1fx (100x via super-crop)",
                    capabilities.minHardwareZoom,
                    capabilities.maxHardwareZoom,
                ),
            )
            CapabilityRow(
                "Focal Lengths",
                capabilities.availableFocalLengthsMm.joinToString {
                    String.format(Locale.US, "%.1fmm", it)
                },
            )
            CapabilityRow(
                "Aperture(s)",
                capabilities.availableApertures.joinToString {
                    String.format(Locale.US, "f/%.1f", it)
                },
            )
            CapabilityRow(
                "ISO Range",
                capabilities.isoRange?.let { "${it.lower} – ${it.upper}" } ?: "Auto only",
            )
            CapabilityRow(
                "Shutter Range",
                capabilities.exposureTimeRangeNs?.let {
                    "${ExifMetadataHelper.formatShutterSpeed(it.lower)} – ${ExifMetadataHelper.formatShutterSpeed(it.upper)}"
                } ?: "Auto only",
            )
            CapabilityRow(
                "4K Ultra HD Video",
                if (capabilities.supports4k) "Supported by hardware" else "Not reported on this sensor",
            )
            CapabilityRow(
                "High-Speed 120+ FPS",
                if (capabilities.supports120Fps) "Supported by hardware" else "Not reported on this sensor",
            )
            CapabilityRow(
                "Stabilization",
                buildString {
                    append(if (capabilities.supportsOpticalStabilization) "OIS: Yes" else "OIS: No")
                    append(" • ")
                    append(if (capabilities.supportsVideoStabilization) "EIS/Video Stab: Yes" else "EIS/Video Stab: No")
                },
            )
            CapabilityRow(
                "Extensions (Vendor)",
                "HDR: ${if (capabilities.supportsHdrExtension) "HW" else "SW"} • " +
                    "Night: ${if (capabilities.supportsNightExtension) "HW" else "SW"} • " +
                    "Portrait: ${if (capabilities.supportsBokehExtension) "HW" else "SW"}",
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CapabilityRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MutedSilver,
            modifier = Modifier.weight(0.45f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoQualityPickerSheet(
    options: List<VideoQualityOption>,
    selectedOption: VideoQualityOption?,
    stabilizationEnabled: Boolean,
    supportsStabilization: Boolean,
    onSelectOption: (VideoQualityOption) -> Unit,
    onToggleStabilization: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, tint = AmberGold)
                    Text(
                        text = "Video Resolution & Frame Rate",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("Done")
                }
            }

            if (supportsStabilization) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ElevatedSlate,
                    border = BorderStroke(1.dp, SubtleBorder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "Video Stabilization",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Hardware-supported steady capture (disabled in 120fps)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedSilver,
                            )
                        }
                        Switch(
                            checked = stabilizationEnabled,
                            onCheckedChange = { onToggleStabilization() },
                        )
                    }
                }
            }

            if (options.isEmpty()) {
                Text(
                    text = "Waiting for camera hardware capabilities...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSilver,
                )
            } else {
                options.forEach { option ->
                    val isSelected = selectedOption?.id == option.id
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectOption(option) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) AmberGold.copy(alpha = 0.16f) else ElevatedSlate,
                        border = BorderStroke(1.dp, if (isSelected) AmberGold else SubtleBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (option.isHighSpeed) Icons.Default.AutoAwesome else Icons.Default.HighQuality,
                                    contentDescription = null,
                                    tint = if (isSelected) AmberGold else OpticalCyan,
                                )
                                Column {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isSelected) AmberGold else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "${option.width} × ${option.height}" +
                                            if (option.isHighSpeed) " • High-Speed Hardware" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedSilver,
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = AmberGold,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
