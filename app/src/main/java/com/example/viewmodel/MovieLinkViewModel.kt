package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.example.model.BrowserStreamState
import com.example.model.MovieLinkUiState
import com.example.repository.StreamingRepository
import kotlinx.coroutines.flow.StateFlow

class MovieLinkViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = StreamingRepository.getInstance(application)
  val uiState: StateFlow<MovieLinkUiState> = repository.uiState

  fun onMovieSelected(uri: Uri) = repository.selectMovie(uri)

  fun removeSelectedMovie() = repository.removeSelectedMovie()

  fun openRelayConfigDialog() = repository.openRelayConfigDialog()

  fun dismissRelayConfigDialog() = repository.dismissRelayConfigDialog()

  fun saveRelayConfig(relayBaseUrl: String, hostKey: String) =
    repository.saveRelayConfig(relayBaseUrl, hostKey)

  fun refreshBatteryOptimizationStatus() = repository.refreshBatteryOptimizationStatus()

  fun startServer() = repository.startServer()

  fun cancelStarting() = repository.cancelStarting()

  fun stopServer() = repository.stopServer()

  fun dismissErrorToOffline() = repository.dismissErrorToOffline()

  fun onLinkCopied() = repository.onLinkCopied()

  fun onLinkShared() = repository.onLinkShared()

  fun openBrowserPreview(initialState: BrowserStreamState? = null) =
    repository.openBrowserPreview(initialState)

  fun closeBrowserPreview() = repository.closeBrowserPreview()

  fun setBrowserState(state: BrowserStreamState) = repository.setBrowserState(state)

  fun retryBrowserConnection() = repository.retryBrowserConnection()

  fun togglePlayPause() = repository.togglePlayPause()

  fun toggleMute() = repository.toggleMute()

  fun setVolume(level: Float) = repository.setVolume(level)

  fun seekToFraction(fraction: Float) = repository.seekToFraction(fraction)

  fun updatePlaybackPosition(seconds: Long) = repository.updatePlaybackPosition(seconds)

  fun toggleFullscreen() = repository.toggleFullscreen()
}
