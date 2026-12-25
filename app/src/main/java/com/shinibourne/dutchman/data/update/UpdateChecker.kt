package com.shinibourne.dutchman.data.update

import android.content.Context
import android.os.Build
import android.util.Log
import com.shinibourne.dutchman.BuildConfig
import com.shinibourne.dutchman.data.settings.SettingsStore
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface UpdateResult {
    data class Available(val update: Update) : UpdateResult
    data object UpToDate : UpdateResult
    data object NoRelease : UpdateResult
    data object Failed : UpdateResult
}

/** Looks for a newer published release. Sends nothing about the viewer: one plain request to the project's page. */
object UpdateChecker {
    private const val TAG = "Update"
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** Where a release is looked for ([host] serves its links). The next one is asked only when one doesn't answer. */
    private class Source(val api: String, val host: String)

    private val sources = listOf(
        Source("https://api.github.com/repos/Shinibourne/Dutchman/releases/latest", "github.com")
    )

    private val client by lazy {
        OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    }
    private val adapter by lazy {
        Moshi.Builder().add(KotlinJsonAdapterFactory()).build().adapter(ReleaseDto::class.java)
    }

    private val _prompt = MutableStateFlow<Update?>(null)

    /** The update to show in a dialog; null when there is none or it was answered. */
    val prompt: StateFlow<Update?> = _prompt.asStateFlow()

    /** At most once a day, and only when "Check for updates" is on. A version answered with "Later" stays quiet. */
    suspend fun checkDaily(context: Context) {
        val settings = SettingsStore.get(context)
        val state = settings.updateState.first()
        val now = System.currentTimeMillis()
        // A clock set back must not stop the checks: only a last check within the past day counts.
        if (!state.enabled || now - state.lastCheckMs in 0 until DAY_MS) return
        val result = check()
        if (result == UpdateResult.Failed) return
        settings.setUpdateChecked(now)
        if (result is UpdateResult.Available && result.update.version != state.dismissedVersion) {
            _prompt.value = result.update
        }
    }

    /** "Check now": always asks, and shows a version even after "Later". */
    suspend fun checkNow(): UpdateResult = check().also { if (it is UpdateResult.Available) _prompt.value = it.update }

    fun close() {
        _prompt.value = null
    }

    private suspend fun check(): UpdateResult = withContext(Dispatchers.IO) {
        var noRelease = false
        for (source in sources) {
            try {
                val request = Request.Builder().url(source.api).header("Accept", "application/json").build()
                client.newCall(request).execute().use { response ->
                    if (response.code == 404) {
                        noRelease = true
                    } else {
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val dto = adapter.fromJson(response.body!!.source()) ?: throw IOException("empty answer")
                        val update = Release.update(
                            dto, BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS.toList(), source.host
                        )
                        return@withContext update?.let { UpdateResult.Available(it) } ?: UpdateResult.UpToDate
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Check failed at ${source.host}: ${e.javaClass.simpleName} ${e.message}")
            }
        }
        if (noRelease) UpdateResult.NoRelease else UpdateResult.Failed
    }
}
