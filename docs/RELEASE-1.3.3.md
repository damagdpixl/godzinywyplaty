# GodzinyWyplaty 1.3.3

versionCode 9. Bug-fix release on top of 1.3.2 that closes the deferred items of the 2026-12-29/30
audit: server hardening, app polish and portability, with tests for every change. Same signing key
as 1.3.2, so the APK installs straight over it and keeps every shift, setting and month addition.
Accounts use the public host `https://godziny.nazarii.space`.

## Accounts and sync

- Server rate limits are checked and recorded atomically per key: parallel requests can no longer
  overshoot a limit, and old auth-attempt rows are pruned.
- Per-IP limits key on the TCP peer address. Behind a reverse proxy set `GW_TRUST_PROXY=1` to trust
  the proxy's rightmost `X-Forwarded-For` hop; `reset/request` now has its own per-IP limit.
- Malformed JSON or query bodies return `{"error":"bad_request","message": …}` instead of plain
  text; malformed e-mail addresses return the new `invalid_email` code, which the app maps to the
  e-mail error copy; addresses with international (IDN) domains are accepted again.
- Settings edits go through one serialized, coalescing writer: rapid edits and sync pulls can no
  longer reorder or revert each other, and a failed write rolls the uncommitted edit back.
- The stored theme is applied before the first frame on cold start, so in-app dark no longer
  flashes the light background on a light system.

## App

- The calculation-error banner now shows on Month and Payslip as well, and the widget shows "—"
  instead of `0,00 zł` when the calculation fails.
- TalkBack descriptions and month line labels are localized in all four locales (pl/en/uk/ru).
- The Account screen keeps its non-secret state (code field, messages, open delete confirmation)
  across rotation, and the signed-in state no longer flickers before stored tokens load.
- The "add" row is tappable, the widget repaints after writes and locale changes, and its midnight
  alarm is re-armed after a reboot (with a repaint).
- "Link expired" / "no internet" copy maps to the right cause (`acct_err_link`, `acct_err_code`,
  `acct_err_server`).

## Core

- The packaged Rust core is rebuilt from the fixed source and byte-identical to 1.3.2's binaries —
  no calculation change in this release.
- The repository no longer ships a machine-specific `core/.cargo/config.toml`; it now ships
  `core/.cargo/config.toml.example` with `<NDK>` placeholders and a copy-and-fill step in
  `docs/BUILD.md`.

## Verification

- Android JVM tests: 115 passed, 0 failed (75 in 1.3.2).
- Rust core: 43 passed, 0 failed (22 unit + 21 fixture).
- Rust server against Postgres: 57 passed, 0 failed (37 in 1.3.2); DB-backed tests now fail loudly
  when `DATABASE_URL` is unset instead of silently passing.
- Release APK: versionName 1.3.3, versionCode 9, signed with the same key as 1.3.2 (installs over
  it), `AUTH_BASE_URL=https://godziny.nazarii.space`.

## Release checklist

- [ ] `cd core && cargo test`
- [ ] `cd server && DATABASE_URL=postgres://gw:***@localhost:5433/gw cargo test` (needs
      `docker compose up -d db` first; the DB-backed tests fail loudly without it)
- [ ] `./gradlew testDebugUnitTest`
- [ ] rebuild the Rust core for `aarch64-linux-android` (+ `x86_64-linux-android` for the emulator)
      and copy both `.so` into `app/src/main/jniLibs/`, then
      `AUTH_BASE_URL=https://godziny.nazarii.space JAVA_HOME=<jdk17> ./scripts/build_all.sh`
- [ ] `apksigner verify --print-certs dist/godzinywyplaty-1.3.3.apk`
- [ ] install over 1.3.2 on the emulator: data intact, payslip, calendar, widget
- [ ] publish: tag `v1.3.3` on HEAD and run `./scripts/release.sh` (uses this file as the notes)
- [ ] `cd dist && sha256sum -c SHA256SUMS` (rewritten by `scripts/build_all.sh`)

---

# GodzinyWyplaty 1.3.3 (PL)

versionCode 9. Wydanie naprawcze na bazie 1.3.2, które zamyka odłożone punkty audytu 2026-12-29/30:
utwardzenie serwera, poprawki aplikacji i przenośność, każda zmiana z testami. Ten sam klucz podpisu
co w 1.3.2, więc APK instaluje się na poprzedniej wersji i zachowuje wszystkie zmiany, ustawienia i
dodatki miesięczne. Konto i synchronizacja korzystają z publicznego adresu
`https://godziny.nazarii.space`.

## Konto i synchronizacja

- Limity serwera są sprawdzane i zapisywane atomowo dla klucza: równoległe żądania nie przekraczają
  limitu, a stare wpisy prób logowania są czyszczone.
- Limity per-IP liczą się od adresu TCP klienta. Za reverse proxy ustaw `GW_TRUST_PROXY=1`, aby
  ufać prawemu wpisowi `X-Forwarded-For`; `reset/request` ma własny limit per-IP.
- Błędne ciało JSON lub zapytania zwraca `{"error":"bad_request","message": …}` zamiast czystego
  tekstu; zły adres e-mail zwraca nowy kod `invalid_email`, mapowany w aplikacji na komunikat o
  błędzie e-maila; adresy z domenami międzynarodowymi (IDN) są znowu akceptowane.
- Zmiany ustawień przechodzą przez jeden szeregowany, koalescencyjny zapis: szybkie edycje i
  pobieranie synchronizacji nie mogą już zmieniać kolejności ani cofać zmian; nieudany zapis
  wycofuje niezapisane edycje.
- Zapisany motyw jest stosowany przed pierwszą klatką po zimnym starcie — ciemny motyw w aplikacji
  nie mruga jasnym tłem na jasnym systemie.

## Aplikacja

- Baner błędu obliczeń pokazuje się teraz także na ekranach Miesiąc i Wypłata, a widżet pokazuje
  „—” zamiast `0,00 zł`, gdy obliczenie się nie uda.
- Opisy TalkBack i nazwy pozycji miesiąca są przetłumaczone we wszystkich czterech językach
  (pl/en/uk/ru).
- Ekran konta zachowuje stan niebędący sekretem (pole kodu, komunikaty, otwarte potwierdzenie
  usunięcia) po obrocie ekranu, a stan zalogowania nie mruga przed wczytaniem zapisanych tokenów.
- Wiersz „dodaj” jest klikalny, widżet odświeża się po zapisach i zmianie języka, a jego alarm
  północy jest przywracany po restarcie (z odświeżeniem).
- Komunikaty „link wygasł” / „brak internetu” mapują się na właściwą przyczynę (`acct_err_link`,
  `acct_err_code`, `acct_err_server`).

## Rdzeń

- Spakowany rdzeń Rust jest przebudowany z poprawionego źródła i bajt w bajt identyczny z 1.3.2 —
  w tym wydaniu bez zmian w obliczeniach.
- Repozytorium nie zawiera już maszynowo zależnego `core/.cargo/config.toml`; jest
  `core/.cargo/config.toml.example` z placeholderami `<NDK>` i krokiem kopiowania w `docs/BUILD.md`.

## Weryfikacja

- Testy JVM Androida: 115 zaliczonych, 0 błędów (75 w 1.3.2).
- Rdzeń Rust: 43 zaliczone, 0 błędów (22 jednostkowe + 21 fixture).
- Serwer Rust z Postgresem: 57 zaliczonych, 0 błędów (37 w 1.3.2); testy z bazą teraz wyraźnie
  zawodzą bez `DATABASE_URL` zamiast cicho przechodzić.
- APK wydania: versionName 1.3.3, versionCode 9, podpisany tym samym kluczem co 1.3.2 (instaluje się
  na poprzedniej wersji), `AUTH_BASE_URL=https://godziny.nazarii.space`.

## Lista kontrolna wydania

- [ ] `cd core && cargo test`
- [ ] `cd server && DATABASE_URL=postgres://gw:***@localhost:5433/gw cargo test` (najpierw
      `docker compose up -d db`; testy z bazą wyraźnie zawodzą bez tego)
- [ ] `./gradlew testDebugUnitTest`
- [ ] przebuduj rdzeń Rust na `aarch64-linux-android` (+ `x86_64-linux-android` dla emulatora) i
      skopiuj oba `.so` do `app/src/main/jniLibs/`, potem
      `AUTH_BASE_URL=https://godziny.nazarii.space JAVA_HOME=<jdk17> ./scripts/build_all.sh`
- [ ] `apksigner verify --print-certs dist/godzinywyplaty-1.3.3.apk`
- [ ] zainstaluj na emulatorze na 1.3.2: dane na miejscu
- [ ] opublikuj: tag `v1.3.3` na HEAD i `./scripts/release.sh` (używa tego pliku jako noty wydania)
- [ ] `cd dist && sha256sum -c SHA256SUMS` (nadpisywany przez `scripts/build_all.sh`)
