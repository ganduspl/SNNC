# SNNC 1.3.0 — Bankomaty
Aktualizacja źródeł względem 1.2.2 (Paper 1.20.1). Nie zmienia istniejących sald, kluczy podpisu, config.yml, Updatera ani cen Creative. Nie nadpisuje istniejących światów.

## Instalacja
1. Wypakuj ZIP bezpośrednio do C:\Users\gandu\Desktop\SNNC. Zatwierdź nadpisanie zmienianych plików. Jeśli edytowałeś je samodzielnie, zachowaj kopię i połącz zmiany.
2. W PowerShell w katalogu repozytorium:
```powershell
git add core INSTRUKCJA_1.3.0.md
git diff --cached --stat
git commit -m "Add SNNC ATM and banknotes"
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
.\publish.ps1 1.3.0
```
Potwierdź YES. Na serwerze testowym /snncupdate check; gdy Core oczekuje, zatrzymaj i uruchom serwer. /snnc: wersja 1.3.0, Bank włączony.

## Budowa bankomatu
Zbuduj pionową pełną ścianę 3×3 z wolną przestrzenią z przodu. Spójrz na środkowy blok ściany w odległości do 8 bloków. Wpisz /atmadmin create (OP).
Wygeneruje się 9 płytek, 9 napisów i 9 encji Interaction, bez niszczenia świata i bez command blocków.

| 10 PLN | 20 PLN | 50 PLN |
| --- | --- | --- |
| 100 PLN | 200 PLN | 500 PLN |
| 1000 PLN | WPŁATA | BANKOMAT |

Kliknięcie nominału PPM wypłaca jeden fizyczny banknot; wymagane wolne miejsce w ekwipunku i środki.
WPŁATA: trzymaj fizyczny banknot w głównej ręce i kliknij pole.
BANKOMAT: otwiera 54-slotowe GUI z saldem, 7 nominałami, wpłatą z głównej ręki, wpłatą wszystkich ważnych banknotów z 36 slotów ekwipunku, historią 20 ostatnich operacji i darmową kartą.
Menu pozostaje otwarte po zakupie i wpłacie, aktualizuje saldo po akcji. Dźwięk, particle i ActionBar potwierdzają operację. Nie używa stale działającej pętli.
Karta (przedmiot prismarine shard) pokazuje własne saldo po PPM, nawet poza bankomatem. Nie przechowuje środków i nie nadaje uprawnień.
Można zbudować wiele bankomatów, na wszystkich czterech kierunkach pionowej ściany.
Nie ustawiaj nowego bankomatu na starym systemie command blocków; usuń stare encje i wyłącz stary mechanizm osobno. Nowy plugin nie modyfikuje ich automatycznie.

## Komendy
/atm lub /bankomat — menu, maksymalnie 6 bloków od fizycznego bankomatu.
/atmadmin create — stawia panel tam, gdzie patrzysz.
/atmadmin remove — usuwa najbliższą grupę encji nowego bankomatu (nie usuwa ściany, banknotów ani kont).
/atmadmin inspect — sprawdza aktualną ważność banknotu trzymanego przez administratora.
/saldo — nadal korzysta z istniejącego scoreboardu pieniadze.
Domyślnie wszyscy mogą korzystać z ATM, administratorzy (OP) tworzą/usuwają/sprawdzają.

## Zabezpieczenia
Każdy banknot posiada losowy 128-bitowy numer seryjny w PDC. W scoreboardzie snnc_banknotes jest przypisany prawdziwy nominał albo 0 (wykorzystany). Saldo i stan banknotu zmieniane są synchronicznie w głównym scoreboardzie. Wpłata jest możliwa tylko raz, w dowolnym ATM. Jeżeli gracz skopiuje banknot w Creative, wszystkie kopie mają ten sam numer — pierwsza wpłata uznaje nominał, pozostałe są nieważne. Przy wpłacie wszystkich kopie są pomijane, nie usuwane automatycznie; prawidłowe banknoty są konsumowane (po jednej sztuce na numer). Nie można zwiększyć wartości przez edycję nazwy lub nominału w NBT.
Nie dajemy gwarancji przeciw osobie z OP, dostępem do scoreboardu lub plików świata. Nie usuwaj objective snnc_banknotes — banknoty utracą ważność. Rejestr przechowuje również wykorzystane numery (rośnie wraz z liczbą wypłat), nie resetuj go. Dane znajdują się w scoreboard.dat świata; historia (nie źródło środków) w plugins/SNNC-Core/bank-history, do 20 wpisów na gracza. Kopie zapasowe powinny obejmować świat, dane graczy i folder pluginu. Przy brutalnym przerwaniu procesu lub częściowym przywróceniu backupu ekwipunek może nie odpowiadać ostatniemu zapisowi scoreboardu; wykonuj normalne zatrzymanie serwera. To nie jest bankowość realnych pieniędzy.

## Test na serwerze
1. /snncmoney set snnc 1000
2. /atmadmin create — patrząc na środkowy blok ściany.
3. Kliknij 100 PLN: saldo 900, w ręce po wybraniu slotu masz banknot.
4. W Creative skopiuj banknot (środkowy przycisk lub zapis paska). Pierwsza wpłata 100 PLN: saldo 1000, druga: odmowa, saldo nadal 1000.
5. Wypłać banknot, wykonaj pełny restart; banknot pozostaje ważny do pierwszej wpłaty.
6. Sprawdź GUI, kartę, historię, dwa różne ATM i oddzielnych graczy. Przetestuj pełny ekwipunek i zbyt małe saldo.
7. Testuj na kopii świata, dopiero potem aktualizuj główny serwer.

## Weryfikacja
Gradle 8.14.3, JDK 21, --release 17, rzeczywiste Paper API 1.20.1 (lokalne zależności): BUILD SUCCESSFUL.
42 Bank, 22 Economy, 25 Creative, 20 Text, 23 Updater: razem 132/132.
Testy bankowe obejmują stan rejestru, kopie, błędny nominał, transfer banknotu do innego gracza, symulowane wznowienie ze stanem rejestru, limity, wycofanie przy błędzie i trwałą historię.
Nie uruchamiano żywego serwera Minecraft. Interakcje, render, faktyczny zapis scoreboardu i zachowanie menu w Creative trzeba potwierdzić na serwerze testowym. Nie wykonywano publikacji zdalnej.
