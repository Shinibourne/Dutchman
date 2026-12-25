package com.shinibourne.dutchman.data.debrid

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** HTTP for the debrid APIs. No logging interceptor on purpose: requests carry the key. */
object DebridHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    /** Status and body of [request]; cancelling the coroutine cancels the call. */
    suspend fun send(client: OkHttpClient, request: Request, service: String): Pair<Int, String> =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) =
                    continuation.resumeWithException(DebridException("NETWORK", "Couldn't reach $service", 0))

                override fun onResponse(call: Call, response: Response) {
                    try {
                        continuation.resume(response.use { it.code to it.body?.string().orEmpty() })
                    } catch (e: IOException) {
                        onFailure(call, e)
                    }
                }
            })
        }
}
