package com.shinibourne.dutchman.data.addon

/** List of Stremio-protocol addon base URLs. Add more here (or from settings later). */
class AddonRegistry(
    initial: List<String> = listOf(DEFAULT_TORRENTIO)
) {
    private val bases = initial.map { it.trimEnd('/') }.toMutableList()

    val addons: List<String> get() = bases.toList()

    fun add(baseUrl: String) {
        val b = baseUrl.trim().trimEnd('/')
        if (b.isNotEmpty() && b !in bases) bases.add(b)
    }

    fun remove(baseUrl: String) {
        bases.remove(baseUrl.trim().trimEnd('/'))
    }

    companion object {
        const val DEFAULT_TORRENTIO = "https://torrentio.strem.fun"
    }
}
