// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.services

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.services.remote.RemoteCommandHandler
import com.github.damontecres.wholphin.services.remote.ServerSocketHub
import com.github.damontecres.wholphin.ui.collectLatestIn
import com.github.damontecres.wholphin.ui.launchIO
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import org.jellyfin.sdk.api.client.ApiClient
import timber.log.Timber
import javax.inject.Inject

/**
 * Listens for messages from the server: general commands, Play, user updates (see [RemoteCommandHandler]).
 *
 * The WebSocket itself is owned by [ServerSocketHub], which runs while the activity is started. It used to be
 * cancelled on every onPause and subscribed again on onResume, which left the socket closed for good (see
 * [ServerSocketHub]) so that server commands such as Stop were dropped.
 */
@ActivityScoped
class ServerEventListener
    @Inject
    constructor(
        @param:ActivityContext private val context: Context,
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val socketHub: ServerSocketHub,
        remoteCommandHandler: RemoteCommandHandler,
    ) : DefaultLifecycleObserver {
        private val activity = (context as AppCompatActivity)

        init {
            activity.lifecycle.addObserver(this)
            remoteCommandHandler.listen(activity.lifecycleScope)
            serverRepository.current.collectLatestIn(activity.lifecycleScope) {
                Timber.d("New user/server: %s", it)
                if (it != null) {
                    init(it.server, it.user)
                }
            }
        }

        fun init(
            server: JellyfinServer?,
            user: JellyfinUser?,
        ) {
            if (server != null && user != null && api.baseUrl != null && api.accessToken != null &&
                activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            ) {
                socketHub.start()
                activity.lifecycleScope.launchIO {
                    socketHub.postCapabilities()
                }
            }
        }

        override fun onStart(owner: LifecycleOwner) {
            serverRepository.current.value?.let { init(it.server, it.user) }
        }

        override fun onStop(owner: LifecycleOwner) {
            Timber.v("Stopping WebSocket")
            socketHub.stop()
        }
    }
