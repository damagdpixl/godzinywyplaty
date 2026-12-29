# Roadmap

The app is offline-first and will stay that way. Everything below is about polish and about the
optional account, not about making the core depend on a server.

| version | theme | state |
|---|---|---|
| **1.0** | shift log, PL pay rules, payslip check, widget, reminder, 4 languages | shipped |
| **1.1** | swipe-to-add rows, per-app language switch, straighter cards | shipped (v1.1.0) |
| **1.2** | UI v2: light/dark theme, wheel time picker, pixel switch, island tabs, batch planner; 1.2.1: art. 151¹ overtime (50 % working day, 100 % night/Sunday/holiday) | shipped (v1.2.0 / v1.2.1) |
| **1.3** | optional accounts + sync against the public host `https://godziny.nazarii.space` | shipped (v1.3.0 / v1.3.1) |
| **next** | the open items below (accounts/sync blueprint is §2.0) | planned |

---

## Still open — polish and rules wish-list

The 1.1 and 1.2 releases shipped other work (see the table and `git log`); the items below were
sketched early and are **not built yet**:

- **Add-shift button with life.** Keep the paper button, add one micro-interaction (tap squish +
  ink slab collapse, arrow nudge, or a short label swap). Owner picks from the mock sheet; see
  `docs/preview/` once the variants are rendered.
- **Widget refresh on save.** Today it redraws on `APPWIDGET_UPDATE` and at midnight; push an update
  after every shift change so the number on the home screen is never stale.
- **App lock.** Optional biometric/PIN gate (Keystore-backed) before the month screen.
- **Backup file.** Export/import `shifts.json` + settings as one JSON through the system file picker.
- **Plural audit.** Polish/Ukrainian/Russian plural forms in every counter (godzina/godziny/godzin).
- Sick leave (L4) and holiday leave (urlop) with their own rates and ZUS rules.
- Holiday calendar import (`.ics`) instead of manual dates.
- PPK employer part, union dues, and a per-month list of arbitrary deductions.
- Multi-job support (one profile per employer) — the engine already takes rules per request.
- CSV/PDF timesheet for the accountant.

---

## 2.0 — accounts and sync (implemented in 1.3.0 — reference blueprint)

> The design below was the blueprint for the account system; `server/` implements it (see
> `server/README.md`). The exact wire format and current behaviour are in `docs/auth-contract.md`
> and `docs/sync-contract.md`; this section is kept as the original design record.

### Why

A second device, a lost phone, or "send this month to my accountant". Not a social feature: the
account is a sync key, not an identity.

### Ground rules

1. **The phone stays the source of truth.** The app works with no account, forever. Sync is a mirror.
2. **Server stores only what sync needs:** email, password hash, and opaque shift/settings blobs.
   No payslip photos, no parsed payslip text, no analytics.
3. **Conflicts:** per-shift `updated_at` (client clock, milliseconds) with last-write-wins; deletions
   are tombstones so they do not resurrect on the next pull.
4. **Logout wipes tokens, not data.** Deleting the account deletes the blobs (hard delete, no soft
   "deactivated" limbo).

### Data model (PostgreSQL)

```sql
create table users (
  id            uuid primary key default gen_random_uuid(),
  email         citext unique not null,
  password_hash text not null,
  email_verified_at timestamptz,
  created_at    timestamptz not null default now(),
  deleted_at    timestamptz
);

create table refresh_tokens (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null references users(id) on delete cascade,
  token_hash  bytea not null,                 -- sha256 of the random token, never the token
  expires_at  timestamptz not null,
  revoked_at  timestamptz,
  replaced_by uuid references refresh_tokens(id)
);

create table shifts (
  user_id    uuid not null references users(id) on delete cascade,
  id         text not null,                   -- client-generated id
  updated_at bigint not null,                 -- client ms, conflict key
  deleted    boolean not null default false,
  payload    jsonb not null,                  -- the Shift as the app stores it
  primary key (user_id, id)
);
```

### API

```
POST /auth/register   {email, password}            -> 201 {access, refresh}
POST /auth/login      {email, password}            -> 200 {access, refresh}
POST /auth/refresh    {refresh}                    -> 200 {access, refresh}   (rotates)
POST /auth/logout     {refresh}                    -> 204
POST /auth/verify     {token}                      -> 204
POST /auth/reset      {email}                      -> 202 (always, no account enumeration)
POST /auth/reset/confirm {token, password}         -> 204
GET  /sync?since=<ms>                              -> {shifts: [...], serverTime}
POST /sync            {shifts: [...]}              -> {applied, conflicts}
DELETE /account                                    -> 204 (auth required)
GET  /account/export                               -> a JSON file with everything we hold
```

### Security rules (the parts people get wrong)

- **Hashing:** Argon2id, `m=19456 KiB, t=2, p=1` (OWASP baseline). Never SHA/MD5, never a global salt.
- **Login must not leak which emails exist:** one generic `invalid credentials`, and verify a dummy
  hash when the user is missing so the response time does not differ.
- **Password policy:** minimum 12 characters, allow anything, cap input at 256 bytes; no forced
  "uppercase + symbol" theatre; optionally reject the top-10k passwords.
- **Access token:** EdDSA or HS256, 15 minutes, `sub` + `exp` only.
- **Refresh token:** 32 random bytes, stored **hashed**, 30 days, rotated on every use; reuse of a
  rotated token revokes the whole family (theft detection).
- **Email verification/reset:** random token, hashed at rest, 24 h / 60 min expiry, single use.
- **Rate limits:** 5 login attempts per account per 15 min, 20 registrations per IP per hour.
- **Transport:** TLS only; the client pins the certificate only if the domain is stable.
- **Logs:** never log tokens, passwords, emails in full; log user id only.
- **RODO/GDPR:** export and hard delete endpoints, no third-party analytics, minimal retention.

### Server blueprint (Rust, axum 0.7 + sqlx + argon2 + jsonwebtoken)

```rust
use argon2::{password_hash::{rand_core::OsRng, PasswordHash, SaltString}, Argon2, PasswordHasher, PasswordVerifier};

async fn register(
    State(pool): State<PgPool>,
    Json(body): Json<Credentials>,
) -> Result<Json<TokenPair>, ApiError> {
    let email = body.email.trim().to_lowercase();
    if !email.contains('@') || body.password.chars().count() < 12 {
        return Err(ApiError::BadRequest);
    }
    let salt = SaltString::generate(&mut OsRng);
    let hash = Argon2::default()
        .hash_password(body.password.as_bytes(), &salt)
        .map_err(|_| ApiError::Internal)?
        .to_string();

    let row: Result<(Uuid,), _> = sqlx::query_as(
        "insert into users (email, password_hash) values ($1, $2) returning id")
        .bind(&email).bind(&hash).fetch_one(&pool).await;

    match row {
        Ok((id,)) => Ok(Json(issue_tokens(&pool, id).await?)),
        Err(sqlx::Error::Database(e)) if e.is_unique_violation() => Err(ApiError::Conflict),
        Err(_) => Err(ApiError::Internal),
    }
}

async fn login(
    State(pool): State<PgPool>,
    Json(body): Json<Credentials>,
) -> Result<Json<TokenPair>, ApiError> {
    let email = body.email.trim().to_lowercase();
    let found: Option<(Uuid, String)> = sqlx::query_as(
        "select id, password_hash from users where email = $1 and deleted_at is null")
        .bind(&email).fetch_optional(&pool).await.map_err(|_| ApiError::Internal)?;

    // Verify against a dummy hash when the user is missing: constant work, no enumeration.
    let (id, hash) = found.unwrap_or((Uuid::nil(), DUMMY_HASH.to_string()));
    let parsed = PasswordHash::new(&hash).map_err(|_| ApiError::Internal)?;
    let ok = Argon2::default()
        .verify_password(body.password.as_bytes(), &parsed)
        .is_ok();

    if !ok || id.is_nil() {
        return Err(ApiError::InvalidCredentials);   // one message for every failure
    }
    Ok(Json(issue_tokens(&pool, id).await?))
}
```

Token issuing and rotation:

```rust
#[derive(Serialize, Deserialize)]
struct Claims { sub: Uuid, exp: usize }

async fn issue_tokens(pool: &PgPool, user: Uuid) -> Result<TokenPair, ApiError> {
    let claims = Claims { sub: user, exp: (Utc::now() + Duration::minutes(15)).timestamp() as usize };
    let access = encode(&Header::new(Algorithm::EdDSA), &claims, &keys.encoding)?;

    let raw: [u8; 32] = rand::random();
    let refresh = URL_SAFE_NO_PAD.encode(raw);
    sqlx::query("insert into refresh_tokens (user_id, token_hash, expires_at) values ($1,$2,now()+interval '30 days')")
        .bind(user).bind(sha2::Sha256::digest(raw.as_slice()).to_vec())
        .execute(pool).await?;

    Ok(TokenPair { access, refresh })
}
```

### Client blueprint (Kotlin)

```kotlin
interface AuthApi {
    @POST("auth/register") suspend fun register(@Body body: Credentials): TokenPair
    @POST("auth/login")    suspend fun login(@Body body: Credentials): TokenPair
    @POST("auth/refresh")  suspend fun refresh(@Body body: RefreshRequest): TokenPair
}

/** Keystore-wrapped AES-GCM key encrypts the tokens; DataStore holds the ciphertext. */
class TokenStore(private val context: Context) {
    fun save(tokens: TokenPair) { /* encrypt(access + refresh), write to DataStore */ }
    fun access(): String? = /* decrypt */ null
    fun refresh(): String? = /* decrypt */ null
}

class AuthInterceptor(private val store: TokenStore, private val api: Lazy<AuthApi>) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val first = chain.proceed(withAuth(chain.request(), store.access()))
        if (first.code != 401) return first
        first.close()
        val fresh = runBlocking { api.value.refresh(RefreshRequest(store.refresh() ?: return@runBlocking null)) }
        store.save(fresh)
        return chain.proceed(withAuth(chain.request(), fresh.access))
    }
}
```

Client rules: tokens never in plain SharedPreferences, never in logs; a 401 on refresh means "log in
again" and the local data is untouched.

### Effort

Server (auth + sync + tests) ~3 days; client (screens, token store, conflict merge) ~2 days; plus a
security review. Nothing here blocks the offline app: it ships as an optional "Backup & sync" screen.

### Deliberately out of scope

- OAuth/social login (adds a provider dependency for little value at this size).
- Email + password **without** verification for sync (account takeover by typo).
- Sharing a month publicly by link (a payslip is personal data).
