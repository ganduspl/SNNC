package pl.gandus.snnc.casino;
import org.bukkit.Bukkit;
import org.bukkit.scoreboard.*;
import java.util.*;
import pl.gandus.snnc.economy.MoneyMath;
import static pl.gandus.snnc.casino.CasinoMath.Game;

final class CasinoWallet {
    private final Scoreboard board;
    private final Objective cash,escrow,due,total;
    private final EnumMap<Game,Objective> ranks=new EnumMap<>(Game.class);
    private final Set<String> rankedNames=new HashSet<>();
    record Entry(String name,int profit){}
    CasinoWallet(){
        board=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard();
        cash=Objects.requireNonNull(board.getObjective("pieniadze"));
        escrow=objective("cas_escrow");due=objective("cas_due");total=objective("cas_profit");
        for(Game g:Game.values())ranks.put(g,objective(g.objective));
        for(String name:new ArrayList<>(board.getEntries())){
            if(total.getScore(name).isScoreSet())rankedNames.add(name);
            Score reserved=escrow.getScore(name);
            int stake=reserved.isScoreSet()?reserved.getScore():0;
            if(stake>0)settle(name,stake,stake,null);
        }
    }
    private Objective objective(String name){
        Objective o=board.getObjective(name);
        if(o==null)o=board.registerNewObjective(name,"dummy",name);
        if(!"dummy".equals(o.getCriteria())||!o.isModifiable())throw new IllegalStateException("Zły objective "+name);
        return o;
    }
    int balance(String name){return cash.getScore(name).getScore();}
    int pending(String name){return escrow.getScore(name).getScore();}
    int claim(String name){
        int owed=due.getScore(name).getScore();if(owed<=0)return 0;
        int now=MoneyMath.balance(balance(name));int credit=Math.min(owed,Integer.MAX_VALUE-now);
        cash.getScore(name).setScore(now+credit);due.getScore(name).setScore(owed-credit);return credit;
    }
    void reserve(String name,int stake){
        if(pending(name)!=0)throw new IllegalArgumentException("Masz już aktywną grę.");
        claim(name);
        if(due.getScore(name).getScore()>0)throw new IllegalArgumentException("Odbierz zaległą wypłatę po zwolnieniu miejsca na koncie.");
        int after=MoneyMath.withdraw(balance(name),stake);
        if(after>Integer.MAX_VALUE-stake*36)throw new IllegalArgumentException("Saldo jest zbyt blisko limitu na maksymalną wygraną.");
        cash.getScore(name).setScore(after);
        try{escrow.getScore(name).setScore(stake);}catch(RuntimeException e){cash.getScore(name).setScore(after+stake);throw e;}
    }
    void settle(String name,int stake,int payout,Game game){
        if(stake<=0||payout<0||pending(name)!=stake)throw new IllegalStateException("Nieprawidłowa rezerwacja "+name);
        int now=MoneyMath.balance(balance(name)),credit=Math.min(payout,Integer.MAX_VALUE-now);
        int owed=MoneyMath.balance(due.getScore(name).getScore());
        if((long)owed+payout-credit>Integer.MAX_VALUE)throw new IllegalStateException("Przekroczono limit odroczonych wypłat.");
        // The entire ledger lives in the same main scoreboard; all operations run on the server thread.
        cash.getScore(name).setScore(now+credit);
        if(payout>credit)due.getScore(name).setScore(owed+payout-credit);
        if(game!=null){
            Score a=total.getScore(name),b=ranks.get(game).getScore(name);
            a.setScore(CasinoMath.rankAdd(a.getScore(),payout-stake));
            b.setScore(CasinoMath.rankAdd(b.getScore(),payout-stake));rankedNames.add(name);
        }
        escrow.getScore(name).setScore(0);
    }
    List<Entry> top(Game game){
        Objective obj=game==null?total:ranks.get(game);
        List<Entry> entries=new ArrayList<>();
        for(String name:rankedNames){
            Score s=obj.getScore(name);
            if(s.isScoreSet()&&s.getScore()>0)entries.add(new Entry(name,s.getScore()));
        }
        return entries.stream().sorted(Comparator.comparingInt(Entry::profit).reversed().thenComparing(Entry::name)).limit(5).toList();
    }
}
