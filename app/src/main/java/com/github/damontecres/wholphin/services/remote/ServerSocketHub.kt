// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/**
 * Owns the app's one subscription to the server WebSocket and keeps the connection alive.
 *
 * Why: the SDK socket (jellyfin-sdk 1.7.1 DefaultSocketApi) disconnects as soon as its subscription count reaches
 * zero, but it only connects again when its shared message flow restarts, which needs zero subscribers for 5 s. When
 * the activity paused and resumed (for example an intent delivered to the running app), the old listeners were
 * cancelled and new ones added within milliseconds: the socket closed (code 1000, no error, so no automatic
 * reconnect) and stayed closed while the app kept "subscribing". The server then showed SupportsRemoteControl=false
 * and dropped Stop, NextTrack and every other command.
 *
 * Fix: every consumer reads [RemoteControlBus.messages] instead of subscribing itself, so this class is the only
 * subscriber. It watches the socket state; when the socket is not connected for [LOST_GRACE] it drops its
 * subscription, waits [RESTART_GAP] (longer than the SDK's 5 s) and subscribes again, which makes the SDK open a
 * fresh connection. Session capabilities are posted after every (re)connect.
 */
@Singleton
class ServerSocketHub
    @Inject
    constructor(
        private val api: ApiClient,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + WholphinDispatchers.Default)
        private var job: Job? = null

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected

        /** Start (or keep) the subscription. Safe to call repeatedly. */
        @Synchronized
        fun start() {
            if (job?.isActive == true) return
            Timber.i("Server socket hub: start")
            job = scope.launch { runLoop() }
        }

        /** Drop the subscription (app in background) */
        @Synchronized
        fun stop() {
            Timber.i("Server socket hub: stop")
            job?.cancel()
            job = null
            _connected.value = false
        }

        /**
         * Tell the server what this session can do, so it accepts remote control.
         */
        suspend fun postCapabilities() {
            if (api.baseUrl == null || api.accessToken == null) return
            try {
                api.sessionApi.postCapabilities(
                    playableMediaTypes = listOf(MediaType.VIDEO),
                    supportedCommands = RemoteCommands.SUPPORTED_COMMANDS,
                    supportsMediaControl = true,
                )
            } catch (ex: Exception) {
                Timber.w(ex, "Could not post session capabilities")
            }
        }

        private suspend fun runLoop() {
            var round = 0
            while (currentCoroutineContext().isActive) {
                if (api.baseUrl == null || api.accessToken == null) {
                    delay(2.seconds)
                    continue
                }
                round++
                val lost = CompletableDeferred<Unit>()
                coroutineScope {
                    val subscription =
                        launch {
                            api.webSocket
                                .subscribe<OutboundWebSocketMessage>()
                                .catch { ex ->
                                    Timber.w(ex, "Server socket subscription failed")
                                    lost.complete(Unit)
                                }.collect { RemoteControlBus.emit(it) }
                        }
                    val watchdog =
                        launch {
                            var everConnected = false
                            api.webSocket.state.collectLatest { state ->
                                if (state is SocketApiState.Connected) {
                                    everConnected = true
                                    _connected.value = true
                                    Timber.i("Server socket connected (round %s)", round)
                                    scope.launch { postCapabilities() }
                                } else {
                                    _connected.value = false
                                    Timber.d("Server socket state %s", state.javaClass.simpleName)
                                    delay(if (everConnected) LOST_GRACE else CONNECT_TIMEOUT)
                                    lost.complete(Unit)
                                }
                            }
                        }
                    lost.await()
                    watchdog.cancel()
                    subscription.cancel()
                }
                _connected.value = false
                Timber.w("Server socket not connected, subscribing again in %s", RESTART_GAP)
                delay(RESTART_GAP)
            }
        }

        companion object {
            /** A connected socket that drops is given this long to come back by itself (SDK reconnect on error) */
            private val LOST_GRACE = 10.seconds

            /** A new subscription must connect within this time */
            private val CONNECT_TIMEOUT = 8.seconds

            /** Longer than the SDK's 5 s share timeout, so the next subscription opens a new connection */
            private val RESTART_GAP = 6.seconds
        }
    }
