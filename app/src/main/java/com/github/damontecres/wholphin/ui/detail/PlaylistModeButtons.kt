// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.detail

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.PlaylistPlayMode
import com.github.damontecres.wholphin.ui.components.ExpandableFaButton

/**
 * Header buttons for a video playlist: Resume playlist, Play unwatched and Shuffle unwatched, then (for a smart
 * playlist) Rebuild playlist and Rebuild and play.
 *
 * The modes always use the playlist's own server order and ignore the list's sort and filter.
 *
 * @param resumeModifier modifier of the Resume button (for example a focus requester)
 * @param afterResume composed right after Resume (the page puts Play and Shuffle there when Resume comes first)
 * @param onRebuild null hides Rebuild playlist
 * @param onRebuildAndPlay null hides Rebuild and play
 */
@Composable
fun PlaylistModeButtons(
    onClick: (PlaylistPlayMode) -> Unit,
    resumeModifier: Modifier = Modifier,
    afterResume: @Composable () -> Unit = {},
    onRebuild: (() -> Unit)? = null,
    onRebuildAndPlay: (() -> Unit)? = null,
    extraButtons: @Composable () -> Unit = {},
) {
    onRebuildAndPlay?.let { start ->
        com.github.damontecres.wholphin.ui.components.TextButton(stringRes = R.string.rebuild_and_play, onClick = start)
    }
    PlaylistModeButton(
        title = R.string.resume_playlist,
        iconStringRes = R.string.fa_circle_play,
        onClick = { onClick(PlaylistPlayMode.RESUME) },
        modifier = resumeModifier,
    )
    afterResume()
    PlaylistModeButton(
        title = R.string.play_unwatched,
        iconStringRes = R.string.fa_eye_slash,
        onClick = { onClick(PlaylistPlayMode.UNWATCHED) },
    )
    PlaylistModeButton(
        title = R.string.shuffle_unwatched,
        iconStringRes = R.string.fa_shuffle,
        onClick = { onClick(PlaylistPlayMode.SHUFFLE_UNWATCHED) },
    )
    onRebuild?.let {
        PlaylistModeButton(
            title = R.string.rebuild_playlist,
            iconStringRes = R.string.fa_arrows_rotate,
            onClick = it,
        )
    }
    // Fork (smart playlists): Edit recipe / Make smart playlist
    extraButtons()
}

@Composable
private fun PlaylistModeButton(
    @StringRes title: Int,
    @StringRes iconStringRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(title)
    ExpandableFaButton(
        title = title,
        iconStringRes = iconStringRes,
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = label },
    )
}
