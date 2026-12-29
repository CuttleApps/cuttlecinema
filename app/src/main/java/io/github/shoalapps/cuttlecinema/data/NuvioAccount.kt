package io.github.shoalapps.cuttlecinema.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Someone's Nuvio account. It brings over add-ons, the library, where they got to and their languages, and
 * sends back where they got to here. Nothing else there is changed. Kept on this phone in a file of its own, which stays out of backups.
 */
class NuvioAccount(context: Context, private val scope: CoroutineScope, private val api: NuvioApi, private val store: Store, private val client: AddonClient, private val log: ErrorLog) {
    @Serializable
    private data class Saved(
        val session: NuvioSession? = null,
        val profile: Int? = null,
        val profileName: String = "",
        /** Add-ons that were brought over before, so one that's removed here stays removed. */
        val addons: Set<String> = emptySet(),
        /** When the newest progress that was brought over was watched. */
        val watchedTo: Long? = null,
        val library: List<Title> = emptyList(),
        val sound: String? = null,
        val soundSecond: String? = null,
        val subtitles: String? = null,
        val subtitleSecond: String? = null,
        val noSubtitles: Boolean = false,
        val syncedAt: Long = 0,
        /** Watched here, and not sent yet. */
        val unsent: List<NuvioProgress> = emptyList(),
        /** Marked as watched here, and not sent yet. */
        val unsentSeen: List<NuvioSeen> = emptyList(),
        /** When the newest episode that was brought over as watched was watched. */
        val seenTo: Long = 0,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = context.getSharedPreferences("nuvio", Context.MODE_PRIVATE)
    private var saved by mutableStateOf(prefs.getString("account", null)?.let { runCatching { json.decodeFromString<Saved>(it) }.getOrNull() } ?: Saved())
    private val turn = Mutex()

    val signedIn get() = saved.session != null
    val profileName get() = saved.profileName
    val library get() = saved.library
    /** To choose from, when there's more than one and none is chosen yet. */
    var profiles by mutableStateOf<List<NuvioProfile>>(emptyList()); private set
    var busy by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    /** What the last sync brought over, in words. */
    var result by mutableStateOf<String?>(null); private set

    private fun save(next: Saved) {
        saved = next
        prefs.edit().putString("account", json.encodeToString(next)).apply()
    }

    private fun work(what: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try { turn.withLock { what() } } catch (e: SourceException) {
                log.failed(null, Step.ACCOUNT, null, e.fault, e.code)
                problem = e.message
            } finally { busy = false }
        }
    }

    fun signIn(email: String, password: String) = work {
        save(Saved(session = api.signIn(email.trim(), password)))
        val all = ask { api.profiles(it) }
        if (all.size > 1) profiles = all else pick(all.firstOrNull() ?: NuvioProfile(1, "", false, false))
    }

    /** Asked again when it was closed before a profile was chosen. */
    fun loadProfiles() { if (signedIn && saved.profile == null && profiles.isEmpty()) work { profiles = ask { api.profiles(it) } } }

    fun choose(profile: NuvioProfile) = work { pick(profile) }

    private suspend fun pick(profile: NuvioProfile) {
        profiles = emptyList()
        save(saved.copy(profile = profile.index, profileName = profile.name))
        bring()
    }

    fun sync() { if (saved.profile != null) work { bring() } }

    /** When the app opens, unless it was only just done. */
    fun syncIfOld() { if (System.currentTimeMillis() - saved.syncedAt > 10 * 60_000) sync() }

    private var sentAt = 0L

    /** Notes how far something has been watched. It's sent every few minutes, and whenever it's paused or stopped. */
    fun watched(playback: Playback) {
        if (saved.session == null || saved.profile == null) return
        val new = NuvioProgressReader.record(playback, saved.library, serverKeys(), System.currentTimeMillis()) ?: return
        save(saved.copy(unsent = (saved.unsent.filterNot(new::sameAs) + new).takeLast(MOST_UNSENT)))
        if (playback.stage == Playback.Stage.GOING && !playback.paused && System.currentTimeMillis() - sentAt < 3 * 60_000) return
        sentAt = System.currentTimeMillis()
        // Left for the next sync if it can't be sent now.
        scope.launch { try { turn.withLock { saved.profile?.let { send(it) } } } catch (e: SourceException) { log.failed(null, Step.ACCOUNT, null, e.fault, e.code) } }
    }

    private fun serverKeys() = store.sources.value.map { it.source }.filterIsInstance<ServerSource>().map { it.key }.toSet()

    /** Notes episodes marked by hand. Taking a mark away stays on this phone: nothing is ever deleted from the account. */
    fun marked(title: Title, episodes: List<Episode>, watched: Boolean) {
        if (saved.session == null || saved.profile == null) return
        val these = NuvioProgressReader.seen(title, episodes, saved.library, serverKeys(), System.currentTimeMillis())
        val others = saved.unsentSeen.filterNot { o -> these.any { it.contentId == o.contentId && it.key == o.key } }
        save(saved.copy(unsentSeen = if (watched) others + these else others))
        if (watched) scope.launch { try { turn.withLock { saved.profile?.let { sendSeen(it) } } } catch (e: SourceException) { log.failed(null, Step.ACCOUNT, null, e.fault, e.code) } }
    }

    private suspend fun sendSeen(profile: Int) {
        val mine = saved.unsentSeen
        mine.chunked(200).forEach { part ->
            ask { api.pushHistory(it, profile, part) }
            save(saved.copy(unsentSeen = saved.unsentSeen - part.toSet()))
        }
    }

    private suspend fun bringSeen(profile: Int) {
        sendSeen(profile)
        val news = ask { api.history(it, profile, saved.seenTo) }
        store.mergeSeen(NuvioProgressReader.shows(news, saved.library))
        news.maxOfOrNull { it.at }?.let { save(saved.copy(seenTo = maxOf(it, saved.seenTo))) }
    }

    private suspend fun send(profile: Int) {
        val mine = saved.unsent
        if (mine.isEmpty()) return
        val theirs = ask { api.progress(it, profile, mine.minOf { m -> m.at } - 1) }
        val news = NuvioProgressReader.toSend(mine, theirs)
        if (news.isNotEmpty()) ask { api.push(it, profile, news) }
        // What was watched meanwhile is still to go.
        save(saved.copy(unsent = saved.unsent - mine.toSet()))
    }

    /** What was brought over stays. */
    fun signOut() {
        val session = saved.session ?: return
        save(Saved())
        profiles = emptyList()
        problem = null
        result = null
        scope.launch { try { api.signOut(session) } catch (e: SourceException) { /* Forgotten here either way. */ } }
    }

    /** Runs [what] with a session that still works. */
    private suspend fun <T> ask(what: suspend (NuvioSession) -> T): T {
        var session = saved.session ?: throw SourceException("Sign in to Nuvio first.", Fault.ERROR_CODE)
        if (session.endsAt - System.currentTimeMillis() < 60_000) session = renew(session)
        return try { what(session) } catch (e: SourceException) { if (e.code == 401) what(renew(session)) else throw e }
    }

    private suspend fun renew(old: NuvioSession): NuvioSession = try {
        // Saved before it's used: the old one stops working at once.
        api.refresh(old).also { save(saved.copy(session = it)) }
    } catch (e: SourceException) {
        if (e.code !in listOf(400, 401, 403)) throw e
        save(saved.copy(session = null))
        throw SourceException("Nuvio signed you out. Sign in again.", Fault.ERROR_CODE, e.code)
    }

    private suspend fun bring() {
        val profile = saved.profile ?: return
        send(profile)
        val (added, failed) = bringAddons(profile)
        val library = ask { api.library(it, profile) }
        save(saved.copy(library = Merge.list(library)))
        val watched = bringProgress(profile)
        // The rest is worth having without it.
        try { bringSeen(profile) } catch (e: SourceException) { log.failed(null, Step.ACCOUNT, null, e.fault, e.code) }
        bringLanguages(profile)
        save(saved.copy(syncedAt = System.currentTimeMillis()))
        fun many(n: Int, what: String) = "$n $what${if (n == 1) "" else "s"}"
        result = listOfNotNull(
            many(added, "new add-on"), "${library.size} in your library", "$watched to carry on with",
        ).joinToString(", ") + "." + if (failed > 0) " ${many(failed, "add-on")} couldn't be read." else ""
    }

    private suspend fun bringAddons(profile: Int): Pair<Int, Int> {
        val shares = profile != 1 && ask { api.profiles(it) }.any { it.index == profile && it.sharesAddons }
        val here = store.sources.value.map { it.source.key }.toSet()
        val wanted = ask { api.addons(it, if (shares) 1 else profile) }.filter { it.enabled }.mapNotNull { AddonLink.base(it.url) }.distinct()
            .filter { it !in here && it !in saved.addons }
        // All at once, but put in Nuvio's order.
        val found = coroutineScope { wanted.map { base -> async { try { base to AddonSource.fetch(base, client, log).second } catch (e: SourceException) { null } } }.awaitAll() }.filterNotNull()
        found.forEach { (base, manifest) -> store.saveAddon(base, manifest) }
        // One that couldn't be read is tried again next time.
        save(saved.copy(addons = saved.addons + found.map { it.first } + here.filter { it in wanted }))
        return found.size to wanted.size - found.size
    }

    private suspend fun bringProgress(profile: Int): Int {
        val news = ask { api.progress(it, profile, saved.watchedTo) }
        // Only the latest of each show counts, and only as many as anyone would scroll through.
        val entries = coroutineScope { news.distinctBy { it.type to it.contentId }.take(MOST).map { async { watching(it) } }.awaitAll() }.filterNotNull()
        store.mergeWatching(entries)
        news.firstOrNull()?.let { save(saved.copy(watchedTo = maxOf(it.at, saved.watchedTo ?: 0))) }
        return entries.size
    }

    private suspend fun watching(p: NuvioProgress): Watching? {
        val known = saved.library.firstOrNull { t -> t.type == p.type && t.refs.any { it.id == p.contentId } }
        val finished = p.durationMs > 0 && p.positionMs >= p.durationMs * 9 / 10
        if (finished && p.type == "movie") return null
        // Progress comes without a name, so an add-on is asked. For a finished episode, so is what follows it.
        val page = if (known == null || finished) look(known ?: Title(p.type, "", listOf(Ref(NuvioApi.SOURCE, p.contentId)), p.contentId.takeIf { it.matches(Regex("tt\\d+")) })) else null
        val title = known ?: page?.title ?: return null
        return NuvioProgressReader.entry(p, title, page?.episodes.orEmpty(), LocalDate.now().toString())
    }

    private suspend fun look(title: Title): TitlePage? {
        for (source in store.sources.value.map { it.source }) {
            if (source.detailsKey(title) == null) continue
            try { source.details(title)?.let { return it.copy(title = Merge.titles(it.title, title)) } } catch (e: SourceException) { /* The next one may know. */ }
        }
        return null
    }

    /** Taken when Nuvio's changes, so a choice made here isn't undone by the next sync. */
    private suspend fun bringLanguages(profile: Int) {
        val now = ask { api.languages(it, profile) }
        fun news(new: String?, old: String?) = new?.takeIf { it != old }
        store.updateSettings { s ->
            s.copy(
                soundLanguage = news(now.sound, saved.sound) ?: s.soundLanguage,
                soundSecond = news(now.soundSecond, saved.soundSecond) ?: s.soundSecond,
                subtitleLanguage = news(now.subtitles, saved.subtitles) ?: s.subtitleLanguage,
                subtitleSecond = news(now.subtitleSecond, saved.subtitleSecond) ?: s.subtitleSecond,
                // Off there turns them off here, and back on there turns them back on.
                subtitles = if (now.noSubtitles == saved.noSubtitles) s.subtitles else if (now.noSubtitles) 2 else 0,
            )
        }
        save(saved.copy(
            sound = now.sound ?: saved.sound, soundSecond = now.soundSecond ?: saved.soundSecond,
            subtitles = now.subtitles ?: saved.subtitles, subtitleSecond = now.subtitleSecond ?: saved.subtitleSecond, noSubtitles = now.noSubtitles,
        ))
    }

    private companion object { const val MOST = 25; const val MOST_UNSENT = 100 }
}
