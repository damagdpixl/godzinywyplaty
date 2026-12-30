package pl.godzinywyplaty.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun verifyAndResetConfirmSendEmailPrefixedToken() = runBlocking {
        val bodies = mutableListOf<Pair<String, JSONObject>>()
        val wire = Wire { _, url, body, _ ->
            if (url.endsWith("/auth/verify") || url.endsWith("/auth/reset/confirm")) {
                bodies += url.substringAfterLast("/auth/") to JSONObject(body.orEmpty())
                HttpResult(204, "")
            } else HttpResult(200, "{}")
        }
        val auth = authOn(wire)

        assertTrue(auth.verify("a@b.pl", "123456").isSuccess)
        assertEquals("verify", bodies.last().first)
        assertEquals("a@b.pl:123456", bodies.last().second.getString("token"))

        assertTrue(auth.resetConfirm("a@b.pl", "654321", "new password").isSuccess)
        assertEquals("reset/confirm", bodies.last().first)
        val reset = bodies.last().second
        assertEquals("a@b.pl:654321", reset.getString("token"))
        assertEquals("new password", reset.getString("password"))

        val callsBefore = wire.calls.size
        val res = auth.verify("   ", "123456")
        assertTrue(res.isFailure)
        assertEquals("token_invalid", (res.exceptionOrNull() as AuthException).code)
        assertEquals(callsBefore, wire.calls.size)
    }

    @Test
    fun logoutDuringRefreshDropsRotatedTokens() = runBlocking {
        val store = MemoryTokens()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val wire = Wire { _, url, _, bearer ->
            when {
                url.endsWith("/auth/login") -> HttpResult(200, LOGIN_BODY)
                url.endsWith("/auth/refresh") -> {
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    HttpResult(200, """{"access":"a2","refresh":"r2","expires_in":900}""")
                }
                url.endsWith("/auth/logout") -> HttpResult(204, "")
                bearer == "a1" -> HttpResult(401, """{"error":"token_expired"}""")
                else -> HttpResult(200, "{}")
            }
        }
        val auth = authOn(wire, store)
        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isSuccess)

        val job = async(Dispatchers.IO) { runCatching { auth.call("GET", "/me") } }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        auth.logout()
        release.countDown()
        job.await()

        assertNull(store.value)
        assertEquals(AuthState.SignedOut, auth.state().value)
    }

    @Test
    fun loginDuringRefreshKeepsNewLogin() = runBlocking {
        val store = MemoryTokens()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val wire = Wire { _, url, body, bearer ->
            when {
                url.endsWith("/auth/login") ->
                    if (body.orEmpty().contains("new@b.pl")) {
                        HttpResult(
                            200,
                            """{"access":"a3","refresh":"r3","expires_in":900,"user":{"id":"u","email":"new@b.pl","verified":true}}""",
                        )
                    } else {
                        HttpResult(200, LOGIN_BODY)
                    }
                url.endsWith("/auth/refresh") -> {
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    HttpResult(200, """{"access":"a2","refresh":"r2","expires_in":900}""")
                }
                bearer == "a1" -> HttpResult(401, """{"error":"token_expired"}""")
                else -> HttpResult(200, "{}")
            }
        }
        val auth = authOn(wire, store)
        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isSuccess)

        val job = async(Dispatchers.IO) { runCatching { auth.call("GET", "/me") } }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(auth.login("new@b.pl", "password1234", "Pixel").isSuccess)
        release.countDown()
        job.await()

        assertEquals("r3", store.value?.refresh)
        assertEquals(AuthState.SignedIn("new@b.pl"), auth.state().value)
    }

    @Test
    fun tokenSaveRunsOffCallerThread() = runBlocking {
        val store = RecordingTokens()
        val wire = Wire { _, url, _, _ ->
            if (url.endsWith("/auth/login")) HttpResult(200, LOGIN_BODY) else HttpResult(200, "{}")
        }
        val auth = authOn(wire, store)

        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isSuccess)

        assertEquals(1, store.saveThreads.size)
        assertTrue(store.saveThreads.single() != Thread.currentThread().name)
        assertTrue(auth.state().value is AuthState.SignedIn)
    }

    @Test
    fun failedTokenSaveDoesNotExposeAccess() = runBlocking {
        val store = RecordingTokens(failSave = true)
        val bearers = mutableListOf<String?>()
        val wire = Wire { _, url, _, bearer ->
            bearers += bearer
            if (url.endsWith("/auth/login")) HttpResult(200, LOGIN_BODY) else HttpResult(200, "{}")
        }
        val auth = authOn(wire, store)

        assertTrue(auth.login("a@b.pl", "password1234", "Pixel").isFailure)
        assertTrue(runCatching { auth.call("GET", "/me") }.isSuccess)
        assertFalse("a1" in bearers)
        val settled = withTimeout(5_000) { auth.state().first { it != AuthState.Loading } }
        assertEquals(AuthState.SignedOut, settled)
    }

    @Test
    fun wipeRacingLoginNeverLeavesSignedInWithEmptyStore() = runBlocking {
        val saveEntered = CountDownLatch(1)
        val releaseSave = CountDownLatch(1)
        val store = object : TokenStorage {
            @Volatile var value: Tokens? = null
            override fun load(): Tokens? = value
            override fun save(tokens: Tokens) {
                if (tokens.refresh == "r1") {
                    saveEntered.countDown()
                    releaseSave.await(5, TimeUnit.SECONDS)
                }
                value = tokens
            }
            override fun clear() {
                value = null
            }
        }
        val wire = Wire { _, url, body, _ ->
            when {
                url.endsWith("/auth/login") && body.orEmpty().contains("new@b.pl") -> HttpResult(200, LOGIN_BODY)
                url.endsWith("/auth/login") -> HttpResult(
                    200,
                    """{"access":"a0","refresh":"r0","expires_in":900,"user":{"id":"u","email":"old@b.pl","verified":true}}""",
                )
                url.endsWith("/auth/reset/confirm") -> HttpResult(204, "")
                else -> HttpResult(204, "")
            }
        }
        val auth = authOn(wire, store)
        assertTrue(auth.login("old@b.pl", "password1234", "Pixel").isSuccess)
        assertEquals(AuthState.SignedIn("old@b.pl"), auth.state().value)

        // The login is inside tokens.save (holding the store gate) when the wipe starts.
        val login = async(Dispatchers.IO) { auth.login("new@b.pl", "password1234", "Pixel") }
        assertTrue(saveEntered.await(5, TimeUnit.SECONDS))
        val wipe = async(Dispatchers.IO) { auth.resetConfirm("new@b.pl", "123456", "new password") }
        // Old wipe publishes SignedOut before queueing on the store gate; the fixed wipe queues first.
        withTimeoutOrNull(500) { auth.state().first { it == AuthState.SignedOut } }
        releaseSave.countDown()

        assertTrue(login.await().isSuccess)
        assertTrue(wipe.await().isSuccess)
        assertEquals(AuthState.SignedOut, auth.state().value)
        assertNull(store.value)
    }

    @Test
    fun tokenLoadRunsOffCallerThread() = runBlocking {
        val store = RecordingTokens(Tokens("r0", "a@b.pl"))
        val wire = Wire { _, _, _, _ -> HttpResult(200, "{}") }
        val auth = authOn(wire, store)

        val state = withTimeout(5_000) { auth.state().first { it is AuthState.SignedIn } }

        assertEquals(AuthState.SignedIn("a@b.pl"), state)
        assertTrue(store.loadThreads.isNotEmpty())
        assertTrue(store.loadThreads.single() != Thread.currentThread().name)
    }

    @Test
    fun startsLoadingThenSettlesSignedInFromStoredTokens() = runBlocking {
        val release = CountDownLatch(1)
        val store = object : TokenStorage {
            override fun load(): Tokens? {
                release.await(5, TimeUnit.SECONDS)
                return Tokens("r0", "a@b.pl")
            }
            override fun save(tokens: Tokens) {}
            override fun clear() {}
        }
        val auth = authOn(Wire { _, _, _, _ -> HttpResult(200, "{}") }, store)

        assertEquals(AuthState.Loading, auth.state().value)
        release.countDown()
        val settled = withTimeout(5_000) { auth.state().first { it != AuthState.Loading } }
        assertEquals(AuthState.SignedIn("a@b.pl"), settled)
    }

    @Test
    fun startsLoadingThenSettlesSignedOutWithoutStoredTokens() = runBlocking {
        val release = CountDownLatch(1)
        val store = object : TokenStorage {
            override fun load(): Tokens? {
                release.await(5, TimeUnit.SECONDS)
                return null
            }
            override fun save(tokens: Tokens) {}
            override fun clear() {}
        }
        val auth = authOn(Wire { _, _, _, _ -> HttpResult(200, "{}") }, store)

        assertEquals(AuthState.Loading, auth.state().value)
        release.countDown()
        val settled = withTimeout(5_000) { auth.state().first { it != AuthState.Loading } }
        assertEquals(AuthState.SignedOut, settled)
    }
}
