package com.example.network

import com.example.model.MovieInfo
import com.example.model.StreamSession
import org.json.JSONObject

object RelayProtocol {
  const val FRAME_DATA: Byte = 0x01
  const val FRAME_END: Byte = 0x02
  const val FRAME_ERROR: Byte = 0x03
  private const val REQUEST_ID_BYTE_LENGTH = 36
  private const val HEADER_SIZE = 1 + REQUEST_ID_BYTE_LENGTH

  sealed interface IncomingControl {
    data class SessionRegistered(val session: StreamSession) : IncomingControl

    data class RangeRequest(
      val requestId: String,
      val start: Long,
      val end: Long,
      val chunkSize: Int,
      val windowBytes: Int,
    ) : IncomingControl

    data class CreditGrant(val requestId: String, val bytes: Long) : IncomingControl

    data class CancelRequest(val requestId: String) : IncomingControl

    data class Error(val code: String, val message: String) : IncomingControl

    data class Pong(val ts: Long) : IncomingControl
  }

  fun buildRegisterJson(movie: MovieInfo, registrationKey: String): String {
    return JSONObject()
      .apply {
        put("type", "register_session")
        put("filename", movie.filename)
        put("mimeType", movie.mimeType)
        put("fileSizeBytes", movie.fileSizeBytes)
        put("durationSeconds", movie.durationSeconds)
        put("resolution", movie.resolution)
        if (registrationKey.isNotBlank() && registrationKey != "none") {
          put("registrationKey", registrationKey)
        }
      }
      .toString()
  }

  fun buildReconnectJson(
    sessionToken: String,
    hostSecret: String,
    registrationKey: String,
  ): String {
    return JSONObject()
      .apply {
        put("type", "reconnect_session")
        put("sessionToken", sessionToken)
        put("hostSecret", hostSecret)
        if (registrationKey.isNotBlank() && registrationKey != "none") {
          put("registrationKey", registrationKey)
        }
      }
      .toString()
  }

  fun buildStopJson(
    sessionToken: String,
    hostSecret: String = "",
    registrationKey: String = "",
  ): String {
    return JSONObject()
      .apply {
        put("type", "stop_session")
        put("sessionToken", sessionToken)
        if (hostSecret.isNotBlank()) {
          put("hostSecret", hostSecret)
        }
        if (registrationKey.isNotBlank() && registrationKey != "none") {
          put("registrationKey", registrationKey)
        }
      }
      .toString()
  }

  fun parseIncomingControl(raw: String): IncomingControl? {
    val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    return when (json.optString("type")) {
      "session_registered" -> {
        val token = json.optString("sessionToken")
        val publicUrl = json.optString("publicUrl")
        if (token.isBlank() || publicUrl.isBlank()) return null
        val displayPath =
          publicUrl.removePrefix("https://").removePrefix("http://").ifBlank { "movielink/s/$token" }
        val chunkSize = json.optInt("chunkSizeBytes", 131072).coerceIn(16 * 1024, 1024 * 1024)
        val windowBytes = json.optInt("windowBytes", 2097152).coerceAtLeast(chunkSize * 2)
        IncomingControl.SessionRegistered(
          StreamSession(
            token = token,
            hostSecret = json.optString("hostSecret"),
            publicUrl = publicUrl,
            watchUrl = json.optString("watchUrl", publicUrl),
            streamUrl = json.optString("streamUrl"),
            displayHostPath = displayPath,
            chunkSizeBytes = chunkSize,
            windowBytes = windowBytes,
          )
        )
      }
      "range_request" -> {
        val requestId = json.optString("requestId")
        val start = json.optLong("start", -1L)
        val end = json.optLong("end", -1L)
        if (requestId.isBlank() || start < 0L || end < start) return null
        val chunkSize = json.optInt("chunkSize", 131072).coerceIn(16 * 1024, 1024 * 1024)
        val windowBytes = json.optInt("windowBytes", 2097152).coerceAtLeast(chunkSize * 2)
        IncomingControl.RangeRequest(
          requestId = requestId,
          start = start,
          end = end,
          chunkSize = chunkSize,
          windowBytes = windowBytes,
        )
      }
      "credit_grant" -> {
        val requestId = json.optString("requestId")
        val bytes = json.optLong("bytes", 0L)
        if (requestId.isBlank() || bytes <= 0L) return null
        IncomingControl.CreditGrant(requestId = requestId, bytes = bytes)
      }
      "cancel_request" -> {
        val requestId = json.optString("requestId")
        if (requestId.isBlank()) return null
        IncomingControl.CancelRequest(requestId = requestId)
      }
      "error" ->
        IncomingControl.Error(
          code = json.optString("code", "RELAY_ERROR"),
          message = json.optString("message", "Relay server error"),
        )
      "pong" -> IncomingControl.Pong(ts = json.optLong("ts"))
      else -> null
    }
  }

  fun encodeBinaryFrame(
    frameType: Byte,
    requestId: String,
    payload: ByteArray = ByteArray(0),
  ): ByteArray {
    val out = ByteArray(HEADER_SIZE + payload.size)
    out[0] = frameType
    val idBytes = requestId.padEnd(REQUEST_ID_BYTE_LENGTH, ' ').take(REQUEST_ID_BYTE_LENGTH).toByteArray(Charsets.US_ASCII)
    System.arraycopy(idBytes, 0, out, 1, REQUEST_ID_BYTE_LENGTH)
    if (payload.isNotEmpty()) {
      System.arraycopy(payload, 0, out, HEADER_SIZE, payload.size)
    }
    return out
  }

  fun toWebSocketUrl(baseUrl: String): String {
    val validation = com.example.model.RelayUrlValidator.validate(baseUrl)
    val clean = if (validation.isValid) validation.normalizedUrl else baseUrl.trim().trimEnd('/')
    val wsBase =
      when {
        clean.startsWith("https://", ignoreCase = true) ->
          "wss://" + clean.substring("https://".length)
        clean.startsWith("http://", ignoreCase = true) ->
          "ws://" + clean.substring("http://".length)
        clean.startsWith("wss://", ignoreCase = true) ||
          clean.startsWith("ws://", ignoreCase = true) -> clean
        else -> "wss://$clean"
      }
    return "$wsBase/ws/host"
  }
}
