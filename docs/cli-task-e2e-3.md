Task: repeat the emulator auth+sync check after the base-URL fix. The previous run proved a 404 because the client used /api/v1 while the server routes are at the root. That prefix has now been removed from the compiled default and a debug APK has been rebuilt.

Credentials (already registered AND verified; do NOT register or verify again):
- email: cli1795921147@example.com
- password: correct horse battery

Steps:
1. adb install -r app/build/outputs/apk/debug/app-debug.apk, force-stop pl.godzinywyplaty, start it with `adb shell am start -n pl.godzinywyplaty/.MainActivity`, and verify with `adb shell dumpsys window | grep mCurrentFocus` that the app is focused. If another app is focused, fix it before continuing.
2. Use uiautomator dumps (adb shell uiautomator dump /sdcard/ui.xml; adb pull ...) for all coordinates.
3. Settings tab -> bottom -> Konto -> Zarządzaj kontem -> type the email and password -> Log in.
4. Screenshot docs/screenshots/auth-signed-in-ok.png.
5. Add one shift through the app UI (any date/time).
6. Tap Synchronizuj teraz. Screenshot docs/screenshots/auth-sync-ok.png.
7. Prove server-side from the server directory:
   docker compose exec -T db psql -U gw -d gw -c "select id,date,start_min,end_min from shifts where user_id=(select id from users where email='cli1795921147@example.com');"
8. Report: the exact status evidence, the shift row, screenshots written, and any remaining UI bug. If login still fails, stop immediately and report the on-screen error plus the last 8 lines of $TMPDIR/gw-server.log.

Constraints: no code edits, no gradle/cargo, no publishing, no new account creation. Keep it under 8 minutes.
