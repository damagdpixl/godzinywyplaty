//! Rate-limit integration tests: atomic cap under concurrency, all-or-nothing multi-rule hits,
//! and opportunistic pruning of expired `auth_attempts` rows. Require `DATABASE_URL`.

use std::sync::Arc;

use gw_server::auth::ratelimit::{allow, Rule};
use sqlx::PgPool;
use tokio::sync::Barrier;

#[sqlx::test]
async fn concurrent_allow_never_exceeds_the_cap(pool: PgPool) {
    const MAX: i64 = 3;
    const TASKS: usize = 24;

    let barrier = Arc::new(Barrier::new(TASKS));
    let mut tasks = Vec::with_capacity(TASKS);
    for _ in 0..TASKS {
        let pool = pool.clone();
        let barrier = barrier.clone();
        tasks.push(tokio::spawn(async move {
            barrier.wait().await;
            allow(
                &pool,
                &[Rule {
                    key: "ip:race".to_string(),
                    max: MAX,
                    window_secs: 60,
                }],
            )
            .await
            .expect("allow")
        }));
    }

    let mut allowed = 0i64;
    for task in tasks {
        if task.await.expect("task") {
            allowed += 1;
        }
    }
    assert_eq!(allowed, MAX, "concurrent allow() calls overshot the cap");

    let rows: i64 = sqlx::query_scalar("select count(*) from auth_attempts where key = 'ip:race'")
        .fetch_one(&pool)
        .await
        .expect("count rows");
    assert_eq!(rows, MAX, "every allowed request must record exactly one hit");
}

#[sqlx::test]
async fn blocked_request_records_no_partial_hits(pool: PgPool) {
    let rules = || {
        [
            Rule {
                key: "ip:multi-ip".to_string(),
                max: 10,
                window_secs: 60,
            },
            Rule {
                key: "email:multi-email".to_string(),
                max: 2,
                window_secs: 60,
            },
        ]
    };

    for _ in 0..2 {
        assert!(allow(&pool, &rules()).await.expect("allow"));
    }
    // Third request is blocked by the e-mail rule; the IP rule must not get a partial hit.
    assert!(!allow(&pool, &rules()).await.expect("allow"));

    let ip_rows: i64 =
        sqlx::query_scalar("select count(*) from auth_attempts where key = 'ip:multi-ip'")
            .fetch_one(&pool)
            .await
            .expect("count ip rows");
    let email_rows: i64 =
        sqlx::query_scalar("select count(*) from auth_attempts where key = 'email:multi-email'")
            .fetch_one(&pool)
            .await
            .expect("count email rows");
    assert_eq!(ip_rows, 2, "blocked request must not record a partial IP hit");
    assert_eq!(email_rows, 2);
}

#[sqlx::test]
async fn allow_prunes_attempts_older_than_the_window(pool: PgPool) {
    sqlx::query(
        "insert into auth_attempts (key, at) values
            ('ip:stale', now() - interval '2 hours'),
            ('ip:recent', now() - interval '10 minutes'),
            ('ip:fresh', now() - interval '2 minutes')",
    )
    .execute(&pool)
    .await
    .expect("seed attempts");

    let allowed = allow(
        &pool,
        &[Rule {
            key: "ip:fresh".to_string(),
            max: 5,
            window_secs: 60,
        }],
    )
    .await
    .expect("allow");
    assert!(allowed);

    let stale: i64 =
        sqlx::query_scalar("select count(*) from auth_attempts where key = 'ip:stale'")
            .fetch_one(&pool)
            .await
            .expect("count stale");
    let recent: i64 =
        sqlx::query_scalar("select count(*) from auth_attempts where key = 'ip:recent'")
            .fetch_one(&pool)
            .await
            .expect("count recent");
    let fresh: i64 = sqlx::query_scalar("select count(*) from auth_attempts where key = 'ip:fresh'")
        .fetch_one(&pool)
        .await
        .expect("count fresh");
    assert_eq!(stale, 0, "rows older than the longest rule window must be pruned");
    assert_eq!(recent, 1, "rows still inside a window must be kept");
    assert_eq!(
        fresh, 1,
        "the current key's row older than its own window must be pruned"
    );
}
