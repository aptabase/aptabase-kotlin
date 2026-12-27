package com.aptabase

import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Delivers error reports in order, one per request as the error endpoint requires.
 *
 * Reports are kept in memory and retried when they fail with a network error, 408, 429 or 5xx.
 * Any other status drops the report, including 403, which means the monthly error quota is
 * exhausted.
 *
 * @param send returns the status code, or null when there's no response.
 */
internal class ErrorDispatcher<T : Any>(
    private val retryDelayMillis: Long = TimeUnit.SECONDS.toMillis(30),
    private val send: (T) -> Int?
) {
    // New reports are dropped when full, to keep the ones closest to the cause
    private val queue = LinkedBlockingDeque<T>(MAX_QUEUE_SIZE)

    // A single thread, so that reports are sent in order and never twice
    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "aptabase-errors").apply { isDaemon = true }
    }

    // Only used in the executor's thread
    private var retry: ScheduledFuture<*>? = null

    /** The returned future completes once delivery was attempted. */
    fun add(report: T): Future<*> {
        if (!queue.offerLast(report)) println("Error report queue is full. Dropping report.")
        return executor.submit { flush() }
    }

    private fun flush() {
        retry?.cancel(false)
        retry = null

        while (true) {
            val report = queue.peekFirst() ?: return
            val status = send(report)

            if (status == null || status == 408 || status == 429 || status >= 500) {
                println("trackError failed (${status ?: "no response"}). Will retry later.")
                retry = executor.schedule({ flush() }, retryDelayMillis, TimeUnit.MILLISECONDS)
                return
            }

            if (status >= 300) println("trackError failed with status code $status. Will not retry.")
            queue.pollFirst()
        }
    }

    companion object {
        const val MAX_QUEUE_SIZE = 25
    }
}
