package pl.godzinywyplaty.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AuthClientTest {

    @Test
    fun threeConcurrent401sShareOneRefresh() = runBlocking {
        val store = MemoryTokens()
        val refreshCalls = AtomicInteger()
        val barrier = CountDownLatch(3)
        val wire = Wire { _, url, _, bearer ->
            when {
                url.endsWith("/auth/login") -> HttpResult(200, LOGIN_BODY)
                url.endsWith("/auth/refresh") -> {
                    refreshCalls.incrementAndGet()
                    Thread.sleep(50) // widen the window so a missing mutex shows up
                    HttpResult(200, """{"access":"a2","refresh":"r2","expires_in":900}""")
                }
                bearer == "a1" -> {
                    barrier.countDown()
                    barrier.await(5, TimeUnit.SECONDS)
                    HttpResult(401, """{"error":"token_expired"}""")
                }
                else -> HttpResult(200, "{}")
            }
        }
        val auth = authOn(wire, store)
        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isSuccess)

        val results = (1..3)
            .map { async(Dispatchers.IO) { runCatching { auth.call("GET", "/me") } } }
            .awaitAll()

        assertTrue(results.all { it.isSuccess })
        assertEquals(1, refreshCalls.get())
        assertEquals("r2", store.value?.refresh)
    }

    @Test
    fun retriesOnceThenFails() = runBlocking {
        val meCalls = AtomicInteger()
        val refreshCalls = AtomicInteger()
        val wire = Wire { _, url, _, _ ->
            when {
                url.endsWith("/auth/login") -> HttpResult(200, LOGIN_BODY)
                url.endsWith("/auth/refresh") -> {
                    refreshCalls.incrementAndGet()
                    HttpResult(200, """{"access":"a2","refresh":"r2","expires_in":900}""")
                }
                else -> {
                    meCalls.incrementAndGet()
                    HttpResult(401, """{"error":"token_expired","message":"stale"}""")
                }
            }
        }
        val auth = authOn(wire)
        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isSuccess)

        val res = runCatching { auth.call("GET", "/me") }

        assertEquals(2, meCalls.get()) // original + exactly one retry
        assertEquals(1, refreshCalls.get())
        assertEquals("token_expired", (res.exceptionOrNull() as AuthException).code)
    }

    @Test
    fun rejectedRefreshWipesTokensAndLogsOut() = runBlocking {
        val store = MemoryTokens()
        val wire = Wire { _, url, _, _ ->
            when {
                url.endsWith("/auth/login") -> HttpResult(200, LOGIN_BODY)
                url.endsWith("/auth/refresh") -> HttpResult(401, """{"error":"token_invalid"}""")
                else -> HttpResult(401, """{"error":"token_expired"}""")
            }
        }
        val auth = authOn(wire, store)
        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isSuccess)

        val res = runCatching { auth.call("GET", "/me") }

        assertTrue(res.isFailure)
        assertNull(store.value)
        assertEquals(AuthState.SignedOut, auth.state().value)
    }

    @Test
    fun serverErrorKeepsTokensAndSession() = runBlocking {
        val store = MemoryTokens()
        val wire = Wire { _, url, _, _ ->
            when {
                url.endsWith("/auth/login") -> HttpResult(200, LOGIN_BODY)
                url.endsWith("/auth/refresh") -> HttpResult(503, """{"error":"server_error"}""")
                else -> HttpResult(401, """{"error":"token_expired"}""")
            }
        }
        val auth = authOn(wire, store)
        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isSuccess)

        val res = runCatching { auth.call("GET", "/me") }

        assertEquals("server_error", (res.exceptionOrNull() as AuthException).code)
        assertEquals("r1", store.value?.refresh)
        assertTrue(auth.state().value is AuthState.SignedIn)
    }
}
