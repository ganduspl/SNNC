package pl.gandus.snnc.bank;
import java.io.IOException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.logging.Logger;

/** Bounded, per-player audit history. Not used to authorize money operations. */
final class BankHistory {
    private final Path folder;
    private final Logger log;
    BankHistory(Path folder, Logger log) { this.folder=folder; this.log=log; }
    List<String> read(UUID id) {
        try {
            Path path=folder.resolve(id+".txt");
            if (!Files.exists(path)) return List.of();
            List<String> lines=Files.readAllLines(path,StandardCharsets.UTF_8);
            return new ArrayList<>(lines.subList(Math.max(0,lines.size()-20),lines.size()));
        } catch(IOException e) { log.warning("ATM: nie można odczytać historii "+id+": "+e.getMessage()); return List.of(); }
    }
    void add(UUID id, String change, int balance) {
        String time=DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.of("Europe/Warsaw")).format(Instant.now());
        try {
            Files.createDirectories(folder);
            List<String> lines=new ArrayList<>(read(id));
            lines.add(time+" | "+change+" PLN | saldo "+balance);
            while(lines.size()>20) lines.remove(0);
            Path dest=folder.resolve(id+".txt"), temp=folder.resolve(id+".tmp");
            Files.write(temp,lines,StandardCharsets.UTF_8);
            try { Files.move(temp,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException e) { Files.move(temp,dest,StandardCopyOption.REPLACE_EXISTING); }
        } catch(IOException e) { log.warning("ATM: zapis historii nie powiódł się "+id+": "+e.getMessage()); }
    }
}
