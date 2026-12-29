package io.github.shoalapps.cuttlecinema.torrent

import io.github.shoalapps.cuttlecinema.data.replaces
import java.io.File
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentInfo

/**
 * What's in the last torrents that were opened, and who was sharing them. Asking for both is most of the
 * wait when one is opened, so the second time it's skipped. No video is kept. [dir] can be deleted at any time.
 */
internal class TorrentMemory(private val dir: File) {
    class Known(val info: TorrentInfo, val people: List<TcpEndpoint>)

    private fun contents(hash: String) = File(dir, "$hash.torrent")
    private fun people(hash: String) = File(dir, "$hash.people")
    /** The part of the network that people are found through that this phone knows. */
    private val network = File(dir, "network")

    fun recall(hash: String): Known? = runCatching {
        val file = contents(hash).takeIf { it.isFile } ?: return null
        val info = TorrentInfo(file.readBytes())
        check(info.isValid && info.infoHashes().best.toHex() == hash)
        file.setLastModified(System.currentTimeMillis())
        Known(info, runCatching { people(hash).readLines().mapNotNull(::endpoint) }.getOrDefault(emptyList()))
    }.getOrElse { contents(hash).delete(); null }

    fun keep(hash: String, info: TorrentInfo) {
        runCatching {
            write(contents(hash), AddTorrentParams.writeResumeDataBuf(AddTorrentParams().apply { torrentInfo = info; infoHashes = info.infoHashes() }))
            dir.listFiles { f -> f.name.endsWith(".torrent") }.orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach {
                it.delete()
                people(it.nameWithoutExtension).delete()
            }
        }
    }

    /** [addresses] are "tcp://1.2.3.4:5678". With nobody there, the last ones stay, as they may be back. */
    fun met(hash: String, addresses: List<String>) {
        if (addresses.isNotEmpty() && contents(hash).isFile) runCatching { write(people(hash), addresses.map { it.substringAfter("://") }.distinct().take(PEOPLE).joinToString("\n").toByteArray()) }
    }

    fun network(): ByteArray? = runCatching { network.takeIf { it.isFile }?.readBytes() }.getOrNull()
    fun keepNetwork(state: ByteArray) { runCatching { write(network, state) } }

    /** Whole or not at all, even if the app is ended half way. */
    private fun write(file: File, bytes: ByteArray) {
        dir.mkdirs()
        val part = File(dir, file.name + ".part")
        part.writeBytes(bytes)
        check(part.replaces(file))
    }

    private fun endpoint(address: String): TcpEndpoint? {
        val port = address.substringAfterLast(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return runCatching { TcpEndpoint(address.substringBeforeLast(':').removeSurrounding("[", "]"), port) }.getOrNull()
    }

    private companion object {
        const val KEEP = 40
        const val PEOPLE = 60
    }
}
