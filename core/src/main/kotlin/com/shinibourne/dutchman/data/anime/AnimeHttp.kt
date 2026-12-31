package com.shinibourne.dutchman.data.anime

import com.shinibourne.dutchman.data.logs.AppLog
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class HttpResult(val code: Int, val body: String, val retryAfterSeconds: Long? = null)

/** Minimal cancellable OkHttp calls, so per-source timeouts really abort the request. */
internal object AnimeHttp {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(45, TimeUnit.SECONDS)
            // Per address: a site has several, and one that never answers must not hold up the next for long.
            .connectTimeout(5, TimeUnit.SECONDS)
            .eventListener(object : EventListener() {
                override fun connectFailed(
                    call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?, ioe: IOException
                ) {
                    val kind = if (inetSocketAddress.address is Inet6Address) "IPv6" else "IPv4"
                    AppLog.i("AnimeHttp", "${call.request().url.host}: no connection over $kind (${ioe.javaClass.simpleName})")
                }
            })
            .build()
    }

    suspend fun execute(request: Request): HttpResult = call(request) { response ->
        HttpResult(response.code, response.body?.string().orEmpty(), response.header("Retry-After")?.toLongOrNull())
    }

    suspend fun getText(url: String): String {
        val result = execute(Request.Builder().url(url).build())
        if (result.code !in 200..299) throw IOException("HTTP ${result.code} from $url")
        return result.body
    }

    suspend fun <T> call(request: Request, read: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        continuation.resume(response.use(read))
                    } catch (e: Exception) {
                        continuation.resumeWithException(e)
                    }
                }
            })
        }
}
