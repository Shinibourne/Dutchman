package com.shinibourne.dutchman.update

import com.shinibourne.dutchman.data.update.AssetDto
import com.shinibourne.dutchman.data.update.GitLabReleaseDto
import com.shinibourne.dutchman.data.update.Release
import com.shinibourne.dutchman.data.update.ReleaseDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val base = "https://github.com/Shinibourne/Dutchman/releases"
    private val dto = Moshi.Builder().add(KotlinJsonAdapterFactory()).build().adapter(ReleaseDto::class.java).fromJson(
        """{"tag_name":"v1.10.0","html_url":"$base/tag/v1.10.0","draft":false,
            "body":"## New\r\n- **Faster** start\r\n\r\n---\r\n\r\nWhich file?","assets":[
            {"name":"SHA256SUMS.txt","browser_download_url":"$base/download/v1.10.0/SHA256SUMS.txt"},
            {"name":"dutchman-1.10.0-arm64-v8a.apk","browser_download_url":"$base/download/v1.10.0/a.apk"},
            {"name":"dutchman-1.10.0-armeabi-v7a.apk","browser_download_url":"$base/download/v1.10.0/b.apk"}]}"""
    )!!

    @Test fun comparesNumbersNotText() {
        assertTrue(Release.isNewer("v1.10.0", "1.9.9"))
        assertTrue(Release.isNewer("1.0.0", "0.4.0-debug+abc1234"))
        assertFalse(Release.isNewer("v1.2.3", "1.2.3"))
        assertFalse(Release.isNewer("v1.2.3", "1.3.0"))
        assertFalse(Release.isNewer("debug-latest", "0.1.0"))
        assertNull(Release.parse("1.2.3.4"))
    }

    @Test fun offersThePhonesOwnApk() {
        val update = Release.update(dto, "0.4.0", listOf("arm64-v8a", "armeabi-v7a"), "github.com")!!
        assertEquals("1.10.0", update.version)
        assertEquals("$base/download/v1.10.0/a.apk", update.url)
        assertEquals("New\n- Faster start", update.notes)
        assertEquals("$base/download/v1.10.0/b.apk", Release.update(dto, "0.4.0", listOf("armeabi-v7a"), "github.com")?.url)
    }

    @Test fun fallsBackToThePage() {
        assertEquals("$base/tag/v1.10.0", Release.update(dto, "0.4.0", listOf("x86"), "github.com")?.url)
    }

    @Test fun aPcGetsItsOwnFileOrNothing() {
        assertNull(Release.update(dto, "0.4.0", listOf("linux-x64"), "github.com", orPage = false))
        val files = listOf("windows-x64.exe", "linux-x64.tar.gz.sha256", "linux-x64.tar.gz")
            .map { AssetDto("dutchman-1.10.0-$it", "$base/download/v1.10.0/$it") }
        val both = dto.copy(assets = dto.assets.orEmpty() + files)
        fun url(system: String) = Release.update(both, "0.4.0", listOf(system), "github.com", orPage = false)?.url
        assertEquals("$base/download/v1.10.0/linux-x64.tar.gz", url("linux-x64"))
        assertEquals("$base/download/v1.10.0/windows-x64.exe", url("windows-x64"))
    }

    @Test fun nothingWhenUpToDateOrLinkedElsewhere() {
        assertNull(Release.update(dto, "1.10.0", listOf("arm64-v8a"), "github.com"))
        assertNull(Release.update(dto, "0.4.0", listOf("arm64-v8a"), "example.org"))
        assertNull(Release.update(ReleaseDto(), "0.4.0", listOf("arm64-v8a"), "github.com"))
    }

    @Test fun readsGitLabsAnswer() {
        val packages = "https://gitlab.com/api/v4/projects/dutchman-app%2Fdutchman/packages/generic/dutchman/1.0.2"
        val release = Moshi.Builder().add(KotlinJsonAdapterFactory()).build().adapter(GitLabReleaseDto::class.java).fromJson(
            """{"tag_name":"v1.0.2","name":"Dutchman 1.0.2","description":"- Backup\n\n---\n\nWhich file?","assets":{"count":6,
                "sources":[{"format":"zip","url":"https://gitlab.com/x.zip"}],"links":[
                {"id":1,"name":"dutchman-1.0.2-arm64-v8a.apk","url":"$packages/dutchman-1.0.2-arm64-v8a.apk","link_type":"package"}]},
                "_links":{"self":"https://gitlab.com/dutchman-app/dutchman/-/releases/v1.0.2"}}"""
        )!!.toRelease()
        val update = Release.update(release, "1.0.1", listOf("arm64-v8a"), "gitlab.com")!!
        assertEquals("$packages/dutchman-1.0.2-arm64-v8a.apk", update.url)
        assertEquals("- Backup", update.notes)
        assertEquals("https://gitlab.com/dutchman-app/dutchman/-/releases/v1.0.2",
            Release.update(release, "1.0.1", listOf("x86"), "gitlab.com")?.url)
    }
}
