package pl.godzinywyplaty.auth

import pl.godzinywyplaty.core.Shift
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

internal const val LOGIN_BODY =
    """{"access":"a1","refresh":"r1","expires_in":900,"user":{"id":"u","email":"a@b.pl","verified":true}}"""

internal class MemoryTokens(var value: Tokens? = null) : TokenStorage {
    override fun load(): Tokens? = value
    override fun save(tokens: Tokens) {
        value = tokens
    }

    override fun clear() {
        value = null
    }
}

/** Records the thread each store call ran on; can simulate a Keystore save failure. */
internal class RecordingTokens(
    var value: Tokens? = null,
    private val failSave: Boolean = false,
) : TokenStorage {
    val saveThreads = mutableListOf<String>()
    val clearThreads = mutableListOf<String>()
    val loadThreads = CopyOnWriteArrayList<String>()

    override fun load(): Tokens? {
        loadThreads += Thread.currentThread().name
        return value
    }

    override fun save(tokens: Tokens) {
        if (failSave) throw IllegalStateException("keystore gone")
        saveThreads += Thread.currentThread().name
        value = tokens
    }

    override fun clear() {
        clearThreads += Thread.currentThread().name
        value = null
    }
}

/** Fake transport: records "METHOD url" lines and answers from [handler]. */
internal class Wire(private val handler: (String, String, String?, String?) -> HttpResult) : Transport {
    val calls = mutableListOf<String>()

    override fun call(method: String, url: String, body: String?, bearer: String?): HttpResult {
        calls += "$method $url"
        return handler(method, url, body, bearer)
    }
}

/** Same wire, but /auth/login is always answered so tests can get a bearer without a stub. */
internal fun syncWire(answer: (method: String, url: String) -> HttpResult) =
    Wire { method, url, _, _ ->
        if (url.endsWith("/auth/login")) HttpResult(200, LOGIN_BODY) else answer(method, url)
    }

internal fun authOn(wire: Wire, tokens: TokenStorage = MemoryTokens()) =
    AuthClient(tokens, AuthApi("http://test", wire))

internal fun shift(id: String, updatedAt: Long, deleted: Boolean = false) = Shift(
    id = id,
    date = LocalDate.of(2026, 12, 7),
    startMin = 360,
    endMin = 840,
    updatedAt = updatedAt,
    deleted = deleted,
)

internal fun row(id: String, updatedAt: Long, deleted: Boolean = false) =
    """{"id":"$id","date":"2026-12-07","startMin":360,"endMin":840,"breakMin":0,"paidBreak":true,""" +
        """"planned":false,"note":"","updatedAt":$updatedAt,"deleted":$deleted}"""
