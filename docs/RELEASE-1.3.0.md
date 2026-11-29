# GodzinyWyplaty 1.3.0

versionCode 6. Account and backup of shifts. Both are optional: without an account the app behaves
exactly as 1.2.1 and never touches the network. UI in Polish, English, Ukrainian and Russian.

## What an account does

- Register with e-mail + password (at least 10 characters), confirm the e-mail with a code, log in,
  reset a forgotten password. Log out at any time.
- The login survives a restart. The refresh token is encrypted with an AES-256-GCM key in the Android
  Keystore and that prefs file is excluded from Auto Backup.
- "Log out" keeps every shift on the phone.
- "Delete account" removes the e-mail, the backed-up shifts and all signed-in devices on the server.
  The shifts on this phone stay — the button says so before it runs.

## What sync does

- One manual button, "Synchronizuj teraz" in the account screen: push this phone's shifts, then pull
  the newer ones. It is a backup, not a background service — nothing syncs on its own.
- Merge rule: the newer change wins; on an equal timestamp a deletion wins, so a shift deleted on one
  phone is not resurrected by another.
- Offline or a failed push never drops a row: the changes stay pending on the phone and the next sync
  retries. The pull cursor only advances after the page is written to disk.
- 1.3.0 syncs shifts only. Settings, month additions and payroll results stay on the phone.
- Sync needs an account; there is no anonymous backup.

## Server URL is dev-only

The APK defaults to `http://10.0.2.2:8081` — a developer machine reached through the emulator
loopback. The URL is baked in at build time and can be overridden with
`gradle assembleRelease -PauthBaseUrl=https://api.example.com/api/v1`, but there is no public server
yet, so **accounts and sync do not work on a real phone in 1.3.0**. Cleartext HTTP is allowed only to
`10.0.2.2` and `localhost` (`app/src/main/res/xml/network_security_config.xml`); any other host must be
TLS.

## Local data is untouched

- Upgrading from 1.2.1 keeps every shift, setting and month addition: no migration, nothing rewritten,
  nothing uploaded.
- No screen is blocked by the network. Signed out, offline, or with the server down, the app opens and
  calculates as before.
- Signing in does not copy data to the server until you press sync.

## Release checklist

- [ ] `cd core && cargo test`
- [ ] `cd server && DATABASE_URL=postgres://gw:***@localhost:5433/gw cargo test` (needs
      `docker compose up -d` first; the DB-backed tests skip without it)
- [ ] `gradle testDebugUnitTest`
- [ ] rebuild the Rust core for `aarch64-linux-android` (+ `x86_64-linux-android` for the emulator), then
      copy both `.so` into `app/src/main/jniLibs/` and `gradle assembleRelease`
- [ ] `apksigner verify --print-certs dist/godzinywyplaty-1.3.0.apk`
- [ ] install on the emulator and walk the 1.2.1 → 1.3.0 upgrade: shifts intact, register → verify →
      login → sync → log out, and delete account leaves the local rows
- [ ] publish the asset: `gh release create v1.3.0 dist/godzinywyplaty-1.3.0.apk --title "GodzinyWyplaty 1.3.0" --notes-file docs/RELEASE-1.3.0.md`
- [ ] update `dist/SHA256SUMS`: `cd dist && sha256sum godzinywyplaty-1.3.0.apk libgodziny_core-arm64-1.3.0.so > SHA256SUMS`
- [ ] back up `keystore/release.jks` before anything is published — a lost keystore means no future update

---

# GodzinyWyplaty 1.3.0 (PL)

versionCode 6. Konto i kopia zmian. Oba elementy są opcjonalne: bez konta aplikacja działa dokładnie jak
1.2.1 i nie łączy się z siecią. Interfejs po polsku, angielsku, ukraińsku i rosyjsku.

## Do czego służy konto

- Rejestracja e-mailem i hasłem (co najmniej 10 znaków), potwierdzenie e-maila kodem, logowanie i reset
  zapomnianego hasła. Wylogowanie w każdej chwili.
- Logowanie przeżywa restart aplikacji. Token odświeżania jest szyfrowany kluczem AES-256-GCM w Android
  Keystore, a plik z nim jest wyłączony z Auto Backup.
- „Wyloguj” zostawia wszystkie zmiany na telefonie.
- „Usuń konto i kopię” usuwa z serwera e-mail, kopię zmian i wszystkie zalogowane urządzenia. Zmiany na
  tym telefonie zostają — przycisk mówi o tym przed potwierdzeniem.

## Co robi synchronizacja

- Jeden ręczny przycisk „Synchronizuj teraz” na ekranie konta: wysyła zmiany z tego telefonu, potem
  pobiera nowsze. To kopia zapasowa, nie usługa w tle — nic nie synchronizuje się samo.
- Zasada scalania: wygrywa nowsza zmiana; przy równym czasie wygrywa usunięcie, więc zmiana usunięta na
  jednym telefonie nie wraca z drugiego.
- Brak internetu ani nieudane wysłanie nie gubią zmian: zostają na telefonie jako oczekujące, a kolejna
  synchronizacja je ponowi. Kursor pobierania przesuwa się dopiero po zapisaniu strony na dysk.
- W 1.3.0 synchronizują się tylko zmiany. Ustawienia, dodatki miesięczne i wyniki wypłat zostają na
  telefonie.
- Synchronizacja wymaga konta; nie ma anonimowej kopii.

## Adres serwera jest tylko deweloperski

Aplikacja domyślnie łączy się z `http://10.0.2.2:8081` — czyli z komputerem dewelopera widzianym
przez emulator. Adres jest wpisywany na etapie budowania i można go nadpisać przez
`gradle assembleRelease -PauthBaseUrl=https://api.example.com/api/v1`, ale publicznego serwera jeszcze
nie ma, więc **w 1.3.0 konto i synchronizacja nie działają na prawdziwym telefonie**. Niezaszyfrowane
HTTP jest dozwolone tylko dla `10.0.2.2` i `localhost`
(`app/src/main/res/xml/network_security_config.xml`); każdy inny host musi używać TLS.

## Dane lokalne pozostają nietknięte

- Aktualizacja z 1.2.1 zachowuje wszystkie zmiany, ustawienia i dodatki miesięczne: bez migracji, bez
  przepisywania, bez wysyłania czegokolwiek.
- Żaden ekran nie czeka na sieć. Bez konta, bez internetu i przy niedziałającym serwerze aplikacja
  otwiera się i liczy jak wcześniej.
- Zalogowanie nie kopiuje danych na serwer, dopóki nie naciśniesz „Synchronizuj teraz”.

## Lista kontrolna wydania

- [ ] `cd core && cargo test`
- [ ] `cd server && DATABASE_URL=postgres://gw:***@localhost:5433/gw cargo test` (najpierw
      `docker compose up -d`; testy z bazą są pomijane bez tego)
- [ ] `gradle testDebugUnitTest`
- [ ] przebuduj rdzeń Rust na `aarch64-linux-android` (+ `x86_64-linux-android` dla emulatora), skopiuj
      oba `.so` do `app/src/main/jniLibs/` i uruchom `gradle assembleRelease`
- [ ] `apksigner verify --print-certs dist/godzinywyplaty-1.3.0.apk`
- [ ] zainstaluj na emulatorze i przejdź aktualizację 1.2.1 → 1.3.0: zmiany na miejscu, rejestracja →
      potwierdzenie → logowanie → synchronizacja → wylogowanie, a usunięcie konta zostawia lokalne wpisy
- [ ] opublikuj plik: `gh release create v1.3.0 dist/godzinywyplaty-1.3.0.apk --title "GodzinyWyplaty 1.3.0" --notes-file docs/RELEASE-1.3.0.md`
- [ ] zaktualizuj `dist/SHA256SUMS`: `cd dist && sha256sum godzinywyplaty-1.3.0.apk libgodziny_core-arm64-1.3.0.so > SHA256SUMS`
- [ ] zrób kopię `keystore/release.jks` przed publikacją — utrata klucza blokuje wszystkie kolejne aktualizacje
