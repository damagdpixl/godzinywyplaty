package pl.godzinywyplaty.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.core.Settings
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SettingsWriterTest {

    @Test
    fun queueComposesEditsMadeWhileAWriteIsInFlight() {
        val queue = SettingsQueue(Settings())

        assertTrue(queue.submit { it.copy(rate = "40.00") })
        val first = queue.take()
        assertEquals("40.00", first?.rate)

        assertTrue(queue.submit { it.copy(rate = "41.00") })
        assertTrue(queue.submit { it.copy(nightPercent = "25") })

        assertEquals(first, queue.complete(ok = true))
        val second = queue.take()
        assertEquals("41.00", second?.rate)
        assertEquals("25", second?.nightPercent)
        assertEquals(second, queue.complete(ok = true))
        assertNull(queue.take())
    }

    @Test
    fun queueCoalescesManyEditsIntoOneSnapshot() {
        val queue = SettingsQueue(Settings())
        queue.submit { it.copy(rate = "40.00") }
        queue.submit { it.copy(rate = "41.00") }
        queue.submit { it.copy(rate = "42.00") }

        val snapshot = queue.take()
        assertEquals("42.00", snapshot?.rate)
        queue.complete(ok = true)
        assertNull(queue.take())
    }

    @Test
    fun queueRollsBackFailedWriteBeforeTheNextEdit() {
        val queue = SettingsQueue(Settings())
        queue.submit { it.copy(rate = "40.00") }
        val failed = queue.take()
        assertEquals("40.00", failed?.rate)

        assertNull(queue.complete(ok = false))
        assertNull(queue.take())

        queue.submit { it.copy(nightPercent = "25") }
        val next = queue.take()
        assertEquals(Settings().rate, next?.rate)
        assertEquals("25", next?.nightPercent)
    }

    @Test
    fun queueKeepsNewerEditThatArrivedDuringFailedWrite() {
        val queue = SettingsQueue(Settings())
        queue.submit { it.copy(rate = "40.00") }
        queue.take()
        queue.submit { it.copy(nightPercent = "25") }

        assertNull(queue.complete(ok = false))
        val retry = queue.take()
        assertEquals("40.00", retry?.rate)
        assertEquals("25", retry?.nightPercent)
    }

    @Test
    fun queuePicksUpExternalWriteWhenIdle() {
        var external = Settings(rate = "31.50")
        val queue = SettingsQueue(Settings(), current = { external })
        queue.submit { it.copy(rate = "40.00") }
        queue.take()
        queue.complete(ok = true)

        external = external.copy(rate = "50.00") // e.g. a sync pull landed while idle
        queue.submit { it.copy(nightPercent = "25") }
        val next = queue.take()
        assertEquals("50.00", next?.rate)
        assertEquals("25", next?.nightPercent)
    }

    @Test
    fun workerSerializesAndCoalescesWhileFirstWriteIsInFlight() {
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val done = CountDownLatch(2)
        val saved = Collections.synchronizedList(mutableListOf<Settings>())
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val writer = SettingsWriter(
            initial = Settings(),
            scope = scope,
            save = { s ->
                val now = active.incrementAndGet()
                maxActive.updateAndGet { prev -> maxOf(prev, now) }
                if (saved.isEmpty()) {
                    firstStarted.countDown()
                    releaseFirst.await(5, TimeUnit.SECONDS)
                }
                saved.add(s)
                active.decrementAndGet()
                done.countDown()
                true
            },
        )
        try {
            writer.submit { it.copy(rate = "40.00") }
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
            writer.submit { it.copy(rate = "41.00") }
            writer.submit { it.copy(rate = "42.00") }
            writer.submit { it.copy(nightPercent = "25") }
            writer.submit { it.copy(appLanguage = "en") }
            releaseFirst.countDown()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            Thread.sleep(100)

            assertEquals(2, saved.size)
            assertEquals("40.00", saved[0].rate)
            assertEquals("42.00", saved[1].rate)
            assertEquals("25", saved[1].nightPercent)
            assertEquals("en", saved[1].appLanguage)
            assertEquals(1, maxActive.get())
        } finally {
            releaseFirst.countDown()
            scope.cancel()
        }
    }

    @Test
    fun workerPublishesOnlyAfterASuccessfulSave() {
        val published = Collections.synchronizedList(mutableListOf<Settings>())
        val attempts = AtomicInteger(0)
        val firstAttempt = CountDownLatch(1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val writer = SettingsWriter(
            initial = Settings(),
            scope = scope,
            save = {
                val n = attempts.incrementAndGet()
                if (n == 1) firstAttempt.countDown()
                n > 1 // first write fails, retry succeeds
            },
            onSaved = { published.add(it) },
        )
        try {
            writer.submit { it.copy(rate = "40.00") }
            assertTrue(firstAttempt.await(5, TimeUnit.SECONDS))
            Thread.sleep(100) // let the worker record the failed write
            assertTrue("failed write must not publish", published.isEmpty())

            writer.submit { it.copy(nightPercent = "25") }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (published.isEmpty() && System.nanoTime() < deadline) Thread.sleep(10)
            assertEquals(1, published.size)
            assertEquals("25", published.single().nightPercent)
        } finally {
            scope.cancel()
        }
    }
}
