package pl.gandus.snnc.core;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import pl.gandus.snnc.economy.Economy;
import pl.gandus.snnc.creative.CreativeRental;
import pl.gandus.snnc.creative.WorldEditRental;
import pl.gandus.snnc.economy.MoneyMath;
import pl.gandus.snnc.text.TextEditor;
import pl.gandus.snnc.bank.BankModule;
import pl.gandus.snnc.casino.CasinoModule;
import pl.gandus.snnc.system.RestartManager;
import pl.gandus.snnc.jobs.JobModule;
import pl.gandus.snnc.rp.RpModule;
import java.text.NumberFormat;
import java.util.*;
import java.util.logging.Level;

public final class CorePlugin extends JavaPlugin implements Listener {
    private static final String ADMIN = "snnc.economy.admin";
    private Economy economy;
    private CreativeRental creative;
    private WorldEditRental worldedit;
    private TextEditor textEditor;
    private BankModule bank;
    private CasinoModule casino;
    private RestartManager restart;
    private JobModule jobs;
    private RpModule rp;
    @Override public void onEnable() {
        textEditor = new TextEditor(this);
        restart = new RestartManager(this);
        try {
            economy = new Economy();
            for (Player p : Bukkit.getOnlinePlayers()) economy.initialize(p);
            Bukkit.getPluginManager().registerEvents(this, this);
            getLogger().info("Economy: scoreboard pieniadze gotowy; istniejące salda zachowane.");
        } catch (RuntimeException e) {
            economy = null;
            getLogger().log(Level.SEVERE, "Economy niedostępne — pozostawiono istniejące dane.", e);
        }
        if (economy != null) {
            try { casino = new CasinoModule(this); }
            catch (RuntimeException e) { getLogger().log(Level.SEVERE, "Kasyno niedostępne.", e); }
            try { bank = new BankModule(this,economy); }
            catch (RuntimeException e) { getLogger().log(Level.SEVERE, "Bank niedostępny.", e); }
            try { saveDefaultConfig(); creative = new CreativeRental(this, economy); }
            catch (RuntimeException e) { getLogger().log(Level.SEVERE, "Creative Rental niedostępne.", e); }
            try { worldedit = new WorldEditRental(this,economy); }
            catch (RuntimeException e) { getLogger().log(Level.SEVERE, "WorldEdit Rental niedostępne.", e); }
            try { jobs = new JobModule(this,economy); }
            catch (RuntimeException e) { getLogger().log(Level.SEVERE, "Prace niedostępne.", e); }
            try { rp=new RpModule(this,economy); }
            catch(RuntimeException e){getLogger().log(Level.SEVERE,"Podziemie niedostępne.",e);}
        }
        getLogger().info("SNNC-Core " + getDescription().getVersion() + " gotowy.");
    }
    @EventHandler public void onJoin(PlayerJoinEvent event) {
        if (economy == null) return;
        try { economy.initialize(event.getPlayer()); }
        catch (RuntimeException e) { getLogger().log(Level.WARNING, "Nie zainicjalizowano salda.", e); }
    }
    private static String pln(int value) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("pl-PL")).format(value) + " PLN";
    }
    private static void message(CommandSender sender, String text) { message(sender,"Bank",text); }
    private static void message(CommandSender sender,String module,String text) { sender.sendMessage("§b§l"+module+" §8» §r"+text); }
    private static Player online(String name) {
        Player player = Bukkit.getPlayerExact(name);
        if (player == null) throw new IllegalArgumentException("Gracz musi być aktualnie na serwerze.");
        return player;
    }
    private static Player player(CommandSender sender) {
        if (!(sender instanceof Player p)) throw new IllegalArgumentException("Ta komenda wymaga gracza.");
        return p;
    }
    private static void admin(CommandSender sender) {
        if (!sender.hasPermission(ADMIN)) throw new IllegalArgumentException("Nie masz uprawnień.");
    }
    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (cmd.getName().equals("snnctext")) return textEditor.command(sender,args);
        if(cmd.getName().equals("snncrestart")) return restart.command(sender,args);
        if(Set.of("czarnyrynek","rpadmin").contains(cmd.getName())){
            if(rp==null){message(sender,"Podziemie","§cModuł niedostępny.");return true;}
            return rp.command(sender,cmd.getName(),args);
        }
        if(Set.of("praca","jobadmin").contains(cmd.getName())) {
            if(jobs==null){message(sender,"Praca","§cPrace niedostępne.");return true;}
            return jobs.command(sender,cmd.getName(),args);
        }
        if(Set.of("casino","casinoadmin").contains(cmd.getName())) {
            if(casino==null){message(sender,"Kasyno","§cKasyno niedostępne.");return true;}
            return casino.command(sender,cmd.getName(),args);
        }
        if(Set.of("atm","atmadmin").contains(cmd.getName())) {
            if(bank == null) { message(sender,"§cBank niedostępny."); return true; }
            return bank.command(sender,cmd.getName(),args);
        }
        if (cmd.getName().equals("snnc")) {
            message(sender, "System", "§aCore działa. §7Wersja: §f" + getDescription().getVersion()
                + " §8| §7Economy: " + (economy != null ? "§awłączone" : "§cwyłączone")
                + " §8| §7Kasyno: " + (casino != null ? "§awłączone" : "§cwyłączone")
                + " §8| §7Prace: " + (jobs != null ? "§awłączone" : "§cwyłączone")
                + " §8| §7Podziemie: " + (rp!=null?"§awłączone":"§cwyłączone")
                + " §8| §7Bank: " + (bank != null ? "§awłączony" : "§cwyłączony")
                + " §8| §7Creative: " + (creative != null && creative.running() ? "§awłączone" : "§cwyłączone")
                + " §8| §7WorldEdit: " + (worldedit!=null&&worldedit.running()?"§awłączone":"§cwyłączone"));
            return true;
        }
        if (Set.of("werent", "werentadmin").contains(cmd.getName())) {
            if (worldedit == null) { message(sender,"WorldEdit","§cWypożyczalnia niedostępna.");return true; }
            return worldedit.command(sender,cmd.getName(),args);
        }
        if (Set.of("creative", "creativeadmin").contains(cmd.getName())) {
            if (creative == null) { message(sender, "Creative", "§cCreative niedostępne. Sprawdź log serwera."); return true; }
            return creative.command(sender, cmd.getName(), args);
        }
        if (economy == null) { message(sender, "§cEkonomia niedostępna. Sprawdź log serwera."); return true; }
        try {
            switch (cmd.getName()) {
                case "saldo" -> {
                    Player target;
                    if (args.length == 0) target = player(sender);
                    else if (args.length == 1) { admin(sender); target = online(args[0]); }
                    else return false;
                    int balance = economy.balance(target);
                    message(sender, "§7Saldo §f" + target.getName() + "§7: §a" + pln(balance));
                }
                case "przelew" -> {
                    if (args.length != 2) return false;
                    Player from = player(sender), to = online(args[0]);
                    int amount = MoneyMath.parse(args[1], false);
                    MoneyMath.Transfer result = economy.transfer(from, to, amount);
                    getLogger().info("Przelew: " + from.getName() + " -> " + to.getName() + ": " + amount + " PLN");
                    message(from, "§aWysłano §f" + pln(amount) + " §ado §f" + to.getName() + "§a. Saldo: §f" + pln(result.sender()));
                    message(to, "§aOtrzymano §f" + pln(amount) + " §aod §f" + from.getName() + "§a. Saldo: §f" + pln(result.receiver()));
                }
                case "snncmoney" -> {
                    admin(sender);
                    if (args.length != 3 || !Set.of("set", "add", "remove").contains(args[0].toLowerCase(Locale.ROOT))) return false;
                    String action = args[0].toLowerCase(Locale.ROOT);
                    Player target = online(args[1]);
                    int amount = MoneyMath.parse(args[2], action.equals("set"));
                    int before = economy.balance(target);
                    int after = switch (action) {
                        case "set" -> economy.set(target, amount);
                        case "add" -> economy.add(target, amount);
                        default -> economy.remove(target, amount);
                    };
                    getLogger().info("Admin " + sender.getName() + ": " + target.getName() + " " + before + " -> " + after + " PLN (" + action + ")");
                    message(sender, "§aSaldo §f" + target.getName() + "§a: §f" + pln(after));
                    if (!sender.equals(target)) message(target, "§7Administracja zmieniła Twoje saldo. §a" + pln(after));
                }
                default -> { return false; }
            }
        } catch (IllegalArgumentException e) { message(sender, "§c" + e.getMessage()); }
          catch (RuntimeException e) {
            getLogger().log(Level.WARNING, "Błąd ekonomii", e);
            message(sender, "§cOperacja nie powiodła się. Sprawdź log serwera.");
        }
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (cmd.getName().equals("snnctext")) return textEditor.complete(sender,args);
        if(cmd.getName().equals("snncrestart")) return sender.hasPermission("snnc.restart.admin")?restart.complete(args):List.of();
        if(Set.of("czarnyrynek","rpadmin").contains(cmd.getName()))return rp==null?List.of():rp.complete(sender,cmd.getName(),args);
        if(Set.of("praca","jobadmin").contains(cmd.getName()))return jobs==null?List.of():jobs.complete(sender,cmd.getName(),args);
        if(Set.of("casino","casinoadmin").contains(cmd.getName()))return casino==null?List.of():casino.complete(sender,cmd.getName(),args);
        if(Set.of("atm","atmadmin").contains(cmd.getName())) return bank == null ? List.of() : bank.complete(sender,cmd.getName(),args);
        if(Set.of("werent","werentadmin").contains(cmd.getName()))return worldedit==null?List.of():worldedit.complete(sender,cmd.getName(),args);
        if (Set.of("creative","creativeadmin").contains(cmd.getName()))
            return creative == null ? List.of() : creative.complete(sender,cmd.getName(),args);
        List<String> options = List.of();
        String name = cmd.getName();
        if (name.equals("snncmoney") && sender.hasPermission(ADMIN)) {
            if (args.length == 1) options = List.of("add", "remove", "set");
            else if (args.length == 2) options = visiblePlayers(sender);
        } else if (args.length == 1 && (name.equals("przelew") || (name.equals("saldo") && sender.hasPermission(ADMIN)))) {
            options = visiblePlayers(sender);
        }
        if (args.length == 0) return List.of();
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(x -> x.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
    @Override public void onDisable() { if(rp!=null)rp.disable(); if(jobs!=null)jobs.disable(); if(restart!=null)restart.stop(); if(casino!=null)casino.disable(); if (bank != null) bank.disable(); if (creative != null) creative.disable(); if(worldedit!=null)worldedit.disable(); }
    private List<String> visiblePlayers(CommandSender sender) {
        return Bukkit.getOnlinePlayers().stream()
            .filter(p -> !(sender instanceof Player viewer) || viewer.canSee(p))
            .map(Player::getName).sorted().toList();
    }
}
