// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services.remote

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.PlaylistIntentParams
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.GeneralCommandMessage
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.UserUpdatedMessage
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPlaylistItemsRequest
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/**
 * Carries out server session commands that are not playstate commands: general commands (messages, streams,
 * navigation, D-pad keys) and Play (PlayNow / PlayNext / PlayLast). Playstate commands (Stop, Pause, NextTrack, ...)
 * are handled by the video player itself.
 *
 * Messages come from [RemoteControlBus]; the app opens no listening port, everything arrives over the outgoing
 * server WebSocket.
 */
@ActivityScoped
class RemoteCommandHandler
    @Inject
    constructor(
        @param:ActivityContext private val context: Context,
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val navigationManager: NavigationManager,
    ) {
        private val activity = context as AppCompatActivity

        fun listen(scope: CoroutineScope): Job =
            scope.launch(WholphinDispatchers.Default) {
                RemoteControlBus.messages.collect { message ->
                    try {
                        handle(message)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "Error handling remote message %s", message.javaClass.simpleName)
                    }
                }
            }

        private suspend fun handle(message: OutboundWebSocketMessage) {
            when (message) {
                is GeneralCommandMessage -> {
                    val command = message.data ?: return
                    val action = RemoteCommands.parse(command.name, command.arguments)
                    Timber.i("Remote general command %s -> %s", command.name, action)
                    perform(action)
                }

                is PlayMessage -> {
                    val request = message.data ?: return
                    play(request)
                }

                is UserUpdatedMessage -> {
                    Timber.v("Got updated user: %s", message.data?.id)
                    message.data?.let { serverRepository.updateUserDto(it) }
                }

                else -> {}
            }
        }

        private suspend fun perform(action: RemoteAction) {
            when (action) {
                is RemoteAction.ShowMessage -> {
                    if (action.dialog) {
                        withContext(WholphinDispatchers.Main) { RemoteMessageDialog.show(activity, action) }
                    } else {
                        showToast(context, action.text, Toast.LENGTH_LONG)
                    }
                }

                is RemoteAction.SetAudio -> {
                    RemoteControlBus.player?.setAudioStream(action.index)
                        ?: Timber.w("SetAudioStreamIndex: nothing is playing")
                }

                is RemoteAction.SetSubtitle -> {
                    RemoteControlBus.player?.setSubtitleStream(action.index)
                        ?: Timber.w("SetSubtitleStreamIndex: nothing is playing")
                }

                RemoteAction.GoHome -> {
                    withContext(WholphinDispatchers.Main) { navigationManager.goToHome() }
                }

                RemoteAction.Back -> {
                    withContext(WholphinDispatchers.Main) {
                        val backStack = navigationManager.backStack
                        if (backStack.lastOrNull().isPlaybackPage()) {
                            // Leave the player directly (the Back key would first hide the controls)
                            navigationManager.goBack()
                        } else if (backStack.size > 1) {
                            activity.onBackPressedDispatcher.onBackPressed()
                        } else {
                            Timber.d("Back: already on the first page")
                        }
                    }
                }

                is RemoteAction.Key -> {
                    withContext(WholphinDispatchers.Main) {
                        val now = SystemClock.uptimeMillis()
                        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, action.keyCode, 0))
                        activity.dispatchKeyEvent(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, action.keyCode, 0))
                    }
                }

                is RemoteAction.Ignore -> {
                    Timber.d("Remote command ignored: %s", action.reason)
                }
            }
        }

        private suspend fun play(request: PlayRequest) {
            val ids = request.itemIds.orEmpty()
            val playerActive = RemoteControlBus.player != null
            val playlistId =
                if (request.playCommand == PlayCommand.PLAY_NOW || !playerActive) {
                    findPlaylist(ids)
                } else {
                    null
                }
            val plan =
                RemoteCommands.planPlay(
                    command = request.playCommand,
                    ids = ids,
                    startIndex = request.startIndex,
                    startPositionTicks = request.startPositionTicks,
                    streams =
                        RemoteStreams(
                            audioIndex = request.audioStreamIndex,
                            subtitleIndex = RemoteCommands.subtitleIndex(request.subtitleStreamIndex),
                            mediaSourceId = request.mediaSourceId,
                        ),
                    playlistId = playlistId,
                    playerActive = playerActive,
                )
            Timber.i(
                "Remote play %s: %s ids, startIndex=%s, playlist=%s -> %s",
                request.playCommand,
                ids.size,
                request.startIndex,
                playlistId,
                plan.javaClass.simpleName,
            )
            when (plan) {
                is RemotePlayPlan.PlaylistQueue -> {
                    val destination =
                        PlaylistIntentParams.toDestination(
                            playlistId = plan.playlistId,
                            positionMs = plan.positionMs,
                            shuffle = false,
                            mode = null,
                            startIndex = plan.startIndex,
                            startItemId = null,
                        ) ?: return
                    RemoteControlBus.setPending(
                        if (plan.streams.isEmpty) {
                            null
                        } else {
                            RemotePendingStart(null, plan.startIndex, plan.streams, System.currentTimeMillis())
                        },
                    )
                    openPlayer(destination)
                }

                is RemotePlayPlan.Items -> {
                    val first = plan.ids[plan.startIndex]
                    RemoteControlBus.setPending(
                        if (plan.ids.size == 1 && plan.streams.isEmpty) {
                            null
                        } else {
                            RemotePendingStart(
                                queueIds = plan.ids.takeIf { it.size > 1 },
                                startIndex = plan.startIndex,
                                streams = plan.streams,
                                createdAtMs = System.currentTimeMillis(),
                            )
                        },
                    )
                    openPlayer(Destination.Playback(itemId = first, positionMs = plan.positionMs))
                }

                is RemotePlayPlan.Enqueue -> {
                    RemoteControlBus.player?.enqueue(plan.ids, plan.next)
                }

                is RemotePlayPlan.Ignore -> {
                    Timber.w("Remote play ignored: %s", plan.reason)
                }
            }
        }

        /**
         * Open the player on top of the current page; an open player is replaced. The old player page is removed
         * first and given time to go away: two player pages for the same playlist share one navigation content key
         * (PlaybackList.toString), so swapping them in one step kept the closed page's view model state and nothing
         * played.
         */
        private suspend fun openPlayer(destination: Destination) {
            val replaced =
                withContext(WholphinDispatchers.Main) {
                    val top = navigationManager.backStack.lastOrNull()
                    if (top.isPlaybackPage()) {
                        navigationManager.goBack()
                        true
                    } else {
                        false
                    }
                }
            if (replaced) delay(PLAYER_SWITCH_DELAY_MS)
            withContext(WholphinDispatchers.Main) { navigationManager.navigateTo(destination) }
        }

        /**
         * The server expands a playlist into its items before sending Play, so a playlist is recognised by comparing the
         * ids with the entries of the user's playlists of the same size.
         */
        private suspend fun findPlaylist(ids: List<UUID>): UUID? =
            try {
                if (ids.size == 1) {
                    val item = api.userLibraryApi.getItem(ids.first()).content
                    item.id.takeIf { item.type == BaseItemKind.PLAYLIST }
                } else if (ids.size > 1) {
                    val userId = serverRepository.currentUser?.id
                    val playlists =
                        api.itemsApi
                            .getItems(
                                GetItemsRequest(
                                    userId = userId,
                                    includeItemTypes = listOf(BaseItemKind.PLAYLIST),
                                    recursive = true,
                                    fields = listOf(ItemFields.CHILD_COUNT),
                                    enableImages = false,
                                ),
                            ).content.items
                    val candidates =
                        playlists
                            .filter { it.childCount == null || it.childCount in ids.size..(ids.size + CHILD_COUNT_SLACK) }
                            .take(MAX_PLAYLIST_CANDIDATES + 1)
                            .associate { playlist ->
                                playlist.id to
                                    api.playlistsApi
                                        .getPlaylistItems(
                                            GetPlaylistItemsRequest(
                                                userId = requireNotNull(userId),
                                                playlistId = playlist.id,
                                                enableImages = false,
                                                enableUserData = false,
                                            ),
                                        ).content.let { page ->
                                            check(page.items.size == page.totalRecordCount)
                                            page.items.filter { it.locationType != LocationType.VIRTUAL }.map { it.id }
                                        }
                            }
                    if (candidates.size > MAX_PLAYLIST_CANDIDATES) null else PlaylistMatcher.match(ids, candidates)
                } else {
                    null
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "Could not check for a playlist")
                null
            }

        companion object {
            private const val MAX_PLAYLIST_CANDIDATES = 20

            /** Time for a closed player page to leave the screen before the next one opens */
            private const val PLAYER_SWITCH_DELAY_MS = 1500L

            /** Playlist entries the server leaves out when it expands a playlist (missing / virtual items) */
            private const val CHILD_COUNT_SLACK = 10
        }
    }

/** Player pages (see MainActivity) */
internal fun Destination?.isPlaybackPage(): Boolean =
    this is Destination.Playback ||
        this is Destination.PlaybackList ||
        this is Destination.Slideshow
