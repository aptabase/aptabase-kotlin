package com.aptabase

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ErrorDispatcherTest {
    private val sent = Collections.synchronizedList(mutableListOf<Int>())

    @Test
    fun retriesInOrder() {
        for (status in listOf(null, 408, 429, 500, 503)) {
            sent.clear()
            val done = CountDownLatch(3)
            val dispatcher = ErrorDispatcher<Int>(retryDelayMillis = 50) {
                sent.add(it)
                done.countDown()
                if (sent.size == 1) status else 202
            }

            dispatcher.add(1).get(5, TimeUnit.SECONDS)
            dispatcher.add(2)
            done.await(5, TimeUnit.SECONDS)
            Thread.sleep(150)
            assertEquals("status $status", listOf(1, 1, 2), sent.toList())
        }
    }

    @Test
    fun retriesWithoutNewReports() {
        val done = CountDownLatch(2)
        val dispatcher = ErrorDispatcher<Int>(retryDelayMillis = 50) {
            sent.add(it)
            done.countDown()
            if (sent.size == 1) 503 else 202
        }

        dispatcher.add(1)
        done.await(5, TimeUnit.SECONDS)
        assertEquals(listOf(1, 1), sent.toList())
    }

    @Test
    fun dropsRejectedReports() {
        for (status in listOf(400, 401, 403)) {
            sent.clear()
            val dispatcher = ErrorDispatcher<Int>(retryDelayMillis = 20) {
                sent.add(it)
                status
            }
            dispatcher.add(1).get(5, TimeUnit.SECONDS)
            Thread.sleep(80)
            assertEquals("status $status", listOf(1), sent.toList())
        }
    }

    @Test
    fun capsTheQueue() {
        val online = CountDownLatch(1)
        val dispatcher = ErrorDispatcher<Int> {
            online.await(5, TimeUnit.SECONDS)
            sent.add(it)
            202
        }

        val pending = (0 until 30).map { dispatcher.add(it) }
        online.countDown()
        pending.forEach { it.get(5, TimeUnit.SECONDS) }
        assertEquals((0 until 25).toList(), sent.toList())
    }
}
