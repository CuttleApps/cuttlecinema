package io.github.shoalapps.cuttlecinema

import android.app.Application
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.shoalapps.cuttlecinema.data.AddonClient
import io.github.shoalapps.cuttlecinema.data.Catalogues
import io.github.shoalapps.cuttlecinema.data.ErrorLog
import io.github.shoalapps.cuttlecinema.data.Kept
import io.github.shoalapps.cuttlecinema.data.MediaServers
import io.github.shoalapps.cuttlecinema.data.NuvioAccount
import io.github.shoalapps.cuttlecinema.data.NuvioApi
import io.github.shoalapps.cuttlecinema.data.SkipTimes
import io.github.shoalapps.cuttlecinema.data.Store
import io.github.shoalapps.cuttlecinema.data.WatchSync
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.skip.SoundRecords
import io.github.shoalapps.cuttlecinema.torrent.TorrentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File

class CinemaApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        AppGraph.app = this
        // Left behind if the app was closed by force during a torrent.
        AppGraph.scope.launch(Dispatchers.IO) {
            File(cacheDir, "torrents").deleteRecursively()
            cacheDir.listFiles { f -> f.name.startsWith("sound-") }?.forEach { it.delete() }
        }
        // Noted for the error log, then left to Android as before.
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { AppGraph.log.crashed(error) }
            before?.uncaughtException(thread, error)
        }
    }

    override fun newImageLoader(context: coil3.PlatformContext) = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { AppGraph.http })) }
        .crossfade(true)
        .build()
}

/** The few things there is one of. */
object AppGraph {
    lateinit var app: CinemaApp
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http by lazy { OkHttpClient() }
    val log by lazy { ErrorLog(File(app.noBackupFilesDir, "error-log.json")) }
    val store by lazy { Store(app, client, log) }
    val client by lazy { AddonClient(http.newBuilder().cache(Cache(File(app.cacheDir, "addons"), 20L * 1024 * 1024)).build()) }
    val skipTimes by lazy { SkipTimes(client, log) }
    val servers by lazy { MediaServers(client, log) }
    val nuvioApi by lazy { NuvioApi(http) }
    val nuvio by lazy { NuvioAccount(app, scope, nuvioApi, store, client, log, object : NuvioAccount.Device {
        override val online get() = SyncJob.online(app)
        override fun later() = SyncJob.soon(app)
        override fun keepUp(on: Boolean) = SyncJob.keepUp(app, on)
    }) }
    val sync by lazy { WatchSync(scope, store, nuvio) }
    val catalogues by lazy { Catalogues(scope, store, kept) }
    val kept by lazy { Kept(File(app.cacheDir, "kept")) }
    val sounds by lazy { SoundRecords(File(app.noBackupFilesDir, "sounds")) }
    /** Outlives the activity, so playback carries on in the background. */
    val player by lazy { PlayerModel(app, scope, store, log, skipTimes, sounds, sync, kept, http) { TorrentEngine(File(app.cacheDir, "torrents"), File(app.cacheDir, "torrents-known")) } }
}
