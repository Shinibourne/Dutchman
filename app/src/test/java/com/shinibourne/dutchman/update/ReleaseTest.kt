package com.shinibourne.dutchman.update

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

    @Test fun nothingWhenUpToDateOrLinkedElsewhere() {
        assertNull(Release.update(dto, "1.10.0", listOf("arm64-v8a"), "github.com"))
        assertNull(Release.update(dto, "0.4.0", listOf("arm64-v8a"), "example.org"))
        assertNull(Release.update(ReleaseDto(), "0.4.0", listOf("arm64-v8a"), "github.com"))
    }
}
