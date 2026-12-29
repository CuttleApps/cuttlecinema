package io.github.shoalapps.cuttlecinema

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import io.github.shoalapps.common.ui.AppLanguage
import io.github.shoalapps.cuttlecinema.player.PipShape
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Picture in picture: the window's shape, where it grows from, and its buttons. */
class SmallWindow(private val activity: ComponentActivity, private val player: PlayerModel) : BroadcastReceiver() {
    private data class Look(val on: Boolean, val ratio: Pair<Int, Int>, val from: List<Int>?, val playing: Boolean, val skip: String?)

    private val wanted get() = player.awake && AppGraph.store.settings.value.autoPip

    private fun look() = Look(
        wanted, PipShape.ratio(player.aspect), player.pictureArea?.let { PipShape.source(it, player.aspect) }, player.awake,
        player.skip?.let { if (player.leadsOn(it)) "Next episode" else it.kind.label },
    )

    /** Keeps Android told, so that it's right at the moment you leave. */
    suspend fun keepUp() = combine(snapshotFlow(::look), AppGraph.store.settings) { _, _ -> look() }.distinctUntilChanged().collectLatest {
        // The picture's place changes with every frame while the page moves.
        delay(80)
        // Phones without picture in picture say so by refusing.
        runCatching { activity.setPictureInPictureParams(params(it)) }
    }

    /** Before Android 12 the app has to go into it itself. */
    fun leaving() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && wanted) runCatching { activity.enterPictureInPictureMode(params(look())) }
    }

    private fun params(look: Look) = PictureInPictureParams.Builder().apply {
        setAspectRatio(Rational(look.ratio.first, look.ratio.second))
        look.from?.let { (l, t, r, b) -> setSourceRectHint(Rect(l, t, r, b)) }
        setActions(listOf(
            action(BACK, R.drawable.ic_pip_back, "Back 10 seconds"),
            if (look.playing) action(TOGGLE, R.drawable.ic_pip_pause, "Pause") else action(TOGGLE, R.drawable.ic_pip_play, "Play"),
            // An intro is skipped from here too.
            if (look.skip != null) action(SKIP, R.drawable.ic_pip_skip, look.skip) else action(FORWARD, R.drawable.ic_pip_forward, "Forward 10 seconds"),
        ))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setAutoEnterEnabled(look.on)
            setSeamlessResizeEnabled(true)
        }
    }.build()

    private fun action(what: Int, icon: Int, label: String): RemoteAction {
        val words = AppLanguage.translate(label)
        val press = PendingIntent.getBroadcast(activity, what, intent(activity, what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return RemoteAction(Icon.createWithResource(activity, icon), words, words, press)
    }

    fun listen() { ContextCompat.registerReceiver(activity, this, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED) }
    fun stop() = activity.unregisterReceiver(this)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(WHAT, 0)) {
            BACK -> player.seekBy(-10_000)
            FORWARD -> player.seekBy(10_000)
            TOGGLE -> player.togglePlay()
            SKIP -> player.skip?.let { player.skip(it) }
        }
    }

    companion object {
        private const val ACTION = "io.github.shoalapps.cuttlecinema.SMALL_WINDOW"
        private const val WHAT = "what"
        const val BACK = 1
        const val TOGGLE = 2
        const val FORWARD = 3
        const val SKIP = 4
        fun intent(context: Context, what: Int): Intent = Intent(ACTION).setPackage(context.packageName).putExtra(WHAT, what)
    }
}
