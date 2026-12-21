package io.github.smarttubemobile.ui.downloads

import androidx.lifecycle.ViewModel
import io.github.smarttubemobile.downloads.DownloadRepository
import io.github.smarttubemobile.downloads.VideoDownload
import kotlinx.coroutines.flow.StateFlow

class DownloadsViewModel(private val repository: DownloadRepository) : ViewModel() {
    /** Null until they're read. */
    val downloads: StateFlow<List<VideoDownload>?> = repository.downloads

    fun retry(download: VideoDownload) = repository.retry(download)

    fun remove(download: VideoDownload) = repository.remove(download.video.id)
}
