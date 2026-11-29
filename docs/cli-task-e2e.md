Task: prove the auth + sync flow on the emulator. Work only in D:/Ai/projects/godzinywyplaty.

Environment (already verified):
- Server is RUNNING on the host at http://localhost:8081 (Postgres on 5433, Mailpit on 8025). Health: curl http://localhost:8081/health returns {"ok":true,"db":true}.
- Verification codes are printed by the server to the file named gw-server.log in the TMPDIR of the Hermes session (find it with: ls "$TMPDIR"/gw-server.log). Lines look like `[gw-mail] verify code for someone@example.com: 123456`.
- Emulator emulator-5554 is up. adb is at $LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe.
- Debug APK: app/build/outputs/apk/debug/app-debug.apk (built 03:16 with the account screen, base URL http://10.0.2.2:8081/api/v1). Install it with adb install -r.
- Use uiautomator dumps to find element bounds instead of guessing coordinates: adb shell uiautomator dump /sdcard/ui.xml; adb pull /sdcard/ui.xml docs/screenshots/ui.xml; then parse text/bounds.
- IMPORTANT: after launch verify the focused activity is pl.godzinywyplaty/.MainActivity. A previous attempt landed on a different app with tabs Recipes/Plan/Shopping/Receipts — fix that first (force-stop, am start with the exact component, check dumpsys window | grep mCurrentFocus).

Do:
1. Install and launch the correct app.
2. Open Settings tab -> scroll to the bottom -> the "Konto" section -> "Zarządzaj kontem" (or equivalent).
3. Take a screenshot docs/screenshots/auth-signed-out.png.
4. Register a fresh email (e.g. e2e<timestamp>@example.com) with password "correct horse battery".
5. Read the 6-digit code from the server log, enter it, confirm verification. Screenshot docs/screenshots/auth-verify.png.
6. Log in with the same email/password. Screenshot docs/screenshots/auth-signed-in.png.
7. Add one shift (any date/time via the app), then tap "Synchronizuj teraz".
8. Prove server-side that the user and the shift exist: query the DB with `docker compose exec -T db psql -U gw -d gw -c "select id,email from users where email='...';"` from the server directory, and `select id,date from shifts where user_id=(select id from users where email='...');`.
9. Report: exact steps, HTTP/status evidence, the user id from the DB, screenshots written, and any UI bug you hit.

Constraints: do NOT edit Kotlin/Rust/XML code. Do not run gradle or cargo. Do not publish anything. If a step is blocked, stop and report the blocker with the command output that proves it.
