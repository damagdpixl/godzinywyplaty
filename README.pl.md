# GodzinyWyplaty

**English:** [README.md](README.md) · **Українською:** [README.uk.md](README.uk.md)

Mała, prywatna aplikacja na Androida dla osób rozliczanych godzinowo w Polsce. Wpisujesz zmianę
raz, a aplikacja pokazuje, ile powinno wpłynąć na konto na koniec miesiąca — razem z nocnymi,
nadgodzinami, sobotami, niedzielami i świętami.

Bez konta, bez reklam, bez serwera. Wszystko zostaje w telefonie.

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
  50 % za pierwsze dwie godziny na dobę i 100 % dalej, dodatek sobotni, niedziele i święta, ZUS,
  składka zdrowotna, PIT — także ulga dla osób do 26 lat, PPK oraz potrącenia, np. MultiSport.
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
- Jedna praca na instalację, brak synchronizacji z chmurą (patrz [docs/ROADMAP.md](docs/ROADMAP.md)).
- L4, urlop i rozliczenia z kilkoma pracodawcami nie są jeszcze obsługiwane.

## Prywatność

- Bez konta, bez analityki, bez żadnych połączeń sieciowych.
- Zmiany leżą w prywatnym katalogu aplikacji (`shifts.json`), ustawienia w SharedPreferences.
- Zdjęcie paska czyta ML Kit na telefonie i nic nie jest wysyłane; rozpoznany tekst żyje tylko
  wtedy, gdy patrzysz na ekran porównania.

## Instalacja

- **Obtainium:** dodaj `https://github.com/damagdpixl/godzinywyplaty` jako źródło GitHub — aplikacja
  bierze APK z najnowszego wydania i proponuje aktualizacje.
- **Bezpośrednio:** pobierz APK z [Releases](https://github.com/damagdpixl/godzinywyplaty/releases/latest)
  i otwórz na telefonie (Android 13+, jednorazowo zezwól na instalację z tego źródła).
- APK jest na `arm64-v8a`; wydanie publikuje `scripts/release.sh`.

## Budowanie

Instrukcja w [docs/BUILD.md](docs/BUILD.md) — JDK 17, Gradle 8.7, Android SDK 34, NDK 26.3 i Rust
z targetem `aarch64-linux-android`. `scripts/build_all.sh` tworzy podpisany APK w `dist/`.

Wydanie jest budowane na `arm64-v8a`, obsługuje strony 16 KB i jest podpisane prywatnym kluczem,
którego nie ma w repozytorium.

## Plan rozwoju

[docs/ROADMAP.md](docs/ROADMAP.md) — wersja 1.1 (dopracowanie), 1.2 (więcej zasad), 2.0 (opcjonalne
konta z serwerowym blueprintem logowania e-mail + hasło).

## Licencja

MIT — patrz [LICENSE](LICENSE).
