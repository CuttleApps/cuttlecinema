package io.github.shoalapps.cuttlecinema.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fetches for add-ons. Links are never put in messages or logs, because they can hold keys. */
class AddonClient(http: OkHttpClient) {
    // Add-ons that search other sites can take a while to answer.
    private val http = http.newBuilder().callTimeout(40, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).build()

    suspend fun get(url: String): String {
        val request = runCatching { Request.Builder().url(url).header("Accept", "application/json").build() }
            .getOrElse { throw SourceException("This isn't a link the app can open.") }
        return withContext(Dispatchers.IO) {
            val response = try { http.newCall(request).await() } catch (e: IOException) {
                throw SourceException("Couldn't reach ${request.url.host}. Check the link and your connection.")
            }
            response.use {
                if (!it.isSuccessful) throw SourceException("${request.url.host} answered with an error (${it.code}).")
                val source = it.body!!.source()
                try {
                    if (source.request(MAX_BYTES + 1)) throw SourceException("${request.url.host} sent more than the app can read.")
                    source.buffer.readUtf8()
                } catch (e: IOException) {
                    throw SourceException("The connection to ${request.url.host} was lost.")
                }
            }
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, r, _ -> r.close() }
            override fun onFailure(call: Call, e: IOException) { if (waiting.isActive) waiting.resumeWithException(e) }
        })
        waiting.invokeOnCancellation { cancel() }
    }

    private companion object { const val MAX_BYTES = 16L * 1024 * 1024 }
}
