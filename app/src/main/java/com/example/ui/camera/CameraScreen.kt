package com.example.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.camera.CameraMode
import com.example.camera.CameraViewModel
import com.example.camera.FlashMode
import com.example.camera.FocusReticleState
import com.example.camera.TimerOption
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CrispWhite
import com.example.ui.theme.DarkroomSurface
import com.example.ui.theme.ElevatedSlate
import com.example.ui.theme.EmeraldLock
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.SubtleBorder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenGallery: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        hasAudioPermission = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
        viewModel.refreshLatestMedia()
    }

    DisposableEffect(Unit) {
        viewModel.startLevelSensor()
        onDispose { viewModel.stopLevelSensor() }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val telemetry by viewModel.liveTelemetry.collectAsStateWithLifecycle()
    val currentZoom by viewModel.currentZoom.collectAsStateWithLifecycle()
    val extraDigitalZoom by viewModel.extraDigitalZoom.collectAsStateWithLifecycle()
    val usingGlZoomEffect by viewModel.usingGlZoomEffect.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    val isRecordingPaused by viewModel.isRecordingPaused.collectAsStateWithLifecycle()
    val recordingDurationNs by viewModel.recordingDurationNs.collectAsStateWithLifecycle()
    val activeExtensionLabel by viewModel.activeExtensionLabel.collectAsStateWithLifecycle()
    val effectiveVideoQuality by viewModel.effectiveVideoQuality.collectAsStateWithLifecycle()

    if (!hasCameraPermission) {
        PermissionGateScreen(
            onGrantClick = {
                cameraPermissionLauncher.launch(
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                )
            },
            onOpenGallery = onOpenGallery,
        )
        return
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(hasCameraPermission, lifecycleOwner) {
        if (hasCameraPermission) {
            viewModel.bindCamera(lifecycleOwner, previewView)
        }
    }

    val shutterFlashAlpha by animateFloatAsState(
        targetValue = if (System.currentTimeMillis() - uiState.shutterFlashTrigger < 120L) 0.45f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "shutterFlash",
    )

    Scaffold(
        containerColor = ObsidianBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            // Live Camera Viewfinder with Pinch-to-Zoom and Tap-to-Focus
            val fallbackPreviewScale = if (!usingGlZoomEffect) extraDigitalZoom else 1.0f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (abs(zoom - 1f) > 0.005f) {
                                viewModel.onPinchZoom(zoom)
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            viewModel.tapToFocus(offset.x, offset.y)
                        }
                    },
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = fallbackPreviewScale
                            scaleY = fallbackPreviewScale
                        },
                )

                // Rule-of-Thirds Grid & Live Accelerometer Spirit Level
                if (uiState.showGridAndLevel) {
                    GridAndSpiritLevelOverlay(
                        horizonAngleDeg = uiState.horizonAngleDeg,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Focus Reticle
                uiState.focusReticle?.let { reticle ->
                    TapToFocusReticle(reticle = reticle)
                }

                // Shutter flash blink
                if (shutterFlashAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(CrispWhite.copy(alpha = shutterFlashAlpha))
                    )
                }
            }

            // Top DSLR Toolbar + Telemetry Strip + Zoom Minimap
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 12.dp, end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TopCameraBar(
                    flashMode = uiState.flashMode,
                    hasFlashUnit = capabilities.hasFlashUnit,
                    timerOption = uiState.timerOption,
                    showGridAndLevel = uiState.showGridAndLevel,
                    showProControls = uiState.showProControls,
                    isVideoMode = uiState.mode == CameraMode.VIDEO,
                    videoQualityLabel = effectiveVideoQuality?.label ?: "Video",
                    stabilizationOn = uiState.videoStabilizationEnabled && capabilities.supportsVideoStabilization,
                    isRecording = isRecording,
                    onCycleFlash = viewModel::cycleFlash,
                    onCycleTimer = viewModel::cycleTimer,
                    onToggleGrid = viewModel::toggleGridAndLevel,
                    onTogglePro = viewModel::toggleProControls,
                    onOpenVideoQuality = { viewModel.setShowVideoQualitySheet(true) },
                    onOpenHardwareInfo = { viewModel.setShowHardwareSheet(true) },
                )

                Spacer(modifier = Modifier.height(8.dp))

                LiveExposureTelemetryStrip(
                    telemetry = telemetry,
                    currentZoom = currentZoom,
                    maxHardwareZoom = capabilities.maxHardwareZoom,
                    activeExtensionLabel = activeExtensionLabel,
                )

                // Video recording elapsed timer badge
                AnimatedVisibility(visible = isRecording) {
                    RecordingTimerBadge(
                        durationNs = recordingDurationNs,
                        isPaused = isRecordingPaused,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            // Zoom Minimap PiP when >= 5x
            AnimatedVisibility(
                visible = currentZoom >= 5.0f,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 112.dp, start = 14.dp),
            ) {
                ZoomMinimapPip(currentZoom = currentZoom)
            }

            // Self-timer huge countdown overlay
            if (uiState.countdownRemaining > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(120.dp)
                        .clip(CircleShape)
                        .background(ObsidianBlack.copy(alpha = 0.65f))
                        .border(2.dp, AmberGold, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = uiState.countdownRemaining.toString(),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 54.sp),
                        color = AmberGold,
                    )
                }
            }

            // Toast notification for saved EXIF / Video
            AnimatedVisibility(
                visible = uiState.capturedToastMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianBlack.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, EmeraldLock),
                ) {
                    Text(
                        text = uiState.capturedToastMessage.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldLock,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }

            // Bottom Control Dock (Pro Drawer + Zoom Slider + Mode Carousel + Shutter Dock)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(ObsidianBlack.copy(alpha = 0.58f))
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnimatedVisibility(visible = uiState.showProControls && uiState.mode != CameraMode.VIDEO) {
                    ProManualControlsPanel(
                        capabilities = capabilities,
                        settings = uiState.manualSettings,
                        onUpdate = viewModel::updateManualSettings,
                        onReset = viewModel::resetManualSettings,
                    )
                }

                UltraZoomControlDeck(
                    currentZoom = currentZoom,
                    minHardwareZoom = capabilities.minHardwareZoom,
                    maxHardwareZoom = capabilities.maxHardwareZoom,
                    onSelectZoom = viewModel::setZoom,
                )

                CameraModeCarousel(
                    selectedMode = uiState.mode,
                    enabled = !isRecording,
                    onSelectMode = { mode ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.selectMode(mode)
                    },
                )

                BottomShutterDock(
                    mode = uiState.mode,
                    isCapturing = uiState.isCapturing,
                    isRecording = isRecording,
                    isRecordingPaused = isRecordingPaused,
                    latestMediaUri = uiState.latestMediaItem?.uri,
                    onShutterClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.onShutterPressed(
                            hasAudioPermission = hasAudioPermission,
                            onRequestAudioPermission = {
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                        )
                    },
                    onPauseResumeClick = viewModel::togglePauseRecording,
                    onGalleryClick = onOpenGallery,
                    onSwitchCameraClick = viewModel::switchCamera,
                )
            }

            // Error Snackbar
            uiState.errorMessage?.let { errorMsg ->
                Snackbar(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 110.dp, start = 16.dp, end = 16.dp),
                    action = {
                        TextButton(onClick = viewModel::clearError) {
                            Text("Dismiss", color = AmberGold)
                        }
                    },
                ) {
                    Text(errorMsg)
                }
            }
        }
    }

    if (uiState.showHardwareSheet) {
        HardwareCapabilitiesSheet(
            capabilities = capabilities,
            onDismiss = { viewModel.setShowHardwareSheet(false) },
        )
    }

    if (uiState.showVideoQualitySheet) {
        VideoQualityPickerSheet(
            options = capabilities.supportedVideoQualities,
            selectedOption = effectiveVideoQuality,
            stabilizationEnabled = uiState.videoStabilizationEnabled,
            supportsStabilization = capabilities.supportsVideoStabilization,
            onSelectOption = viewModel::selectVideoQuality,
            onToggleStabilization = viewModel::toggleVideoStabilization,
            onDismiss = { viewModel.setShowVideoQualitySheet(false) },
        )
    }
}

@Composable
private fun TopCameraBar(
    flashMode: FlashMode,
    hasFlashUnit: Boolean,
    timerOption: TimerOption,
    showGridAndLevel: Boolean,
    showProControls: Boolean,
    isVideoMode: Boolean,
    videoQualityLabel: String,
    stabilizationOn: Boolean,
    isRecording: Boolean,
    onCycleFlash: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleGrid: () -> Unit,
    onTogglePro: () -> Unit,
    onOpenVideoQuality: () -> Unit,
    onOpenHardwareInfo: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = ObsidianBlack.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onCycleFlash,
                enabled = hasFlashUnit,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("flash_button"),
            ) {
                Icon(
                    imageVector = when (flashMode) {
                        FlashMode.OFF -> Icons.Default.FlashOff
                        FlashMode.AUTO -> Icons.Default.FlashAuto
                        FlashMode.ON -> Icons.Default.FlashOn
                        FlashMode.TORCH -> Icons.Default.Highlight
                    },
                    contentDescription = stringResource(R.string.cd_flash_toggle),
                    tint = if (flashMode == FlashMode.OFF) MutedSilver else AmberGold,
                )
            }

            if (isVideoMode) {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = !isRecording, onClick = onOpenVideoQuality)
                        .testTag("video_quality_button"),
                    shape = RoundedCornerShape(16.dp),
                    color = ElevatedSlate,
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = AmberGold,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = videoQualityLabel + if (stabilizationOn) " • STAB" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = CrispWhite,
                        )
                    }
                }
            } else {
                IconButton(
                    onClick = onCycleTimer,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("timer_button"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = stringResource(R.string.cd_timer_toggle),
                            tint = if (timerOption == TimerOption.OFF) MutedSilver else AmberGold,
                            modifier = Modifier.size(20.dp),
                        )
                        if (timerOption != TimerOption.OFF) {
                            Text(
                                text = timerOption.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGold,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onTogglePro,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("pro_toggle_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.cd_pro_controls),
                        tint = if (showProControls) AmberGold else MutedSilver,
                    )
                }
            }

            IconButton(
                onClick = onToggleGrid,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("grid_button"),
            ) {
                Icon(
                    imageVector = if (showGridAndLevel) Icons.Default.GridOn else Icons.Default.GridOff,
                    contentDescription = stringResource(R.string.cd_grid_toggle),
                    tint = if (showGridAndLevel) OpticalCyan else MutedSilver,
                )
            }

            IconButton(
                onClick = onOpenHardwareInfo,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("hardware_info_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = stringResource(R.string.cd_hardware_info),
                    tint = CrispWhite,
                )
            }
        }
    }
}

@Composable
private fun RecordingTimerBadge(
    durationNs: Long,
    isPaused: Boolean,
    modifier: Modifier = Modifier,
) {
    val totalSec = TimeUnit.NANOSECONDS.toSeconds(durationNs)
    val mins = totalSec / 60
    val secs = totalSec % 60
    val formatted = String.format(Locale.US, "%02d:%02d", mins, secs)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = CinemaRed.copy(alpha = 0.9f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isPaused) AmberGold else CrispWhite)
            )
            Text(
                text = if (isPaused) "PAUSED $formatted" else "REC $formatted",
                style = MaterialTheme.typography.labelMedium,
                color = CrispWhite,
            )
        }
    }
}

@Composable
private fun CameraModeCarousel(
    selectedMode: CameraMode,
    enabled: Boolean,
    onSelectMode: (CameraMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CameraMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) AmberGold.copy(alpha = 0.2f) else Color.Transparent)
                    .border(
                        width = 1.dp,
                        color = if (selected) AmberGold else Color.Transparent,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .clickable(enabled = enabled) { onSelectMode(mode) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("mode_${mode.name.lowercase()}"),
            ) {
                Text(
                    text = mode.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) AmberGold else MutedSilver,
                )
            }
        }
    }
}

@Composable
private fun BottomShutterDock(
    mode: CameraMode,
    isCapturing: Boolean,
    isRecording: Boolean,
    isRecordingPaused: Boolean,
    latestMediaUri: android.net.Uri?,
    onShutterClick: () -> Unit,
    onPauseResumeClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onSwitchCameraClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Gallery Thumbnail Button
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(ElevatedSlate)
                .border(1.5.dp, SubtleBorder, RoundedCornerShape(14.dp))
                .clickable(enabled = !isRecording, onClick = onGalleryClick)
                .testTag("gallery_button"),
            contentAlignment = Alignment.Center,
        ) {
            if (latestMediaUri != null) {
                AsyncImage(
                    model = latestMediaUri,
                    contentDescription = stringResource(R.string.cd_gallery_button),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = stringResource(R.string.cd_gallery_button),
                    tint = CrispWhite,
                )
            }
        }

        // Tactile DSLR Shutter / Video Record Button
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .border(3.5.dp, if (mode == CameraMode.VIDEO) CinemaRed else CrispWhite, CircleShape)
                .clickable(enabled = !isCapturing, onClick = onShutterClick)
                .testTag("shutter_button"),
            contentAlignment = Alignment.Center,
        ) {
            if (isCapturing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    color = AmberGold,
                    strokeWidth = 3.dp,
                )
            } else if (mode == CameraMode.VIDEO) {
                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(CinemaRed)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(CinemaRed)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(CrispWhite)
                        .border(2.dp, ObsidianBlack.copy(alpha = 0.2f), CircleShape)
                )
            }
        }

        // Right Button: Pause/Resume during video, otherwise Switch Camera
        if (isRecording) {
            IconButton(
                onClick = onPauseResumeClick,
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(ElevatedSlate)
                    .border(1.dp, SubtleBorder, CircleShape)
                    .testTag("pause_resume_button"),
            ) {
                Icon(
                    imageVector = if (isRecordingPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = if (isRecordingPaused) "Resume recording" else "Pause recording",
                    tint = AmberGold,
                )
            }
        } else {
            IconButton(
                onClick = onSwitchCameraClick,
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(ElevatedSlate)
                    .border(1.dp, SubtleBorder, CircleShape)
                    .testTag("switch_camera_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Cameraswitch,
                    contentDescription = stringResource(R.string.cd_switch_camera),
                    tint = CrispWhite,
                )
            }
        }
    }
}

@Composable
private fun GridAndSpiritLevelOverlay(
    horizonAngleDeg: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val lineColor = CrispWhite.copy(alpha = 0.22f)
        // Rule of thirds
        drawLine(lineColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.5f)
        drawLine(lineColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), 1.5f)
        drawLine(lineColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.5f)
        drawLine(lineColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), 1.5f)

        // Center spirit level
        val cx = size.width / 2f
        val cy = size.height / 2f
        val isLevel = abs(horizonAngleDeg) < 1.8f
        val levelColor = if (isLevel) EmeraldLock else CrispWhite.copy(alpha = 0.6f)

        // Reference horizontal ticks
        drawLine(CrispWhite.copy(alpha = 0.35f), Offset(cx - 56f, cy), Offset(cx - 32f, cy), 2f)
        drawLine(CrispWhite.copy(alpha = 0.35f), Offset(cx + 32f, cy), Offset(cx + 56f, cy), 2f)

        val rad = Math.toRadians(horizonAngleDeg.toDouble())
        val dx = (cos(rad) * 28.0).toFloat()
        val dy = (sin(rad) * 28.0).toFloat()
        drawLine(
            color = levelColor,
            start = Offset(cx - dx, cy - dy),
            end = Offset(cx + dx, cy + dy),
            strokeWidth = if (isLevel) 3.5f else 2f,
        )
    }
}

@Composable
private fun TapToFocusReticle(reticle: FocusReticleState) {
    val ringColor = when (reticle.locked) {
        true -> EmeraldLock
        false -> AmberGold
        null -> OpticalCyan
    }
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (reticle.x - 36f).roundToInt(),
                    y = (reticle.y - 36f).roundToInt(),
                )
            }
            .size(72.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                color = ringColor,
                style = Stroke(width = 3f),
                size = Size(size.width, size.height),
            )
            drawCircle(
                color = ringColor,
                radius = 4f,
                center = Offset(size.width / 2f, size.height / 2f),
            )
        }
    }
}

@Composable
private fun PermissionGateScreen(
    onGrantClick: () -> Unit,
    onOpenGallery: () -> Unit,
) {
    Scaffold(containerColor = ObsidianBlack) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = DarkroomSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(AmberGold.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = AmberGold,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.permission_camera_title),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.permission_camera_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MutedSilver,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = onGrantClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberGold,
                            contentColor = ObsidianBlack,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("grant_camera_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.permission_grant),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    TextButton(onClick = onOpenGallery) {
                        Text("Open Offline Gallery", color = OpticalCyan)
                    }
                }
            }
        }
    }
}
