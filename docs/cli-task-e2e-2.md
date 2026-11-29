Task: finish the emulator auth+sync check using an account that is ALREADY registered and verified. Do NOT register or verify anything, do NOT run curl register, do NOT create more users — the previous attempt hit the rate limit and left many accounts.

Ready credentials (dev server only):
- email: cli1795921147@example.com
- password: correct horse battery
The account is already verified (verify endpoint returned 204). The server runs on localhost:8081; the app talks to it as 10.0.2.2:8081.

Environment:
- adb: $LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe; emulator emulator-5554.
- Debug APK app/build/outputs/apk/debug/app-debug.apk is already installed.
- IMPORTANT: confirm the focused activity is pl.godzinywyplaty/.MainActivity before acting. If another app is focused, force-stop it and run: adb shell am start -n pl.godzinywyplaty/.MainActivity.
- Use `adb shell uiautomator dump /sdcard/ui.xml` + `adb pull` to find element bounds; never guess coordinates.

Do exactly this:
1. Open Settings tab, scroll to bottom, open the Konto section and its manage button.
2. Type the email and password above, tap Log in. If it fails, STOP and report the on-screen error plus the last 5 lines of the server log at $TMPDIR/gw-server.log.
3. Screenshot docs/screenshots/auth-signed-in.png.
4. Add one shift (use the existing UI; any date/time).
5. Tap Synchronizuj teraz. Screenshot docs/screenshots/auth-sync.png.
6. Prove server-side with docker compose exec -T db psql -U gw -d gw -c "select id,date,start_min,end_min from shifts where user_id=(select id from users where email='cli1795921147@example.com');" run from the server directory.
7. Report the exact status evidence, the shift row, screenshots written, and any UI bug.

Constraints: no code edits, no gradle/cargo, no publishing, no new account creation.
