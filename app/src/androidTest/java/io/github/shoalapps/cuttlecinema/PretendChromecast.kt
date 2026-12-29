package io.github.shoalapps.cuttlecinema

import io.github.shoalapps.common.player.cast.Tv
import java.io.DataInputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject

/** Answers as a Chromecast does, on this phone. It fetches the start of what it's given but draws nothing. */
class PretendChromecast : AutoCloseable {
    class Load(val title: String, val type: String, val startMs: Long, val answer: Int, val firstBytes: String)

    val loads = CopyOnWriteArrayList<Load>()
    /** What it was told, in order. */
    val told = CopyOnWriteArrayList<String>()

    private val door = HandshakeCertificates.Builder()
        .heldCertificate(HeldCertificate.Builder().commonName("pretend").addSubjectAlternativeName("localhost").build()).build()
        .sslContext().serverSocketFactory.createServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    private var output: OutputStream? = null
    private var open = false
    private var state = "IDLE"
    private var at = 0.0
    private var since = 0L

    /** As if it had been found on the Wi-Fi. The library keeps the way to make one to itself. */
    val tv: Tv = Tv::class.java.declaredConstructors.first { it.parameterCount == 5 }.apply { isAccessible = true }
        .newInstance("Pretend TV", Tv.Kind.GOOGLE_CAST, "127.0.0.1", door.localPort, mapOf("id" to "pretend")) as Tv

    init { thread(isDaemon = true) { runCatching { while (true) { val phone = door.accept(); thread(isDaemon = true) { runCatching { serve(phone) } } } } } }

    @get:Synchronized val positionMs get() = ((at + if (state == "PLAYING") (System.currentTimeMillis() - since) / 1000.0 else 0.0) * 1000).toLong()

    /** The video runs out. */
    fun finish() { change("IDLE", 0.0); media(0, "FINISHED") }

    @Synchronized private fun change(state: String, at: Double) { this.state = state; this.at = at; since = System.currentTimeMillis() }

    private fun serve(phone: Socket) {
        output = phone.getOutputStream()
        val input = DataInputStream(phone.getInputStream())
        while (true) {
            val (to, namespace, payload) = read(ByteArray(input.readInt()).also(input::readFully))
            val what = JSONObject(payload)
            val kind = what.optString("type")
            val request = what.optInt("requestId")
            when {
                namespace.endsWith("heartbeat") -> if (kind == "PING") send("receiver-0", namespace, JSONObject().put("type", "PONG"))
                namespace.endsWith("connection") -> Unit
                namespace.endsWith("receiver") -> {
                    if (kind == "LAUNCH") open = true
                    if (kind == "STOP") told += kind
                    val apps = JSONArray()
                    if (open) apps.put(JSONObject().put("appId", "CC1AD845").put("transportId", "web-1").put("sessionId", "s1"))
                    send(to, namespace, JSONObject().put("type", "RECEIVER_STATUS").put("requestId", request).put("status", JSONObject().put("applications", apps).put("volume", JSONObject().put("level", 0.5))))
                }
                else -> {
                    when (kind) {
                        "LOAD" -> {
                            val item = what.getJSONObject("media")
                            val start = what.optDouble("currentTime", 0.0)
                            val web = URL(item.getString("contentId")).openConnection() as HttpURLConnection
                            web.setRequestProperty("Range", "bytes=0-3")
                            val answer = web.responseCode
                            val first = if (answer < 400) web.inputStream.use { s -> ByteArray(4).also { DataInputStream(s).readFully(it) } } else ByteArray(0)
                            change("PLAYING", start)
                            loads += Load(item.getJSONObject("metadata").getString("title"), item.getString("contentType"), (start * 1000).toLong(), answer, first.joinToString("") { "%02x".format(it) })
                        }
                        "PLAY" -> change("PLAYING", positionMs / 1000.0)
                        "PAUSE" -> change("PAUSED", positionMs / 1000.0)
                        "SEEK" -> change(state, what.getDouble("currentTime"))
                    }
                    if (kind != "GET_STATUS") told += kind
                    media(request)
                }
            }
        }
    }

    private fun media(request: Int, why: String? = null) = send("web-1", "urn:x-cast:com.google.cast.media", JSONObject().put("type", "MEDIA_STATUS").put("requestId", request).put("status", JSONArray().put(
        JSONObject().put("mediaSessionId", 1).put("playerState", state).put("currentTime", positionMs / 1000.0).put("playbackRate", 1)
            .put("media", JSONObject().put("duration", 40.0)).apply { why?.let { put("idleReason", it) } },
    )))

    @Synchronized private fun send(from: String, namespace: String, what: JSONObject) {
        val m = Buffer().writeByte(0x08).writeByte(0)
        fun text(field: Int, value: String) {
            val bytes = value.toByteArray()
            m.writeByte(field shl 3 or 2)
            var n = bytes.size
            while (n > 0x7F) { m.writeByte(n and 0x7F or 0x80); n = n ushr 7 }
            m.writeByte(n).write(bytes)
        }
        text(2, from); text(3, "sender-0"); text(4, namespace)
        m.writeByte(0x28).writeByte(0)
        text(6, what.toString())
        output?.run { write(Buffer().writeInt(m.size.toInt()).apply { writeAll(m) }.readByteArray()); flush() }
    }

    /** Who it's for, what about, and the message. */
    private fun read(bytes: ByteArray): Triple<String, String, String> {
        val m = Buffer().write(bytes)
        fun number(): Int { var n = 0; var shift = 0; while (true) { val b = m.readByte().toInt(); n = n or (b and 0x7F shl shift); if (b >= 0) return n; shift += 7 } }
        val texts = HashMap<Int, String>()
        while (!m.exhausted()) { val tag = number(); if (tag and 7 == 2) texts[tag ushr 3] = m.readUtf8(number().toLong()) else number() }
        return Triple(texts[3].orEmpty(), texts[4].orEmpty(), texts[6].orEmpty())
    }

    override fun close() { runCatching { door.close() } }
}
