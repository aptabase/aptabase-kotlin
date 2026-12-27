package com.aptabase

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Runs the SDK against a local HTTP server. */
@RunWith(AndroidJUnit4::class)
class TrackErrorTest {
    private class Request(val path: String, val appKey: String?, val body: JSONObject)

    private val statuses = LinkedBlockingQueue<Int>()
    private val requests = LinkedBlockingQueue<Request>()
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching { server.accept().use(::handle) }
        }
    }

    private fun handle(socket: Socket) {
        val input = socket.getInputStream().bufferedReader()
        val path = input.readLine().split(" ")[1]
        val headers = generateSequence { input.readLine().takeIf { it.isNotEmpty() } }
            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }

        // The length is in bytes, and the bodies in these tests are ASCII
        val body = CharArray(headers.getValue("content-length").toInt())
        var read = 0
        while (read < body.size) read += input.read(body, read, body.size - read)

        // Read before the test sees the request, as it may then set the status of the next one
        val status = statuses.poll() ?: 202
        requests.add(Request(path, headers["app-key"], JSONObject(String(body))))
        socket.getOutputStream().write(
            "HTTP/1.1 $status X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
        )
    }

    private fun nextRequest() = checkNotNull(requests.poll(10, TimeUnit.SECONDS)) { "no request" }

    @After
    fun tearDown() = server.close()

    @Test
    fun reportsErrors() {
        Aptabase.instance.initialize(
            InstrumentationRegistry.getInstrumentation().targetContext,
            "A-SH-0000000000",
            InitOptions(host = "http://127.0.0.1:${server.localPort}", appVersion = "1.2.3")
        )

        Aptabase.instance.trackEvent("app_started")
        val event = nextRequest()
        assertEquals("/api/v0/event", event.path)

        // The first attempt fails, and is retried along with the next error
        statuses.add(503)
        Aptabase.instance.trackError(IllegalStateException("handled")).get(10, TimeUnit.SECONDS)
        Aptabase.instance.trackError(RuntimeException("crash"), fatal = true).get(10, TimeUnit.SECONDS)

        val reports = List(3) { nextRequest() }
        assertEquals(
            listOf(
                "IllegalStateException: handled",
                "IllegalStateException: handled",
                "Fatal RuntimeException: crash"
            ),
            reports.map { it.body.getString("errorMessage") }
        )
        for (report in reports) {
            assertEquals("/api/v0/error", report.path)
            assertEquals("A-SH-0000000000", report.appKey)
            assertEquals("Android", report.body.getString("osName"))
            assertEquals("1.2.3", report.body.getString("appVersion"))
            assertEquals(event.body.getString("sessionId"), report.body.getString("sessionId"))
            assertTrue(report.body.getString("stackTrace").contains("TrackErrorTest"))
        }
    }
}
