# GodzinyWyplaty

**English:** [README.md](README.md) · **Українською:** [README.uk.md](README.uk.md)

Mała, prywatna aplikacja na Androida dla osób rozliczanych godzinowo w Polsce. Wpisujesz zmianę
raz, a aplikacja pokazuje, ile powinno wpłynąć na konto na koniec miesiąca — razem z nocnymi,
nadgodzinami, sobotami, niedzielami i świętami.

Bez reklam i bez obowiązkowego konta. Wszystko zostaje w telefonie, dopóki sam nie zrobisz kopii.

| Dziś | Miesiąc | Sprawdzenie paska |
|---|---|---|
| ![Dziś](docs/screenshots/home.png) | ![Miesiąc](docs/screenshots/month.png) | ![Pasek](docs/screenshots/payslip.png) |

## Po co to jest

Pasek płac to ściana liczb: brutto, składki, do wypłaty, dodatki. Przy pracy zmianowej te liczby
zmieniają się co miesiąc i łatwo nie zauważyć kilkuset złotych. Ta aplikacja zamienia pasek w coś,
co czyta się jednym spojrzeniem — i pozwala porównać własne wyliczenia z papierem.

## Co potrafi

- **Dziennik zmian.** Wybierasz godzinę początku i końca (albo gotowy preset 6–14 czy 22–06);
  aplikacja sama dzieli zmianę na północ i liczy godziny nocne.
- **Polskie zasady wynagradzania.** Dodatek nocny (domyślnie 20 % stawki minimalnej), nadgodziny
  50 % w zwykły dzień roboczy i 100 % w nocy, w niedzielę i święto (art. 151¹ k.p.), dodatek
  sobotni, niedziele i święta, ZUS, składka zdrowotna, PIT — także ulga dla osób do 26 lat —
  oraz potrącenia, np. MultiSport.
- **Kwota, do której masz zaufanie.** Ekran główny pokazuje *do wypłaty* w tym miesiącu, a ekran
  miesiąca rozbija ją w kolejności takiej samej jak na pasku.
- **Sprawdzenie paska.** Robisz zdjęcie papierowego paska; OCR czyta je na telefonie, a aplikacja
  pokazuje, gdzie jej wyliczenie różni się od rzeczywistego paska — z krótkim wyjaśnieniem.
- **Kalendarz zaplanowanych zmian** i przypomnienie wieczorem, jeśli dzień nie ma wpisanej zmiany.
- **Widget na ekranie głównym** z kwotą do wypłaty w tym miesiącu.
- **Cztery języki:** polski, angielski, ukraiński, rosyjski.

## Jak to działa

1. **Raz ustawiasz stawkę.** Stawkę godzinową, stawkę minimalną do dodatku nocnego i kilka zasad,
   które różnią się między pracodawcami.
2. **Wieczorem wpisujesz zmianę.** Data, początek, koniec, przerwa. Godziny nocne i nadgodziny
   liczą się same — nie wpisujesz ich ręcznie.
3. **Czytasz miesiąc.** Aplikacja sumuje zmiany, stosuje zasady i pokazuje strukturę paska.
4. **Raz w miesiącu sprawdzasz papier.** Zdjęcie paska i od razu widać różnicę.

Obliczenia siedzą w małej bibliotece w Rust (liczby całkowite w groszach, bez liczb zmiennoprzecinkowych)
i są testowane na prawdziwym pasku co do grosza. Interfejs to Kotlin/Compose.

## Czego nie robi

- To nie jest program płacowy ani porada podatkowa — kwota jest szacunkiem, oznaczonym `≈`.
- Jedna praca na instalację. Opcjonalne konto tylko kopiuje zmiany na serwer — to nie jest
  narzędzie dla kilku pracodawców (patrz [docs/ROADMAP.md](docs/ROADMAP.md)).
- L4, urlop i rozliczenia z kilkoma pracodawcami nie są jeszcze obsługiwane.
- PPK nie jest jeszcze liczone — silnik zwraca `ppk` 0.00.

## Prywatność

- Bez analityki i bez reklam. Aplikacja nie łączy się z siecią, dopóki nie skorzystasz z opcjonalnego
  Konta.
- Zmiany leżą w prywatnym katalogu aplikacji (`shifts.json`), ustawienia w SharedPreferences.
- Zdjęcie paska czyta ML Kit na telefonie i nic nie jest wysyłane; rozpoznany tekst żyje tylko
  wtedy, gdy patrzysz na ekran porównania.
- Z kontem serwer trzyma e-mail, hash hasła (Argon2id) oraz skopiowane zmiany, ustawienia i dodatki
  miesięczne. Nic więcej.

## Konto (opcjonalne)

Ustawienia → Konto dodaje logowanie e-mailem i hasłem. To klucz do kopii, nie profil: bez niego
aplikacja działa tak samo, a synchronizacja to przycisk, nie brama.

- **Co robi.** Loguje i kopiuje zmiany na serwer, a potem ściąga wiersze zmienione od ostatniej
  synchronizacji. Serwer przechowuje też ustawienia i dodatki miesięczne; ta wersja synchronizuje
  wszystkie trzy (zmiany, ustawienia, dodatki), ręcznie — „Synchronizuj teraz”.
- **Twoje dane.** Zmiany zostają w `shifts.json` w telefonie, dopóki nie zsynchronizujesz. Serwer
  trzyma e-mail, hash hasła i skopiowane wiersze — żadnych zdjęć pasków, żadnej analityki.
- **Wylogowanie** zabiera tokeny, a zmiany zostają.
- **Usunięcie konta** usuwa kopię na serwerze i wszystkie zalogowane sesje; zmiany w telefonie
  zostają.

Serwer jest w `server/` (Rust, axum, Postgres). Pięć poleceń:

```sh
git clone https://github.com/damagdpixl/godzinywyplaty
cd godzinywyplaty/server
docker compose up -d
GW_DEV_MODE=1 cargo run
curl -s http://localhost:8081/health
```

Kod weryfikacji i resetu wypisuje się w konsoli `GW_DEV_MODE=1 cargo run` zamiast przychodzić e-mailem.
`GW_DEV_MODE=1` pozwala na domyślny dev-`JWT_SECRET`; bez niego serwer nie wystartuje, dopóki
`JWT_SECRET` nie będzie losową wartością o długości co najmniej 32 znaków. Wydania są
budowane z `-PauthBaseUrl=https://godziny.nazarii.space` (publiczny host przed serwerem w domowej
sieci; trasy API są u korzenia), a buildy debug domyślnie dostają `http://10.0.2.2:8081`. W aplikacji
nadal nie ma ustawienia serwera — adres wybiera się przy budowaniu.

## Instalacja

- **Obtainium:** dodaj `https://github.com/damagdpixl/godzinywyplaty` jako źródło GitHub — aplikacja
  bierze APK z najnowszego wydania i proponuje aktualizacje.
- **Bezpośrednio:** pobierz APK z [Releases](https://github.com/damagdpixl/godzinywyplaty/releases/latest)
  i otwórz na telefonie (Android 13+, jednorazowo zezwól na instalację z tego źródła).
- APK jest na `arm64-v8a`; wydanie publikuje `scripts/release.sh`.

## Budowanie

Instrukcja w [docs/BUILD.md](docs/BUILD.md) — JDK 17, Gradle 8.7, Android SDK 34, NDK 26.3 i Rust
z targetem `aarch64-linux-android`. `scripts/build_all.sh` tworzy podpisany APK w `dist/` (wymaga
`JAVA_HOME` i `AUTH_BASE_URL`, patrz instrukcja).

Wydanie jest budowane na `arm64-v8a`, obsługuje strony 16 KB i jest podpisane prywatnym kluczem,
którego nie ma w repozytorium.

## Plan rozwoju

[docs/ROADMAP.md](docs/ROADMAP.md) — 1.0–1.3 wydane (1.3 = opcjonalne konta i synchronizacja
z publicznym hostem); co jeszcze otwarte, jest wypisane tam.

## Licencja

MIT — patrz [LICENSE](LICENSE).
