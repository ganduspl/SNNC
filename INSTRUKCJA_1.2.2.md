# SNNC 1.2.2 — Edytor napisów 3D

Aktualizacja źródeł względem 1.2.1. Nie zmienia config.yml, pieniędzy, Creative, paneli ani Updatera.

## Instalacja
Wypakuj ZIP bezpośrednio do C:\Users\gandu\Desktop\SNNC i zatwierdź nadpisanie. Jeżeli własnoręcznie edytowałeś zmieniane pliki, zachowaj kopię i połącz zmiany. W terminalu PowerShell:
```powershell
git add core INSTRUKCJA_1.2.2.md
git diff --cached --stat
git commit -m "Add custom 3D text editor"
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
.\publish.ps1 1.2.2
```
Potwierdź YES. Na serwerze testowym wpisz /snncupdate check i sprawdź status, następnie wykonaj pełny restart. /snnc powinien pokazać wersję 1.2.2.

## Użycie (OP)
Spójrz na ścianę albo górną powierzchnię bloku w odległości do 12 kratek.
```
/snnctext create bez fixed &c&lTest
/snnctext create tlo center &6&lSNNC &fCasino
/snnctext create bez vertical &e&lFestiwal cukru 2026
/snnctext create bez fixed &c&lDINO\n&7Praca w sklepie
/snnctext create bez fixed &#FFAA00&lBANKOMAT
```
Można używać /napis jako skrótu polecenia. Tab podpowiada argumenty.

- bez — przezroczyste tło, tlo — półprzezroczyste czarne tło.
- fixed — napis nieruchomy, skierowany na zewnątrz wybranej ściany; dla podłogi/sufitu tekst stoi pionowo, zwrócony do tworzącego go gracza.
- vertical — obrót na poziomej osi widzenia (wokół pionowej osi świata).
- center — zwraca się do obserwatora także przy patrzeniu z góry lub dołu; położenie pozostaje stałe.
- &0–&f to kody kolorów, &l pogrubienie, &o kursywa, &n podkreślenie, &m przekreślenie, &r reset stylu.
- &#RRGGBB pozwala wybrać dokładny kolor. Tekst `\n` oznacza nowy wiersz; limit 512 znaków i 8 wierszy.
- Domyślna skala 1, cień i pełna jasność. Napisy są trwałymi TextDisplay w świecie, nie wymagają stałych zadań ani command blocków.

## Edycja
Po stworzeniu dostajesz ID, np. a1b2c3d4. W poleceniach zastąp je własnym ID.
```
/snnctext list
/snnctext edit a1b2c3d4 &a&lNOWY TEKST
/snnctext scale a1b2c3d4 0.35
/snnctext background a1b2c3d4 tlo
/snnctext billboard a1b2c3d4 center
/snnctext place a1b2c3d4
/snnctext remove a1b2c3d4
```
Place przenosi napis do bloku, na który patrzysz. Skala 0.1–5. List pokazuje do 40 najbliższych wczytanych napisów do 64 bloków (konsola: wszystkie wczytane, limit 40). Podejdź do napisu, jeśli jego chunk jest wyładowany. Do edycji używa się tylko encji wygenerowanych przez edytor, nie istniejących paneli.
Uprawnienie: snnc.text.admin (domyślnie OP).

## Weryfikacja
Gradle 8.14.3, JDK 21, --release 17, rzeczywiste Paper API 1.20.1 z lokalnie pobranymi zależnościami: BUILD SUCCESSFUL.
22 Economy, 25 Creative, 20 TextOptions, 23 Updater: razem 90/90.
Dodatkowo sprawdzone deserializowanie &c&l i &#FFAA00 przez Adventure.
Nie uruchamiano żywego serwera Minecraft. Na nim trzeba potwierdzić wygląd, kierunki i położenie tekstów oraz trwałość po restarcie.
Nie publikowano niczego zdalnie.
