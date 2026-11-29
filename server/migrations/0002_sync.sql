-- Sync tables. `server_seq` is the only cursor; client clocks are never trusted.
create sequence server_seq;

create table shifts (
    user_id    uuid not null references users(id) on delete cascade,
    id         text not null,
    date       date not null,
    start_min  int not null,
    end_min    int not null,
    break_min  int not null default 0,
    paid_break boolean not null,
    planned    boolean not null default false,
    note       text not null default '',
    updated_at bigint not null,
    deleted    boolean not null default false,
    server_seq bigint not null default nextval('server_seq'),
    primary key (user_id, id)
);
create index shifts_seq_idx on shifts (user_id, server_seq);

create table user_settings (
    user_id    uuid primary key references users(id) on delete cascade,
    payload    jsonb not null,
    updated_at bigint not null,
    server_seq bigint not null default nextval('server_seq')
);

create table month_additions (
    user_id    uuid not null references users(id) on delete cascade,
    month      text not null,
    payload    jsonb not null,
    updated_at bigint not null,
    server_seq bigint not null default nextval('server_seq'),
    primary key (user_id, month)
);
