package com.shinibourne.dutchman.logs

import com.shinibourne.dutchman.data.logs.CrashReports
import com.shinibourne.dutchman.data.logs.LogRedactor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportsTest {
    @Test fun keepsTheTraceAndLosesTheLink() {
        val error = IllegalStateException("boom", RuntimeException("GET https://cdn.example/dl/abc?token=s3cret failed"))
        val report = CrashReports.report("main", error, 0L, "1.0.0 (10000)")
        assertTrue("version 1.0.0 (10000), thread main" in report)
        assertTrue("IllegalStateException: boom" in report)
        assertTrue("Caused by: java.lang.RuntimeException" in report)
        assertFalse("s3cret" in report.lines().joinToString("\n") { LogRedactor.redact(it) })
    }
}
