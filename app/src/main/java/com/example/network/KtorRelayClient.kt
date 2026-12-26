package com.example.network

import android.content.Context
import com.example.files.SafMoviePickerHelper
import com.example.model.MovieInfo
import com.example.model.RelayConfig
import com.example.model.StreamSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

interface RelaySessionCallbacks {
  fun onConnecting(progress: Float, stepLabel: String)

  fun onLive(session: StreamSession)

  fun onReconnecting(session: StreamSession, attempt: Int, maxAttempts: Int, reason: String)

  fun onTransferStateChanged(activeCount: Int, bytesDelta: Long)

  fun onError(title: String, message: String, isExpired: Boolean = false)
}

class KtorRelayClient(private val context: Context) {

  private val client =
    HttpClient(OkHttp) {
      engine {
        config {
          connectTimeout(12, TimeUnit.SECONDS)
          readTimeout(0, TimeUnit.SECONDS)
          writeTimeout(30, TimeUnit.SECONDS)
          pingInterval(20, TimeUnit.SECONDS)
        }
      }
      install(WebSockets)
    }

  private val sendMutex = Mutex()
  private val workers = ConcurrentHashMap<String, RangeStreamWorker>()
  private val userStopped = AtomicBoolean(false)

  private var connectionJob: Job? = null
  private var activeWs: DefaultClientWebSocketSession? = null
  private var currentSession: StreamSession? = null
  private var activeConfig: RelayConfig? = null

  private class RangeStreamWorker(
    val job: Job,
    val credits: AtomicLong,
    val creditSignal: Channel<Unit>,
  )

  fun start(
    scope: CoroutineScope,
    movie: MovieInfo,
    config: RelayConfig,
    callbacks: RelaySessionCallbacks,
  ) {
    stopInternal(sendStopControl = false)
    userStopped.set(false)
    activeConfig = config

    val validation = com.example.model.RelayUrlValidator.validate(config.relayBaseUrl)
    if (!validation.isValid) {
      callbacks.onError(
        title = "Invalid Relay URL",
        message = validation.error ?: "Please configure a valid HTTPS relay URL.",
      )
      return
    }

    connectionJob =
      scope.launch(Dispatchers.IO) {
        val wsUrl = RelayProtocol.toWebSocketUrl(validation.normalizedUrl)
        var initialAttempt = 0
        val maxInitialAttempts = 3
        val initialDelaysMs = longArrayOf(1500L, 3000L)

        var reconnectAttempt = 0
        val maxReconnectAttempts = 5
        // Sum = 35.5s, safely inside the relay's 45s default reconnect grace window
        val reconnectDelaysMs = longArrayOf(1500L, 3000L, 6000L, 10000L, 15000L)
        val registeredOnThisSocket = AtomicBoolean(false)

        while (isActive && !userStopped.get()) {
          registeredOnThisSocket.set(false)
          var ws: DefaultClientWebSocketSession? = null
          try {
            val isReconnect = currentSession != null
            if (!isReconnect) {
              val label =
                if (initialAttempt == 0) "Connecting to relay server"
                else "Retrying relay connection (${initialAttempt + 1}/$maxInitialAttempts)"
              callbacks.onConnecting(0.25f, label)
            }

            ws = client.webSocketSession(wsUrl)
            activeWs = ws

            if (!isReconnect) {
              callbacks.onConnecting(0.65f, "Registering streaming session")
              sendText(ws, RelayProtocol.buildRegisterJson(movie, config.hostRegistrationKey))
            } else {
              val existing = currentSession!!
              sendText(
                ws,
                RelayProtocol.buildReconnectJson(
                  existing.token,
                  existing.hostSecret,
                  config.hostRegistrationKey,
                ),
              )
            }

            processIncomingFrames(
              scope = scope,
              ws = ws,
              movie = movie,
              callbacks = callbacks,
              onSessionConfirmed = {
                registeredOnThisSocket.set(true)
                initialAttempt = 0
                reconnectAttempt = 0
              },
            )

            // Socket incoming stream ended
            cancelAllWorkers()
            runCatching { ws.close() }
            activeWs = null

            if (userStopped.get()) {
              break
            }

            val existing = currentSession
            if (existing == null) {
              initialAttempt += 1
              if (initialAttempt >= maxInitialAttempts) {
                callbacks.onError(
                  title = "Relay Connection Failed",
                  message = "The relay server closed the connection before the session was registered.",
                )
                break
              }
              delay(initialDelaysMs[(initialAttempt - 1).coerceAtMost(initialDelaysMs.lastIndex)])
              continue
            }

            reconnectAttempt += 1
            if (reconnectAttempt > maxReconnectAttempts) {
              callbacks.onError(
                title = "Connection Lost",
                message = "Unable to reconnect to the relay server after $maxReconnectAttempts attempts.",
              )
              break
            }

            callbacks.onReconnecting(
              session = existing,
              attempt = reconnectAttempt,
              maxAttempts = maxReconnectAttempts,
              reason = "Network connection interrupted. Reconnecting…",
            )
            delay(reconnectDelaysMs[(reconnectAttempt - 1).coerceAtMost(reconnectDelaysMs.lastIndex)])
          } catch (ce: CancellationException) {
            runCatching { ws?.close() }
            throw ce
          } catch (e: Exception) {
            cancelAllWorkers()
            runCatching { ws?.close() }
            activeWs = null
            if (userStopped.get()) break

            val existing = currentSession
            if (existing == null) {
              initialAttempt += 1
              if (initialAttempt >= maxInitialAttempts) {
                callbacks.onError(
                  title = "Server Offline",
                  message =
                    "Could not reach relay server at ${config.relayBaseUrl}. ${e.localizedMessage ?: "Check your internet connection and relay URL."}",
                )
                break
              }
              delay(initialDelaysMs[(initialAttempt - 1).coerceAtMost(initialDelaysMs.lastIndex)])
              continue
            }

            reconnectAttempt += 1
            if (reconnectAttempt > maxReconnectAttempts) {
              callbacks.onError(
                title = "Connection Lost",
                message = "Lost connection to relay server: ${e.localizedMessage ?: "Network unavailable"}",
              )
              break
            }

            callbacks.onReconnecting(
              session = existing,
              attempt = reconnectAttempt,
              maxAttempts = maxReconnectAttempts,
              reason = e.localizedMessage ?: "Reconnecting to relay…",
            )
            delay(reconnectDelaysMs[(reconnectAttempt - 1).coerceAtMost(reconnectDelaysMs.lastIndex)])
          }
        }
      }
  }

  fun stop(scope: CoroutineScope) {
    userStopped.set(true)
    val ws = activeWs
    val session = currentSession
    val regKey = activeConfig?.hostRegistrationKey.orEmpty()
    scope.launch(Dispatchers.IO) {
      if (ws != null && session != null) {
        runCatching {
          sendText(
            ws,
            RelayProtocol.buildStopJson(
              sessionToken = session.token,
              hostSecret = session.hostSecret,
              registrationKey = regKey,
            ),
          )
        }
      }
      runCatching { ws?.close() }
    }
    stopInternal(sendStopControl = false)
  }

  private fun stopInternal(sendStopControl: Boolean) {
    if (!sendStopControl) {
      connectionJob?.cancel()
      connectionJob = null
    }
    cancelAllWorkers()
    activeWs = null
    currentSession = null
  }

  private suspend fun processIncomingFrames(
    scope: CoroutineScope,
    ws: DefaultClientWebSocketSession,
    movie: MovieInfo,
    callbacks: RelaySessionCallbacks,
    onSessionConfirmed: () -> Unit,
  ) {
    for (frame in ws.incoming) {
      if (frame !is Frame.Text) continue
      val control = RelayProtocol.parseIncomingControl(frame.readText()) ?: continue

      when (control) {
        is RelayProtocol.IncomingControl.SessionRegistered -> {
          currentSession = control.session
          onSessionConfirmed()
          callbacks.onConnecting(1.0f, "Session active")
          callbacks.onLive(control.session)
        }
        is RelayProtocol.IncomingControl.RangeRequest -> {
          launchRangeWorker(scope, ws, movie, control, callbacks)
        }
        is RelayProtocol.IncomingControl.CreditGrant -> {
          workers[control.requestId]?.let { worker ->
            worker.credits.addAndGet(control.bytes)
            worker.creditSignal.trySend(Unit)
          }
        }
        is RelayProtocol.IncomingControl.CancelRequest -> {
          workers.remove(control.requestId)?.let { worker ->
            worker.job.cancel()
            worker.creditSignal.close()
            callbacks.onTransferStateChanged(workers.size, 0L)
          }
        }
        is RelayProtocol.IncomingControl.Error -> {
          val expired = control.code == "SESSION_EXPIRED" || control.code == "UNAUTHORIZED"
          userStopped.set(true)
          cancelAllWorkers()
          runCatching { ws.close() }
          callbacks.onError(
            title = if (expired) "Link Expired" else "Relay Error",
            message = control.message,
            isExpired = expired,
          )
          return
        }
        is RelayProtocol.IncomingControl.Pong -> Unit
      }
    }
  }

  private fun launchRangeWorker(
    scope: CoroutineScope,
    ws: DefaultClientWebSocketSession,
    movie: MovieInfo,
    req: RelayProtocol.IncomingControl.RangeRequest,
    callbacks: RelaySessionCallbacks,
  ) {
    workers.remove(req.requestId)?.let { old ->
      old.job.cancel()
      old.creditSignal.close()
    }
    val safeChunkSize = req.chunkSize.coerceIn(16 * 1024, 256 * 1024)
    val safeWindowBytes = req.windowBytes.coerceIn(safeChunkSize * 2, 2 * 1024 * 1024)
    val credits = AtomicLong(safeWindowBytes.toLong())
    val creditSignal = Channel<Unit>(Channel.CONFLATED)
    lateinit var workerRef: RangeStreamWorker

    val job =
      scope.launch(Dispatchers.IO) {
        try {
          val completed =
            SafMoviePickerHelper.streamRangeChunks(
              context = context,
              uri = movie.contentUri,
              start = req.start,
              end = req.end,
              chunkSize = safeChunkSize,
              awaitPermit = { neededBytes ->
                while (isActive && !userStopped.get() && workers[req.requestId] === workerRef) {
                  val available = credits.get()
                  if (available >= neededBytes) {
                    if (credits.compareAndSet(available, available - neededBytes.toLong())) {
                      return@streamRangeChunks true
                    }
                    continue
                  }
                  val received = creditSignal.receiveCatching()
                  if (received.isClosed) return@streamRangeChunks false
                }
                false
              },
              onChunk = { chunk ->
                if (!isActive || userStopped.get() || workers[req.requestId] !== workerRef) {
                  throw CancellationException("Range request cancelled")
                }
                val frameBytes =
                  RelayProtocol.encodeBinaryFrame(RelayProtocol.FRAME_DATA, req.requestId, chunk)
                sendBinary(ws, frameBytes)
                callbacks.onTransferStateChanged(workers.size, chunk.size.toLong())
                yield()
              },
            )
          if (completed && isActive && !userStopped.get() && workers[req.requestId] === workerRef) {
            sendBinary(ws, RelayProtocol.encodeBinaryFrame(RelayProtocol.FRAME_END, req.requestId))
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          val errPayload = (e.localizedMessage ?: "File read error").toByteArray(Charsets.UTF_8)
          runCatching {
            sendBinary(
              ws,
              RelayProtocol.encodeBinaryFrame(RelayProtocol.FRAME_ERROR, req.requestId, errPayload),
            )
          }
          if (e.message?.contains("permission", ignoreCase = true) == true) {
            userStopped.set(true)
            callbacks.onError(
              title = "File Access Lost",
              message = "Movie file permission was lost or the file was moved. Please re-select the movie.",
            )
          }
        } finally {
          workers.remove(req.requestId, workerRef)
          creditSignal.close()
          callbacks.onTransferStateChanged(workers.size, 0L)
        }
      }

    workerRef = RangeStreamWorker(job, credits, creditSignal)
    workers[req.requestId] = workerRef
    callbacks.onTransferStateChanged(workers.size, 0L)
  }

  private fun cancelAllWorkers() {
    for ((_, worker) in workers) {
      worker.job.cancel()
      worker.creditSignal.close()
    }
    workers.clear()
  }

  private suspend fun sendText(ws: DefaultClientWebSocketSession, text: String) {
    sendMutex.withLock { ws.send(Frame.Text(text)) }
  }

  private suspend fun sendBinary(ws: DefaultClientWebSocketSession, bytes: ByteArray) {
    sendMutex.withLock { ws.send(Frame.Binary(true, bytes)) }
  }
}
