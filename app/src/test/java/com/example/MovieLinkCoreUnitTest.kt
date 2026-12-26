package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.files.SafMoviePickerHelper
import com.example.model.MovieInfo
import com.example.model.RelayConfig
import com.example.model.RelayUrlValidator
import com.example.model.VideoCompatibility
import com.example.network.RelayProtocol
import com.example.service.MovieLinkForegroundService
import com.example.utils.Formatters
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MovieLinkCoreUnitTest {

  @Test
  fun `relay config and validator enforce HTTPS in release and allow local dev HTTP only in debug`() {
    assertFalse(RelayConfig().isConfigured)
    assertFalse(RelayConfig("https://your-movielink-relay.example.com").isConfigured)
    assertFalse(RelayConfig("ftp://relay.domain.com").isConfigured)
    assertFalse(RelayConfig("relay.domain.com").isConfigured)
    assertTrue(RelayConfig("https://relay.domain.com").isConfigured)
    assertTrue(RelayConfig("http://10.0.2.2:8080").isConfigured)

    // Release mode (allowLocalHttp = false) rejects ALL http:// including emulator localhost
    assertFalse(RelayUrlValidator.validate("http://10.0.2.2:8080", allowLocalHttp = false).isValid)
    assertFalse(RelayUrlValidator.validate("http://localhost:8080", allowLocalHttp = false).isValid)
    assertFalse(RelayUrlValidator.validate("http://public-relay.com", allowLocalHttp = false).isValid)
    assertTrue(RelayUrlValidator.validate("https://relay.movielink.dev/", allowLocalHttp = false).isValid)

    // Debug mode allows local dev hosts over http://, rejects public cleartext http://
    assertTrue(RelayUrlValidator.validate("http://10.0.2.2:8080", allowLocalHttp = true).isValid)
    assertTrue(RelayUrlValidator.validate("http://localhost:8080", allowLocalHttp = true).isValid)
    assertFalse(RelayUrlValidator.validate("http://public-relay.com", allowLocalHttp = true).isValid)
  }

  @Test
  fun `relay protocol builds stop auth payloads and validates control messages`() {
    val movie =
      MovieInfo(
        id = "1",
        contentUri = Uri.parse("content://media/external/video/1"),
        filename = "Movie.mp4",
        mimeType = "video/mp4",
        formatBadge = "MP4",
        fileSizeBytes = 1048576L,
        sizeFormatted = "1 MB",
        codecLabel = "MP4 • H.264",
        durationFormatted = "00:01:00",
        durationSeconds = 60L,
        resolution = "1080p",
        compatibility = VideoCompatibility.UNIVERSAL_BROWSER,
        compatibilityNote = null,
        hasPersistablePermission = true,
      )

    val regJsonNoKey = RelayProtocol.buildRegisterJson(movie, "none")
    assertFalse(regJsonNoKey.contains("registrationKey"))
    val regJsonWithKey = RelayProtocol.buildRegisterJson(movie, "secret-key")
    assertTrue(regJsonWithKey.contains("\"registrationKey\":\"secret-key\""))

    val stopJson = RelayProtocol.buildStopJson("tok-1", "host-sec-2", "reg-key-3")
    assertTrue(stopJson.contains("\"sessionToken\":\"tok-1\""))
    assertTrue(stopJson.contains("\"hostSecret\":\"host-sec-2\""))
    assertTrue(stopJson.contains("\"registrationKey\":\"reg-key-3\""))

    val regControl =
      RelayProtocol.parseIncomingControl(
        """{"type":"session_registered","sessionToken":"abc1234567890123","hostSecret":"sec","publicUrl":"https://r.test/s/abc1234567890123","streamUrl":"https://r.test/stream/abc1234567890123","chunkSizeBytes":65536,"windowBytes":1048576}"""
      )
    assertTrue(regControl is RelayProtocol.IncomingControl.SessionRegistered)
    val registered = regControl as RelayProtocol.IncomingControl.SessionRegistered
    assertEquals("r.test/s/abc1234567890123", registered.session.displayHostPath)
    assertEquals(65536, registered.session.chunkSizeBytes)

    val rangeReq =
      RelayProtocol.parseIncomingControl(
        """{"type":"range_request","requestId":"req-1","start":100,"end":299,"chunkSize":64,"windowBytes":512}"""
      ) as? RelayProtocol.IncomingControl.RangeRequest
    assertNotNull(rangeReq)
    assertEquals(100L, rangeReq!!.start)
    assertEquals(299L, rangeReq.end)

    // Invalid range_request payloads must be ignored
    assertNull(
      RelayProtocol.parseIncomingControl(
        """{"type":"range_request","requestId":"","start":0,"end":100}"""
      )
    )
    assertNull(
      RelayProtocol.parseIncomingControl(
        """{"type":"range_request","requestId":"req-2","start":200,"end":100}"""
      )
    )

    val errControl =
      RelayProtocol.parseIncomingControl(
        """{"type":"error","code":"SESSION_EXPIRED","message":"Expired"}"""
      ) as? RelayProtocol.IncomingControl.Error
    assertEquals("SESSION_EXPIRED", errControl?.code)

    assertNull(RelayProtocol.parseIncomingControl("not-json"))
    assertNull(RelayProtocol.parseIncomingControl("""{"type":"unknown_msg"}"""))
  }

  @Test
  fun `formatters format duration bytes and resolution`() {
    assertEquals("00:00:00", Formatters.formatDuration(-5L))
    assertEquals("01:02:03", Formatters.formatDuration(3723L))
    assertEquals("0 B", Formatters.formatBytes(0L))
    assertEquals("1 KB", Formatters.formatBytes(512L))
    assertEquals("5 MB", Formatters.formatBytes(5L * 1024L * 1024L))
    assertEquals("2.00 GB", Formatters.formatBytes(2L * 1024L * 1024L * 1024L))
    assertEquals("4K", Formatters.formatResolution(3840, 2160))
    assertEquals("1080p", Formatters.formatResolution(1920, 1080))
    assertEquals("720p", Formatters.formatResolution(1280, 720))
    assertEquals("HD", Formatters.formatResolution(0, 0))
  }

  @Test
  fun `saf streamRangeChunks streams exact slice stops on cancel and throws on truncated EOF`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val tempFile = File.createTempFile("movielink_stream_test", ".bin", context.cacheDir)
      try {
        val raw = ByteArray(200) { idx -> (idx % 251).toByte() }
        tempFile.writeBytes(raw)
        val uri = Uri.fromFile(tempFile)

        assertTrue(SafMoviePickerHelper.verifyReadable(context, uri))

        val collected = mutableListOf<Byte>()
        val chunkSizes = mutableListOf<Int>()
        val completed =
          SafMoviePickerHelper.streamRangeChunks(
            context = context,
            uri = uri,
            start = 25L,
            end = 124L,
            chunkSize = 32,
            awaitPermit = { true },
            onChunk = { chunk ->
              chunkSizes.add(chunk.size)
              collected.addAll(chunk.toList())
            },
          )
        assertTrue(completed)
        assertEquals(listOf(32, 32, 32, 4), chunkSizes)
        assertArrayEquals(raw.copyOfRange(25, 125), collected.toByteArray())

        // Verify awaitPermit returning false halts streaming immediately and returns false
        var chunksAfterDeny = 0
        val cancelledResult =
          SafMoviePickerHelper.streamRangeChunks(
            context = context,
            uri = uri,
            start = 0L,
            end = 199L,
            chunkSize = 32,
            awaitPermit = { chunksAfterDeny < 2 },
            onChunk = { chunksAfterDeny += 1 },
          )
        assertFalse(cancelledResult)
        assertEquals(2, chunksAfterDeny)

        // Verify requesting beyond EOF throws IOException instead of silently completing
        try {
          SafMoviePickerHelper.streamRangeChunks(
            context = context,
            uri = uri,
            start = 150L,
            end = 300L,
            chunkSize = 32,
            awaitPermit = { true },
            onChunk = {},
          )
          fail("Expected IOException when range extends past EOF")
        } catch (_: IOException) {
          // Expected
        }
      } finally {
        tempFile.delete()
      }
    }

  @Test
  fun `foreground service handles null restart intent start update and Android 15 timeout safely`() {
    val controller = Robolectric.buildService(MovieLinkForegroundService::class.java).create()
    val service = controller.get()

    val nullResult = service.onStartCommand(null, 0, 1)
    assertEquals(android.app.Service.START_NOT_STICKY, nullResult)

    val startIntent =
      Intent(ApplicationProvider.getApplicationContext(), MovieLinkForegroundService::class.java).apply {
        action = MovieLinkForegroundService.ACTION_START
        putExtra(MovieLinkForegroundService.EXTRA_TITLE, "Streaming")
        putExtra(MovieLinkForegroundService.EXTRA_SUBTITLE, "Movie.mp4")
      }
    val startResult = service.onStartCommand(startIntent, 0, 2)
    assertEquals(android.app.Service.START_NOT_STICKY, startResult)

    service.onTimeout(2, 1)
    controller.destroy()
  }
}
