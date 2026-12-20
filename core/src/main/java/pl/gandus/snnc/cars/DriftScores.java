package pl.gandus.snnc.cars;

import java.util.*;
import java.util.stream.*;
import java.nio.file.*;
import java.io.IOException;

final class DriftScores {
    record Score(String name,long points,long runs,long ticks,int best){
        int level(){return DriftRun.level(points);}
    }
    private final Map<UUID,Score> scores=new HashMap<>();
    private final Path file;
    boolean dirty;
    DriftScores(Path file)throws IOException{
        this.file=file;
        if(!Files.exists(file))return;
        for(String row:Files.readAllLines(file)){
            String[] a=row.split("\t");
            if(a.length!=6)throw new IOException("Nieprawidłowy zapis driftu");
            UUID id=UUID.fromString(a[0]);
            Score s=new Score(a[1],Long.parseLong(a[2]),Long.parseLong(a[3]),Long.parseLong(a[4]),Integer.parseInt(a[5]));
            if(s.points<0||s.runs<0||s.best<0||s.ticks<s.best||scores.put(id,s)!=null)
                throw new IOException("Uszkodzony wynik driftu");
        }
    }
    Score get(UUID id){return scores.getOrDefault(id,new Score("",0,0,0,0));}
    Score add(UUID id,String name,DriftRun.Result r){
        Score old=get(id);
        Score s=new Score(name,old.points+r.points(),old.runs+1,old.ticks+r.ticks(),Math.max(old.best,r.ticks()));
        scores.put(id,s);dirty=true;return s;
    }
    void save()throws IOException{
        if(!dirty)return;
        Files.createDirectories(file.getParent());
        Path tmp=file.resolveSibling(file.getFileName()+".tmp");
        List<String> rows=new ArrayList<>();
        scores.forEach((id,s)->rows.add(id+"\t"+s.name+"\t"+s.points+"\t"+s.runs+"\t"+s.ticks+"\t"+s.best));
        Files.write(tmp,rows);
        try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
        dirty=false;
    }
    List<Score> top(String key){
        Comparator<Score> by=switch(key){
            case "czas"->Comparator.comparingLong(Score::ticks);
            case "liczba"->Comparator.comparingLong(Score::runs);
            case "rekord"->Comparator.comparingInt(Score::best);
            case "punkty"->Comparator.comparingLong(Score::points);
            default->throw new IllegalArgumentException("Wybierz punkty, czas, liczba lub rekord.");
        };
        return scores.values().stream().sorted(by.reversed().thenComparing(Score::name)).limit(10).toList();
    }
    static String duration(long ticks){
        return String.format(Locale.ROOT,"%d:%02d.%02d",ticks/1200,ticks/20%60,ticks%20*5);
    }
    String board(String key){
        StringBuilder b=new StringBuilder("§6§l◆ DRIFT  §fTOP 10 §6◆\n§7Sortowanie • §e"+key+"\n§8────────────────────────");
        int i=0;
        for(Score s:top(key)){
            ++i;
            String value=switch(key){
                case "czas"->duration(s.ticks);
                case "rekord"->duration(s.best);
                case "liczba"->s.runs+" driftów";
                default->s.points+" XP";
            };
            b.append("\n").append(i==1?"§6":i==2?"§f":i==3?"§c":"§7").append(i).append(". §f").append(s.name)
                .append(" §8• §bLv.").append(s.level()).append(" §8│ §e").append(value);
        }
        if(i==0)b.append("\n§7Czekamy na pierwszy drift");
        return b.toString();
    }
}
