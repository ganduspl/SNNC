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
import pl.gandus.snnc.admin.*;
import java.nio.file.*;
import java.io.IOException;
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
    private pl.gandus.snnc.music.MusicModule music;
    private pl.gandus.snnc.shops.ShopModule shops;
    private pl.gandus.snnc.cars.CarModule cars;
    private pl.gandus.snnc.cars.FuelStationModule fuel;
    private AdminPanel adminPanel; private PlayerHud hud;
    @Override public void onEnable() {
        saveDefaultConfig();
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
        if(jobs!=null&&rp!=null&&!getConfig().getBoolean("migrations.pay-123",false)){
            try{
                Path cfg=getDataFolder().toPath().resolve("config.yml");
                Path copy=cfg.resolveSibling("config.before-pay-123.yml");
                if(!Files.exists(copy))Files.copy(cfg,copy);
                jobs.applyPay23();
                for(String k:java.util.List.of("art","relic")){
                    getConfig().set("rp.average."+k,null);getConfig().set("rp.jobs."+k,null);
                }
                getConfig().set("rp.average.grow",875);
                getConfig().set("rp.average.lab",1555);
                getConfig().set("rp.average.coke",1375);
                getConfig().set("migrations.pay-123",true);writeConfig();
                jobs.settingsChanged();
            }catch(IOException|RuntimeException ex){reloadConfig();getLogger().log(Level.SEVERE,"Migracja stawek 1.23",ex);}
        }
        try{music=new pl.gandus.snnc.music.MusicModule(this);}catch(RuntimeException ex){getLogger().log(Level.SEVERE,"Muzyka niedostępna.",ex);}
        if(economy!=null)try{cars=new pl.gandus.snnc.cars.CarModule(this,economy);}catch(RuntimeException ex){getLogger().log(Level.SEVERE,"Pojazdy niedostępne.",ex);}
        if(cars!=null)try{fuel=new pl.gandus.snnc.cars.FuelStationModule(this,cars);}catch(RuntimeException ex){getLogger().log(Level.SEVERE,"Stacje paliw niedostępne.",ex);}
        if(economy!=null)try{shops=new pl.gandus.snnc.shops.ShopModule(this,economy,music);}catch(RuntimeException ex){getLogger().log(Level.SEVERE,"Sklepy niedostępne.",ex);}
        adminPanel=new AdminPanel(this);
        if(economy!=null)hud=new PlayerHud(this);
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
        if(cmd.getName().equals("paliwo"))return fuel!=null&&fuel.status(sender);
        if(cmd.getName().equals("fueladmin"))return fuel!=null&&fuel.command(sender,args);
        if(Set.of("garaz","auto","caradmin").contains(cmd.getName()))return cars!=null&&cars.command(sender,cmd.getName(),args);
        if(Set.of("discshop","particles","stopdisc","shopadmin").contains(cmd.getName()))return shops!=null&&shops.command(sender,cmd.getName(),args);
        if(Set.of("music","musicadmin").contains(cmd.getName()))return music!=null&&music.command(sender,cmd.getName(),args);
        if(cmd.getName().equals("snncadmin"))return adminPanel.command(sender,args);
        if(cmd.getName().equals("hud"))return hud!=null&&sender instanceof Player p&&hud.command(p,args);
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
                + " §8| §7Kasyno: " + (casino != null && getConfig().getBoolean("modules.casino",true) ? "§awłączone" : "§cwyłączone")
                + " §8| §7Prace: " + (jobs != null && getConfig().getBoolean("modules.jobs",true) ? "§awłączone" : "§cwyłączone")
                + " §8| §7Podziemie: " + (rp!=null&&getConfig().getBoolean("modules.rp",true)?"§awłączone":"§cwyłączone")
                + " §8| §7Bank: " + (bank != null && getConfig().getBoolean("modules.bank",true) ? "§awłączony" : "§cwyłączony")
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
        if(cmd.getName().equals("fueladmin"))return fuel==null?List.of():fuel.complete(args);
        if(Set.of("garaz","auto","caradmin").contains(cmd.getName()))return cars==null?List.of():cars.complete(sender,cmd.getName(),args);
        if(Set.of("discshop","particles","stopdisc","shopadmin").contains(cmd.getName()))return shops==null?List.of():shops.complete(sender,cmd.getName(),args);
        if(Set.of("music","musicadmin").contains(cmd.getName()))return music==null?List.of():music.complete(sender,cmd.getName(),args);
        if(cmd.getName().equals("snncadmin"))return adminPanel.complete(sender,args);
        if(cmd.getName().equals("hud"))return List.of("on","off","toggle");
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
    @Override public void onDisable() { if(fuel!=null)fuel.disable(); if(cars!=null)cars.disable(); if(shops!=null)shops.disable(); if(music!=null)music.disable(); if(hud!=null)hud.disable(); if(rp!=null)rp.disable(); if(jobs!=null)jobs.disable(); if(restart!=null)restart.stop(); if(casino!=null)casino.disable(); if (bank != null) bank.disable(); if (creative != null) creative.disable(); if(worldedit!=null)worldedit.disable(); }
    public boolean nearCarDealer(Player p){return shops!=null&&shops.nearCarDealer(p);}
    public void openCarShop(Player p){if(cars==null)throw new IllegalArgumentException("Salon niedostępny.");cars.openSalon(p);}
    public void openVehicleAdmin(Player p){if(cars==null)throw new IllegalArgumentException("Pojazdy niedostępne.");cars.openAdmin(p);}
    public boolean creativeEnabled(){return creative!=null&&creative.running();}
    public boolean worldEditEnabled(){return worldedit!=null&&worldedit.running();}
    public String activity(Player p){
        String r=rp==null?null:rp.activity(p);if(r!=null)return r;
        String j=jobs==null?null:jobs.activity(p);return j!=null?j:"Wolny";
    }
    public boolean fuelArrest(Player p,int seconds){return rp!=null&&rp.arrestFuel(p,seconds);}
    public long jailSeconds(Player p){return rp==null?0:rp.jailSeconds(p);}
    private void writeConfig(){
        Path target=getDataFolder().toPath().resolve("config.yml"),tmp=target.resolveSibling("config.yml.admin.tmp");
        try{Files.createDirectories(target.getParent());getConfig().save(tmp.toFile());try{Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,target,StandardCopyOption.REPLACE_EXISTING);}}
        catch(IOException e){throw new IllegalStateException("Nie zapisano ustawień.",e);}
    }
    private void applySetting(String key){
        if(key.equals("modules.bank")&&bank!=null&&!getConfig().getBoolean(key,true))bank.disable();
        if(key.startsWith("creative.")&&creative!=null)creative.settingsChanged();
        if(key.startsWith("worldedit-rental.")&&worldedit!=null)worldedit.settingsChanged();
        if((key.equals("modules.casino")||key.startsWith("casino."))&&casino!=null)casino.settingsChanged();
        if((key.equals("modules.jobs")||key.startsWith("jobs.enabled."))&&jobs!=null)jobs.settingsChanged();
        if((key.equals("modules.rp")||key.startsWith("rp."))&&rp!=null)rp.settingsChanged();
        if(key.startsWith("hud.")&&hud!=null)hud.refresh();
    }
    private void change(String key,Object value){
        Object previous=getConfig().get(key);getConfig().set(key,value);
        try{writeConfig();}catch(RuntimeException ex){getConfig().set(key,previous);throw ex;}
        try{applySetting(key);}catch(RuntimeException ex){
            getLogger().log(Level.WARNING,"Błąd zastosowania ustawienia "+key,ex);
            getConfig().set(key,previous);
            try{writeConfig();applySetting(key);}catch(RuntimeException restore){ex.addSuppressed(restore);getLogger().log(Level.SEVERE,"Nie przywrócono ustawienia "+key,restore);}
            throw new IllegalStateException("Nie zastosowano ustawienia. Sprawdź log.",ex);
        }
    }
    /** Update a complete particle order as a single atomic configuration write. */
    public void setParticleOrder(List<String> keys){
        if(keys.size()!=12||new HashSet<>(keys).size()!=keys.size()||keys.stream().anyMatch(k->!k.matches("[a-z_]+")))throw new IllegalArgumentException("Nieprawidłowa kolejność.");
        Map<String,Object> before=new LinkedHashMap<>();
        for(int i=0;i<keys.size();i++){String k="shops.particles."+keys.get(i)+".order";before.put(k,getConfig().get(k));getConfig().set(k,i+1);}
        try{writeConfig();}catch(RuntimeException ex){before.forEach((k,v)->getConfig().set(k,v));throw ex;}
    }
    public Option booleanOption(String key,String label,boolean def){return new Option(key,label,0,1,()->getConfig().getBoolean(key,def)?1:0,v->change(key,v==1));}
    public Option numberOption(String key,String label,int def,int min,int max){return new Option(key,label,min,max,()->Math.max(min,Math.min(max,getConfig().getInt(key,def))),v->change(key,v));}
    public List<Option> adminOptions(int category){
        List<Option> list=new ArrayList<>();
        switch(category){
            case 0->{
                list.add(booleanOption("modules.bank","Bankomaty",true));list.add(booleanOption("modules.casino","Kasyno",true));
                list.add(booleanOption("modules.jobs","Prace legalne",true));list.add(booleanOption("modules.rp","Czarny rynek",true));list.add(booleanOption("modules.music","Muzyka NBS",true));list.add(booleanOption("modules.shops","Sklepy NPC",true));list.add(booleanOption("modules.cars","Pojazdy",true));list.add(numberOption("shops.disc-price","Cena płyty NBS (PLN)",2000,2000,1000000));
                list.add(booleanOption("creative.enabled","Wypożyczalnia Creative",true));list.add(booleanOption("worldedit-rental.enabled","Wypożyczalnia WorldEdit",true));
            }
            case 1->{if(jobs!=null)list.addAll(jobs.adminOptions());}
            case 2,3->{if(rp!=null)list.addAll(rp.adminOptions(category==2));}
            case 4->{
                String[] games={"roulette","slots","dice","blackjack","mines","crash"},labels={"Ruletka","Automaty","Kości","Blackjack","Mines","Crash"};
                for(int i=0;i<games.length;i++){
                    String path="casino.games."+games[i]+".";
                    list.add(booleanOption(path+"enabled",labels[i],true));
                    list.add(numberOption(path+"cooldown",labels[i]+" — przerwa (s)",5,0,300));
                }
                list.add(numberOption("casino.roulette-betting-seconds","Ruletka — przyjmowanie zakładów (s)",6,1,120));
            }
            case 5->{
                int[] minutes={1,5,10,30,60},prices={5,20,35,90,150};
                for(int i=0;i<minutes.length;i++){
                    list.add(numberOption("creative.prices."+minutes[i],"Creative "+minutes[i]+" min (PLN)",prices[i],1,1000000));
                    list.add(numberOption("worldedit-rental.prices."+minutes[i],"WorldEdit "+minutes[i]+" min (PLN)",prices[i],1,1000000));
                }
                list.add(booleanOption("creative.enforce-survival","Wymuszaj Survival poza wynajmem",true));
            }
            case 6->{list.add(booleanOption("hud.sidebar","Scoreboard gracza",true));list.add(booleanOption("hud.tab","Nagłówek i stopka TAB",true));}
            case 7->{if(shops!=null)list.addAll(shops.particleOptions());}
            case 8->{if(cars!=null)list.addAll(cars.adminOptions());}
            case 9->{if(shops!=null)list.addAll(shops.npcOptions());}
            case 10->{if(fuel!=null)list.addAll(fuel.adminOptions());}
            default->{}
        }return list;
    }
    private List<String> visiblePlayers(CommandSender sender) {
        return Bukkit.getOnlinePlayers().stream()
            .filter(p -> !(sender instanceof Player viewer) || viewer.canSee(p))
            .map(Player::getName).sorted().toList();
    }
}
