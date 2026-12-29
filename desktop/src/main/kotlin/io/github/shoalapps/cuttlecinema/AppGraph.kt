package io.github.shoalapps.cuttlecinema

import android.content.Context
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
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient

/** The few things there is one of. The phone app has the same, with what's behind them coming from Android. */
object AppGraph {
    val app by lazy { Context(Folders.kept, Folders.cache) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http by lazy { OkHttpClient() }
    val log by lazy { ErrorLog(File(app.filesDir, "error-log.json")) }
    val client by lazy { AddonClient(http.newBuilder().cache(Cache(File(app.cacheDir, "addons"), 20L * 1024 * 1024)).build()) }
    val store by lazy { Store(app, client, log) }
    val skipTimes by lazy { SkipTimes(client, log) }
    val servers by lazy { MediaServers(client, log) }
    val nuvioApi by lazy { NuvioApi(http) }
    val nuvio: NuvioAccount by lazy { NuvioAccount(app, scope, nuvioApi, store, client, log, object : NuvioAccount.Device {
        override val online get() = true
        private var waiting: Job? = null
        override fun later() {
            if (waiting?.isActive == true) return
            // A little longer each time, for as long as the app is open. After that, the next start sends it.
            waiting = scope.launch { for (minutes in listOf(1, 2, 5, 15, 30, 60)) { delay(minutes * 60_000L); if (nuvio.syncByItself()) break } }
        }
        // Main does that while the app is open, and a computer has nothing of ours running when it's closed.
        override fun keepUp(on: Boolean) {}
    }) }
    val sync by lazy { WatchSync(scope, store, nuvio) }
    val kept by lazy { Kept(File(app.cacheDir, "kept")) }
    val catalogues by lazy { Catalogues(scope, store, kept) }
    val sounds by lazy { SoundRecords(File(app.filesDir, "sounds")) }
    val player by lazy { PlayerModel(app, scope, store, log, skipTimes, sounds, sync, kept, http) { TorrentEngine(File(app.cacheDir, "torrents"), File(app.cacheDir, "torrents-known")) } }
    val window by lazy { WindowMemory(app) }
}

/** Where each system wants an app to keep its things. */
object Folders {
    private val home = File(System.getProperty("user.home"))
    private val system = System.getProperty("os.name").lowercase()
    /** Everything in one folder, for tests and for trying things out. */
    private val own = System.getProperty("cinema.folder")?.let(::File)

    private fun place(name: String, otherwise: File) = System.getenv(name)?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isAbsolute } ?: otherwise

    val kept: File = own?.resolve("kept") ?: when {
        "win" in system && "darwin" !in system -> File(place("APPDATA", File(home, "AppData/Roaming")), "CuttleCinema")
        "mac" in system -> File(home, "Library/Application Support/CuttleCinema")
        else -> File(place("XDG_CONFIG_HOME", File(home, ".config")), "cuttlecinema")
    }
    val cache: File = own?.resolve("cache") ?: when {
        "win" in system && "darwin" !in system -> File(place("LOCALAPPDATA", File(home, "AppData/Local")), "CuttleCinema/Cache")
        "mac" in system -> File(home, "Library/Caches/CuttleCinema")
        else -> File(place("XDG_CACHE_HOME", File(home, ".cache")), "cuttlecinema")
    }
}
