package com.smsgateway.app

import com.smsgateway.app.util.superviseForever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SuperviseTest {
    @Test
    fun restartsAfterExceptionsUntilBlockStaysUp() = runTest {
        var runs = 0
        val failures = mutableListOf<Throwable?>()
        val job = launch {
            superviseForever("t", minDelayMs = 1_000, maxDelayMs = 8_000, clock = { testScheduler.currentTime }, onFailure = { _, e -> failures += e }) {
                runs++
                if (runs <= 3) throw IllegalStateException("boom $runs")
                awaitCancellation()
            }
        }
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(4, runs)
        assertEquals(3, failures.size)
        assertTrue(failures.all { it is IllegalStateException })
        job.cancel()
    }

    @Test
    fun restartsABlockThatReturns() = runTest {
        var runs = 0
        val failures = mutableListOf<Throwable?>()
        val job = launch {
            superviseForever("t", minDelayMs = 1_000, maxDelayMs = 1_000, clock = { testScheduler.currentTime }, onFailure = { _, e -> failures += e }) {
                runs++
            }
        }
        advanceTimeBy(5_500)
        runCurrent()
        assertTrue("runs=$runs", runs >= 5)
        assertTrue(failures.all { it == null })
        job.cancel()
    }

    @Test
    fun cancellationStopsIt() = runTest {
        var runs = 0
        val job = launch {
            superviseForever("t", clock = { testScheduler.currentTime }, onFailure = { _, _ -> }) {
                runs++
                throw CancellationException("stop")
            }
        }
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(1, runs)
        assertTrue(job.isCancelled)
    }
}
