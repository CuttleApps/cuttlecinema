@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.shoalapps.cuttlecinema.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.MainActivity
import io.github.shoalapps.cuttlecinema.R

/** Keeps playback going in the background, with the notification and lock screen controls. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_stat_cuttle) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, SessionPlayer(AppGraph.player)).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        AppGraph.player.pause()
        stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

/** Describes mpv to Android's media controls, and passes their buttons back. */
private class SessionPlayer(private val model: PlayerModel) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val commands = Player.Commands.Builder().addAll(
        COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD,
        COMMAND_SET_SPEED_AND_PITCH, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA, COMMAND_RELEASE,
    ).build()

    init { model.onSessionChange = { invalidateState() } }

    override fun getState(): State {
        val state = State.Builder().setAvailableCommands(commands).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
        val title = model.title
        // On a TV, the notification for that has the buttons.
        if (title == null || !model.started || model.onTv) return state.setPlaybackState(STATE_IDLE).build()
        val metadata = MediaMetadata.Builder()
            .setTitle(model.episode?.let { listOf(it.label, it.title).filter(String::isNotBlank).joinToString(" · ") } ?: title.name)
            .setArtist(if (model.episode != null) title.name else title.releaseInfo)
            .setArtworkUri((title.background ?: title.poster)?.toUri())
            .setMediaType(if (model.episode != null) MediaMetadata.MEDIA_TYPE_TV_SHOW else MediaMetadata.MEDIA_TYPE_MOVIE)
            .build()
        val item = MediaItemData.Builder(title.key + model.episode?.key.orEmpty())
            .setMediaItem(MediaItem.Builder().setMediaId(title.key).setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata)
            .setIsSeekable(model.durationMs > 0)
            .setDurationUs(if (model.durationMs > 0) model.durationMs * 1000 else androidx.media3.common.C.TIME_UNSET)
            .build()
        return state
            .setPlaylist(listOf(item))
            .setPlayWhenReady(!model.paused, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (model.error != null) STATE_IDLE else if (model.buffering) STATE_BUFFERING else if (model.player.loaded) STATE_READY else STATE_ENDED)
            .setContentPositionMs(model.positionMs)
            .setPlaybackParameters(PlaybackParameters(model.speed.coerceAtLeast(0.1f)))
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady == model.paused) model.togglePlay()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (model.started) model.seekTo(if (positionMs == androidx.media3.common.C.TIME_UNSET) 0 else positionMs)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        if (model.started) model.changeSpeed(playbackParameters.speed)
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        model.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        model.onSessionChange = {}
        return Futures.immediateVoidFuture()
    }
}
