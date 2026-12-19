# SNNC 1.2.0 — Creative Rental

Aktualizacja źródłowa do 1.1.0, bez zmian Updatera i kluczy.

## Instalacja
1. Wypakuj zawartość ZIP bezpośrednio do C:\Users\gandu\Desktop\SNNC. Zrób kopię własnych zmian w Core; zachowaj .git, updater, publish.ps1 i VERSION.
2. W PowerShell:
```powershell
git add core INSTRUKCJA_1.2.0.md
git diff --cached --stat
git commit -m "Add SNNC creative rental"
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
.\publish.ps1 1.2.0
```
Potwierdź YES. Nie publikuj klucza prywatnego.
3. Na testowym Paper: /snncupdate check, sprawdź status, następnie pełny restart. /snnc powinien pokazać Creative włączone oraz wersję 1.2.0.

## WAŻNE przy przenoszeniu istniejącego świata
Przed uruchomieniem 1.2.0 wyłącz cały stary system command blocków Creative (główny rząd, zakup, tryby, licznik, action bar); nie usuwaj objective cr_time, cr_on, cr_spent, cr_sec ani pieniędzy, nie usuwaj panelu. Zrób kopię świata/scoreboard.dat. Dwa systemy na raz naliczą czas/opłatę podwójnie. Plugin nie potrafi automatycznie rozpoznać, które command blocki trzeba wyłączyć. Wyłączenie starego systemu należy zrobić także przed pierwszym restartem z oczekującą aktualizacją na głównym serwerze.
Nowy moduł czyta stare cr_time (ticki), cr_on (1 aktywny, 0 pauza), cr_spent (wydatki), aktualizuje cr_sec (sekundy). Salda pieniadze pozostają bez zmian. Istniejący panel cr_panel + cr_b1..cr_b9 jest obsługiwany przez PPM, a teksty są nadal stare. Ustawienia cen przy migracji odpowiadają creative_v5. Jeśli zmienisz ceny w config.yml, zaktualizuj również etykiety starego fizycznego panelu; GUI zawsze bierze aktualne ceny. Nie trzeba odtwarzać panelu.
Dino: przy dino_praca >0 lub dino_tryb >0 wypożyczalnia nie zmienia trybu i nie odejmuje czasu. Tag cr_admin lub uprawnienie snnc.creative.bypass omija wypożyczalnię (nie odejmuje czasu, nie wymusza trybu). OP nie jest automatycznie wyłączony — dzięki temu możesz testować jako snnc. Przed włączeniem na głównym serwerze nadaj bypass wszystkim administratorom, którzy mają zachować Creative, np. /tag snnc add cr_admin. 
Domyślnie gracz bez aktywnego czasu w Creative jest przenoszony do Survival, Adventure i Spectator bez aktywnej wypożyczalni nie są zmieniane. Zmień creative.enforce-survival: false jeśli plugin ma pilnować tylko wynajętego Creative. Wynajem daje prawdziwe Creative — gracze mogą z niego normalnie korzystać; nie jest to ochrona przed kopiowaniem przedmiotów. Ochrona banknotów powstanie w osobnym module.
## Ceny
1 min 5 PLN, 5 min 20 PLN, 10 min 35 PLN, 30 min 90 PLN, 60 min 150 PLN.
Konfiguracja: plugins/SNNC-Core/config.yml, creative.prices. Po zmianie /creativeadmin reload; nie restartuje serwera. 
## Komendy dla graczy
/creative — menu inventory.
/creative buy 1 (lub 5, 10, 30, 60) — kup czas i aktywuj.
/creative status — pozostały czas i saldo.
/creative pause — Survival i zachowanie czasu.
/creative resume — wznów Creative.
/creative end — anulowanie pozostałego czasu bez zwrotu, z potwierdzeniem w GUI.
Przy panelu starym (81.5 -58.5 306.15, domyślnie świat world, promień 5) lub nowym kiosku action bar pokazuje czas/saldo. Poza nimi są jedynie powiadomienia na czacie o upływającym czasie. Sprzedawane jest maksymalnie 7 dni czasu jednocześnie, stare wyniki powyżej limitu są zachowane.
Czas schodzi w interwałach 20 ticków tylko dla online, aktywnego Creative, poza Dino i bez bypass. Rozłączenie/włączenie w środku sekundy może dać różnicę do ok. 1 s. Przy lagach zegar podąża za tickami serwera jak stary system. Zapis korzysta z mechanizmu scoreboard świata, dlatego normalny restart zachowuje czas; przy awarii procesu przed zapisem świata może zostać utracony ostatni niezapisany stan.
## Administracja
/creativeadmin bypass snnc on — włącz wyjątek na tagu cr_admin.
/creativeadmin bypass snnc off — usuń tag (jeśli gracz ma jeszcze osobne permission bypass, nadal go obowiązuje).
/creativeadmin add snnc 180 — dodaj 3 godziny za darmo, nie zmienia aktywacji.
/creativeadmin panel — stwórz nowy kiosk na pozycji administratora, etykieta obraca się do gracza, PPM otwiera GUI; działa też na innym świecie niż stary panel.
/creativeadmin removepanel — usuń tylko nowe etykiety i strefy kliknięcia w promieniu 3x4x3, nie usuwa starych paneli.
/creativeadmin reload — wczytaj konfigurację i ceny.
## Test na serwerze
Na kopii/testowym serwerze wykonaj:
- /creativeadmin bypass snnc off (jeśli miałeś wyjątek; jeśli masz nadane osobne uprawnienie snnc.creative.bypass, usuń je na czas testu).
- /snncmoney set snnc 1000
- /creative, kliknij 1 MIN (lub /creative buy 1) — Creative i saldo 995.
- /creative pause — Survival, czas nie schodzi. /creative resume — Creative, licznik wraca.
- Rozłącz się, odczekaj, dołącz; sprawdź /creative status.
- Poczekaj na wygaśnięcie i sprawdź powrót do Survival. Przy locie moduł stosuje 10 s slow falling, jeśli gracz nie ma już tego efektu.
- /creativeadmin panel i PPM; sprawdź też zakładki menu oraz zabezpieczenie kliknięć/przeciągania.
- Sprawdź /saldo i /scoreboard players get snnc pieniadze; pozostały czas jest w cr_time.
- Sprawdź na kopii świata migrację starego panelu i Dino.
## Weryfikacja
Gradle 8.14.3, JDK 21, --release 17, rzeczywiste Paper API 1.20.1: kompilacja udana z lokalnie pobranymi bibliotekami (w środowisku testowym ograniczona sieć JVM).
25 testów obliczeń Creative, 22 Economy, 23 Updater: 70 testów. Testy Creative dotyczą zegara, limitów, pauzy, trybu, offline, Dino, formatowania; nie są pełnymi testami zdarzeń GUI/Bukkit na działającym serwerze. Nie opublikowano na GitHubie. Nie uruchamiano rzeczywistego serwera Paper, dlatego najpierw użyj serwera testowego.
