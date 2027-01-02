package io.github.redshark_dev.remora

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val playback get() = (application as Remora).playback
    private val scope = MainScope()
    private lateinit var session: MediaSession

    override fun onCreate() {
        super.onCreate()
        val notifications = DefaultMediaNotificationProvider.Builder(this).build()
        notifications.setSmallIcon(R.drawable.ic_notification)
        setMediaNotificationProvider(notifications)
        val app = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val players = mutableMapOf<Player, QueuePlayer>()
        fun open() = players.getOrPut(playback.player) { QueuePlayer(playback) }
        session = MediaSession.Builder(this, open()).setSessionActivity(app).build()
        scope.launch {
            snapshotFlow { listOf(playback.player, playback.loading, playback.hasNext, playback.hasPrevious) }.collect {
                session.player = open()
                open().refresh()
            }
        }
        addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!playback.player.isPlaying) playback.close()
    }

    override fun onDestroy() {
        scope.cancel()
        session.release()
        super.onDestroy()
    }
}

private val Playback.hasNext get() = if (short == null) queue.next != null else after != null
private val Playback.hasPrevious get() = if (short == null) queue.before != null else before != null

/** Lets the notification, headphones and the lock screen go through the queue, of which the player holds only a part. */
@OptIn(UnstableApi::class)
private class QueuePlayer(private val playback: Playback) : ForwardingSimpleBasePlayer(playback.player) {
    fun refresh() = invalidateState()

    override fun getState(): State {
        val state = super.getState()
        val commands = state.availableCommands.buildUpon()
            .removeAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .addIf(COMMAND_SEEK_TO_PREVIOUS, playback.hasPrevious)
            .addIf(COMMAND_SEEK_TO_NEXT, playback.hasNext)
        val shown = state.buildUpon().setAvailableCommands(commands.build())
        if (playback.loading) {
            shown.setPlaybackState(STATE_BUFFERING).setPlayerError(null)
            if (state.timeline.isEmpty) shown.setPlaylist(listOf(requested()))
        }
        return shown.build()
    }

    /** Stands in for the video the player does not have yet. */
    private fun requested(): MediaItemData {
        val video = playback.current
        val metadata = MediaMetadata.Builder().setTitle(video?.title).setArtist(video?.channel).setArtworkUri(video?.thumbnail?.let(Uri::parse)).build()
        return MediaItemData.Builder("requested").setMediaItem(MediaItem.Builder().setMediaMetadata(metadata).build()).setIsPlaceholder(true).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        playback.touched()
        return super.handleSetPlayWhenReady(playWhenReady)
    }

    override fun handleSeek(index: Int, position: Long, command: Int): ListenableFuture<*> {
        playback.touched()
        when (command) {
            COMMAND_SEEK_TO_NEXT -> playback.next()
            COMMAND_SEEK_TO_PREVIOUS -> playback.previous()
            else -> return super.handleSeek(index, position, command)
        }
        return Futures.immediateVoidFuture()
    }
}
