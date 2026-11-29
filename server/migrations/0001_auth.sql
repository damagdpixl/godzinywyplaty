-- Auth schema. See docs/HANDOFF-auth.md and docs/auth-contract.md.
create extension if not exists pgcrypto;
create extension if not exists citext;

create table users (
    id               uuid primary key default gen_random_uuid(),
    email            citext unique not null,
    password_hash    text not null,
    email_verified_at timestamptz,
    created_at       timestamptz not null default now(),
    deleted_at       timestamptz
);

create table refresh_tokens (
    id         uuid primary key default gen_random_uuid(),
    user_id    uuid not null references users(id) on delete cascade,
    token_hash bytea not null unique,
    family     uuid not null,
    issued_at  timestamptz not null default now(),
    expires_at timestamptz not null,
    revoked_at timestamptz,
    user_agent text
);
create index refresh_tokens_family_idx on refresh_tokens (family);
create index refresh_tokens_user_idx   on refresh_tokens (user_id);

create table email_tokens (
    id         uuid primary key default gen_random_uuid(),
    user_id    uuid not null references users(id) on delete cascade,
    kind       text not null check (kind in ('verify', 'reset')),
    code_hash  bytea not null,
    expires_at timestamptz not null,
    used_at    timestamptz,
    attempts   int not null default 0
);
create index email_tokens_user_kind_idx on email_tokens (user_id, kind);

create table auth_attempts (
    id bigserial primary key,
    key text not null,
    at  timestamptz not null default now()
);
create index auth_attempts_key_at_idx on auth_attempts (key, at);

create table erasure_log (
    id           bigserial primary key,
    user_id      uuid not null,
    requested_at timestamptz not null default now(),
    completed_at timestamptz
);
