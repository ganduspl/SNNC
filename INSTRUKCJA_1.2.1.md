# SNNC 1.2.1 — Creative UI & Wall Panel

Aktualizacja do 1.2.0. Nie zastępuje config.yml, nie zmienia kluczy, pieniędzy, czasów Creative ani Updatera.

## Instalacja
Wypakuj ZIP bezpośrednio do C:\Users\gandu\Desktop\SNNC i zatwierdź nadpisanie zmienionych plików. Zachowaj swoje ewentualne zmiany w kopii. W PowerShell:
```powershell
git add core INSTRUKCJA_1.2.1.md
git diff --cached --stat
git commit -m "Improve Creative GUI and wall panel"
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
.\publish.ps1 1.2.1
```
Potwierdź YES. Na serwerze testowym /snncupdate check, sprawdź status, następnie pełny restart. /snnc powinien pokazać 1.2.1.

## Nowe menu
/creative otwiera 45-slotowe GUI:
- góra: konto i saldo,
- osobna karta stanu z czasem i aktywacją,
- środkowy rząd: 5 pakietów z ceną w nazwie, informacją o brakujących środkach,
- dół: pauza, wznów, zakończ (osobne potwierdzenie), zamknij.
Kupowanie, pauzowanie i wznawianie nie wywołują zamknięcia menu, stan odświeża się po akcji oraz co sekundę. Gdy klient zamknie GUI podczas zmiany GameMode, plugin spróbuje otworzyć to samo menu ponownie. Blokada kliknięć/przeciągania, obsługa zakupów w następnym ticku i jeden oczekujący klik na menu chronią przed przypadkową podwójną obsługą. Pakiety i ceny pozostają zgodne z config.yml.

## Fizyczny panel 3×3
1. Zbuduj pełną pionową ścianę 3×3 (np. szary beton). Przed całą ścianą zostaw miejsce; nie musi to być oryginalny obszar w świecie.
2. Podejdź do niej i spójrz dokładnie na ŚRODKOWY blok, nie na krawędź.
3. Wpisz /creativeadmin panel. Wymaga OP. Dozwolone wszystkie cztery poziome kierunki; odległość do 8 bloków.
4. Plugin nałoży 9 ciemnych płytek BlockDisplay, 9 stałych TextDisplay i 9 niewidzialnych Interaction, bez niszczenia bloków. PPM na polu wykonuje jego funkcję bez konieczności otwierania GUI:

| 1 MIN (5 PLN) | 5 MIN (20 PLN) | 10 MIN (35 PLN) |
| --- | --- | --- |
| 30 MIN (90 PLN) | 60 MIN (150 PLN) | KONTO (menu) |
| PAUZA | WZNÓW | ZAKOŃCZ (potwierdzenie) |

Action bar jest widoczny w pobliżu panelu. Nowe panele są zapisywane jako trwałe encje świata; ceny na nowych napisach są aktualizowane po /creativeadmin reload i przy wczytaniu encji. To stary panel cr_panel nadal działa, jeśli legacy-interactions jest włączone, ale jego etykiety są ręczne. Nie uruchamiaj starych command blocków Creative równolegle z pluginem.
Polecenie /creativeadmin removepanel usuwa najbliższą kompletną grupę nowego panelu (tylko encje SNNC), a jeśli brak takiej grupy, usuwa poprzedni kiosk w bliskim otoczeniu. Nie usuwa starych encji z tagiem cr_panel ani fizycznych bloków ściany.
Jeśli panel zachodzi na istniejący panel, tworzenie zostanie odrzucone. Najpierw usuń stary panel świadomie (zachowaj kopię świata). Do utworzenia pojedynczego kiosku z 1 klikanym napisem użyj teraz /creativeadmin kiosk.

## Testy
Gradle 8.14.3, JDK 21, --release 17, rzeczywiste Paper API 1.20.1 z lokalnie pobranymi zależnościami: BUILD SUCCESSFUL.
25 testów Creative, 22 Economy, 23 Updater: 70/70.
Nie uruchamiano żywego serwera Minecraft, więc dokładne pozycje renderowanych napisów, interakcje 3×3 i zachowanie menu przy przełączeniu trybu należy potwierdzić na testowym serwerze. Nie wykonywano publikacji zdalnej.
