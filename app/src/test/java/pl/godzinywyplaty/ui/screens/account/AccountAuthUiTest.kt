package pl.godzinywyplaty.ui.screens.account

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.godzinywyplaty.R
import pl.godzinywyplaty.auth.AuthException

class AccountAuthUiTest {

    @Test
    fun resultFailureIsReturned() = runBlocking {
        val e = AuthException("invalid_credentials", "no")
        assertEquals(e, outcome { Result.failure<Unit>(e) })
    }

    @Test
    fun successIsNull() = runBlocking {
        assertNull(outcome { Result.success(Unit) })
    }

    @Test
    fun thrownExceptionIsReturned() = runBlocking {
        assertTrue(outcome { error("boom") } is IllegalStateException)
    }

    @Test
    fun wireCodesMapToCopy() {
        val generic = R.string.acct_err_generic
        val offline = R.string.acct_err_offline
        assertEquals(offline, errorRes(AuthException("io_error", ""), generic, offline))
        assertEquals(offline, errorRes(AuthException("network_error", ""), generic, offline))
        assertEquals(R.string.acct_err_rate, errorRes(AuthException("rate_limited", ""), generic, offline))
        assertEquals(R.string.acct_err_code, errorRes(AuthException("token_invalid", ""), generic, offline))
        assertEquals(R.string.acct_err_code, errorRes(AuthException("invalid_token", ""), generic, offline))
        assertEquals(R.string.acct_err_link, errorRes(AuthException("token_expired", ""), generic, offline))
        assertEquals(R.string.acct_err_server, errorRes(AuthException("server_error", ""), generic, offline))
        assertEquals(R.string.acct_err_server, errorRes(AuthException("http_404", ""), generic, offline))
        assertEquals(R.string.acct_err_server, errorRes(AuthException("http_503", ""), generic, offline))
        assertEquals(R.string.acct_err_password, errorRes(AuthException("weak_password", ""), generic, offline))
        assertEquals(R.string.acct_err_email, errorRes(AuthException("invalid_email", ""), generic, offline))
        assertEquals(R.string.acct_err_email, errorRes(AuthException("email_invalid", ""), generic, offline))
        assertEquals(generic, errorRes(AuthException("bad_request", ""), generic, offline))
        assertEquals(generic, errorRes(IllegalStateException(), generic, offline))
    }
}
