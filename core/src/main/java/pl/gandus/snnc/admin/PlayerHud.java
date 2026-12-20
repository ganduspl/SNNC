package pl.gandus.snnc.admin;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;
import pl.gandus.snnc.core.CorePlugin;
import pl.gandus.snnc.creative.RentalMath;
import java.text.NumberFormat;
import java.util.*;

public final class PlayerHud implements Listener {
    private final CorePlugin core;
    private final ScoreboardManager manager=Objects.requireNonNull(Bukkit.getScoreboardManager());
    private final Map<UUID,View> views=new HashMap<>();
    private final Map<UUID,Tab> tabs=new HashMap<>();
    private final NamespacedKey hidden;
    private final BukkitTask ticker;
    private record View(Scoreboard before,Scoreboard own,List<Team> lines){}
    private static final class Tab {
        final String beforeHeader,beforeFooter;
        String header,footer;
        Tab(Player p){beforeHeader=p.getPlayerListHeader();beforeFooter=p.getPlayerListFooter();}
    }
    public PlayerHud(CorePlugin core){
        this.core=core;hidden=new NamespacedKey(core,"hud_hidden");
        Bukkit.getPluginManager().registerEvents(this,core);
        ticker=Bukkit.getScheduler().runTaskTimer(core,this::refresh,20,20);
    }
    private int score(Player p,String key){Objective o=manager.getMainScoreboard().getObjective(key);return o==null?0:o.getScore(p.getName()).getScore();}
    private String money(int amount){return NumberFormat.getIntegerInstance(Locale.forLanguageTag("pl-PL")).format(amount)+" PLN";}
    private boolean hidden(Player p){return p.getPersistentDataContainer().has(hidden,PersistentDataType.BYTE);}
    private static String shortText(String s,int max){return s.length()>max?s.substring(0,max-1)+"…":s;}
    private String rental(Player p,String prefix,boolean enabled){
        int ticks=score(p,prefix+"_time");return ticks<=0?"§7—":(enabled&&score(p,prefix+"_on")==1?"§b":"§e")+RentalMath.format(ticks);
    }
    private View create(Player p){
        Scoreboard sb=manager.getNewScoreboard();
        Objective o=sb.registerNewObjective("snnc_hud","dummy","§b§lSNNC §8• §fCITY");
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        List<Team> lines=new ArrayList<>();
        for(int i=0;i<8;i++){
            String entry=ChatColor.values()[i].toString()+ChatColor.RESET;
            Team t=sb.registerNewTeam("snnc_line_"+i);t.addEntry(entry);o.getScore(entry).setScore(8-i);lines.add(t);
        }
        View v=new View(p.getScoreboard(),sb,lines);p.setScoreboard(sb);return v;
    }
    private void updateSidebar(Player p,String activity){
        UUID id=p.getUniqueId();View v=views.get(id);
        if(v==null){v=create(p);views.put(id,v);}
        // Never fight another scoreboard plugin that takes ownership later.
        if(p.getScoreboard()!=v.own)return;
        long jail=core.jailSeconds(p);
        String[] line={"§7Saldo: §a"+money(score(p,"pieniadze")),
            "§7Praca: §f"+shortText(activity,24),
            "§7Prace legalne: §a"+money(score(p,"job_all")),
            "§7Kasyno: "+(score(p,"cas_profit")>=0?"§a":"§c")+money(score(p,"cas_profit")),
            "§7Creative: "+rental(p,"cr",core.creativeEnabled()),
            "§7WorldEdit: "+rental(p,"we",core.worldEditEnabled()),
            jail>0?"§cAreszt: §f"+jail+" s":"§7Ping: §f"+Math.max(0,p.getPing())+" ms",
            "§7Online: §b"+visible(p)+"/"+Bukkit.getMaxPlayers()};
        for(int i=0;i<line.length;i++)if(!line[i].equals(v.lines.get(i).getPrefix()))v.lines.get(i).setPrefix(line[i]);
    }
    private int visible(Player p){return (int)Bukkit.getOnlinePlayers().stream().filter(p::canSee).count();}
    private void updateTab(Player p,String activity){
        Tab t=tabs.computeIfAbsent(p.getUniqueId(),id->new Tab(p));
        String h="\n§b§lSNNC CITY\n§7Gracze online: §f"+visible(p)+"§7/§f"+Bukkit.getMaxPlayers()+"   §8|   §7Ping: §f"+Math.max(0,p.getPing())+" ms\n";
        String f="\n§7Twoje saldo: §a"+money(score(p,"pieniadze"))+"   §8|   §7Praca: §f"+activity+"\n§7Creative: "+rental(p,"cr",core.creativeEnabled())+"  §8|  §7WorldEdit: "+rental(p,"we",core.worldEditEnabled())+"\n§7Tryb: §f"+p.getGameMode().name()+"  §8|  §7Czas gry: §f"+(p.getStatistic(Statistic.PLAY_ONE_MINUTE)/72000)+" h "+(p.getStatistic(Statistic.PLAY_ONE_MINUTE)/1200%60)+" min\n";
        if(!Objects.equals(t.header,h)||!Objects.equals(t.footer,f)){p.setPlayerListHeaderFooter(h,f);t.header=h;t.footer=f;}
    }
    private void removeSidebar(Player p){View v=views.remove(p.getUniqueId());if(v!=null&&p.getScoreboard()==v.own)p.setScoreboard(v.before);}
    private void removeTab(Player p){Tab t=tabs.remove(p.getUniqueId());if(t!=null&&Objects.equals(p.getPlayerListHeader(),t.header)&&Objects.equals(p.getPlayerListFooter(),t.footer))p.setPlayerListHeaderFooter(t.beforeHeader==null?"":t.beforeHeader,t.beforeFooter==null?"":t.beforeFooter);}
    public void refresh(){
        for(Player p:Bukkit.getOnlinePlayers()){
            String activity=core.activity(p);
            if(!hidden(p)&&core.getConfig().getBoolean("hud.sidebar",true))updateSidebar(p,activity);else removeSidebar(p);
            if(!hidden(p)&&core.getConfig().getBoolean("hud.tab",true))updateTab(p,activity);else removeTab(p);
        }
    }
    public boolean command(Player p,String[] a){
        if(a.length!=1||!Set.of("on","off","toggle").contains(a[0]))return false;
        boolean off=a[0].equals("off")||a[0].equals("toggle")&&!hidden(p);
        if(off)p.getPersistentDataContainer().set(hidden,PersistentDataType.BYTE,(byte)1);else {p.getPersistentDataContainer().remove(hidden);removeSidebar(p);removeTab(p);}
        refresh();p.sendMessage("§bHUD §8» "+(off?"§7Wyłączony.":"§aWłączony (jeżeli administrator zezwala)."));return true;
    }
    @EventHandler public void quit(PlayerQuitEvent e){removeSidebar(e.getPlayer());removeTab(e.getPlayer());}
    public void disable(){ticker.cancel();for(Player p:Bukkit.getOnlinePlayers()){removeSidebar(p);removeTab(p);}}
}
