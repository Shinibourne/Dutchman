package com.shinibourne.dutchman.data.update

import com.squareup.moshi.Json
import java.net.URI

/** The fields used of GitHub's "latest release" answer. */
data class ReleaseDto(
    @Json(name = "tag_name") val tag: String? = null,
    @Json(name = "html_url") val page: String? = null,
    val body: String? = null,
    val assets: List<AssetDto>? = null
)

data class AssetDto(
    val name: String? = null,
    @Json(name = "browser_download_url") val url: String? = null
)

/** The same from GitLab, which names them differently. */
data class GitLabReleaseDto(
    @Json(name = "tag_name") val tag: String? = null,
    val description: String? = null,
    val assets: Assets? = null,
    @Json(name = "_links") val pages: Pages? = null
) {
    data class Assets(val links: List<Link>? = null)
    data class Link(val name: String? = null, val url: String? = null)
    data class Pages(val self: String? = null)

    fun toRelease() = ReleaseDto(tag, pages?.self, description, assets?.links?.map { AssetDto(it.name, it.url) })
}

/** A published version newer than the installed one. [url] opens in the browser: the file for this device, or the page. */
data class Update(val version: String, val notes: String, val url: String)

object Release {
    private val VERSION = Regex("""^v?(\d{1,4})\.(\d{1,4})\.(\d{1,4})(?![\d.])""")
    private val HEADING = Regex("^#{1,6} ")
    private const val MAX_NOTES = 1_500

    /** "v1.2.3" and "1.2.3-debug+abc" as numbers; null for anything else, such as "debug-latest". */
    fun parse(version: String): List<Int>? =
        VERSION.find(version.trim())?.groupValues?.drop(1)?.map { it.toInt() }

    fun isNewer(candidate: String, installed: String): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(installed) ?: return false
        for (i in a.indices) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    /**
     * The update [dto] offers over [installed], or null. [host] is the site asked: links elsewhere are not opened.
     * Without a file for any of [abis] it is the release's page, or nothing when [orPage] is off: a release can be for
     * phones alone.
     */
    fun update(dto: ReleaseDto, installed: String, abis: List<String>, host: String, orPage: Boolean = true): Update? {
        val tag = dto.tag ?: return null
        if (!isNewer(tag, installed)) return null
        val file = abis.firstNotNullOfOrNull { abi ->
            dto.assets.orEmpty().firstOrNull { isFor(it.name.orEmpty(), abi) && trusted(it.url, host) }?.url
        }
        val url = file ?: dto.page?.takeIf { orPage && trusted(it, host) } ?: return null
        return Update(parse(tag)!!.joinToString("."), notes(dto.body.orEmpty()), url)
    }

    /** "dutchman-1.2.0-arm64-v8a.apk", "dutchman-1.3.0-windows-x64.exe"; not a checksum or signature of one. */
    private fun isFor(name: String, abi: String): Boolean =
        "-$abi." in name && listOf(".sha256", ".sig", ".asc").none(name::endsWith)

    /** What's new, as plain text: the part above the first "---" line (below it: which file to download). */
    fun notes(body: String): String = body.replace("\r\n", "\n").lines()
        .takeWhile { it.trim() != "---" }
        .joinToString("\n") { it.replace("**", "").replace("`", "").replace(HEADING, "") }
        .trim().take(MAX_NOTES)

    private fun trusted(url: String?, host: String): Boolean {
        val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return false
        return uri.scheme == "https" && uri.host.equals(host, ignoreCase = true)
    }
}
