package com.example

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.model.BrowserStreamState
import com.example.model.MovieInfo
import com.example.model.MovieLinkUiState
import com.example.model.RelayConfig
import com.example.model.ServerState
import com.example.model.StreamSession
import com.example.model.VideoCompatibility
import com.example.network.RelayProtocol
import com.example.ui.screens.ActiveServerScreen
import com.example.ui.screens.BrowserStreamingPlayerScreen
import com.example.ui.screens.HomeHostScreen
import com.example.ui.screens.HostErrorScreen
import com.example.ui.screens.ServerStartingScreen
import com.example.ui.theme.MovieLinkTheme
import com.example.utils.VideoFormatValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ExampleRobolectricTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val sampleMovie =
    MovieInfo(
      id = "content://media/external/video/1",
      contentUri = Uri.parse("content://media/external/video/1"),
      filename = "Dune_Part_Two_2024_1080p.mp4",
      mimeType = "video/mp4",
      formatBadge = "MP4",
      fileSizeBytes = 3_049_426_780L,
      sizeFormatted = "2.84 GB",
      codecLabel = "MP4 • H.264",
      durationFormatted = "02:46:10",
      durationSeconds = 9970L,
      resolution = "1080p",
      compatibility = VideoCompatibility.UNIVERSAL_BROWSER,
      compatibilityNote = null,
      hasPersistablePermission = true,
    )

  @Test
  fun `read app name from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("MovieLink", context.getString(R.string.app_name))
  }

  @Test
  fun `relay protocol encodes binary frame and converts ws urls`() {
    assertEquals("wss://relay.example.org/ws/host", RelayProtocol.toWebSocketUrl("https://relay.example.org/"))
    assertEquals("ws://10.0.2.2:8080/ws/host", RelayProtocol.toWebSocketUrl("http://10.0.2.2:8080"))

    val frame = RelayProtocol.encodeBinaryFrame(RelayProtocol.FRAME_DATA, "req-123", byteArrayOf(1, 2, 3))
    assertEquals(RelayProtocol.FRAME_DATA, frame[0])
    assertEquals(37 + 3, frame.size)
  }

  @Test
  fun `video format validator detects browser compatibility`() {
    val mp4 = VideoFormatValidator.validate("movie.mp4", "video/mp4")
    assertEquals(VideoCompatibility.UNIVERSAL_BROWSER, mp4.compatibility)

    val mkv = VideoFormatValidator.validate("movie.mkv", "video/x-matroska")
    assertEquals(VideoCompatibility.CHROMIUM_MOST_BROWSERS, mkv.compatibility)
  }

  @Test
  fun `home screen renders empty and selected movie states`() {
    var startClicked = false
    composeTestRule.setContent {
      MovieLinkTheme {
        HomeHostScreen(
          uiState =
            MovieLinkUiState(
              selectedMovie = sampleMovie,
              relayConfig = RelayConfig("https://relay.movielink.dev"),
            ),
          onSelectMovieClick = {},
          onRemoveMovieClick = {},
          onConfigureRelayClick = {},
          onStartServerClick = { startClicked = true },
        )
      }
    }

    composeTestRule.onNodeWithText("MovieLink").assertIsDisplayed()
    composeTestRule.onNodeWithText("Server Offline").assertIsDisplayed()
    composeTestRule.onNodeWithText("Dune_Part_Two_2024_1080p.mp4").assertIsDisplayed()
    composeTestRule.onNodeWithTag("select_movie_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("start_server_button").performClick()
    assertTrue(startClicked)
  }

  @Test
  fun `active server screen renders real session link and controls`() {
    val session =
      StreamSession(
        token = "8f4k92abcdefghij",
        hostSecret = "secret",
        publicUrl = "https://relay.movielink.dev/s/8f4k92abcdefghij",
        watchUrl = "https://relay.movielink.dev/s/8f4k92abcdefghij",
        streamUrl = "https://relay.movielink.dev/stream/8f4k92abcdefghij",
        displayHostPath = "relay.movielink.dev/s/8f4k92abcdefghij",
        chunkSizeBytes = 131072,
        windowBytes = 2097152,
      )
    composeTestRule.setContent {
      MovieLinkTheme {
        ActiveServerScreen(
          uiState =
            MovieLinkUiState(
              selectedMovie = sampleMovie,
              serverState = ServerState.Live(session),
              uptimeSeconds = 878L,
            ),
          session = session,
          onCopyLinkClick = {},
          onShareLinkClick = {},
          onOpenInBrowserClick = {},
          onPreviewPlayerClick = {},
          onStopServerClick = {},
        )
      }
    }

    composeTestRule.onNodeWithText("Your Server Is Live").assertIsDisplayed()
    composeTestRule.onNodeWithText("00:14:38").assertIsDisplayed()
    composeTestRule.onNodeWithText("https://relay.movielink.dev/s/8f4k92abcdefghij").assertIsDisplayed()
    composeTestRule.onNodeWithTag("stop_server_button").assertIsDisplayed()
  }

  @Test
  fun `starting and error screens render properly`() {
    composeTestRule.setContent {
      MovieLinkTheme {
        ServerStartingScreen(
          movie = sampleMovie,
          startingState = ServerState.Starting(0.65f, "Registering streaming session"),
          onCancelClick = {},
        )
      }
    }
    composeTestRule.onNodeWithText("Starting Server…").assertIsDisplayed()
    composeTestRule.onNodeWithTag("cancel_starting_button").assertIsDisplayed()
  }

  @Test
  fun `host error screen renders offline message and retry`() {
    composeTestRule.setContent {
      MovieLinkTheme {
        HostErrorScreen(
          errorState = ServerState.Error("Server Offline", "Could not reach relay server."),
          onRetryClick = {},
          onConfigureRelayClick = {},
          onBackHomeClick = {},
        )
      }
    }
    assertEquals(2, composeTestRule.onAllNodesWithText("Server Offline").fetchSemanticsNodes().size)
    composeTestRule.onAllNodesWithText("Server Offline")[1].assertIsDisplayed()
    composeTestRule.onNodeWithTag("host_retry_button").assertIsDisplayed()
  }

  @Test
  fun `browser player renders connection lost state`() {
    composeTestRule.setContent {
      MovieLinkTheme {
        BrowserStreamingPlayerScreen(
          uiState = MovieLinkUiState(selectedMovie = sampleMovie, browserState = BrowserStreamState.CONNECTION_LOST),
          onBackToHost = {},
          onSelectBrowserState = {},
          onRetryConnection = {},
          onTogglePlayPause = {},
          onToggleMute = {},
          onVolumeChange = {},
          onSeekFraction = {},
          onUpdatePlaybackPosition = {},
          onToggleFullscreen = {},
        )
      }
    }
    composeTestRule.onNodeWithText("Connection Lost").assertIsDisplayed()
    composeTestRule.onNodeWithTag("retry_now_button").assertIsDisplayed()
  }
}
