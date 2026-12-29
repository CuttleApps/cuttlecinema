package io.github.shoalapps.cuttlecinema.data

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fetches for add-ons and media servers. Links are never put in messages or logs, because they can hold keys. */
class AddonClient(http: OkHttpClient) {
    // Add-ons that search other sites can take a while to answer.
    private val http = http.newBuilder().callTimeout(40, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).build()

    /** What a site said, whether or not it was an error. */
    class Answer(val code: Int, val text: String)

    suspend fun get(url: String): String {
        val answer = ask(url)
        if (answer.code !in 200..299) throw refused(url.toHttpUrl().host, answer.code)
        return answer.text
    }

    /** Sends [json] when there is some, or asks for something to be taken away with [delete]. Throws only when no answer came. */
    suspend fun ask(url: String, headers: Map<String, String> = emptyMap(), json: String? = null, delete: Boolean = false): Answer {
        val request = runCatching {
            Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", "CuttleCinema")
                .apply { headers.forEach { (k, v) -> header(k, v) }; json?.let { post(it.toRequestBody("application/json".toMediaType())) }; if (delete) delete() }.build()
        }
            .getOrElse { throw SourceException("This isn't a link the app can open.", Fault.BAD_LINK) }
        return withContext(Dispatchers.IO) {
            val response = try { http.newCall(request).await() } catch (e: IOException) {
                throw unreachable(request.url.host, e)
            }
            response.use {
                val source = it.body!!.source()
                try {
                    if (source.request(MAX_BYTES + 1)) throw SourceException("${request.url.host} sent more than the app can read.", Fault.TOO_BIG)
                    Answer(it.code, source.buffer.readUtf8().removePrefix("\uFEFF"))
                } catch (e: IOException) {
                    throw if (e is InterruptedIOException) unreachable(request.url.host, e) else SourceException("The connection to ${request.url.host} was lost.", Fault.CUT_OFF)
                }
            }
        }
    }

    private fun unreachable(host: String, e: IOException) = when (e) {
        is UnknownHostException -> SourceException("Couldn't find $host. Check the link and your connection.", Fault.NOT_FOUND)
        // OkHttp's own time limit and a silent connection are both kinds of this.
        is InterruptedIOException -> SourceException("$host took too long to answer. Try again in a moment.", Fault.TOO_SLOW)
        is SSLException -> SourceException("$host didn't give a secure connection.", Fault.NOT_SECURE)
        is ConnectException -> SourceException("$host isn't accepting connections. It may be offline.", Fault.NO_ANSWER)
        else -> SourceException("Couldn't reach $host. Check the link and your connection.", Fault.CUT_OFF)
    }

    fun refused(host: String, code: Int) = SourceException(
        when (code) {
            401, 403 -> "$host turned the app away ($code). Its link may have expired, or need setting up again."
            404, 410 -> "$host doesn't have this ($code)."
            429 -> "$host has had too many requests ($code). Try again in a while."
            in 500..599 -> "$host is having trouble ($code). Try again later."
            else -> "$host answered with an error ($code)."
        },
        Fault.ERROR_CODE, code,
    )

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, r, _ -> r.close() }
            override fun onFailure(call: Call, e: IOException) { if (waiting.isActive) waiting.resumeWithException(e) }
        })
        waiting.invokeOnCancellation { cancel() }
    }

    private companion object { const val MAX_BYTES = 16L * 1024 * 1024 }
}
