package pl.godzinywyplaty.ui.screens.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pl.godzinywyplaty.R
import pl.godzinywyplaty.auth.AuthClient
import pl.godzinywyplaty.auth.AuthException
import pl.godzinywyplaty.auth.AuthState
import pl.godzinywyplaty.auth.SyncEngine
import pl.godzinywyplaty.core.Shift
import pl.godzinywyplaty.ui.components.BtnKind
import pl.godzinywyplaty.ui.components.IconSticker
import pl.godzinywyplaty.ui.components.PaperButton
import pl.godzinywyplaty.ui.components.PaperInput
import pl.godzinywyplaty.ui.screens.BodyStyle
import pl.godzinywyplaty.ui.screens.CardTitleStyle
import pl.godzinywyplaty.ui.screens.DateFmt
import pl.godzinywyplaty.ui.screens.Eyebrow
import pl.godzinywyplaty.ui.screens.MetaStyle
import pl.godzinywyplaty.ui.screens.PickerSheet
import pl.godzinywyplaty.ui.screens.SectionCard
import pl.godzinywyplaty.ui.screens.TitleStyle
import pl.godzinywyplaty.ui.screens.dangerInk
import pl.godzinywyplaty.ui.screens.enter
import pl.godzinywyplaty.ui.screens.ink
import pl.godzinywyplaty.ui.screens.muted
import pl.godzinywyplaty.ui.screens.terraInk
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ResetStep { None, Email, Code }

/** Sync banner state; survives rotation through [encodeSyncUi] / [decodeSyncUi]. */
internal sealed interface SyncUi {
    data object Idle : SyncUi
    data object Running : SyncUi
    data class Done(val at: Long) : SyncUi
    data class Failed(val offline: Boolean) : SyncUi
}

/** A run in flight is cancelled on rotation, so it restores as [SyncUi.Idle] instead of a phantom run. */
internal fun encodeSyncUi(sync: SyncUi): String = when (sync) {
    SyncUi.Idle, SyncUi.Running -> "idle"
    is SyncUi.Done -> "done:${sync.at}"
    is SyncUi.Failed -> if (sync.offline) "failed:offline" else "failed:online"
}

internal fun decodeSyncUi(raw: String): SyncUi = when {
    raw.startsWith("done:") -> raw.removePrefix("done:").toLongOrNull()?.let { SyncUi.Done(it) } ?: SyncUi.Idle
    raw == "failed:offline" -> SyncUi.Failed(offline = true)
    raw == "failed:online" -> SyncUi.Failed(offline = false)
    else -> SyncUi.Idle
}

/** Single account screen: login, register, verification, password reset, sync and delete. */
@Composable
fun AccountScreen(shifts: List<Shift>, onBack: () -> Unit) {
    val context = LocalContext.current
    val client = remember { AuthClient(context) }
    val engine = remember { SyncEngine(context) }
    val scope = rememberCoroutineScope()
    val auth by client.state().collectAsStateWithLifecycle()

    var email by rememberSaveable { mutableStateOf("") }
    // never rememberSaveable: saved instance state is written to disk
    var password by remember { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    // never rememberSaveable: saved instance state is written to disk
    var newPassword by remember { mutableStateOf("") }
    var resetStep by rememberSaveable { mutableStateOf(ResetStep.None) }
    // shortcut: register() does not sign in, so the verification step is local state; after a
    // relaunch mid-verification the screen falls back to the login form (the server still holds the account).
    var pendingEmail by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var info by rememberSaveable { mutableStateOf<Int?>(null) }
    // remember only: a rotation cancels the in-flight request, so a saved `true` would stick forever.
    var busy by remember { mutableStateOf(false) }
    var deleteOpen by rememberSaveable { mutableStateOf(false) }
    var sync by rememberSaveable(
        stateSaver = Saver<SyncUi, String>(
            save = { encodeSyncUi(it) },
            restore = { decodeSyncUi(it) },
        ),
    ) { mutableStateOf<SyncUi>(SyncUi.Idle) }

    fun runAuth(
        fallback: Int,
        offline: Int = R.string.acct_err_offline,
        then: () -> Unit = {},
        block: suspend () -> Any?,
    ) {
        if (busy) return
        busy = true
        error = null
        info = null
        scope.launch {
            val e = outcome(block)
            busy = false
            if (e == null) then() else error = errorRes(e, fallback, offline)
        }
    }

    val emailOk = email.trim().let { it.contains("@") && it.contains(".") }

    val doLogin: () -> Unit = {
        when {
            !emailOk -> error = R.string.acct_err_email
            password.isEmpty() -> error = R.string.acct_err_login
            else -> runAuth(R.string.acct_err_login, then = { password = ""; pendingEmail = null }) {
                client.login(email.trim(), password, "android")
            }
        }
    }

    val doRegister: () -> Unit = {
        when {
            !emailOk -> error = R.string.acct_err_email
            password.length < 10 -> error = R.string.acct_err_password
            else -> runAuth(R.string.acct_err_generic, then = {
                pendingEmail = email.trim()
                resetStep = ResetStep.None
            }) { client.register(email.trim(), password) }
        }
    }

    val doVerify: () -> Unit = {
        runAuth(R.string.acct_err_link, then = {
            pendingEmail = null
            code = ""
            password = ""
            email = email.trim()
            info = if (auth is AuthState.SignedIn) null else R.string.acct_verify_done
        }) { client.verify(pendingEmail ?: (auth as? AuthState.SignedIn)?.email ?: email.trim(), code.trim()) }
    }

    val doResend: () -> Unit = {
        val target = pendingEmail ?: (auth as? AuthState.SignedIn)?.email ?: email.trim()
        if (password.isNotEmpty()) runAuth(R.string.acct_err_generic) { client.register(target, password) }
    }

    val doResetRequest: () -> Unit = {
        if (!emailOk) error = R.string.acct_err_email
        else runAuth(R.string.acct_err_generic, then = { resetStep = ResetStep.Code }) {
            client.resetRequest(email.trim())
        }
    }

    val doResetConfirm: () -> Unit = {
        if (newPassword.length < 10) error = R.string.acct_err_password
        else runAuth(R.string.acct_err_link, then = {
            resetStep = ResetStep.None
            code = ""
            newPassword = ""
            password = ""
            email = email.trim()
            info = R.string.acct_reset_done
        }) { client.resetConfirm(email.trim(), code.trim(), newPassword) }
    }

    val doLogout: () -> Unit = {
        runAuth(R.string.acct_err_offline, then = {
            password = ""
            code = ""
            pendingEmail = null
            resetStep = ResetStep.None
            sync = SyncUi.Idle
        }) { client.logout() }
    }

    val doSync: () -> Unit = {
        if (!busy) {
            busy = true
            sync = SyncUi.Running
            scope.launch {
                val e = outcome { engine.syncNow() }
                sync = when {
                    e == null -> SyncUi.Done(System.currentTimeMillis())
                    (e as? AuthException)?.code == "io_error" -> SyncUi.Failed(offline = true)
                    else -> SyncUi.Failed(offline = false)
                }
                busy = false
            }
        }
    }

    val doDelete: () -> Unit = {
        runAuth(
            fallback = R.string.acct_err_generic,
            offline = R.string.acct_delete_offline,
            then = {
                deleteOpen = false
                password = ""
                code = ""
                pendingEmail = null
                sync = SyncUi.Idle
            },
        ) { client.deleteAccount() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .enter()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconSticker("←", onBack, stringResource(R.string.common_back))
            Spacer(Modifier.width(12.dp))
            Column {
                Eyebrow(stringResource(R.string.acct_sec))
                Text(stringResource(R.string.acct_title), style = TitleStyle, color = ink)
            }
        }

        val signed = auth as? AuthState.SignedIn
        // a restored pending flag must never hide an active session
        val pending = pendingEmail.takeIf { signed == null }
        when {
            auth is AuthState.Loading -> SectionCard(eyebrow = stringResource(R.string.acct_sec)) {
                Text(stringResource(R.string.acct_loading), style = MetaStyle, color = muted)
            }

            pending != null -> PendingVerification(
                email = pending,
                code = code,
                onCode = { code = it; error = null },
                password = password,
                error = error,
                busy = busy,
                onConfirm = doVerify,
                onResend = doResend,
                onChangeEmail = {
                    email = pending
                    password = ""
                    code = ""
                    pendingEmail = null
                },
            )

            signed != null -> {
                SectionCard(eyebrow = stringResource(R.string.acct_sec)) {
                    Text(signed.email, style = CardTitleStyle, color = ink)
                    Spacer(Modifier.height(6.dp))
                    Text(syncLine(sync), style = MetaStyle, color = muted)
                    Spacer(Modifier.height(14.dp))
                    PaperButton(
                        text = stringResource(R.string.acct_sync_now),
                        onClick = doSync,
                        kind = BtnKind.Ghost,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    PaperButton(
                        text = stringResource(R.string.acct_logout),
                        onClick = doLogout,
                        kind = BtnKind.Ghost,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                SectionCard {
                    Text(stringResource(R.string.acct_delete_scope), style = MetaStyle, color = muted)
                    Spacer(Modifier.height(12.dp))
                    PaperButton(
                        text = stringResource(R.string.acct_delete),
                        onClick = { error = null; deleteOpen = true },
                        kind = BtnKind.Danger,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            else -> when (resetStep) {
                ResetStep.None -> SignedOut(
                    email = email,
                    password = password,
                    error = error,
                    info = info,
                    busy = busy,
                    onEmail = { email = it; error = null },
                    onPassword = { password = it; error = null },
                    onLogin = doLogin,
                    onRegister = doRegister,
                    onForgot = {
                        resetStep = ResetStep.Email
                        error = null
                        info = null
                    },
                    onLater = onBack,
                )

                ResetStep.Email -> ResetEmail(
                    email = email,
                    error = error,
                    busy = busy,
                    onEmail = { email = it; error = null },
                    onSend = doResetRequest,
                    onBack = { resetStep = ResetStep.None; error = null },
                )

                ResetStep.Code -> ResetCode(
                    email = email.trim(),
                    code = code,
                    newPassword = newPassword,
                    error = error,
                    busy = busy,
                    onCode = { code = it; error = null },
                    onPassword = { newPassword = it; error = null },
                    onSave = doResetConfirm,
                    onBack = { resetStep = ResetStep.None; error = null },
                )
            }
        }

        Text(stringResource(R.string.acct_privacy), style = MetaStyle, color = muted)
        Text(stringResource(R.string.acct_footer), style = MetaStyle, color = muted)
        Spacer(Modifier.height(8.dp))
    }

    if (deleteOpen) {
        PickerSheet(
            title = stringResource(R.string.acct_delete),
            onDismiss = { if (!busy) { deleteOpen = false; error = null } },
        ) {
            if (shifts.isNotEmpty()) {
                val first = shifts.minOf { it.date }
                val last = shifts.maxOf { it.date }
                Text(
                    text = stringResource(R.string.acct_delete_receipt, shifts.size, first.format(DateFmt), last.format(DateFmt)),
                    style = BodyStyle,
                    color = ink,
                )
                Spacer(Modifier.height(10.dp))
            }
            Text(stringResource(R.string.acct_delete_scope), style = MetaStyle, color = muted)
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.acct_delete_keep),
                style = BodyStyle.copy(fontWeight = FontWeight.Bold),
                color = ink,
            )
            ErrorLine(error)
            Spacer(Modifier.height(10.dp))
            PaperButton(
                text = stringResource(R.string.acct_cancel),
                onClick = { deleteOpen = false; error = null },
                kind = BtnKind.Ghost,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            PaperButton(
                text = stringResource(R.string.acct_delete),
                onClick = doDelete,
                kind = BtnKind.Danger,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SignedOut(
    email: String,
    password: String,
    error: Int?,
    info: Int?,
    busy: Boolean,
    onEmail: (String) -> Unit,
    onPassword: (String) -> Unit,
    onLogin: () -> Unit,
    onRegister: () -> Unit,
    onForgot: () -> Unit,
    onLater: () -> Unit,
) {
    SectionCard(eyebrow = stringResource(R.string.acct_sec)) {
        PaperInput(email, onEmail, label = stringResource(R.string.acct_email), keyboard = KeyboardType.Email)
        Spacer(Modifier.height(10.dp))
        PasswordInput(password, onPassword, label = stringResource(R.string.acct_password))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.acct_password_helper), style = MetaStyle, color = muted)
        ErrorLine(error)
        InfoLine(info)
        Spacer(Modifier.height(10.dp))
        PaperButton(
            text = stringResource(R.string.acct_login),
            onClick = onLogin,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        PaperButton(
            text = stringResource(R.string.acct_register),
            onClick = onRegister,
            kind = BtnKind.Ghost,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Row {
        Link(stringResource(R.string.acct_no_account), Modifier.weight(1f), onLater)
        Link(stringResource(R.string.acct_forgot), Modifier.weight(1f), onForgot)
    }
}

@Composable
private fun PendingVerification(
    email: String,
    code: String,
    onCode: (String) -> Unit,
    password: String,
    error: Int?,
    busy: Boolean,
    onConfirm: () -> Unit,
    onResend: () -> Unit,
    onChangeEmail: () -> Unit,
) {
    SectionCard(eyebrow = stringResource(R.string.acct_verify_title)) {
        Text(stringResource(R.string.acct_code_sent, email), style = MetaStyle, color = muted)
        Spacer(Modifier.height(12.dp))
        PaperInput(
            value = code,
            onValueChange = { v -> onCode(v.filter { it.isDigit() }.take(6)) },
            label = stringResource(R.string.acct_code),
            keyboard = KeyboardType.NumberPassword,
        )
        ErrorLine(error)
        Spacer(Modifier.height(10.dp))
        PaperButton(
            text = stringResource(R.string.acct_confirm),
            onClick = onConfirm,
            enabled = !busy && code.length == 6,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        PaperButton(
            text = stringResource(R.string.acct_resend),
            onClick = onResend,
            kind = BtnKind.Ghost,
            enabled = !busy && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (password.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.acct_resend_hint), style = MetaStyle, color = muted)
        }
    }
    Link(stringResource(R.string.acct_change), onClick = onChangeEmail)
}

@Composable
private fun ResetEmail(
    email: String,
    error: Int?,
    busy: Boolean,
    onEmail: (String) -> Unit,
    onSend: () -> Unit,
    onBack: () -> Unit,
) {
    SectionCard(eyebrow = stringResource(R.string.acct_forgot)) {
        PaperInput(email, onEmail, label = stringResource(R.string.acct_email), keyboard = KeyboardType.Email)
        ErrorLine(error)
        Spacer(Modifier.height(10.dp))
        PaperButton(
            text = stringResource(R.string.acct_reset_send),
            onClick = onSend,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Link(stringResource(R.string.acct_change), onClick = onBack)
}

@Composable
private fun ResetCode(
    email: String,
    code: String,
    newPassword: String,
    error: Int?,
    busy: Boolean,
    onCode: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    SectionCard(eyebrow = stringResource(R.string.acct_forgot)) {
        Text(stringResource(R.string.acct_reset_sent, email), style = MetaStyle, color = muted)
        Spacer(Modifier.height(12.dp))
        PaperInput(
            value = code,
            onValueChange = { v -> onCode(v.filter { it.isDigit() }.take(6)) },
            label = stringResource(R.string.acct_code),
            keyboard = KeyboardType.NumberPassword,
        )
        Spacer(Modifier.height(10.dp))
        PasswordInput(newPassword, onPassword, label = stringResource(R.string.acct_new_password))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.acct_password_helper), style = MetaStyle, color = muted)
        ErrorLine(error)
        Spacer(Modifier.height(10.dp))
        PaperButton(
            text = stringResource(R.string.acct_save_password),
            onClick = onSave,
            enabled = !busy && code.length == 6,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Link(stringResource(R.string.acct_change), onClick = onBack)
}

@Composable
private fun PasswordInput(value: String, onChange: (String) -> Unit, label: String) {
    var shown by remember { mutableStateOf(false) }
    PaperInput(
        value = value,
        onValueChange = onChange,
        label = label,
        keyboard = KeyboardType.Password,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        trailing = {
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                    ) { shown = !shown },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(if (shown) R.string.acct_hide else R.string.acct_show),
                    style = MetaStyle.copy(fontWeight = FontWeight.Black),
                    color = terraInk,
                )
            }
        },
    )
}

@Composable
private fun Link(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, style = MetaStyle.copy(fontWeight = FontWeight.Bold), color = terraInk)
    }
}

@Composable
private fun ErrorLine(res: Int?) {
    res?.let {
        Spacer(Modifier.height(6.dp))
        Text(stringResource(it), style = MetaStyle, color = dangerInk)
    }
}

@Composable
private fun InfoLine(res: Int?) {
    res?.let {
        Spacer(Modifier.height(6.dp))
        Text(stringResource(it), style = MetaStyle, color = terraInk)
    }
}

@Composable
private fun syncLine(sync: SyncUi): String = when (sync) {
    SyncUi.Idle -> stringResource(R.string.acct_sync_idle)
    SyncUi.Running -> stringResource(R.string.acct_sync_running)
    is SyncUi.Done -> stringResource(
        R.string.acct_sync_last,
        SimpleDateFormat("dd.MM, HH:mm", Locale.getDefault()).format(Date(sync.at)),
    )
    is SyncUi.Failed -> stringResource(if (sync.offline) R.string.acct_sync_offline else R.string.acct_sync_failed)
}

/** null on success; takes Result-returning client calls and rethrows cancellation. */
internal suspend fun outcome(block: suspend () -> Any?): Throwable? = try {
    (block() as? Result<*>)?.exceptionOrNull()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    e
}

/** shortcut: wire codes come from the auth contract; extend when the server adds more. */
internal fun errorRes(e: Throwable, fallback: Int, offline: Int): Int {
    val code = (e as? AuthException)?.code
    return when (code) {
        "io_error", "network_error" -> offline
        "rate_limited", "too_many_attempts" -> R.string.acct_err_rate
        "http_404", "server_error" -> R.string.acct_err_server
        "invalid_credentials" -> R.string.acct_err_login
        "not_verified" -> R.string.acct_err_not_verified
        "token_invalid", "invalid_token", "invalid_code" -> R.string.acct_err_code
        "token_expired", "code_expired" -> R.string.acct_err_link
        "weak_password", "password_too_short", "invalid_password" -> R.string.acct_err_password
        "email_invalid", "invalid_email" -> R.string.acct_err_email
        else -> if (code != null && code.startsWith("http_5")) R.string.acct_err_server else fallback
    }
}
