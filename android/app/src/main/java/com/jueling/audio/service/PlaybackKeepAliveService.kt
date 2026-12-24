package com.jueling.audio.service

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.jueling.audio.bridge.CoreRepository

/**
 * Foreground MediaSessionService keeping the process alive while playlist scheduling runs.
 * Hardware transport buttons (play/pause/next/prev) route directly to CoreRepository.
 */
class PlaybackKeepAliveService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val remotePlayer = object : SimpleBasePlayer(mainLooper) {
            override fun getState(): State {
                val snap = CoreRepository.snapshot.value
                val item = MediaItem.Builder()
                    .setMediaId("${snap.player.disk}:${snap.player.idx}")
                    .build()
                return State.Builder()
                    .setAvailableCommands(
                        Player.Commands.Builder()
                            .addAll(
                                Player.COMMAND_PLAY_PAUSE,
                                Player.COMMAND_SEEK_TO_NEXT,
                                Player.COMMAND_SEEK_TO_PREVIOUS
                            )
                            .build()
                    )
                    .setPlayWhenReady(snap.player.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    .setPlaybackState(if (snap.player.isPlaying) Player.STATE_READY else Player.STATE_IDLE)
                    .setPlaylist(listOf(MediaItemData.Builder("current").setMediaItem(item).build()))
                    .build()
            }

            override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
                CoreRepository.togglePlay()
                return Futures.immediateVoidFuture()
            }

            override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
                when (seekCommand) {
                    Player.COMMAND_SEEK_TO_NEXT -> CoreRepository.nextTrack()
                    Player.COMMAND_SEEK_TO_PREVIOUS -> CoreRepository.prevTrack()
                }
                return Futures.immediateVoidFuture()
            }
        }

        mediaSession = MediaSession.Builder(this, ForwardingPlayer(remotePlayer)).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
