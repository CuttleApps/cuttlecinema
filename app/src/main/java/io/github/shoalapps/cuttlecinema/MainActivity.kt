package io.github.shoalapps.cuttlecinema

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.shoalapps.cuttlecinema.player.PlaybackService
import io.github.shoalapps.cuttlecinema.ui.AppRoot
import io.github.shoalapps.cuttlecinema.ui.theme.CinemaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val player get() = AppGraph.player
    private val smallWindow by lazy { SmallWindow(this, player) }
    private val inPip = mutableStateOf(false)
    /** From an "Install" button on an add-on's page. */
    private val addonLink = mutableStateOf<String?>(null)
    private var controller: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only a fresh launch: reopening from Recents hands over the same link again.
        if (savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) takeLink(intent)

        lifecycleScope.launch {
            // Whenever the app is come back to, and every few minutes until it's left.
            repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { AppGraph.sync.refreshIfOld(); delay(5 * 60_000) } }
        }

        lifecycleScope.launch {
            // The service, and the question about notifications, wait until there's something to play.
            snapshotFlow { player.started }.first { it }
            controller = MediaController.Builder(this@MainActivity, SessionToken(this@MainActivity, ComponentName(this@MainActivity, PlaybackService::class.java))).buildAsync()
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }

        addOnPictureInPictureModeChangedListener { info ->
            inPip.value = info.isInPictureInPictureMode
            // Left while the app isn't on screen: the little window was closed.
            if (!player.onTv && !info.isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) player.pause()
        }

        smallWindow.listen()
        lifecycleScope.launch { smallWindow.keepUp() }

        setContent {
            val settings by AppGraph.store.settings.collectAsStateWithLifecycle()
            CinemaTheme(settings) {
                AppRoot(player, inPip.value, addonLink.value) { addonLink.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeLink(intent)
    }

    private fun takeLink(intent: Intent) {
        intent.dataString?.takeIf { intent.action == Intent.ACTION_VIEW }?.let { addonLink.value = it }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        smallWindow.leaving()
    }

    override fun onStop() {
        super.onStop()
        player.savePosition()
        // The little window stops counting as watching once the screen is off.
        val watching = isInPictureInPictureMode && getSystemService(PowerManager::class.java).isInteractive
        if (!player.onTv && !AppGraph.store.settings.value.backgroundPlay && !watching && !isChangingConfigurations) player.pause()
    }

    override fun onDestroy() {
        smallWindow.stop()
        controller?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }
}
