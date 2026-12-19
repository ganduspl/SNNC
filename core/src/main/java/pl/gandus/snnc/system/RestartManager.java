package pl.gandus.snnc.system;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import java.util.List;
import java.util.Locale;

public final class RestartManager {
    private final JavaPlugin plugin;private BukkitTask task;private long deadline;
    public RestartManager(JavaPlugin plugin){this.plugin=plugin;}
    private void msg(CommandSender sender,String s){sender.sendMessage("§b§lSystem §8» §r"+s);}
    public boolean command(CommandSender sender,String[] args){
        if(!sender.hasPermission("snnc.restart.admin")){msg(sender,"§cBrak uprawnień.");return true;}
        if(args.length!=1){msg(sender,"§7/snncrestart <sekundy|cancel|status>");return true;}
        String a=args[0].toLowerCase(Locale.ROOT);
        if(a.equals("cancel")){
            if(task==null){msg(sender,"§7Nie ma zaplanowanego restartu.");return true;}
            stop();
            for(Player p:Bukkit.getOnlinePlayers()){p.resetTitle();p.sendTitle("§aRestart anulowany","",5,40,10);}
            Bukkit.broadcastMessage("§b§lSystem §8» §aRestart anulowany.");return true;
        }
        if(a.equals("status")){msg(sender,task==null?"§7Brak zaplanowanego restartu.":"§7Pozostało: §b"+remaining()+" s");return true;}
        int seconds;
        try{seconds=Integer.parseInt(a);if(seconds<1||seconds>86400)throw new NumberFormatException();}
        catch(NumberFormatException e){msg(sender,"§cPodaj od 1 do 86400 sekund.");return true;}
        if(task!=null){msg(sender,"§cRestart już zaplanowany. Użyj cancel, aby go zmienić.");return true;}
        deadline=System.nanoTime()+seconds*1_000_000_000L;
        String script=Bukkit.getServer().spigot().getSpigotConfig().getString("settings.restart-script","");
        if(script.isBlank()||!new java.io.File(script).isFile())msg(sender,"§eUwaga: nie znaleziono restart-script. Host musi sam uruchomić serwer ponownie.");
        Bukkit.broadcastMessage("§b§lSystem §8» §fRestart serwera za §b"+seconds+" s.");
        task=Bukkit.getScheduler().runTaskTimer(plugin,this::tick,0L,20L);
        return true;
    }
    private long remaining(){return Math.max(0,(deadline-System.nanoTime()+999_999_999L)/1_000_000_000L);}
    private void tick(){
        long left=remaining();
        if(left==0){
            stop();
            for(Player p:Bukkit.getOnlinePlayers())p.sendTitle("§b§lRestart serwera","§7Do zobaczenia za chwilę!",0,40,0);
            Bukkit.broadcastMessage("§b§lSystem §8» §fRestart serwera.");
            // Paper/Spigot's normal restart command uses the host's configured restart script.
            Bukkit.getServer().spigot().restart();
            return;
        }
        String time=left>=60?left/60+" min "+left%60+" s":left+" s";
        for(Player p:Bukkit.getOnlinePlayers())p.sendTitle("§b§lRestart serwera","§fZa §b"+time,0,24,0);
    }
    public List<String> complete(String[] args){if(args.length!=1)return List.of();return List.of("10","30","60","300","cancel","status").stream().filter(x->x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();}
    public void stop(){if(task!=null){task.cancel();task=null;}}
}
