package dev.willy1236.hanglisten

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

class TwitchHttpTest {
    @Test
    fun cancellationClosesAnInFlightSlowRequest() = runBlocking {
        withSlowEndpoint { url, opened, closed ->
            val request = async { TwitchHttp.get(url) }
            withTimeout(3_000) { opened.await() }
            withTimeout(1_000) { request.cancelAndJoin() }
            assertTrue(request.isCancelled)
            assertEquals(-1, withTimeout(4_000) { closed.await() })
        }
    }

    @Test
    fun completeResponseMustArriveBeforeOverallDeadline() = runBlocking {
        withSlowEndpoint { url, _, _ ->
            val result = runCatching { TwitchHttp.get(url, deadlineMs = 150) }
            assertTrue(result.exceptionOrNull() is SocketTimeoutException)
        }
    }

    private suspend fun withSlowEndpoint(
        check: suspend (String, CompletableDeferred<Unit>, CompletableDeferred<Int>) -> Unit,
    ) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val opened = CompletableDeferred<Unit>()
            val closed = CompletableDeferred<Int>()
            val listener = thread(isDaemon = true) {
                try {
                    server.accept().use { incoming ->
                        incoming.soTimeout = 5_000
                        val input = incoming.getInputStream()
                        // Consume HTTP headers, then withhold the entire response.
                        var ending = 0
                        while (ending != 0x0d0a0d0a) {
                            val byte = input.read()
                            if (byte < 0) return@thread
                            ending = (ending shl 8) or byte
                        }
                        opened.complete(Unit)
                        closed.complete(input.read())
                    }
                } catch (e: Exception) {
                    if (!opened.isCompleted) opened.completeExceptionally(e)
                    closed.completeExceptionally(e)
                }
            }
            try {
                check("http://127.0.0.1:${server.localPort}/slow", opened, closed)
            } finally {
                server.close()
                listener.join(1_000)
            }
        }
    }
}
