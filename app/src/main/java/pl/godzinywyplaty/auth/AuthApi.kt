package pl.godzinywyplaty.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import pl.godzinywyplaty.BuildConfig
import java.net.HttpURLConnection
import java.net.URL

/** Defaults to the dev host; the operator overrides it at build time with -PauthBaseUrl=... */
internal val AUTH_BASE_URL = BuildConfig.AUTH_BASE_URL

/** Typed wire failure: [code] is the contract error code, or "io_error"/"server_error". */
class AuthException(val code: String, message: String, val http: Int = 0) : Exception(message)

internal data class HttpResult(val code: Int, val body: String)

/** The seam tests replace with a fake; production goes through [HttpUrlTransport]. */
internal fun interface Transport {
    fun call(method: String, url: String, body: String?, bearer: String?): HttpResult
}

/** HttpURLConnection only — no new Gradle dependencies, per the offline-first brief. */
internal class HttpUrlTransport : Transport {

    override fun call(method: String, url: String, body: String?, bearer: String?): HttpResult {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            return HttpResult(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            c.disconnect()
        }
    }
}

/** Wire format only: base URL, JSON bodies, IO dispatcher. Policy lives in [AuthClient]. */
internal class AuthApi(
    private val base: String = AUTH_BASE_URL,
    private val transport: Transport = HttpUrlTransport(),
) {
    suspend fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        bearer: String? = null,
    ): HttpResult = withContext(Dispatchers.IO) {
        transport.call(method, base + path, body?.toString(), bearer)
    }
}
