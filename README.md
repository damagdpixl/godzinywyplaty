# GodzinyWyplaty

**Polski:** [README.pl.md](README.pl.md) · **Українською:** [README.uk.md](README.uk.md)

A small, private Android app for people who are paid by the hour in Poland. You write down your
shift once, and the app tells you what should land on your account at the end of the month — nights,
overtime, Saturdays, Sundays and holidays included.

No ads and no account required. Everything stays on the phone until you optionally back it up.

| Today | Month | Payslip check |
|---|---|---|
| ![Today](docs/screenshots/home.png) | ![Month](docs/screenshots/month.png) | ![Payslip](docs/screenshots/payslip.png) |

## Why it exists

A payslip is a wall of numbers: brutto, składki, do wypłaty, dodatki. When you work shifts, those
numbers change every month, and it is easy to lose a few hundred złoty without noticing. This app
turns the payslip into something you can read at a glance — and, if you want, compare with the real
paper.

## What it does

- **Shift log.** Pick a start and end time (or a one-tap preset such as 6–14 or 22–06); the app
  splits the shift at midnight and counts night hours itself.
- **Polish pay rules.** Night bonus (20 % of the minimum rate by default), overtime 50 % on an
  ordinary working day and 100 % at night, on Sundays and holidays (art. 151¹ of the Labour Code),
  Saturday allowance, Sunday and holiday premiums, ZUS, health contribution, PIT — including the
  under-26 relief — and deductions such as MultiSport.
- **A monthly number you can trust.** The main screen shows *do wypłaty* for the current month; the
  month screen breaks it down in the same order as the payslip.
- **Payslip check.** Photograph the paper payslip; on-device OCR reads it, and the app shows where
  its own estimate and the real slip disagree, with a one-line reason.
- **Calendar of planned shifts** and a gentle reminder in the evening if a day has no shift logged.
- **Home-screen widget** with the current month's take-home pay.
- **Four languages:** Polish, English, Ukrainian, Russian.

## How it works

1. **Set your rate once.** Hourly rate, the minimum rate used for the night bonus, and the few rules
   that differ between employers.
2. **Log a shift in the evening.** Date, start, end, break. Night hours and overtime are derived —
   you never type them.
3. **Read the month.** The app sums the shifts, applies the rules and shows the payslip structure.
4. **Check the paper.** Once a month, take a photo of the payslip and see the difference.

The arithmetic lives in a small Rust library (integer grosze, no floating point) and is tested
against a real payslip to the grosz. The interface is Kotlin/Compose.

## What it does not do

- It is not payroll software and not tax advice — the number is an estimate, marked `≈`.
- One job per install. The optional account only mirrors shifts to a server — it is not a tool for
  several employers (see [docs/ROADMAP.md](docs/ROADMAP.md)).
- Sick leave, holiday leave and multi-employer settlements are not modelled yet.
- PPK is not calculated yet — the payroll returns `ppk` 0.00.

## Privacy

- No analytics and no ads. The app makes no network requests unless you use the optional account.
- Shifts live in the app's private storage (`shifts.json`) and the settings in SharedPreferences.
- A payslip photo is read on the device by ML Kit and never uploaded; the recognised text is only
  kept while you look at the comparison screen.
- With an account, the server stores the e-mail, an Argon2id hash of the password and the synced
  shifts, settings and month additions. Nothing else.

## Account (optional)

Settings → Account adds sign-in with an e-mail and a password. It is a backup key, not a profile: the
app works the same without it, and syncing is a button, not a gate.

- **What it does.** Signs you in, copies shifts to the server and pulls back rows changed since the
  last sync. The server also stores settings and month additions, and this build syncs all three
  (shifts, settings, additions); sync is manual — "Sync now".
- **Your data.** Shifts stay in `shifts.json` on the phone until you sync. The server holds the
  e-mail, the password hash and the synced rows — no payslip photos, no analytics.
- **Logging out** drops the tokens and keeps the shifts.
- **Deleting the account** erases the server copy and every signed-in session; the shifts on the
  phone stay.

The server is in `server/` (Rust, axum, Postgres). Five commands:

```sh
git clone https://github.com/damagdpixl/godzinywyplaty
cd godzinywyplaty/server
docker compose up -d
GW_DEV_MODE=1 cargo run
curl -s http://localhost:8081/health
```

Verification and reset codes are printed in the `GW_DEV_MODE=1 cargo run` output instead of being
e-mailed. `GW_DEV_MODE=1` allows the dev default `JWT_SECRET`; without it the server refuses to start
unless `JWT_SECRET` is set to a random value of at least 32 characters.
Releases are built with `-PauthBaseUrl=https://godziny.nazarii.space` (a public host in front of the
homelab server; the API routes sit at its root), while debug builds default to `http://10.0.2.2:8081`.
There is still no in-app server setting — the server address is chosen at build time.

## Install

- **Obtainium:** add `https://github.com/damagdpixl/godzinywyplaty` as a GitHub source — the app
  reads the APK from the latest release and offers updates.
- **Direct:** download the APK from [Releases](https://github.com/damagdpixl/godzinywyplaty/releases/latest)
  and open it on the phone (Android 13+, allow installing from this source once).
- The APK is `arm64-v8a`; a release is published with `scripts/release.sh`.

## Build

See [docs/BUILD.md](docs/BUILD.md) — JDK 17, Gradle 8.7, Android SDK 34, NDK 26.3 and Rust with the
`aarch64-linux-android` target. `scripts/build_all.sh` produces a signed APK in `dist/` (it needs
`JAVA_HOME` and `AUTH_BASE_URL`, see the build doc).

The release APK is built for `arm64-v8a`, is 16 KB-page compatible and is signed with a personal
keystore that is not in the repository.

## Roadmap

[docs/ROADMAP.md](docs/ROADMAP.md) — v1.0–v1.3 shipped (1.3 added optional accounts and sync against
the public host); what is still open is listed there.

## License

MIT — see [LICENSE](LICENSE).
