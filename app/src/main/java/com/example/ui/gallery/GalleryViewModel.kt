package com.example.ui.gallery

import android.app.Application
import android.content.Intent
import android.content.IntentSender
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.camera.CapturedExifData
import com.example.camera.ExifMetadataHelper
import com.example.camera.MediaItem
import com.example.camera.MediaStoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MediaFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
}

data class GalleryUiState(
    val allItems: List<MediaItem> = emptyList(),
    val filter: MediaFilter = MediaFilter.ALL,
    val isLoading: Boolean = true,
    val selectedExif: CapturedExifData? = null,
    val pendingDeleteItem: MediaItem? = null,
    val deletePermissionSender: IntentSender? = null,
    val errorMessage: String? = null,
)

class GalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaStoreRepository(application)

    private val _uiState = MutableStateFlow(GalleryUiState())
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()

    val filteredItems: StateFlow<List<MediaItem>> = _uiState
        .combine(MutableStateFlow(Unit)) { state, _ ->
            when (state.filter) {
                MediaFilter.ALL -> state.allItems
                MediaFilter.PHOTOS -> state.allItems.filter { !it.isVideo }
                MediaFilter.VIDEOS -> state.allItems.filter { it.isVideo }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        refreshMedia()
    }

    fun refreshMedia() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val items = repository.loadCapturedMedia()
            _uiState.update { it.copy(allItems = items, isLoading = false) }
        }
    }

    fun setFilter(filter: MediaFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun loadExifForItem(item: MediaItem) {
        if (item.isVideo) {
            _uiState.update { it.copy(selectedExif = null) }
            return
        }
        viewModelScope.launch {
            val exif = withContext(Dispatchers.IO) {
                ExifMetadataHelper.readExifFromUri(getApplication(), item.uri)
            }
            _uiState.update { it.copy(selectedExif = exif) }
        }
    }

    fun buildShareIntent(item: MediaItem): Intent = repository.buildShareIntent(item)

    fun deleteMedia(item: MediaItem, onDeleted: () -> Unit) {
        viewModelScope.launch {
            when (val res = repository.deleteMedia(item)) {
                is MediaStoreRepository.DeleteResult.Deleted -> {
                    refreshMedia()
                    onDeleted()
                }
                is MediaStoreRepository.DeleteResult.NeedsPermission -> {
                    _uiState.update {
                        it.copy(
                            pendingDeleteItem = item,
                            deletePermissionSender = res.intentSender,
                        )
                    }
                }
                is MediaStoreRepository.DeleteResult.Error -> {
                    _uiState.update { it.copy(errorMessage = res.message) }
                }
            }
        }
    }

    fun onDeletePermissionResult(granted: Boolean, onDeleted: () -> Unit) {
        val pending = _uiState.value.pendingDeleteItem
        _uiState.update { it.copy(pendingDeleteItem = null, deletePermissionSender = null) }
        if (granted && pending != null) {
            deleteMedia(pending, onDeleted)
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
