# SNNC — Paper 1.20.1

Projekt startowy dla https://github.com/ganduspl/SNNC, Java 21 (kompilacja z `--release 17`), Gradle Wrapper 8.14.3. Polskie komunikaty i instrukcja. Nie zawiera jeszcze ruletki, Dino, koncertu ani ekonomii z command blocków — to będą moduły SNNC-Core.

## 1. Wypakowanie i kompilacja (Windows / VS Code)

1. Otwórz folder `C:\Users\gandu\Desktop\SNNC` (sklonowane repozytorium).
2. Wypakuj **zawartość ZIP** bezpośrednio do tego katalogu. Nie twórz dodatkowego folderu SNNC. Nie usuwaj istniejącego folderu .git. Jeśli masz już pliki o tych samych nazwach, zrób kopię przed nadpisaniem.
3. W terminalu PowerShell VS Code wklej:

```powershell
cd C:\Users\gandu\Desktop\SNNC
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.9.10-hotspot"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
java -version
javac -version
.\gradlew.bat --version
.\gradlew.bat clean build
```

Nie potrzebujesz instalować Gradle globalnie. JDK 25 może pozostać zainstalowane. Powyższe ustawienia dotyczą tego terminala. Gradle pobierze dystrybucję i Paper API (potrzebny internet). Wrapper ma oficjalną sumę SHA-256 dystrybucji. Wyniki:

- `core/build/libs/SNNC-Core.jar`
- `updater/build/libs/SNNC-Updater.jar`

Testy bezpieczeństwa wykonują się przy `build`, a osobno: `.\gradlew.bat :updater:securityTest`.

## 2. Pierwsza instalacja u kolegi

1. Zrób pełną kopię serwera (światy, konfiguracje, pluginy). Przetestuj na kopii Paper **1.20.1**. Pluginy mają bytecode Java 17; serwer musi korzystać z wersji Javy zgodnej z jego buildem Paper (minimum Java 17 dla tej wersji).
2. Wyłącz serwer. Wklej oba JAR-y do folderu `plugins`. Nazwy pozostaw stałe, bez numerów wersji. Nie zostawiaj kilku kopii tego samego pluginu.
3. Uruchom serwer. `/snnc` wyświetla działającą wersję, `/snncupdate status` pokazuje stan aktualizacji. Pierwsze uruchomienie tworzy `plugins/SNNC-Updater/config.yml`.
4. Updater domyślnie jest wyłączony. Dopiero właściciel serwera może zezwolić na pobieranie kodu z repozytorium i zaufać kluczowi publicznemu.

## 3. Jednorazowe wygenerowanie kluczy Ed25519

W PowerShell w katalogu repozytorium:

```powershell
java scripts/GenerateKeys.java "C:\Users\gandu\Desktop\SNNC-Signing"
Get-Content "C:\Users\gandu\Desktop\SNNC-Signing\public.txt"
```

Katalog docelowy musi wcześniej nie istnieć. Otrzymasz public.txt (publiczny klucz X.509 Base64) oraz private.pem (tajny klucz PKCS#8). **Nigdy nie wrzucaj private.pem na GitHub, nie wysyłaj go w czacie, nie kopiuj na serwer Minecraft i nie umieszczaj w ZIP.** Zachowaj zaszyfrowaną kopię prywatnego klucza offline. Na Windows upewnij się, że plik ma ograniczone uprawnienia NTFS.

Na GitHubie wejdź do swojego repozytorium → Settings → Environments → New environment → nazwij `release`. W tym środowisku dodaj Secret `SNNC_SIGNING_KEY` z całą zawartością private.pem (łącznie z liniami BEGIN i END). Jeśli plan GitHuba umożliwia, dodaj wymaganego recenzenta oraz ograniczenie wdrożeń do main. Włącz ochronę main i wymagaj CI dla zmian. Nie dodawaj sekretu do repozytorium, logów ani kodu.

## 4. Pierwszy push (wykonujesz sam)

```powershell
git status
git add .
git diff --cached --stat
git commit -m "Initial SNNC Paper plugins"
git push origin main
```

Najpierw sprawdź, czy git nie pokazuje prywatnych kluczy ani obcych plików. Powstanie workflow SNNC CI (kompilacja/testy), a publikację uruchamiasz **ręcznie**: Actions → SNNC signed release → Run workflow → main. Workflow kompiluje, testuje, podpisuje manifest kluczem środowiska release, a następnie tworzy GitHub Release v1.0.0. Jeżeli wymagana jest akceptacja środowiska release, zatwierdź dopiero po weryfikacji kodu. Sam push nie publikuje wydania.

Wydanie zawiera:
- SNNC-Core.jar
- SNNC-Updater.jar
- manifest.txt (wersja i SHA-256 obydwu JAR-ów)
- manifest.sig (binarny podpis Ed25519 manifestu)

Jeżeli instalujesz pierwszy raz bezpośrednio z Release, pobierz wszystkie cztery pliki do jednego folderu, a przed instalacją sprawdź:
```powershell
java scripts/VerifyRelease.java "C:\Users\gandu\Desktop\SNNC-Signing\public.txt" "C:\Users\gandu\Downloads\SNNC-release"
```

Publiczny klucz przekaż właścicielowi przez zaufany kanał, niezależnie od pobranych JAR-ów.

## 5. Włączenie automatycznych aktualizacji

Właściciel serwera edytuje `plugins/SNNC-Updater/config.yml`:

```yaml
enabled: true
public-key: 'TU_WKLEJ_JEDNA_LINIE_Z_PUBLIC.TXT'
check-interval-seconds: 60
update-updater: false
```

Z konsoli lub jako OP wpisz `/snncupdate reload`, potem `/snncupdate check`. Repozytorium i adresy pobrania są na stałe ograniczone do ganduspl/SNNC. Repozytorium musi być publiczne, serwer musi mieć dostęp HTTPS do GitHuba oraz hostów zasobów release. Nie potrzeba żadnego tokena GitHub na serwerze.

Updater sprawdza aktualizacje w osobnym wątku, co 60 sekund po zakończeniu poprzedniego sprawdzenia; pierwsze po 5 s. Przy problemie z siecią nie blokuje ticków serwera. Odczytuje najnowsze stabilne wydanie GitHub, weryfikuje podpis Ed25519 przypiętym kluczem publicznym, porównuje wersje X.Y.Z, pobiera plik z konkretnego tagu vX.Y.Z, sprawdza SHA-256 i tworzy kopię starego JAR-a. Zapisuje nowy plik atomowo w folderze aktualizacji Bukkit (domyślnie plugins/update). Nie zmienia aktywnego JAR-a i nie restartuje sam serwera.

Po komunikacie o aktualizacji wykonaj normalne zatrzymanie i ponowne uruchomienie serwera. Paper instaluje plik przy starcie. **Nie używaj /reload**. Jeżeli włączysz `update-updater: true`, także SNNC-Updater będzie aktualizowany przez ten sam mechanizm; zalecane jest pozostawienie false do czasu przetestowania odzyskiwania. Aktualizacje obu JAR-ów nie są transakcją, więc wersje muszą pozostać wzajemnie kompatybilne.

## 6. Codzienna praca

Zmień kod w `core/src/main/java/pl/gandus/snnc/core/`.
Zwiększ numer w pliku VERSION (np. 1.0.0 → 1.0.1). Jeden numer wersji dotyczy obu modułów. Następnie:

```powershell
.\gradlew.bat clean build
git add .
git commit -m "SNNC 1.0.1"
git push origin main
```

Uruchom workflow SNNC signed release z main. Nie nadpisuj istniejących wydań, nie publikuj starszych wersji jako latest. Serwer przy kolejnym sprawdzeniu pobierze nowe wydanie. Do instalacji konieczny będzie restart. Zmiany w Updaterze najpierw instaluj ręcznie albo świadomie włącz jego samodzielną aktualizację.

## 7. Komendy administracyjne

| Komenda | Funkcja |
|---|---|
| /snnc | Sprawdzenie działania i wersji Core |
| /snncupdate status | Stan, wersje, oczekujące pliki, backup |
| /snncupdate check | Sprawdź teraz (nie omija enabled ani pause) |
| /snncupdate pause | Wstrzymaj kolejne sprawdzenia; już zapisane pliki zostają |
| /snncupdate resume | Wznów sprawdzanie, jeśli enabled: true |
| /snncupdate cancel core | Anuluj oczekującą aktualizację Core i wstrzymaj dalsze |
| /snncupdate cancel updater | Analogicznie dla Updatera |
| /snncupdate rollback core | Przywróć ostatni backup Core przy kolejnym restarcie i wstrzymaj sprawdzanie |
| /snncupdate rollback updater | Analogicznie dla Updatera |
| /snncupdate reload | Wczytaj config.yml i ustaw ponownie harmonogram |

Bez dodatkowych argumentów rollback/cancel dotyczy Core. Uprawnienie snnc.update.admin domyślnie mają OP i konsola. W konsoli wpisuj bez /.

## 8. Rollback i awarie

Backup aktualnego JAR-a jest w `plugins/SNNC-Updater/state/core/backup.jar` lub `state/updater/backup.jar`, wraz z sumą SHA-256. Zachowywana jest jedna poprzednia wersja każdego pluginu; pełne kopie serwera rób niezależnie. Rollback NIE przywraca świata, bazy danych ani configów. Zmiany schematów trzeba projektować z myślą o zgodności wstecznej.

Po restarcie Updater sprawdza, czy plik został podmieniony i czy plugin jest włączony. Jeśli Core jest rozpoznawalny, ale nie wystartował poprawnie, Updater może zapisać zweryfikowany backup do folderu update i wstrzymać aktualizacje. Wymaga to **kolejnego pełnego restartu**. Nie wykryje wszystkich awarii (np. błędów logiki po onEnable, nieczytelnego JAR-a bez instancji pluginu lub awarii samego Updatera).

Awaryjna procedura ręczna, gdy nie można wykonać komendy:
1. Zatrzymaj serwer.
2. Zrób kopię obecnych JAR-ów oraz katalogu state.
3. Ustaw enabled: false w config.yml.
4. Usuń z katalogu update **tylko** oczekujące SNNC-Core.jar / SNNC-Updater.jar, których nie chcesz instalować.
5. Sprawdź sumę backup.jar poleceniem PowerShell `Get-FileHash -Algorithm SHA256 <sciezka>` i porównaj z backup.sha256. Skopiuj poprawny backup.jar na miejsce właściwego JAR-a w plugins (pod właściwą nazwą). Jeśli nie masz ważnego backupu, użyj zaufanej kopii wcześniejszego wydania.
6. Po ręcznej naprawie usuń tylko odpowiednie state/core/pending.properties lub state/updater/pending.properties, jeśli istnieją. Pozostaw backup.
7. Uruchom serwer; sprawdź logi i działanie. Dopiero po naprawieniu błędnego wydania i opublikowaniu nowej wyższej wersji włącz aktualizacje i wykonaj /snncupdate resume.

## 9. Architektura i bezpieczeństwo

- Core: przyszłe moduły Casino, Dino, Festival, Creative, Economy; na razie jedynie polecenie statusu.
- Updater: komunikacja HTTPS z ograniczoną listą hostów, limity rozmiaru pobierania i timeouty, podpis Ed25519, kontrola wersji, SHA-256, osobny wątek, backup, staging, rollback.
- Klucz prywatny jest odpowiednikiem pozwolenia na uruchamianie kodu na serwerze. W razie wycieku natychmiast wyłącz updater; wygeneruj nową parę kluczy i wymień zaufany klucz na serwerze. Skontroluj opublikowane pliki i serwer.
- Automatyczne aktualizacje zakładają zaufanego właściciela GitHuba, serwera i workflow CI. Zabezpiecz konta 2FA, uprawnienia, gałąź main, środowisko release. Tagi akcji GitHub używają oficjalnych wersji głównych; przy wdrożeniu produkcyjnym warto przypiąć sprawdzone pełne SHA i monitorować zależności.
- Pliki lokalne (backup, config) muszą być chronione przed nieuprawnioną modyfikacją. Updater nie jest sandboxem: podpisany plugin ma uprawnienia procesu serwera.
- Dokumentacja: https://docs.papermc.io/paper/updating/ i https://docs.gradle.org/current/userguide/gradle_wrapper.html

## 10. Wyniki weryfikacji dostarczonego projektu

Folder `gotowe-pluginy` zawiera już skompilowane JAR-y 1.0.0 (jest ignorowany przez Git). Możesz ich użyć na testowym serwerze od razu. Nie są to podpisane wydania GitHub — nie dołączono kluczy produkcyjnych. Zobacz WERYFIKACJA.txt, aby poznać szczegóły kompilacji i ograniczenia testów.
