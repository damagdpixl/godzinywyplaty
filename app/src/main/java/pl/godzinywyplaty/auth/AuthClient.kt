package pl.godzinywyplaty.auth

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

sealed class AuthState {
    /** Initial Keystore load has not settled yet; the Account screen renders a neutral placeholder. */
    object Loading : AuthState()
    object SignedOut : AuthState()
    data class SignedIn(val email: String, val verified: Boolean = true) : AuthState()
}

/**
 * Account handle. Every instance built from a Context shares one process-wide [AuthSession], so the
 * Account screen and [SyncEngine] can never rotate the same refresh token twice — the server revokes
 * the whole family on reuse. The [TokenStorage] constructor makes isolated instances for tests.
 */
class AuthClient private constructor(private val session: AuthSession) {

    internal constructor(tokens: TokenStorage, api: AuthApi) : this(AuthSession(tokens, api))

    constructor(context: Context) : this(shared(context))

    fun state(): StateFlow<AuthState> = session.state()

    suspend fun register(email: String, password: String): Result<Unit> = session.register(email, password)

    suspend fun verify(email: String, code: String): Result<Unit> = session.verify(email, code)

    suspend fun login(email: String, password: String, device: String): Result<Unit> =
        session.login(email, password, device)

    suspend fun resetRequest(email: String): Result<Unit> = session.resetRequest(email)

    suspend fun resetConfirm(email: String, code: String, password: String): Result<Unit> =
        session.resetConfirm(email, code, password)

    suspend fun logout() = session.logout()

    suspend fun deleteAccount(): Result<Unit> = session.deleteAccount()

    internal suspend fun call(method: String, path: String, body: JSONObject? = null): String =
        session.call(method, path, body)

    private companion object {
        @Volatile private var sharedSession: AuthSession? = null

        fun shared(context: Context): AuthSession = sharedSession ?: synchronized(this) {
            sharedSession ?: AuthSession(TokenStore(context), AuthApi()).also { sharedSession = it }
        }
    }
}

/** The state machine: one access token, one refresh mutex, one [AuthState] per process. */
internal class AuthSession(
    private val tokens: TokenStorage,
    private val api: AuthApi,
) {
    /** Starts loading; the Keystore read runs on [Dispatchers.IO], never on the caller's thread. */
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)

    fun state(): StateFlow<AuthState> = _state

    @Volatile private var access: String? = null

    /** The server's verify/reset token is `<email>:<code>`; the UI only types the six digits. */
    @Volatile private var pendingEmail: String? = null

    /** One refresh at a time, process-wide; concurrent 401s wait here instead of stampeding. */
    private val gate = Mutex()

    /** Guards [access], [epoch] and [_state]; [epoch] lets an in-flight refresh detect logout/login. */
    private val stateLock = Any()
    private var epoch = 0L

    /** Serializes token-store reads/writes (Keystore + fsync) and keeps them on Dispatchers.IO. */
    private val storeGate = Mutex()

    init {
        // Initial load is Keystore I/O: off the main thread. A login/logout/wipe that lands first
        // bumps epoch, so a stale load can never overwrite the newer state.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val saved = runCatching { storeGate.withLock { tokens.load() } }.getOrNull()
            synchronized(stateLock) {
                if (epoch == 0L) {
                    _state.value = if (saved != null) AuthState.SignedIn(saved.email) else AuthState.SignedOut
                }
            }
        }
    }

    suspend fun register(email: String, password: String): Result<Unit> = attempt {
        expect(
            api.request(
                "POST", "/auth/register",
                JSONObject().put("email", email).put("password", password)
                    .put("locale", Locale.getDefault().language),
            )
        )
        pendingEmail = email.trim()
    }

    suspend fun verify(email: String, code: String): Result<Unit> = attempt {
        expect(api.request("POST", "/auth/verify", JSONObject().put("token", codeToken(email, code))))
        pendingEmail = null
    }

    private fun codeToken(email: String?, code: String): String {
        val who = listOfNotNull(
            email?.trim()?.takeIf { it.isNotBlank() },
            pendingEmail?.trim()?.takeIf { it.isNotBlank() },
            (state().value as? AuthState.SignedIn)?.email?.trim()?.takeIf { it.isNotBlank() },
        ).firstOrNull() ?: throw AuthException("token_invalid", "missing email")
        return "$who:${code.trim()}"
    }

    suspend fun login(email: String, password: String, device: String): Result<Unit> = attempt {
        val res = api.request(
            "POST", "/auth/login",
            JSONObject().put("email", email).put("password", password).put("device", device),
        )
        expect(res)
        val body = JSONObject(res.body)
        val user = body.optJSONObject("user")
        val who = user?.optString("email").orEmpty().ifEmpty { email }
        val rotated = Tokens(body.getString("refresh"), who)
        val bearer = body.getString("access")
        // Save before publishing the bearer: a failed save must not leave a half-signed-in session.
        storeGate.withLock {
            withContext(Dispatchers.IO) { tokens.save(rotated) }
            synchronized(stateLock) {
                access = bearer
                epoch++
                pendingEmail = null
                // Login is gated by 403 not_verified, so a signed-in session is verified unless the server says otherwise.
                _state.value = AuthState.SignedIn(who, user?.optBoolean("verified", true) ?: true)
            }
        }
    }

    suspend fun resetRequest(email: String): Result<Unit> = attempt {
        expect(api.request("POST", "/auth/reset/request", JSONObject().put("email", email)))
        pendingEmail = email.trim()
    }

    suspend fun resetConfirm(email: String, code: String, password: String): Result<Unit> = attempt {
        expect(
            api.request(
                "POST", "/auth/reset/confirm",
                JSONObject().put("token", codeToken(email, code)).put("password", password),
            )
        )
        pendingEmail = null
        wipe() // every family is revoked server-side
    }

    /** Local logout always succeeds: losing the network must not strand the user signed in. */
    suspend fun logout() {
        val refresh = storeGate.withLock { withContext(Dispatchers.IO) { tokens.load() } }?.refresh
        if (refresh != null) {
            try {
                api.request("POST", "/auth/logout", JSONObject().put("refresh", refresh))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // server unreachable: the local wipe below is what matters
            }
        }
        wipe()
    }

    /** Server confirms first; local shifts are never touched (council verdict #2). */
    suspend fun deleteAccount(): Result<Unit> = attempt {
        call("DELETE", "/account")
        wipe()
    }

    /** Authorized call for [SyncEngine]: bearer + one refresh retry on 401. Throws [AuthException]. */
    suspend fun call(method: String, path: String, body: JSONObject? = null): String {
        val used = access // the token this request is signed with; a 401 on it may be another caller's stale view
        var res = api.request(method, path, body, used)
        if (res.code == 401 && refresh(used)) res = api.request(method, path, body, access)
        if (res.code !in 200..299) throw failure(res)
        return res.body
    }

    /** true when a usable access token is now in memory. 5xx/IO keeps tokens; a 401 wipe is final. */
    private suspend fun refresh(stale: String?): Boolean = gate.withLock {
        if (access != null && access != stale) return true // someone else refreshed while we queued
        val started = synchronized(stateLock) { epoch }
        val saved = storeGate.withLock { withContext(Dispatchers.IO) { tokens.load() } }
        if (saved == null) {
            if (synchronized(stateLock) { epoch } == started) wipe(started)
            return false
        }
        val res = try {
            api.request("POST", "/auth/refresh", JSONObject().put("refresh", saved.refresh))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw AuthException("io_error", e.message ?: "network")
        }
        if (synchronized(stateLock) { epoch } != started) return false // logout/login won the race
        if (res.code == 401) { wipe(started); return false } // token_invalid: re-login, keep her shifts
        if (res.code !in 200..299) throw failure(res) // 5xx: keep tokens, retry later
        val body = JSONObject(res.body)
        val rotated = Tokens(body.getString("refresh"), saved.email)
        storeGate.withLock {
            if (synchronized(stateLock) { epoch } != started) {
                false
            } else {
                withContext(Dispatchers.IO) { tokens.save(rotated) } // rotation
                synchronized(stateLock) {
                    if (epoch == started) {
                        access = body.getString("access")
                        true
                    } else false
                }
            }
        }
    }

    /**
     * One critical section on [storeGate] around both the state change and the store clear, so a
     * login that saved a new token cannot have it cleared while its SignedIn state stays published.
     * [expected] drops the wipe when another login/logout already won the race (epoch moved).
     */
    private suspend fun wipe(expected: Long? = null) {
        storeGate.withLock {
            val stale = synchronized(stateLock) {
                if (expected != null && epoch != expected) {
                    true
                } else {
                    access = null
                    epoch++
                    pendingEmail = null
                    _state.value = AuthState.SignedOut
                    false
                }
            }
            if (!stale) withContext(Dispatchers.IO) { tokens.clear() }
        }
    }

    private fun expect(res: HttpResult) {
        if (res.code !in 200..299) throw failure(res)
    }

    private fun failure(res: HttpResult): AuthException {
        val body = runCatching { JSONObject(res.body) }.getOrNull()
        val code = body?.optString("error").orEmpty()
            .ifEmpty { if (res.code >= 500) "server_error" else "http_${res.code}" }
        val message = body?.optString("message").orEmpty().ifEmpty { "HTTP ${res.code}" }
        return AuthException(code, message, res.code)
    }

    private inline fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(if (e is AuthException) e else AuthException("io_error", e.message ?: "network"))
    }
}
