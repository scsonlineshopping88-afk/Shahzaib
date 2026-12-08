package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.camera.CameraViewModel
import com.example.ui.camera.CameraScreen
import com.example.ui.gallery.GalleryScreen
import com.example.ui.gallery.GalleryViewModel
import com.example.ui.gallery.MediaViewerScreen
import com.example.ui.theme.AndroidCameraProTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AndroidCameraProTheme {
                CameraProNavHost()
            }
        }
    }
}

@Composable
fun CameraProNavHost() {
    val navController = rememberNavController()
    val cameraViewModel: CameraViewModel = viewModel()
    val galleryViewModel: GalleryViewModel = viewModel()

    NavHost(
        navController = navController,
        startDestination = ROUTE_CAMERA,
    ) {
        composable(ROUTE_CAMERA) {
            CameraScreen(
                viewModel = cameraViewModel,
                onOpenGallery = {
                    galleryViewModel.refreshMedia()
                    navController.navigate(ROUTE_GALLERY)
                },
            )
        }

        composable(ROUTE_GALLERY) {
            GalleryScreen(
                viewModel = galleryViewModel,
                onBack = {
                    cameraViewModel.refreshLatestMedia()
                    navController.popBackStack()
                },
                onMediaClick = { item ->
                    val encoded = Uri.encode(item.uri.toString())
                    navController.navigate("viewer/$encoded")
                },
            )
        }

        composable(
            route = "viewer/{uri}",
            arguments = listOf(navArgument("uri") { type = NavType.StringType }),
        ) { backStackEntry ->
            val encodedUri = backStackEntry.arguments?.getString("uri").orEmpty()
            val targetUri = Uri.decode(encodedUri)
            val allItems by galleryViewModel.filteredItems.collectAsStateWithLifecycle()
            val item = allItems.firstOrNull { it.uri.toString() == targetUri }

            if (item != null) {
                MediaViewerScreen(
                    mediaItem = item,
                    viewModel = galleryViewModel,
                    onBack = { navController.popBackStack() },
                )
            } else {
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    navController.popBackStack()
                }
            }
        }
    }
}

private const val ROUTE_CAMERA = "camera"
private const val ROUTE_GALLERY = "gallery"
