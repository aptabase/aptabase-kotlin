package com.aptabase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorReportTest {
    private fun report(throwable: Throwable, fatal: Boolean = false) = buildErrorReport(
        throwable,
        fatal,
        timestamp = "2026-01-01T00:00:00Z",
        sessionId = "session",
        env = EnvironmentInfo(osName = "Android", osVersion = "16", appVersion = "1.0.0"),
        sdkVersion = "aptabase-kotlin@0.0.0"
    )

    @Test
    fun reportsHandledErrors() {
        val report = report(IllegalStateException("boom", RuntimeException("cause")))
        assertEquals("IllegalStateException", report["errorType"])
        assertEquals("IllegalStateException: boom", report["errorMessage"])
        assertEquals("error", report["severity"])
        assertEquals("handled", report["kind"])
        assertTrue("reportsHandledErrors" in report["stackTrace"] as String)
        assertTrue("Caused by: java.lang.RuntimeException: cause" in report["stackTrace"] as String)
    }

    @Test
    fun reportsFatalErrors() {
        val report = report(IllegalStateException("boom"), fatal = true)
        assertEquals("Fatal IllegalStateException: boom", report["errorMessage"])
        assertEquals("fatal", report["severity"])
        assertEquals("crash", report["kind"])
    }

    @Test
    fun acceptsUnusualErrors() {
        assertEquals("RuntimeException", report(RuntimeException())["errorMessage"])
        assertEquals("RuntimeException", report(object : RuntimeException("x") {})["errorType"])

        val broken = object : RuntimeException() {
            override val message: String get() = error("broken")
        }
        assertEquals("RuntimeException: [unserializable error]", report(broken)["errorMessage"])
    }

    @Test
    fun truncatesWithoutSplittingSurrogatePairs() {
        val report = report(Exception("😀".repeat(6000)))
        val message = report["errorMessage"] as String
        assertTrue(message.length in 4999..5000)
        assertTrue(message.endsWith("😀"))
        assertTrue((report["stackTrace"] as String).length <= 10000)
    }
}
