# SNNC 1.1.0 - Economy i automatyczna publikacja

## Instalacja paczki

Rozpakuj zawartość ZIP bezpośrednio do C:\Users\gandu\Desktop\SNNC. Zachowaj istniejący .git, gradle, updater i VERSION. Nadpisz pliki Core z paczki; ta paczka jest zmianą do projektu 1.0.1, nie pełnym projektem. Jeżeli miałeś własne zmiany w Core od wersji 1.0.1, zrób kopię i połącz je ręcznie.

W PowerShell w katalogu repozytorium wykonaj:
```powershell
git status --short
git add core scripts/SignRelease.java publish.ps1 INSTRUKCJA_1.1.0.md
git diff --cached --stat
git commit -m "Add SNNC economy and publisher"
.\publish.ps1 1.1.0
```

Skrypt zapyta o zgodę (wpisz YES), ustawi VERSION, skompiluje oba pluginy i uruchomi testy, podpisze wydanie Ed25519 lokalnym private.pem oraz sprawdzi je public.txt; potem zapisze wersję w Git, wyśle zatwierdzone commity na main i opublikuje wydanie. Nie używa Git Bash ani GitHub Actions do publikacji. CI po push może nadal próbować uruchomić się niezależnie; jego problem nie jest naprawiany w tej paczce. Nie trzeba zmieniać kluczy ani konfiguracji Updatera.

Klucze domyślnie: C:\Users\gandu\Desktop\SNNC-Signing. Gdy masz inny katalog, użyj -KeyDirectory "C:\inna\sciezka". Prywatny klucz musi pozostać poza repozytorium i serwerem Minecraft. Skrypt wymaga JDK 21, zalogowanego gh, Git, dostępu do GitHuba/Maven i czystego drzewa roboczego. Domyślna ścieżka JDK odpowiada Twojej instalacji Temurin 21, alternatywnie ustaw JAVA_HOME.
Jeżeli PowerShell blokuje lokalny skrypt, po sprawdzeniu zawartości możesz użyć jednorazowo:
```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\publish.ps1 1.1.0
```
Nie zmieniaj globalnych zasad zabezpieczeń systemu.

Jeżeli kompilacja, test lub podpis się nie powiedzie, publikacja się przerwie. W razie błędu sieci już po utworzeniu release/tagu sprawdź stan GitHub Releases zanim ponowisz publikację. Nie nadpisuj istniejących wydań.

Przy następnych zmianach zatwierdź kod lokalnie (git add konkretne pliki, git commit), a następnie wywołaj publish.ps1 z nowym wyższym numerem. Skrypt sam zatwierdza tylko VERSION i wypycha wcześniejsze lokalne commity. Nie używa force push.

## Testy na serwerze

1. Zrób kopię świata i scoreboard.dat. Testuj na kopii/testowym serwerze.
2. Jeśli po rollbacku Updater jest paused=true, wykonaj /snncupdate resume. Wpisz /snncupdate check; oczekuje=true przy Core. Zrestartuj serwer bez ręcznego podmieniania JAR-a.
3. /snnc powinno pokazać wersję 1.1.0 i Economy włączone.
4. /saldo pokazuje saldo. Jeżeli masz uprawnienia OP, /snncmoney set TWOJ_NICK 1000 ustawia saldo testowe.
5. /scoreboard players get TWOJ_NICK pieniadze powinno zwrócić 1000. Zmiana przez scoreboard players add jest też natychmiast widoczna w /saldo.
6. Z drugim graczem online użyj /przelew JEGO_NICK 100. Sprawdź saldo obu graczy. Przelew do siebie, kwota ujemna, brak środków i przepełnienie salda muszą być odrzucone.
7. Zweryfikuj saldo po pełnym restarcie i sprawdź stare command blocki.

Komendy:
- /saldo — własne saldo.
- /saldo gracz — saldo drugiego gracza, OP.
- /przelew gracz kwota — przelew PLN.
- /snncmoney set gracz kwota — ustaw, OP.
- /snncmoney add gracz kwota — dodaj, OP.
- /snncmoney remove gracz kwota — odejmij, OP.

Core używa głównego scoreboardu pieniadze (dummy), nie tworzy drugiej bazy. Jeżeli objective istnieje, nie nadpisuje go, nie ustawia też slotów wyświetlania. Nowe osoby z nieustawionym wynikiem dostają 0; istniejące wyniki zostają. Jeśli istniejący objective nie jest dummy, Economy jest niedostępne i log ostrzega, bez podmiany objective. Kwoty to całkowite PLN od 0 do 2147483647. Ujemne stare salda nie są zerowane; OP może poprawić przez set. Przelewy i admin dotyczą na razie osób online, a dane są powiązane z nickiem (jak dotychczasowe command blocki), nie UUID. Zmiana nicku wymaga ręcznego przeniesienia salda. Dotychczasowe command blocki nadal mają bezpośredni zapis, więc mogą obejść nowe limity; migruj je stopniowo. OP i osoby z dostępem do komend scoreboard mogą bezpośrednio zmieniać środki, co nie jest blokowane przez Economy.

## Weryfikacja

Kompilacja Gradle 8.14.3, JDK 21, --release 17: BUILD SUCCESSFUL, obie biblioteki rzeczywistego Paper API 1.20.1. Z powodu ograniczeń sieci środowiska użyto lokalnych pobranych JAR-ów z tymczasowym skryptem Gradle, nie dołączanym do paczki.
- 22/22 testów obliczeń Economy.
- 23/23 istniejących testów Updatera.
- Podpis Java Ed25519 i niezależna weryfikacja: OK; JAR innej wersji odrzucony.
- PowerShell: sprawdzona składnia, przekazanie argumentów do procesu i porównanie wersji w PowerShell 7 na Linuxie.
- Nie wykonano publikacji na Twoim GitHubie, nie testowano jeszcze komend na żywym Paper ani pełnego Windows publish.ps1 z prawdziwymi kluczami i kontem.
