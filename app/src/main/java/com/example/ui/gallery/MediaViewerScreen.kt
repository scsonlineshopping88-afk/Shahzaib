package com.example.ui.gallery

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.camera.CapturedExifData
import com.example.camera.ExifMetadataHelper
import com.example.camera.MediaItem
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CrispWhite
import com.example.ui.theme.DarkroomSurface
import com.example.ui.theme.ElevatedSlate
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.SubtleBorder
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    mediaItem: MediaItem,
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showExifSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val recoverableDeleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        viewModel.onDeletePermissionResult(res.resultCode == Activity.RESULT_OK, onBack)
    }

    LaunchedEffect(uiState.deletePermissionSender) {
        uiState.deletePermissionSender?.let { sender ->
            recoverableDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    LaunchedEffect(mediaItem.uri) {
        viewModel.loadExifForItem(mediaItem)
    }

    Scaffold(
        containerColor = ObsidianBlack,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = mediaItem.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("viewer_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    if (!mediaItem.isVideo) {
                        IconButton(
                            onClick = { showExifSheet = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("exif_info_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = stringResource(R.string.cd_exif_info),
                                tint = OpticalCyan,
                            )
                        }
                    }
                    IconButton(
                        onClick = { context.startActivity(viewModel.buildShareIntent(mediaItem)) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("share_media_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = stringResource(R.string.cd_share_media),
                            tint = CrispWhite,
                        )
                    }
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_media_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.cd_delete_media),
                            tint = CinemaRed,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DarkroomSurface.copy(alpha = 0.9f),
                    titleContentColor = CrispWhite,
                    navigationIconContentColor = CrispWhite,
                ),
            )
        },
        bottomBar = {
            if (!mediaItem.isVideo && uiState.selectedExif != null) {
                val exif = uiState.selectedExif!!
                Surface(
                    color = DarkroomSurface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExifQuickChip("ISO", exif.iso?.toString() ?: "—")
                        ExifQuickChip("SHUTTER", ExifMetadataHelper.formatShutterSpeed(exif.exposureTimeNs))
                        ExifQuickChip("APERTURE", ExifMetadataHelper.formatAperture(exif.aperture))
                        ExifQuickChip(
                            "FOCAL",
                            exif.equivalent35mmMm?.let { "${it}mm" }
                                ?: exif.focalLengthMm?.let { String.format(Locale.US, "%.1fmm", it) }
                                ?: "—",
                        )
                        ExifQuickChip("ZOOM", String.format(Locale.US, "%.1fx", exif.digitalZoomRatio))
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            if (mediaItem.isVideo) {
                ExoVideoPlayerView(
                    mediaItem = mediaItem,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                ZoomablePhotoView(
                    mediaItem = mediaItem,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (showExifSheet && uiState.selectedExif != null) {
        ExifMetadataBottomSheet(
            mediaItem = mediaItem,
            exif = uiState.selectedExif!!,
            onDismiss = { showExifSheet = false },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = DarkroomSurface,
            title = { Text("Delete ${if (mediaItem.isVideo) "Video" else "Photo"}?") },
            text = {
                Text(
                    "This permanently removes ${mediaItem.displayName} from your phone storage.",
                    color = MutedSilver,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteMedia(mediaItem, onBack)
                    },
                ) {
                    Text("Delete", color = CinemaRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = CrispWhite)
                }
            },
        )
    }
}

@Composable
private fun ZoomablePhotoView(
    mediaItem: MediaItem,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 12f)
                    scale = nextScale
                    offset = if (nextScale > 1f) {
                        offset + pan
                    } else {
                        Offset.Zero
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = 1f
                        offset = Offset.Zero
                    }
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = mediaItem.uri,
            contentDescription = mediaItem.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

@Composable
private fun ExoVideoPlayerView(
    mediaItem: MediaItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val exoPlayer = remember(mediaItem.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(Media3Item.fromUri(mediaItem.uri))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun ExifQuickChip(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MutedSilver,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = AmberGold,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExifMetadataBottomSheet(
    mediaItem: MediaItem,
    exif: CapturedExifData,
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Camera, contentDescription = null, tint = AmberGold)
                Text(
                    text = "Saved Photo EXIF Metadata",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            HorizontalDivider(color = SubtleBorder)

            ExifDetailRow("ISO Sensitivity", exif.iso?.let { "ISO $it" } ?: "Not recorded")
            ExifDetailRow("Shutter Speed", ExifMetadataHelper.formatShutterSpeed(exif.exposureTimeNs))
            ExifDetailRow("Aperture", ExifMetadataHelper.formatAperture(exif.aperture))
            ExifDetailRow(
                "Focal Length",
                ExifMetadataHelper.formatFocalLength(exif.focalLengthMm, exif.equivalent35mmMm),
            )
            ExifDetailRow(
                "Zoom Ratio",
                String.format(Locale.US, "%.2fx", exif.digitalZoomRatio),
            )
            ExifDetailRow(
                "Exposure Mode",
                "${if (exif.isManualExposure) "Manual" else "Auto"} (${String.format(Locale.US, "%+.1f EV", exif.exposureBiasEv)})",
            )
            ExifDetailRow("Flash", if (exif.flashFired) "Fired" else "Did not fire")
            ExifDetailRow("White Balance", if (exif.whiteBalanceAuto) "Auto" else "Manual")
            ExifDetailRow(
                "Resolution",
                "${exif.width.takeIf { it > 0 } ?: mediaItem.width} × ${exif.height.takeIf { it > 0 } ?: mediaItem.height}",
            )
            ExifDetailRow(
                "File Size",
                String.format(Locale.US, "%.2f MB", mediaItem.sizeBytes / (1024.0 * 1024.0)),
            )
            ExifDetailRow("Device", "${exif.make} ${exif.model}".trim())
            if (exif.dateTimeFormatted.isNotBlank()) {
                ExifDetailRow("Captured", exif.dateTimeFormatted)
            }
            exif.userComment?.let { comment ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ElevatedSlate,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = comment,
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalCyan,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ExifDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MutedSilver,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = CrispWhite,
        )
    }
}
