# GodzinyWyplaty 1.3.2

versionCode 8. Bug-fix release that bundles the 2026-12-29/30 audit repairs on top of 1.3.1: the
payslip engine, calendar and navigation, sync, the server and the S3 review findings. Same signing
key as 1.3.1, so the APK installs straight over it and keeps every shift, setting and month
addition. Accounts use the public host `https://godziny.nazarii.space`.

## Payslip calculation

- **Night base rate.** Night hours are based on the employee's own rate (`nightBase: "own"`, sent
  as `"rate"`) or on the statutory minimum. The own-rate base now pays 50,40 zł on the 8 h night
  fixture where the minimum base pays 43,69 zł — before, the core always used the minimum.
- **Night supplement setting.** The night supplement percentage in Settings now changes only the
  night supplement (`nightPercent`); it no longer overwrites another percentage field.
- **Same-day shifts.** Two shifts on the same date are merged into one day before the calculation
  (one day entry per date, hours/night/overtime/break counted once), and the merged segments are
  sent sorted by start time, so an overnight tail no longer sorts before a same-day segment.
- **Unpaid break spill.** The unpaid break is trimmed off the end of the day and spills into the
  preceding segment, so night and overtime hours never exceed worked hours on an overnight shift.
- **Planned shifts.** The add/edit shift sheet has an explicit "planned" switch; a planned shift
  keeps its flag through edit and delete.
- **Input validation.** Negative rates, percentages above 100 %, an invalid weekday or break, and
  amounts that overflow now return a calculation error instead of a wrong or silently zero payslip.

## Calendar and navigation

- The browsed calendar month survives screen rotation and process restore; a real month rollover
  still moves the calendar when the user has not browsed away.
- The Android system Back button on the add-shift, payslip and account sub-screens returns to the
  previous screen instead of closing the app.
- Settings text fields resync after an external change instead of keeping a stale edit.

## Accounts and sync

- The pull cursor advances only after shifts, additions and settings are written to disk; a failed
  settings write ends the sync with `io_error` before the cursor moves.
- The token store is read off the main thread, and a 401/missing-token wipe that races a newer
  login or logout is dropped instead of clearing the new session.
- Sync push is chunked at the server's 500-shift limit (tombstones included), so an account with
  more than 500 shifts no longer fails with `too_many_shifts`. Settings and additions travel once,
  in the first batch.
- Month additions and settings saves are serialized, so two concurrent saves no longer lose one
  month.
- **SV-2.** A sync pull now runs under the same per-user lock as a push and reads its whole snapshot
  (shifts, settings, additions, cursor `next`) in one repeatable-read transaction. Rows committed by
  a concurrent push can no longer be skipped by the pull cursor.

## Server

- Last-write-wins accepts an unchanged re-push at an equal timestamp; a deletion still wins a tie.
- An expired or reused rotated refresh token revokes the whole token family.
- The server refuses to start with a missing, empty or weak `JWT_SECRET` outside dev mode.
- A push with more than 500 shifts or more than 500 additions is rejected with `too_many_shifts` /
  `too_many_additions`.
- Re-registering an unverified account reissues the verification code, reset-confirm verifies the
  e-mail, verify is idempotent only for the same code, and tokens of a deleted account are rejected.
- The SV-2 pull lock is per user and leaves the wire contract unchanged.

## Verification

- Android JVM tests: 75 passed, 0 failed (68 at the audit baseline; +7 review follow-ups).
- Rust core: 43 passed, 0 failed (22 unit + 21 fixture; 40 at the baseline, +3).
- Rust server against Postgres: 37 passed, 0 failed (33 at the baseline, +4).
- Emulator smoke (AVD niagara, API 34): E1–E11 passed, 0 FATAL.
- Release APK: versionName 1.3.2, versionCode 8, signed with the same key as 1.3.1 (installs over
  it), `AUTH_BASE_URL=https://godziny.nazarii.space`.

## Release checklist

- [ ] `cd core && cargo test`
- [ ] `cd server && DATABASE_URL=postgres://gw:***@localhost:5433/gw cargo test` (needs
      `docker compose up -d` first; the DB-backed tests skip without it)
- [ ] `./gradlew testDebugUnitTest`
- [ ] rebuild the Rust core for `aarch64-linux-android` (+ `x86_64-linux-android` for the emulator)
      and copy both `.so` into `app/src/main/jniLibs/`, then
      `AUTH_BASE_URL=https://godziny.nazarii.space JAVA_HOME=<jdk17> ./scripts/build_all.sh`
- [ ] `apksigner verify --print-certs dist/godzinywyplaty-1.3.2.apk`
- [ ] install over 1.3.1 on the emulator: data intact, payslip, calendar, planned shift, Back
- [ ] publish: tag `v1.3.2` on HEAD and run `./scripts/release.sh` (uses this file as the notes)
- [ ] `cd dist && sha256sum -c SHA256SUMS` (rewritten by `scripts/build_all.sh`)
- [ ] back up `keystore/release.jks` before anything is published — a lost keystore means no future
      update

---

# GodzinyWyplaty 1.3.2 (PL)

versionCode 8. Wydanie naprawcze z poprawkami z audytu 2026-12-29/30 na bazie 1.3.1: silnik wypłat,
kalendarz i nawigacja, synchronizacja, serwer oraz ustalenia przeglądu S3. Ten sam klucz podpisu co
w 1.3.1, więc APK instaluje się na poprzedniej wersji i zachowuje wszystkie zmiany, ustawienia i
dodatki miesięczne. Konto i synchronizacja korzystają z publicznego adresu
`https://godziny.nazarii.space`.

## Obliczanie wypłaty

- **Podstawa dodatku nocnego.** Godziny nocne liczone są od stawki własnej pracownika
  (`nightBase: "own"`, wysyłane jako `"rate"`) albo od stawki minimalnej. Podstawa własna płaci
  teraz 50,40 zł na 8-godzinnym fixture nocnym, gdzie minimalna daje 43,69 zł — wcześniej rdzeń
  zawsze brał minimalną.
- **Ustawienie dodatku nocnego.** Procent dodatku nocnego w Ustawieniach zmienia teraz tylko dodatek
  nocny (`nightPercent`); nie nadpisuje już innego pola procentowego.
- **Dwie zmiany tego samego dnia.** Dwie zmiany w jednej dacie są scalane w jeden dzień przed
  obliczeniem (jeden wpis dnia, godziny/noc/nadgodziny/przerwa liczone raz), a scalone segmenty są
  wysyłane posortowane po czasie początku — ogon po północy nie trafia już przed segment z tego
  samego dnia.
- **Przerwa niezapłacona.** Przerwa jest odcinana od końca dnia i przechodzi na wcześniejszy
  segment, więc godziny nocne i nadgodziny nigdy nie przekraczają godzin przepracowanych przy
  zmianie przez północ.
- **Zmiany planowane.** Arkusz dodawania/edycji zmiany ma wyraźny przełącznik „planowana”; zmiana
  planowana zachowuje flagę przy edycji i usuwaniu.
- **Sprawdzanie danych.** Ujemne stawki, procenty powyżej 100 %, zły dzień tygodnia lub przerwa
  oraz kwoty przekraczające zakres zwracają teraz błąd obliczenia zamiast błędnej albo cicho
  zerowej wypłaty.

## Kalendarz i nawigacja

- Przeglądany miesiąc kalendarza przetrwa obrót ekranu i przywrócenie procesu; prawdziwa zmiana
  miesiąca nadal przesuwa kalendarz, gdy użytkownik nie przeglądał innego miesiąca.
- Systemowy przycisk Wstecz na ekranach dodawania zmiany, wypłaty i konta wraca do poprzedniego
  ekranu zamiast zamykać aplikację.
- Pola tekstowe w Ustawieniach odświeżają się po zmianie z zewnątrz zamiast trzymać nieaktualną
  wartość.

## Konto i synchronizacja

- Kursor pobierania przesuwa się dopiero po zapisaniu zmian, dodatków i ustawień na dysk; nieudany
  zapis ustawień kończy synchronizację błędem `io_error` przed przesunięciem kursora.
- Tokeny są wczytywane poza wątkiem głównym, a czyszczenie po 401/braku tokenu, które ściga się z
  nowszym logowaniem lub wylogowaniem, jest odrzucane zamiast czyścić nową sesję.
- Wysyłanie jest dzielone na porcje po 500 zmian (limit serwera, wraz z nagrobkami), więc konto z
  ponad 500 zmianami nie kończy się już błędem `too_many_shifts`. Ustawienia i dodatki idą raz, w
  pierwszej porcji.
- Zapis dodatków miesięcznych i ustawień jest szeregowany, więc dwa równoczesne zapisy nie gubią
  jednego miesiąca.
- **SV-2.** Pobieranie synchronizacji działa teraz pod tym samym zamkiem na użytkownika co wysyłanie
  i czyta cały swój obraz (zmiany, ustawienia, dodatki, kursor `next`) w jednej transakcji
  repeatable-read. Wiersze zatwierdzone przez równoczesne wysłanie nie mogą już zostać pominięte
  przez kursor pobierania.

## Serwer

- Last-write-wins przyjmuje ponowne wysłanie niezmienionej zmiany z równym znacznikiem czasu;
  usunięcie nadal wygrywa remis.
- Wygasły lub ponownie użyty obrócony token odświeżania unieważnia całą rodzinę tokenów.
- Serwer nie startuje z brakującym, pustym lub słabym `JWT_SECRET` poza trybem deweloperskim.
- Wysłanie ponad 500 zmian albo ponad 500 dodatków jest odrzucane błędem `too_many_shifts` /
  `too_many_additions`.
- Ponowna rejestracja niepotwierdzonego konta wysyła nowy kod weryfikacyjny, potwierdzenie resetu
  weryfikuje e-mail, weryfikacja jest idempotentna tylko dla tego samego kodu, a tokeny usuniętego
  konta są odrzucane.
- Zamek pobierania z SV-2 jest na użytkownika i nie zmienia kontraktu sieciowego.

## Weryfikacja

- Testy JVM Androida: 75 zaliczonych, 0 błędów (68 na starcie audytu; +7 poprawek przeglądu).
- Rdzeń Rust: 43 zaliczone, 0 błędów (22 jednostkowe + 21 fixture; 40 na starcie, +3).
- Serwer Rust z Postgresem: 37 zaliczonych, 0 błędów (33 na starcie, +4).
- Smoke na emulatorze (AVD niagara, API 34): E1–E11 zaliczone, 0 FATAL.
- APK wydania: versionName 1.3.2, versionCode 8, podpisany tym samym kluczem co 1.3.1 (instaluje się
  na poprzedniej wersji), `AUTH_BASE_URL=https://godziny.nazarii.space`.

## Lista kontrolna wydania

- [ ] `cd core && cargo test`
- [ ] `cd server && DATABASE_URL=postgres://gw:***@localhost:5433/gw cargo test` (najpierw
      `docker compose up -d`; testy z bazą są pomijane bez tego)
- [ ] `./gradlew testDebugUnitTest`
- [ ] przebuduj rdzeń Rust na `aarch64-linux-android` (+ `x86_64-linux-android` dla emulatora) i
      skopiuj oba `.so` do `app/src/main/jniLibs/`, potem
      `AUTH_BASE_URL=https://godziny.nazarii.space JAVA_HOME=<jdk17> ./scripts/build_all.sh`
- [ ] `apksigner verify --print-certs dist/godzinywyplaty-1.3.2.apk`
- [ ] zainstaluj na emulatorze na 1.3.1: dane na miejscu, wypłata, kalendarz, zmiana planowana,
      Wstecz
- [ ] opublikuj: tag `v1.3.2` na HEAD i `./scripts/release.sh` (używa tego pliku jako noty wydania)
- [ ] `cd dist && sha256sum -c SHA256SUMS` (nadpisywany przez `scripts/build_all.sh`)
- [ ] zrób kopię `keystore/release.jks` przed publikacją — utrata klucza blokuje wszystkie kolejne
      aktualizacje
