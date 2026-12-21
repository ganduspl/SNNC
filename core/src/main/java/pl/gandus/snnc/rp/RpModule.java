package pl.gandus.snnc.rp;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.boss.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import pl.gandus.snnc.economy.Economy;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Level;
import static pl.gandus.snnc.rp.RpRules.*;

public final class RpModule implements Listener {
    public static final String TAG="snnc_rp_active";
    private static final String USE="snnc.rp.use", ADMIN="snnc.rp.admin";
    private static final int CAP=20000, STOCK_LIMIT=48;
    private static final LegacyComponentSerializer COLORS=LegacyComponentSerializer.legacySection();
    private final JavaPlugin plugin;private final Economy economy;private final File file;
    private final NamespacedKey tokenKey,kitKey,previousKey,jailKey,blueberryKey;
    private final Map<UUID,Token> tokens=new HashMap<>();
    private final Map<UUID,UUID> ground=new HashMap<>();
    private final Map<UUID,Factory> factories=new HashMap<>();
    private final Map<UUID,Long> blockedHold=new HashMap<>(), lastMachineClick=new HashMap<>(), lastDealerClick=new HashMap<>();
    private final Map<UUID,Hold> holds=new HashMap<>();
    private long holdClock;private final BukkitTask holdTicker;
    private static final class Hold {
        final UUID token;final Kind kind;final int slot;final long start;
        long last;
        Hold(UUID token,Kind kind,int slot,long now){this.token=token;this.kind=kind;this.slot=slot;start=last=now;}
    }
    private final Set<UUID> internalTeleport=new HashSet<>();
    private final Random rng=new Random();
    private final BukkitTask ticker;
    private Anchor zone,dealer,jail,exit;private int radius=32;
    private final Map<String,Anchor> extra=new LinkedHashMap<>();
    private final Map<Anchor,List<Entity>> rendered=new HashMap<>();
    private boolean nearDealer(Location l){return dealer!=null&&dealer.near(l,20)||extra.values().stream().anyMatch(a->a.near(l,20));}
    private record Token(UUID owner,Kind kind,int remaining){}
    private record Anchor(UUID world,double x,double y,double z){
        static Anchor of(Location l){return new Anchor(l.getWorld().getUID(),l.getX(),l.getY(),l.getZ());}
        Location location(){World w=Bukkit.getWorld(world);return w==null?null:new Location(w,x,y,z);}
        boolean near(Location l,double distance){Location a=location();return a!=null&&a.getWorld().equals(l.getWorld())&&a.distanceSquared(l)<=distance*distance;}
    }
    private static final class Station {
        final Kind kind;final Anchor anchor;final List<Entity> parts=new ArrayList<>();Interaction hit;TextDisplay status;ItemDisplay plant;BlockDisplay core,soil;
        long version,protectedUntil=System.currentTimeMillis()+60000;int hp=2;long lastAttack=Long.MIN_VALUE,lastDamage;int strikes;long readyAt; int runSeconds; boolean running;int prep;
        Station(Kind k,Location l){kind=k;anchor=Anchor.of(l);}
        void clear(){parts.forEach(Entity::remove);parts.clear();hit=null;status=null;plant=null;core=null;soil=null;}
    }
    private static final class Factory {
        final Job job;final List<Station> stations=new ArrayList<>();
        final Map<Kind,Integer> stock=new EnumMap<>(Kind.class);
        final Map<UUID,Kind> kits=new HashMap<>();final BossBar bar;
        
        int count(Kind kind){return (int)stations.stream().filter(s->s.kind==kind).count()+(int)kits.values().stream().filter(k->k==kind).count();}
        int stock(Kind kind){return stock.getOrDefault(kind,0);}
        void take(Kind... kinds){for(Kind k:kinds)if(stock(k)<1)throw new IllegalArgumentException("Brak: "+name(k)+". Kup w /ep.");for(Kind k:kinds)stock.put(k,stock(k)-1);}
        Factory(Job job){this.job=job;bar=Bukkit.createBossBar("Czarny rynek",BarColor.PURPLE,BarStyle.SEGMENTED_10);}
    }
    public RpModule(JavaPlugin plugin,Economy economy){
        this.plugin=plugin;this.economy=economy;file=new File(plugin.getDataFolder(),"underworld.yml");
        tokenKey=new NamespacedKey(plugin,"rp_token");kitKey=new NamespacedKey(plugin,"rp_kit");previousKey=new NamespacedKey(plugin,"rp_mode");jailKey=new NamespacedKey(plugin,"rp_jail_until");blueberryKey=new NamespacedKey(plugin,"rp_blueberry_deadline");
        load();Bukkit.getPluginManager().registerEvents(this,plugin);
        for(Player p:Bukkit.getOnlinePlayers())recover(p);
        ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::pulse,10,10);
        holdTicker=Bukkit.getScheduler().runTaskTimer(plugin,this::holdPulse,2,2);
    }
    private void tell(CommandSender p,String text){p.sendMessage("§5§lCzarny rynek §8» §r"+text);}
    private static Player player(CommandSender s){if(s instanceof Player p)return p;throw new IllegalArgumentException("Ta komenda wymaga gracza.");}
    private static boolean loaded(Location l){return l!=null&&l.getWorld().isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4);}
    private static Anchor readAnchor(YamlConfiguration y,String k){
        if(!y.contains(k+".world"))return null;
        return new Anchor(UUID.fromString(y.getString(k+".world")),y.getDouble(k+".x"),y.getDouble(k+".y"),y.getDouble(k+".z"));
    }
    private static void writeAnchor(YamlConfiguration y,String k,Anchor a){
        if(a==null)return;y.set(k+".world",a.world.toString());y.set(k+".x",a.x);y.set(k+".y",a.y);y.set(k+".z",a.z);
    }
    private void load(){
        if(!file.exists())return;
        try{
            YamlConfiguration y=new YamlConfiguration();y.load(file);
            var entries=y.getConfigurationSection("dealers");
            if(entries!=null)for(String key:entries.getKeys(false))extra.put(key,Objects.requireNonNull(readAnchor(y,"dealers."+key)));
            zone=readAnchor(y,"zone");dealer=readAnchor(y,"dealer");jail=readAnchor(y,"jail");exit=readAnchor(y,"exit");radius=Math.max(8,Math.min(1024,y.getInt("radius",32)));
            var sec=y.getConfigurationSection("tokens");
            if(sec!=null)for(String id:sec.getKeys(false)){
                String k="tokens."+id+".";Kind kind=Kind.valueOf(y.getString(k+"kind"));
                int uses=y.getInt(k+"remaining",maxUses(kind));
                if(y.getInt("item-uses-version",1)<2&&(kind==Kind.JOINT||kind==Kind.CIGARETTE))uses=maxUses(kind);
                if(uses<1||uses>maxUses(kind))throw new IllegalArgumentException("Nieważna trwałość tokenu");
                tokens.put(UUID.fromString(id),new Token(UUID.fromString(y.getString(k+"owner")),kind,uses));
            }
            var drops=y.getConfigurationSection("ground");
            if(drops!=null)for(String id:drops.getKeys(false)){UUID uuid=UUID.fromString(id);if(tokens.containsKey(uuid))ground.put(uuid,UUID.fromString(drops.getString(id)));}
            if(tokens.size()>CAP)throw new IllegalArgumentException("Za dużo tokenów");
        }catch(Exception e){throw new IllegalStateException("Nie wczytano underworld.yml; plik pozostawiono.",e);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();extra.forEach((key,value)->writeAnchor(y,"dealers."+key,value));writeAnchor(y,"zone",zone);writeAnchor(y,"dealer",dealer);writeAnchor(y,"jail",jail);writeAnchor(y,"exit",exit);y.set("radius",radius);y.set("item-uses-version",2);
        tokens.forEach((id,t)->{y.set("tokens."+id+".owner",t.owner.toString());y.set("tokens."+id+".kind",t.kind.name());y.set("tokens."+id+".remaining",t.remaining);});
        ground.forEach((id,entity)->{if(tokens.containsKey(id))y.set("ground."+id,entity.toString());});
        Path tmp=file.toPath().resolveSibling("underworld.yml.tmp");
        try{Files.createDirectories(file.toPath().getParent());y.save(tmp.toFile());try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}}
        catch(IOException e){throw new IllegalStateException("Zapis podziemia nieudany.",e);}
    }
    private long jailUntil(Player p){Long value=p.getPersistentDataContainer().get(jailKey,PersistentDataType.LONG);return value==null?0:value;}
    private boolean jailed(Player p){return jailUntil(p)>0;}
    private void setMode(Player p){
        if(!p.getPersistentDataContainer().has(previousKey,PersistentDataType.STRING))p.getPersistentDataContainer().set(previousKey,PersistentDataType.STRING,p.getGameMode().name());
        p.addScoreboardTag(TAG);GameMode target=jailed(p)?GameMode.ADVENTURE:GameMode.SURVIVAL;p.setGameMode(target);
        if(p.getGameMode()!=target)throw new IllegalStateException("Nie można ustawić trybu pracy.");
    }
    private void restore(Player p){
        String mode=p.getPersistentDataContainer().get(previousKey,PersistentDataType.STRING);
        if(mode!=null){if(p.getGameMode()==GameMode.ADVENTURE||p.getGameMode()==GameMode.SURVIVAL)try{p.setGameMode(GameMode.valueOf(mode));}catch(IllegalArgumentException ex){p.setGameMode(GameMode.SURVIVAL);}p.getPersistentDataContainer().remove(previousKey);}
        p.removeScoreboardTag(TAG);
    }
    private void tp(Player p,Anchor a){
        Location l=a==null?null:a.location();if(l==null)return;
        internalTeleport.add(p.getUniqueId());try{p.teleport(l);}finally{internalTeleport.remove(p.getUniqueId());}
    }
    private void recover(Player p){
        cleanKits(p);
        // Refresh old v1.7 items without changing their server-side identity.
        for(int i=0;i<p.getInventory().getSize();i++){
            ItemStack stack=p.getInventory().getItem(i);UUID uuid=id(stack,tokenKey);Token t=tokens.get(uuid);
            if(t!=null&&t.owner.equals(p.getUniqueId())&&stack.getAmount()==1&&(stack.getType()==material(t.kind)||t.kind==Kind.VAPE&&stack.getType()==Material.BLAZE_ROD))
                p.getInventory().setItem(i,item(t.kind,uuid,tokenKey));
        }
        if(jailed(p)){if(!jailEnabled()||jailUntil(p)<=System.currentTimeMillis()||jail==null||jail.location()==null)release(p);else{setMode(p);tp(p,jail);}}
        else restore(p);
        sanitize(p);
    }
    private void release(Player p){
        p.getPersistentDataContainer().remove(jailKey);restore(p);tp(p,exit);tell(p,"§aAreszt zakończony.");
    }
    private static Material material(Kind k){return switch(k){
        case CUTTER->Material.SHEARS;case DRYER->Material.BAMBOO_BLOCK;case COKE->Material.SUGAR;
        case TANK2->Material.CYAN_STAINED_GLASS;case TANK3->Material.PURPLE_STAINED_GLASS;
        case PRISM->Material.AMETHYST_BLOCK;case VAULT->Material.ENDER_CHEST;
        case SCAN->Material.OBSERVER;case PRESS->Material.PISTON;case BEAM->Material.BEACON;case SEAL->Material.SMITHING_TABLE;
        case CODE->Material.PRISMARINE_SHARD;case SHEET->Material.PAPER;case ARTWORK->Material.PAINTING;case RELICBOX->Material.NAUTILUS_SHELL;
        case POWER->Material.REDSTONE_BLOCK;case REACTOR->Material.IRON_BLOCK;case PLANTER->Material.FLOWER_POT;
        case CRYSTAL->Material.AMETHYST_SHARD;case HERB->Material.FERN;
        case VAPE,VAPE_RED->Material.CARROT_ON_A_STICK;case VAPE_BLUE,BLINKER,BLINKER_BOROWKA->Material.WARPED_FUNGUS_ON_A_STICK;
        case MIST->Material.LIGHT_BLUE_DYE;case SPARK->Material.PURPLE_DYE;
        case ROLLER->Material.STONECUTTER;case FINISHER->Material.COPPER_BLOCK;case SOIL->Material.DIRT;
        case SEED->Material.WHEAT_SEEDS;case WATER->Material.WATER_BUCKET;case CELL->Material.PRISMARINE_CRYSTALS;
        case CATALYST->Material.ECHO_SHARD;case BATCH->Material.ENDER_PEARL;case JOINT->Material.BAMBOO;case CIGARETTE->Material.STICK;};}
    private static String name(Kind k){return switch(k){
        case CUTTER->"Stół do ścinania";case DRYER->"Suszarnia";case COKE->"Kokaina";
        case TANK2->"Zbiornik II";case TANK3->"Zbiornik III";case PRISM->"Pryzmat";case VAULT->"Sejf run";
        case SCAN->"Skaner";case PRESS->"Prasa";case BEAM->"Moduł impulsowy";case SEAL->"Pakowarka";
        case CODE->"Pakiet II";case SHEET->"Pakiet III";case ARTWORK->"Falsyfikat obrazu";case RELICBOX->"Kontrabanda • relikt";
        case POWER->"Moduł zasilania";case REACTOR->"Zbiornik I";case PLANTER->"Donica";case FINISHER->"Rozlewarka";
        case BATCH->"Pakiet I";case CRYSTAL->"Meta";case HERB->"Krzak marihuany";case ROLLER->"Maszynka do jointów";case JOINT->"Joint";
        case SOIL->"Ziemia";case SEED->"Nasiona";case WATER->"Woda";case CELL->"Wkład A";case CATALYST->"Wkład B";
        case VAPE->"E-papieros Classic";case VAPE_RED->"E-papieros Red";case VAPE_BLUE->"E-papieros Blue";
        case BLINKER->"Blinker";case BLINKER_BOROWKA->"Blinker Mistyczna Borówka";case CIGARETTE->"Papieros";case MIST,SPARK->"Stary liquid";};}
    private static String jobName(Job j){return switch(j){case GROW->"Sprzedawca marihuany";case LAB->"Producent mety";case COKE->"Kokaina • kurier run";};}
    private ItemStack item(Kind k,UUID id,NamespacedKey key){
        ItemStack item=new ItemStack(material(k));ItemMeta meta=item.getItemMeta();
        meta.setDisplayName((k==Kind.HERB||k==Kind.JOINT?"§a":"§d")+name(k));
        Token t=tokens.get(id);
        if(device(k)&&t!=null){
            meta.setLore(List.of("§7Przytrzymaj PPM — puść, aby zakończyć","§bPozostało: §f"+t.remaining+" / "+maxUses(k),"§8Identyfikator serwerowy"));
            if(meta instanceof Damageable d&&item.getType().getMaxDurability()>0)d.setDamage(durabilityDamage(item.getType().getMaxDurability(),t.remaining,maxUses(k)));
        }else meta.setLore(List.of(partial(k)?"§7PPM na kolejny moduł z /ep":kit(k)?"§7PPM na podłogę — rozstaw":k==Kind.HERB?"§7Sprzedaj lub przetwórz w maszynce":contraband(k)&&!device(k)?"§7Tylko sprzedaż u dealera":k==Kind.CIGARETTE?"§7PPM — jednorazowe użycie":k==Kind.MIST||k==Kind.SPARK?"§7Oddaj dealerowi":"§7PPM — użyj lub sprzedaj u dealera","§8Identyfikator serwerowy"));
        if(k==Kind.BLINKER_BOROWKA){List<String> lore=new ArrayList<>(meta.getLore());lore.add("§cKlątwa: śmierć postaci po 30 s");meta.setLore(lore);}
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);meta.getPersistentDataContainer().set(key,PersistentDataType.STRING,id.toString());item.setItemMeta(meta);return item;
    }
    private UUID id(ItemStack stack,NamespacedKey key){
        if(stack==null||!stack.hasItemMeta())return null;String x=stack.getItemMeta().getPersistentDataContainer().get(key,PersistentDataType.STRING);
        try{return x==null?null:UUID.fromString(x);}catch(IllegalArgumentException ex){return null;}
    }
    private int empty(Player p){for(int i=0;i<36;i++){ItemStack st=p.getInventory().getItem(i);if(st==null||st.getType().isAir())return i;}return -1;}
    private void cleanKits(Player p){for(int i=0;i<p.getInventory().getSize();i++)if(id(p.getInventory().getItem(i),kitKey)!=null)p.getInventory().setItem(i,null);if(id(p.getItemOnCursor(),kitKey)!=null)p.setItemOnCursor(null);}
    private void deleteCopies(Player p,UUID wanted,NamespacedKey key){
        for(int i=0;i<p.getInventory().getSize();i++)if(wanted.equals(id(p.getInventory().getItem(i),key)))p.getInventory().setItem(i,null);
        if(wanted.equals(id(p.getItemOnCursor(),key)))p.setItemOnCursor(null);
    }
    private UUID mint(Player p,Kind k,int slot){
        if(tokens.size()>=CAP)throw new IllegalArgumentException("Limit wydanych przedmiotów. Sprzedaj lub zużyj zapasy.");
        UUID id=UUID.randomUUID();tokens.put(id,new Token(p.getUniqueId(),k,maxUses(k)));
        try{save();}catch(RuntimeException e){tokens.remove(id);throw e;}
        p.getInventory().setItem(slot,item(k,id,tokenKey));return id;
    }
    private Token validate(Player p,ItemStack stack){
        UUID id=id(stack,tokenKey);Token t=tokens.get(id);
        if(t==null||ground.containsKey(id)||!t.owner.equals(p.getUniqueId())||stack.getAmount()!=1||(stack.getType()!=material(t.kind)&&!(t.kind==Kind.VAPE&&stack.getType()==Material.BLAZE_ROD)))throw new IllegalArgumentException("Nieważny przedmiot lub inny właściciel.");
        return t;
    }
    private Token consume(Player p,ItemStack stack){
        Token t=validate(p,stack);UUID id=id(stack,tokenKey);tokens.remove(id);
        try{save();}catch(RuntimeException ex){tokens.put(id,t);throw ex;}
        deleteCopies(p,id,tokenKey);return t;
    }
    private void purchase(Player p,Kind k){
        requireEnabled();
        if(jailed(p))throw new IllegalArgumentException("Jesteś w areszcie.");
        Factory f=factories.get(p.getUniqueId());
        if(supply(k)){
            if(f==null||!belongs(f.job,k))throw new IllegalArgumentException("Wybierz odpowiednią pracę.");
            if(f.stock(k)>=STOCK_LIMIT)throw new IllegalArgumentException("Limit zapasów: "+STOCK_LIMIT+".");
            economy.remove(p,price(k));f.stock.put(k,f.stock(k)+1);
        }else{
            int slot=empty(p);if(slot<0)throw new IllegalArgumentException("Zwolnij miejsce w ekwipunku.");
            if(kit(k)){
                if(f==null||!belongs(f.job,k))throw new IllegalArgumentException("Wybierz odpowiednią pracę.");
                if(f.count(k)>=stationLimit(k))throw new IllegalArgumentException("Limit stanowisk "+name(k)+": "+stationLimit(k)+".");
                economy.remove(p,price(k));UUID token=UUID.randomUUID();f.kits.put(token,k);p.getInventory().setItem(slot,item(k,token,kitKey));
            }else{
                if(!shop(k))throw new IllegalArgumentException("Tego produktu nie ma w sklepie.");
                economy.remove(p,price(k));try{mint(p,k,slot);}catch(RuntimeException ex){economy.add(p,price(k));throw ex;}
            }
        }
        tell(p,"§aKupiono "+name(k)+" §7−"+price(k)+" PLN.");p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,.4f,1.4f);
    }
    private void start(Player p,Job job){
        requireEnabled();if(!jobEnabled(job))throw new IllegalArgumentException("Ta praca jest wyłączona.");
        if(jailed(p)||factories.containsKey(p.getUniqueId())||p.getScoreboardTags().contains("snnc_job_active"))throw new IllegalArgumentException("Zakończ poprzednią pracę lub areszt.");
        for(String key:List.of("dino_praca","dino_tryb")){var o=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard().getObjective(key);if(o!=null&&o.getScore(p.getName()).getScore()>0)throw new IllegalArgumentException("Zakończ poprzednią pracę.");}
        if(zone==null||(dealer==null&&extra.isEmpty())||jailEnabled()&&(jail==null||exit==null||jail.location()==null||exit.location()==null))throw new IllegalArgumentException("Administrator musi skonfigurować strefę, dealera, areszt i wyjście.");
        if(!zone.near(p.getLocation(),radius)||p.isFlying()||p.getGameMode()==GameMode.SPECTATOR)throw new IllegalArgumentException("Stań w strefie podziemia na ziemi.");
        if(factories.size()>=32)throw new IllegalArgumentException("Limit 32 fabryk.");
        Factory f=new Factory(job);try{setMode(p);factories.put(p.getUniqueId(),f);f.bar.addPlayer(p);}
        catch(RuntimeException e){factories.remove(p.getUniqueId());f.bar.removeAll();restore(p);throw e;}
        tell(p,"§aPraca: "+jobName(job)+". §7Kup wyposażenie w /ep i rozstaw je PPM.");
    }
    private void stop(Player p,boolean restoreMode){
        Factory f=factories.remove(p.getUniqueId());if(f!=null){f.stations.forEach(Station::clear);f.bar.removeAll();}cleanKits(p);
        if(restoreMode&&!jailed(p))restore(p);
    }
    private BlockDisplay part(Station s,Location base,Material m,float x,float y,float z,float sx,float sy,float sz){
        BlockDisplay d=base.getWorld().spawn(base.clone().add(x,y,z),BlockDisplay.class,display->{
            display.setPersistent(false);display.setBlock(m.createBlockData());display.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(sx,sy,sz),new Quaternionf()));display.setBrightness(new Display.Brightness(12,12));
        });s.parts.add(d);return d;
    }
    private void spawnStation(Station s){
        Location l=s.anchor.location();if(!loaded(l))return;
        try{
            part(s,l,Material.POLISHED_DEEPSLATE,-.46f,0,-.46f,.92f,.12f,.92f);
            if(s.kind==Kind.CUTTER||s.kind==Kind.DRYER){
                boolean dryer=s.kind==Kind.DRYER;
                for(float x:new float[]{-.41f,.32f})part(s,l,Material.SPRUCE_PLANKS,x,.12f,-.35f,.09f,dryer?1:.52f,.70f);
                part(s,l,Material.STRIPPED_OAK_WOOD,-.43f,.58f,-.38f,.86f,.08f,.76f);
                if(dryer){
                    part(s,l,Material.SPRUCE_SLAB,-.43f,1.08f,-.38f,.86f,.1f,.76f);
                    for(float x:new float[]{-.26f,-.06f,.14f})part(s,l,Material.OAK_LEAVES,x,.72f,-.12f,.12f,.31f,.24f);
                }else part(s,l,Material.IRON_BLOCK,-.35f,.66f,-.1f,.7f,.06f,.16f);
                s.core=part(s,l,Material.GRAY_STAINED_GLASS,-.23f,.31f,-.37f,.46f,.14f,.07f);
            }else if(s.kind==Kind.REACTOR||s.kind==Kind.TANK2||s.kind==Kind.TANK3){
                int n=s.kind==Kind.REACTOR?0:s.kind==Kind.TANK2?1:2;
                Material cap=n==0?Material.IRON_BLOCK:n==1?Material.CUT_COPPER:Material.POLISHED_BLACKSTONE;
                part(s,l,cap,-.36f,.12f,-.36f,.72f,.13f,.72f);
                part(s,l,Material.GLASS,-.31f,.25f,-.31f,.62f,.72f,.62f);
                part(s,l,cap,-.36f,.97f,-.36f,.72f,.11f,.72f);
                for(int i=0;i<=n;i++)part(s,l,Material.SEA_LANTERN,-.26f+i*.19f,.15f,-.37f,.11f,.06f,.025f);
                s.core=part(s,l,Material.CYAN_CONCRETE,-.28f,.25f,-.28f,.56f,.03f,.56f);
            }else if(s.kind==Kind.PRISM||s.kind==Kind.VAULT){
                part(s,l,Material.CHISELED_DEEPSLATE,-.39f,.12f,-.39f,.78f,.36f,.78f);
                part(s,l,s.kind==Kind.PRISM?Material.AMETHYST_BLOCK:Material.CRYING_OBSIDIAN,-.29f,.54f,-.29f,.58f,.58f,.58f);
                s.core=part(s,l,Material.SEA_LANTERN,-.28f,.46f,-.28f,.56f,.08f,.56f);
            }else if(Set.of(Kind.BEAM,Kind.SEAL,Kind.PRESS,Kind.SCAN).contains(s.kind)){
                Material trim=s.kind==Kind.SCAN?Material.CYAN_CONCRETE:s.kind==Kind.SEAL?Material.ORANGE_CONCRETE:s.kind==Kind.BEAM?Material.PURPLE_CONCRETE:Material.YELLOW_CONCRETE;
                part(s,l,Material.DEEPSLATE_TILES,-.405f,.12f,-.37f,.81f,.25f,.74f);
                for(float x:new float[]{-.38f,.30f})part(s,l,Material.IRON_BLOCK,x,.37f,-.28f,.08f,.63f,.56f);
                part(s,l,trim,-.42f,1,-.38f,.84f,.09f,.76f);
                part(s,l,material(s.kind),-.21f,.37f,-.22f,.42f,.34f,.44f);
                s.core=part(s,l,trim,-.29f,.78f,-.31f,.58f,.08f,.62f);
            }else if(s.kind==Kind.PLANTER){
                part(s,l,Material.TERRACOTTA,-.36f,.12f,-.36f,.72f,.28f,.72f);
                part(s,l,Material.TERRACOTTA,-.44f,.38f,-.44f,.88f,.12f,.88f);
                s.soil=part(s,l,Material.POLISHED_GRANITE,-.33f,.49f,-.33f,.66f,.035f,.66f);
                s.plant=l.getWorld().spawn(l.clone().add(0,.63,0),ItemDisplay.class,d->{
                    d.setPersistent(false);d.setItemStack(new ItemStack(Material.FERN));d.setBillboard(Display.Billboard.VERTICAL);
                    d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.001f),new Quaternionf()));
                    d.setBrightness(new Display.Brightness(12,12));});s.parts.add(s.plant);
            }else if(s.kind==Kind.ROLLER){
                part(s,l,Material.DARK_OAK_PLANKS,-.4f,.12f,-.38f,.8f,.17f,.76f);
                part(s,l,Material.POLISHED_ANDESITE,-.37f,.29f,-.29f,.74f,.25f,.58f);
                part(s,l,Material.SMOOTH_QUARTZ,-.33f,.55f,-.19f,.66f,.14f,.38f);
                part(s,l,Material.IRON_BLOCK,-.35f,.48f,-.34f,.13f,.24f,.68f);
                part(s,l,Material.IRON_BLOCK,.22f,.48f,-.34f,.13f,.24f,.68f);
                s.core=part(s,l,Material.GRAY_STAINED_GLASS,-.15f,.7f,-.12f,.30f,.11f,.24f);
            }else if(s.kind==Kind.FINISHER){
                part(s,l,Material.COPPER_BLOCK,-.38f,.12f,-.38f,.76f,.47f,.76f);
                part(s,l,Material.POLISHED_DEEPSLATE,-.39f,.59f,-.39f,.78f,.09f,.78f);
                s.core=part(s,l,Material.GRAY_STAINED_GLASS,-.28f,.68f,-.28f,.56f,.40f,.56f);
                part(s,l,Material.CUT_COPPER,-.31f,1.08f,-.31f,.62f,.09f,.62f);
                part(s,l,Material.LIGHTNING_ROD,.24f,.13f,-.42f,.12f,.68f,.12f);
            }else{
                part(s,l,Material.IRON_BLOCK,-.35f,.12f,-.35f,.7f,.55f,.7f);
                s.core=part(s,l,s.kind==Kind.POWER?Material.REDSTONE_BLOCK:Material.GRAY_STAINED_GLASS,-.23f,.67f,-.23f,.46f,.35f,.46f);
                part(s,l,Material.GRAY_CONCRETE,-.28f,1.02f,-.28f,.56f,.09f,.56f);
                part(s,l,Material.WAXED_CUT_COPPER,-.40f,.26f,-.37f,.13f,.55f,.13f);
                part(s,l,Material.POLISHED_BLACKSTONE,.27f,.26f,-.37f,.13f,.55f,.13f);
            }
            s.hit=l.getWorld().spawn(l,Interaction.class,d->{d.setPersistent(false);d.setInteractionWidth(.94f);d.setInteractionHeight(s.kind==Kind.PLANTER?1.35f:1.15f);d.setResponsive(true);});s.parts.add(s.hit);
            s.status=l.getWorld().spawn(l.clone().add(0,s.kind==Kind.PLANTER?1.65:1.35,0),TextDisplay.class,d->{d.setPersistent(false);d.setBillboard(Display.Billboard.CENTER);d.setShadowed(true);d.setBackgroundColor(Color.fromARGB(0,0,0,0));d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.33f),new Quaternionf()));});s.parts.add(s.status);
            render(s,System.currentTimeMillis(),true);
        }catch(RuntimeException e){s.clear();throw e;}
    }
    private void place(Player p,ItemStack held,PlayerInteractEvent e,UUID token){
        Factory f=factories.get(p.getUniqueId());Kind k=f==null?null:f.kits.get(token);
        if(partial(k))throw new IllegalArgumentException("Przenieś do kolejnego modułu.");
        if(k==null||held.getAmount()!=1||held.getType()!=material(k))throw new IllegalArgumentException("Nieważny zestaw.");
        if(e.getClickedBlock()==null||e.getBlockFace()!=BlockFace.UP)throw new IllegalArgumentException("Kliknij górę pełnego bloku.");
        Block b=e.getClickedBlock();Location l=b.getLocation().add(.5,1.01,.5);
        if(!b.getType().isSolid()||!b.getRelative(0,1,0).isPassable()||!b.getRelative(0,2,0).isPassable()||zone==null||!zone.near(l,radius)||p.getLocation().distanceSquared(l)>25)throw new IllegalArgumentException("Brak wolnej powierzchni w strefie.");
        if(nearDealer(l))throw new IllegalArgumentException("Zachowaj ponad 20 bloków od każdego dealera.");
        for(Factory other:factories.values())for(Station s:other.stations)if(s.anchor.near(l,1.1))throw new IllegalArgumentException("Miejsce zajęte.");
        if(f.stations.stream().filter(x->x.kind==k).count()>=stationLimit(k))throw new IllegalArgumentException("Limit stanowisk.");
        Station s=new Station(k,l);spawnStation(s);f.stations.add(s);f.kits.remove(token);deleteCopies(p,token,kitKey);
        tell(p,"§aRozstawiono "+name(k)+".");p.playSound(l,Sound.BLOCK_ANVIL_PLACE,.45f,1.3f);
    }
    private void machineClick(Player p,Factory f,Station s){
        if(s.kind==Kind.POWER){tell(p,"§7Zasilanie gotowe.");return;}
        long now=System.currentTimeMillis();
        if(s.running){if(now>=s.readyAt)collect(p,f,s);else tell(p,"§7Pozostało "+((s.readyAt-now+999)/1000)+" s.");return;}
        ItemStack held=p.getInventory().getItemInMainHand();
        switch(s.kind){
            case PLANTER->{
                Kind resource=s.prep==0?Kind.SOIL:s.prep==1?Kind.SEED:Kind.WATER;
                f.take(resource);s.prep++;
                Location l=s.anchor.location();
                if(l!=null){l.getWorld().playSound(l,resource==Kind.WATER?Sound.ITEM_BUCKET_EMPTY:Sound.BLOCK_GRASS_PLACE,.55f,1.1f);l.getWorld().spawnParticle(resource==Kind.WATER?Particle.WATER_SPLASH:Particle.VILLAGER_HAPPY,l.clone().add(0,.55,0),8,.18,.12,.18,.015);}
                if(s.prep<3){render(s,now,true);tell(p,"§a"+name(resource)+" §7— dodano do donicy.");return;}
            }
            case CUTTER,DRYER,TANK2,TANK3,PRISM,VAULT,REACTOR,SCAN,BEAM,PRESS,SEAL,FINISHER->{
                int index=route(f.job).indexOf(s.kind);
                if(index<0)throw new IllegalArgumentException("Nieprawidłowy moduł.");
                if(index==0)f.take(Kind.CELL);
                else{
                    Kind need=stage(f.job,index-1);
                    UUID batch=id(held,kitKey);
                    if(batch==null||f.kits.get(batch)!=need||held.getAmount()!=1||held.getType()!=material(need))
                        throw new IllegalArgumentException("Trzymaj "+name(need)+" z urządzenia "+name(route(f.job).get(index-1)));
                    if(s.kind==Kind.FINISHER)f.take(Kind.CATALYST);
                    f.kits.remove(batch);deleteCopies(p,batch,kitKey);
                }
            }
            case ROLLER->{
                Token t=validate(p,held);
                if(t.kind!=Kind.HERB)throw new IllegalArgumentException("Trzymaj krzak marihuany.");
                consume(p,held);
            }
            default->throw new IllegalArgumentException("Nieznane stanowisko.");
        }
        if(f.job==Job.LAB){
            Location tank=s.anchor.location();
            tank.getWorld().playSound(tank,Sound.ITEM_BUCKET_EMPTY,.55f,1.35f);
            tank.getWorld().spawnParticle(Particle.WATER_SPLASH,tank.clone().add(0,1.03,0),12,.13,.08,.13,.025);
        }
        s.version++;s.runSeconds=machineSeconds(s.kind);s.readyAt=now+s.runSeconds*1000L;s.running=true;
        render(s,now,true);
        Location l=s.anchor.location();
        if(l!=null){l.getWorld().playSound(l,s.kind==Kind.PLANTER?Sound.ITEM_BONE_MEAL_USE:Sound.BLOCK_PISTON_EXTEND,.55f,1.1f);l.getWorld().spawnParticle(Particle.CLOUD,l.clone().add(0,.6,0),10,.2,.1,.2,.01);}
        tell(p,"§a"+name(s.kind)+" §8• §f"+machineSeconds(s.kind)+" s");
    }
    private void collect(Player p,Factory f,Station s){
        int slot=empty(p);if(slot<0)throw new IllegalArgumentException("Zwolnij miejsce w ekwipunku.");
        Kind output=s.kind==Kind.ROLLER?Kind.JOINT:stage(f.job,route(f.job).indexOf(s.kind));
        if(partial(output)){
            if(f.kits.values().stream().filter(RpRules::partial).count()>=10)throw new IllegalArgumentException("Limit pakietów 10.");
            UUID token=UUID.randomUUID();f.kits.put(token,output);p.getInventory().setItem(slot,item(output,token,kitKey));
        }else mint(p,output,slot);
        s.version++;s.running=false;s.readyAt=0;s.prep=0;render(s,System.currentTimeMillis(),true);
        Location l=s.anchor.location();if(l!=null){l.getWorld().spawnParticle(Particle.VILLAGER_HAPPY,l.clone().add(0,.9,0),12,.22,.25,.22,.03);l.getWorld().playSound(l,Sound.BLOCK_NOTE_BLOCK_CHIME,.65f,1.6f);}
        tell(p,"§aOdebrano: §f"+name(output)+(partial(output)?" §7→ "+name(route(f.job).get(route(f.job).indexOf(s.kind)+1)):""));

    }
    /** Fuel offences share the prison, but do not confiscate unrelated inventory. */
    public boolean arrestFuel(Player p,int seconds){
        if(!jailEnabled()||jail==null||exit==null||jail.location()==null||exit.location()==null||p.isDead())return false;
        if(jailed(p))return true;
        if(p.isInsideVehicle())p.leaveVehicle();
        stop(p,false);p.getPersistentDataContainer().set(jailKey,PersistentDataType.LONG,System.currentTimeMillis()+Math.max(5,Math.min(3600,seconds))*1000L);
        setMode(p);tp(p,jail);p.sendTitle("§c§lZATRZYMANIE","§fOdjazd bez zapłaty | "+seconds+" s",5,50,10);p.playSound(p.getLocation(),Sound.ENTITY_IRON_GOLEM_HURT,.6f,.7f);return true;
    }
    private int jailRadius(){return cfg("jail-radius",5,3,32);}
    private void arrest(Player p){
        if(!jailEnabled())throw new IllegalArgumentException("Areszt jest wyłączony.");
        if(jail==null||jail.location()==null)return;
        if(p.isInsideVehicle())p.leaveVehicle();Map<UUID,Token> confiscated=new HashMap<>();
        tokens.entrySet().removeIf(e->{boolean take=e.getValue().owner.equals(p.getUniqueId())&&contraband(e.getValue().kind);if(take)confiscated.put(e.getKey(),e.getValue());return take;});
        try{save();}catch(RuntimeException ex){tokens.putAll(confiscated);throw ex;}
        for(UUID id:confiscated.keySet())deleteCopies(p,id,tokenKey);
        int fine=Math.min(cfg("jail-fine",80,0,1000000),Math.max(0,economy.balance(p)));if(fine>0)economy.remove(p,fine);
        stop(p,false);p.getPersistentDataContainer().set(jailKey,PersistentDataType.LONG,System.currentTimeMillis()+cfg("jail-seconds",60,5,3600)*1000L);setMode(p);tp(p,jail);
        p.sendTitle("§c§lKONTROLA","§fAreszt: "+cfg("jail-seconds",60,5,3600)+" s | kara "+fine+" PLN",5,50,10);p.playSound(p.getLocation(),Sound.ENTITY_IRON_GOLEM_HURT,.6f,.7f);
        tell(p,"§cZajęto stanowiska i kontrabandę. Kara "+fine+" PLN.");
    }
    private void dealerSpawn(){
        if(dealer!=null)spawnOne(dealer);
        for(Anchor a:extra.values())spawnOne(a);
    }
    private void spawnOne(Anchor point){
        Location l=point.location();if(!loaded(l))return;
        List<Entity> dealerParts=rendered.computeIfAbsent(point,k->new ArrayList<>());
        if(dealerParts.size()==3&&dealerParts.stream().allMatch(Entity::isValid))return;
        dealerParts.forEach(Entity::remove);dealerParts.clear();World w=l.getWorld();
        try{
            dealerParts.add(w.spawn(l,ArmorStand.class,a->{a.setPersistent(false);a.setInvulnerable(true);a.setGravity(false);a.setMarker(true);a.setArms(true);a.setBasePlate(false);a.getEquipment().setHelmet(new ItemStack(Material.PLAYER_HEAD));a.getEquipment().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));a.getEquipment().setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));a.getEquipment().setBoots(new ItemStack(Material.LEATHER_BOOTS));}));
            Interaction dealerHit=w.spawn(l,Interaction.class,d->{d.setPersistent(false);d.setInteractionWidth(.9f);d.setInteractionHeight(1.8f);d.setResponsive(true);});dealerParts.add(dealerHit);
            dealerParts.add(w.spawn(l.clone().add(0,2.1,0),TextDisplay.class,d->{d.setPersistent(false);d.setBillboard(Display.Billboard.CENTER);d.text(COLORS.deserialize("§5§lDealer\n§7Trzymaj towar i kliknij"));d.setShadowed(true);d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.45f),new Quaternionf()));}));
        }catch(RuntimeException ex){removeDealer();throw ex;}
    }
    private void removeDealer(){rendered.values().forEach(list->list.forEach(Entity::remove));rendered.clear();}
    private int heat(Player p){
        long until=p.getPersistentDataContainer().getOrDefault(new NamespacedKey(plugin,"heat_until"),PersistentDataType.LONG,0L);
        return (int)Math.min(8,Math.max(0,until-System.currentTimeMillis()+59999)/60000);
    }
    private void sell(Player p){
        if(p.isInsideVehicle())throw new IllegalArgumentException("Najpierw wysiądź.");
        requireEnabled();
        if(jailed(p))throw new IllegalArgumentException("Jesteś w areszcie.");
        sanitize(p);ItemStack held=p.getInventory().getItemInMainHand();if(id(held,tokenKey)==null)throw new IllegalArgumentException("Trzymaj towar w głównej ręce.");Token t=validate(p,held);int amount=salePrice(t.kind);
        if(t.kind==Kind.JOINT&&t.remaining<maxUses(t.kind))throw new IllegalArgumentException("Dealer skupuje tylko nieużywane jointy.");
        if(amount<=0)throw new IllegalArgumentException("Dealer nie skupuje tego przedmiotu.");
        if((long)economy.balance(p)+amount>Integer.MAX_VALUE)throw new IllegalArgumentException("Limit salda.");
        int previous=heat(p);
        consume(p,held);economy.add(p,amount);tell(p,"§aSprzedano za "+amount+" PLN.");p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,.5f,1.2f);
        if(contraband(t.kind)&&jailEnabled()&&jail!=null&&exit!=null){
            boolean caught=rng.nextInt(100)<raidChance(previous);
            p.getPersistentDataContainer().set(new NamespacedKey(plugin,"heat_until"),PersistentDataType.LONG,System.currentTimeMillis()+(caught?0:Math.min(8,previous+1)*60000L));
            if(caught)arrest(p);else tell(p,"§7Kolejna sprzedaż • ryzyko "+raidChance(heat(p))+"%");
        }
    }
    private void smoke(Player p,Kind kind,int units){
        UUID owner=p.getUniqueId();
        int waves=2+units;
        for(int i=0;i<waves;i++){final int step=i;Bukkit.getScheduler().runTaskLater(plugin,()->{
            Player current=Bukkit.getPlayer(owner);if(current==null||!current.isOnline())return;
            Location l=current.getEyeLocation();org.bukkit.util.Vector v=l.getDirection();
            Location at=l.clone().add(v.clone().multiply(.7+step*.25));
            current.getWorld().spawnParticle(Particle.CLOUD,at,4+units*2,.10+step*.035,.11,.10+step*.035,.015);
            Color tint=switch(kind){case VAPE_RED->Color.fromRGB(235,100,95);case VAPE_BLUE->Color.fromRGB(85,185,235);case BLINKER,BLINKER_BOROWKA->Color.fromRGB(175,115,235);default->null;};
            if(tint!=null)current.getWorld().spawnParticle(Particle.REDSTONE,at,3,.12,.10,.12,0,new Particle.DustOptions(tint,.65f));
        },i*3L);}
        p.playSound(p.getLocation(),Sound.ITEM_FIRECHARGE_USE,.25f,.7f);
    }
    private void useProduct(Player p,ItemStack held){
        requireEnabled();
        if(jailed(p))return;
        sanitize(p);held=p.getInventory().getItemInMainHand();
        UUID owner=p.getUniqueId();Long blocked=blockedHold.get(owner);
        if(blocked!=null&&holdClock-blocked<=HOLD_GAP){blockedHold.put(owner,holdClock);return;}
        blockedHold.remove(owner);
        Token t;
        try{t=validate(p,held);}catch(IllegalArgumentException ex){blockedHold.put(owner,holdClock);throw ex;}
        if(!device(t.kind)){
            blockedHold.put(owner,holdClock);
            if(t.kind==Kind.HERB)throw new IllegalArgumentException("Krzak możesz sprzedać lub oddać do maszynki.");
            if(t.kind==Kind.CRYSTAL)throw new IllegalArgumentException("Meta jest wyłącznie towarem do sprzedaży.");
            throw new IllegalArgumentException("Ten produkt możesz oddać dealerowi.");
        }
        UUID uuid=id(held,tokenKey);int slot=p.getInventory().getHeldItemSlot();Hold h=holds.get(owner);
        if(h!=null&&h.token.equals(uuid)&&h.slot==slot){
            h.last=holdClock;return;
        }
        holds.put(owner,new Hold(uuid,t.kind,slot,holdClock));p.swingMainHand();
    }
    private void finishHold(Player p,Hold h,int units){
        ItemStack held=p.getInventory().getItemInMainHand();Token t=validate(p,held);
        if(!h.token.equals(id(held,tokenKey))||t.kind!=h.kind)return;
        int left=t.remaining-Math.min(t.remaining,units);
        if(left==0)tokens.remove(h.token);else tokens.put(h.token,new Token(t.owner,t.kind,left));
        try{save();}catch(RuntimeException ex){tokens.put(h.token,t);throw ex;}
        deleteCopies(p,h.token,tokenKey);if(left>0)p.getInventory().setItem(h.slot,item(t.kind,h.token,tokenKey));
        smoke(p,t.kind,units);
        if(t.kind==Kind.BLINKER_BOROWKA){
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,2400,0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW,2400,1));
            if(!p.getPersistentDataContainer().has(blueberryKey,PersistentDataType.LONG))
                p.getPersistentDataContainer().set(blueberryKey,PersistentDataType.LONG,System.currentTimeMillis()+30000);
            p.playSound(p.getLocation(),Sound.ENTITY_WARDEN_HEARTBEAT,.7f,.8f);
        }
        // Pure Minecraft status effects; not intended to represent real-world substances.
        p.addPotionEffect(new PotionEffect(PotionEffectType.CONFUSION,effectTicks(t.kind,units),0,false,false,true));
        p.sendActionBar(COLORS.deserialize(left==0?"§cPrzedmiot zużyty.":"§bZużyto "+units+" §8| §fPozostało "+left+"/"+maxUses(t.kind)));
        if(left==0)p.playSound(p.getLocation(),Sound.ENTITY_ITEM_BREAK,.5f,1.1f);
    }
    private void holdPulse(){
        if(!enabled()){holds.clear();return;}
        holdClock+=2;
        blockedHold.entrySet().removeIf(x->holdClock-x.getValue()>HOLD_GAP);
        for(var entry:new ArrayList<>(holds.entrySet())){
            UUID owner=entry.getKey();Hold h=entry.getValue();Player p=Bukkit.getPlayer(owner);
            if(p==null||!p.isOnline()||p.isDead()||jailed(p)||!p.hasPermission(USE)||p.getInventory().getHeldItemSlot()!=h.slot||
                !h.token.equals(id(p.getInventory().getItemInMainHand(),tokenKey))||
                !Set.of(InventoryType.CRAFTING,InventoryType.CREATIVE).contains(p.getOpenInventory().getTopInventory().getType())){
                holds.remove(owner);continue;
            }
            Token t=tokens.get(h.token);
            if(t==null||!t.owner.equals(owner)||p.getInventory().getItemInMainHand().getAmount()!=1){holds.remove(owner);continue;}
            long elapsed=Math.max(0,h.last-h.start);int units=holdUnits(elapsed,t.remaining);
            if(holdClock-h.last>HOLD_GAP||units>=Math.min(t.remaining,HOLD_CAP)){
                holds.remove(owner);
                if(holdClock-h.last<=HOLD_GAP)blockedHold.put(owner,holdClock);
                safe(p,()->finishHold(p,h,units));continue;
            }
            int bars=Math.min(10,1+(int)(elapsed/3));
            p.sendActionBar(COLORS.deserialize("§d"+name(h.kind)+" §8| §a"+"█".repeat(bars)+"§7"+"░".repeat(10-bars)+" §f"+units+" / "+t.remaining));
            if(holdClock%10==0){
                Location l=p.getEyeLocation();p.getWorld().spawnParticle(Particle.CLOUD,l.add(l.getDirection().multiply(.4)),1,.03,.03,.03,.005);
            }
        }
    }
    private void safe(Player p,Runnable action){try{action.run();}catch(IllegalArgumentException e){tell(p,"§c"+e.getMessage());}catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"Błąd podziemia",e);tell(p,"§cOperacja nieudana.");}}
    @EventHandler(priority=EventPriority.HIGHEST) public void use(PlayerInteractEvent e){
        ItemStack item=e.getItem();UUID kit=id(item,kitKey),token=id(item,tokenKey);
        if(kit==null&&token==null)return;
        e.setUseItemInHand(Event.Result.DENY);e.setUseInteractedBlock(Event.Result.DENY);
        if(e.getHand()!=EquipmentSlot.HAND)return;
        if(e.getAction()!=Action.RIGHT_CLICK_AIR&&e.getAction()!=Action.RIGHT_CLICK_BLOCK)return;
        
        if(!e.getPlayer().hasPermission(USE)||!enabled())return;
        safe(e.getPlayer(),()->{if(kit!=null)place(e.getPlayer(),item,e,kit);else useProduct(e.getPlayer(),item);});
    }
    private final Map<UUID,Long> sabotageUntil=new HashMap<>();
    private final class Challenge implements InventoryHolder {
        final Station station;final Factory factory;final UUID owner;final boolean sabotage;
        final Inventory inv;final long expires=System.currentTimeMillis()+18000;
        final int prep;final long version;int step;boolean done;
        final List<Integer> positions=new ArrayList<>();
        Challenge(Station s,Factory f,UUID id,boolean attack){
            station=s;factory=f;owner=id;sabotage=attack;prep=s.prep;version=s.version;
            inv=Bukkit.createInventory(this,27,attack?"§4Sabotaż • 1 → 6":f.job==Job.GROW?"§2"+name(s.kind)+" • 1 → 4":f.job==Job.LAB?"§3Traf w błękitne pole":"§5Dopasuj runę do wzoru");
            for(int i=0;i<27;i++)positions.add(i);
            Collections.shuffle(positions,rng);draw();
        }
        public Inventory getInventory(){return inv;}
        void draw(){
            for(int i=0;i<27;i++)inv.setItem(i,menuIcon(Material.GRAY_STAINED_GLASS_PANE," "));
            if(!sabotage&&factory.job==Job.LAB){
                int target=10+rng.nextInt(7);
                for(int j=10;j<=16;j++)inv.setItem(j,menuIcon(j==target?Material.LIGHT_BLUE_CONCRETE:Material.BLUE_STAINED_GLASS_PANE,"§fPrzepływ • "+(step+1)+"/4"));
                positions.set(step,target);return;
            }
            if(!sabotage&&factory.job==Job.COKE){
                Material[] icons={Material.DIAMOND,Material.GOLD_INGOT,Material.EMERALD,Material.AMETHYST_SHARD,Material.REDSTONE,Material.IRON_INGOT,Material.COAL};
                int match=rng.nextInt(7);
                inv.setItem(4,menuIcon(icons[match],"§eZnajdź taki sam • "+(step+1)+"/4"));
                for(int i=0;i<7;i++)inv.setItem(10+i,menuIcon(icons[i],"§b◆"));
                positions.set(step,10+match);return;
            }
            for(int i=step;i<(sabotage?6:4);i++){
                ItemStack icon=menuIcon(sabotage?Material.REDSTONE:station.kind==Kind.PLANTER?Material.WHEAT_SEEDS:Material.OAK_LEAVES,"§e◆ "+(i+1));
                icon.setAmount(i+1);inv.setItem(positions.get(i),icon);
            }
        }
        void click(Player p,int slot){
            if(done)return;
            Station s=station;Factory f=factory;
            if(System.currentTimeMillis()>expires||factories.get(owner)!=f||!f.stations.contains(s)||!s.anchor.near(p.getLocation(),4)
              ||s.version!=version||s.prep!=prep||!enabled()||!jobEnabled(f.job)||jailed(p)||p.isDead()||!p.hasPermission(USE)
              ||p.getGameMode()==GameMode.SPECTATOR||sabotage==owner.equals(p.getUniqueId()))throw new IllegalArgumentException("Zadanie wygasło.");
            if(slot!=positions.get(step)){step=0;draw();p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,.4f,.7f);return;}
            p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.45f,.8f+.17f*step);
            if(++step<(sabotage?6:4)){draw();return;}
            done=true;
            if(!sabotage){if(p.getGameMode()!=GameMode.SURVIVAL)throw new IllegalArgumentException("Wymagany Survival.");machineClick(p,f,s);return;}
            
            if(!canSabotage(p)||System.currentTimeMillis()<s.protectedUntil||System.currentTimeMillis()<sabotageUntil.getOrDefault(p.getUniqueId(),0L))
                throw new IllegalArgumentException("Ochrona stanowiska lub przerwa po sabotażu.");
            sabotageUntil.put(p.getUniqueId(),System.currentTimeMillis()+90000);
            s.hp--;s.version++;s.protectedUntil=System.currentTimeMillis()+30000;
            Location l=s.anchor.location();l.getWorld().spawnParticle(Particle.SMOKE_LARGE,l.clone().add(0,.7,0),12,.2,.3,.2,.02);
            l.getWorld().playSound(l,Sound.BLOCK_ANVIL_LAND,.5f,.85f);
            if(s.hp<=0){s.clear();f.stations.remove(s);}
            else if(s.running)s.readyAt+=30000;
            String detail=name(s.kind)+(s.hp==0?" • zniszczono":" • uszkodzono 1/2");
            tell(p,detail);Player other=Bukkit.getPlayer(owner);if(other!=null)tell(other,"§cSabotaż • "+detail);
        }
    }
    @EventHandler public void puzzleDrag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Challenge)e.setCancelled(true);}
    @EventHandler public void puzzleClick(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Challenge c))return;
        e.setCancelled(true);
        if(e.getWhoClicked() instanceof Player p&&e.getClick()==ClickType.LEFT&&e.getRawSlot()>=0&&e.getRawSlot()<27){
            Bukkit.getScheduler().runTask(plugin,()->{
                if(p.isOnline()&&p.getOpenInventory().getTopInventory().getHolder()==c){
                    safe(p,()->c.click(p,e.getRawSlot()));
                    if(c.done||System.currentTimeMillis()>c.expires)p.closeInventory();
                }
            });
        }
    }
    private void interaction(PlayerInteractEntityEvent e){
        Player p=e.getPlayer();Entity ent=e.getRightClicked();
        if(tagged(e.getHand()==EquipmentSlot.HAND?p.getInventory().getItemInMainHand():p.getInventory().getItemInOffHand())&&(ent instanceof ItemFrame||ent instanceof ArmorStand)){e.setCancelled(true);return;}
        if(ent instanceof Interaction&&rendered.values().stream().anyMatch(list->list.contains(ent))){
            e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND||!enabled()||!p.hasPermission(USE)||ent.getWorld()!=p.getWorld()||ent.getLocation().distanceSquared(p.getLocation())>16)return;
            long now=System.nanoTime();Long last=lastDealerClick.get(p.getUniqueId());
            if(last!=null&&now-last<350_000_000L)return;
            lastDealerClick.put(p.getUniqueId(),now);holds.remove(p.getUniqueId());
            safe(p,()->sell(p));return;
        }
        if(e.getHand()!=EquipmentSlot.HAND)return;
        for(var entry:factories.entrySet())for(Station s:entry.getValue().stations)if(ent.equals(s.hit)){
            e.setCancelled(true);if(!enabled()||!jobEnabled(entry.getValue().job)||jailed(p)||!p.hasPermission(USE)||!s.anchor.near(p.getLocation(),4))return;
            long tick=System.nanoTime();Long last=lastMachineClick.get(p.getUniqueId());if(last!=null&&tick-last<300_000_000L)return;lastMachineClick.put(p.getUniqueId(),tick);
            Factory f=entry.getValue();boolean attack=!entry.getKey().equals(p.getUniqueId());
            if(attack){
                if(!p.isSneaking()||!canSabotage(p)){tell(p,"§7LPM • uderz lub Shift + PPM • sabotaż w Survival lub Creative");return;}
                if(System.currentTimeMillis()<s.protectedUntil||System.currentTimeMillis()<sabotageUntil.getOrDefault(p.getUniqueId(),0L)){tell(p,"§7Ochrona lub przerwa po sabotażu.");return;}
            }
            if(!attack&&!s.running&&s.kind!=Kind.PLANTER&&s.kind!=Kind.ROLLER){
                int step=route(f.job).indexOf(s.kind);
                if(step>0&&f.kits.get(id(p.getInventory().getItemInMainHand(),kitKey))!=stage(f.job,step-1)){
                    tell(p,"§eTrzymaj "+name(stage(f.job,step-1))+" • "+name(route(f.job).get(step-1)));return;
                }
            }
            if(attack||!s.running&&(s.kind!=Kind.PLANTER||s.prep==1)){
                if(!attack){
                    int index=route(f.job).indexOf(s.kind);
                    Kind required=s.kind==Kind.PLANTER?Kind.SEED:index==0?Kind.CELL:s.kind==Kind.FINISHER?Kind.CATALYST:null;
                    if(required!=null&&f.stock(required)<1){tell(p,"§eKup w /ep • "+name(required));return;}
                }
                p.openInventory(new Challenge(s,f,entry.getKey(),attack).inv);
            }else safe(p,()->machineClick(p,f,s));return;
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){interaction(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interactAt(PlayerInteractAtEntityEvent e){interaction(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void dealerArmor(PlayerArmorStandManipulateEvent e){if(rendered.values().stream().anyMatch(list->list.contains(e.getRightClicked()))||tagged(e.getPlayerItem()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void placeBlock(BlockPlaceEvent e){if(id(e.getItemInHand(),kitKey)!=null||id(e.getItemInHand(),tokenKey)!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void wear(PlayerItemDamageEvent e){
        if(id(e.getItem(),tokenKey)!=null)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void drop(PlayerDropItemEvent e){if(id(e.getItemDrop().getItemStack(),kitKey)!=null)e.setCancelled(true);}
    private enum Page { HOME, JOBS, SHOP, GROW, LAB }
    private static final class MarketMenu implements InventoryHolder {
        Inventory inventory;Page page=Page.HOME;final Map<Integer,Kind> offers=new HashMap<>();
        @Override public Inventory getInventory(){return inventory;}
    }
    private ItemStack menuIcon(Material material,String title,String... lore){
        ItemStack i=new ItemStack(material);ItemMeta meta=i.getItemMeta();meta.setDisplayName(title);meta.setLore(List.of(lore));meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);i.setItemMeta(meta);return i;
    }
    private void offer(MarketMenu m,Player p,int slot,Kind k,String description){
        Factory f=factories.get(p.getUniqueId());boolean restricted=kit(k)||supply(k);
        boolean allowed=!restricted||f!=null&&belongs(f.job,k);
        String extra=kit(k)?(f==null?"§7Wybierz pracę":"§7Stanowiska: §f"+f.count(k)+"/"+stationLimit(k)):
                supply(k)?(f==null?"§7Wybierz pracę":"§7Zapas: §f"+f.stock(k)+"/"+STOCK_LIMIT):
                device(k)?"§7Trwałość: §f"+maxUses(k)+" użyć":description;
        m.inventory.setItem(slot,menuIcon(material(k),"§f§l"+name(k), "§a"+price(k)+" PLN",restricted?description:extra,restricted?extra:k==Kind.BLINKER_BOROWKA?description:"§7",allowed?"§eKliknij, aby kupić":"§cNajpierw wybierz właściwą pracę"));
        m.offers.put(slot,k);
    }
    private void openMenu(Player p){
        requireEnabled();
        MarketMenu m=new MarketMenu();Factory f=factories.get(p.getUniqueId());if(f!=null)m.page=f.job==Job.GROW?Page.GROW:Page.LAB;m.inventory=Bukkit.createInventory(m,54,"§8§lCzarny rynek");
        drawMenu(p,m);p.openInventory(m.inventory);
    }
    private void drawMenu(Player p,MarketMenu m){
        Inventory i=m.inventory;i.clear();m.offers.clear();Factory f=factories.get(p.getUniqueId());
        for(int x=0;x<54;x++)if(x<9||x>=45||x%9==0||x%9==8)i.setItem(x,menuIcon(Material.BLACK_STAINED_GLASS_PANE," "));
        i.setItem(1,menuIcon(Material.NETHER_STAR,m.page==Page.HOME?"§d§lCZARNY RYNEK":"§7Strona główna","§7Przejdź do menu głównego"));
        i.setItem(3,menuIcon(Material.IRON_PICKAXE,m.page==Page.JOBS?"§d§lPRACE":"§fPrace","§7Wybierz zajęcie"));
        i.setItem(5,menuIcon(Material.CHEST,m.page==Page.SHOP?"§d§lSKLEP":"§fSklep","§7Gotowe produkty i urządzenia"));
        i.setItem(4,menuIcon(Material.PURPLE_STAINED_GLASS_PANE,switch(m.page){case HOME->"§dStrona główna";case JOBS->"§dWybór pracy";case SHOP->"§bSklep";case GROW->"§aWyposażenie uprawy";case LAB->f==null?"§dWyposażenie":"§d"+jobName(f.job);}));
        i.setItem(7,menuIcon(Material.GOLD_INGOT,"§a§l"+economy.balance(p)+" PLN","§7Twoje saldo"));
        i.setItem(45,menuIcon(Material.ARROW,"§fPowrót","§7Do strony głównej"));
        i.setItem(49,menuIcon(f==null?Material.PAPER:Material.WRITABLE_BOOK,f==null?"§7Nie pracujesz":"§a"+jobName(f.job),
                f==null?"§7Wybierz pracę":("§7Stanowiska: "+f.stations.size()),f==null?"":"§7Kliknij, aby wrócić do wyposażenia"));
        i.setItem(53,menuIcon(Material.BARRIER,"§cZakończ pracę","§7Stanowiska i zapasy znikną","§7Gotowe produkty pozostają"));
        switch(m.page){
            case HOME->{
                i.setItem(20,menuIcon(Material.IRON_PICKAXE,"§d§lPRACE","§7Rozstaw własne stanowiska","§7Wytwarzaj i sprzedawaj towary","§eKliknij"));
                i.setItem(24,menuIcon(Material.CHEST,"§b§lSKLEP","§7Produkty i e-papierosy","§eKliknij"));
            }
            case JOBS->{
                for(Job j:Job.values())i.setItem(20+j.ordinal()*2,menuIcon(material(product(j)),"§d§l"+jobName(j),"§7Cztery stanowiska • "+route(j).stream().mapToInt(this::machineSeconds).sum()+" s","§7Skup §a"+salePrice(product(j))+" PLN","§eKliknij, aby rozpocząć"));
            }
            case SHOP->{
                offer(m,p,10,Kind.JOINT,"§7Gotowy produkt");offer(m,p,12,Kind.CRYSTAL,"§7Wyłącznie sprzedaż");offer(m,p,14,Kind.CIGARETTE,"§7Jednorazowy");
                offer(m,p,19,Kind.VAPE,"");offer(m,p,21,Kind.VAPE_RED,"");offer(m,p,23,Kind.VAPE_BLUE,"");offer(m,p,25,Kind.BLINKER,"");offer(m,p,31,Kind.BLINKER_BOROWKA,"§cKlątwa: śmierć postaci po 30 s");
            }
            case GROW,LAB->{
                if(f==null)break;
                for(int n=0;n<4;n++){
                    Kind k=route(f.job).get(n);
                    offer(m,p,10+n*2,k,"§eEtap "+(n+1)+" §8• §f"+machineSeconds(k)+" s");
                }
                if(f.job==Job.GROW){
                    offer(m,p,22,Kind.ROLLER,"§7Dodatkowo • joint "+salePrice(Kind.JOINT)+" PLN");
                    offer(m,p,29,Kind.SOIL,"§7Zapas gry");offer(m,p,31,Kind.SEED,"§7Zapas gry");offer(m,p,33,Kind.WATER,"§7Zapas gry");
                }else{
                    offer(m,p,29,Kind.CELL,"§7Wkład do pierwszego modułu");
                    if(f.job==Job.LAB)offer(m,p,33,Kind.CATALYST,"§7Wkład do czwartego modułu");
                }
            }
        }
    }
    private void menuAction(Player p,MarketMenu m,int slot){
        requireEnabled();
        if(slot==1||slot==45)m.page=Page.HOME;
        else if(slot==3)m.page=Page.JOBS;
        else if(slot==5)m.page=Page.SHOP;
        else if(slot==49){Factory f=factories.get(p.getUniqueId());if(f!=null)m.page=f.job==Job.GROW?Page.GROW:Page.LAB;}
        else if(slot==53){if(jailed(p))throw new IllegalArgumentException("Poczekaj na koniec aresztu.");stop(p,true);m.page=Page.HOME;tell(p,"§7Praca zakończona. Gotowe produkty zachowane.");}
        else if(m.page==Page.HOME&&slot==20)m.page=Page.JOBS;
        else if(m.page==Page.HOME&&slot==24)m.page=Page.SHOP;
        else if(m.page==Page.JOBS&&Set.of(20,22,24).contains(slot)){
            Job j=Job.values()[(slot-20)/2];Factory f=factories.get(p.getUniqueId());
            if(f==null)start(p,j);else if(f.job!=j)throw new IllegalArgumentException("Najpierw zakończ obecną pracę.");
            m.page=j==Job.GROW?Page.GROW:Page.LAB;
        }else if(m.offers.containsKey(slot))purchase(p,m.offers.get(slot));
        else return;
        p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,.25f,1.3f);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void craft(PrepareItemCraftEvent e){
        for(ItemStack item:e.getInventory().getMatrix())if(id(item,kitKey)!=null||id(item,tokenKey)!=null){e.getInventory().setResult(null);return;}
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof MarketMenu menu){
            e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player p)||e.getClick()!=ClickType.LEFT||e.getRawSlot()<0||e.getRawSlot()>=54)return;
            int slot=e.getRawSlot();
            // The same holder stays open; update contents only. Ignore clicks on a stale page.
            Page page=menu.page;
            Bukkit.getScheduler().runTask(plugin,()->{if(p.isOnline()&&p.getOpenInventory().getTopInventory().getHolder()==menu&&menu.page==page){safe(p,()->menuAction(p,menu,slot));drawMenu(p,menu);}});
            return;
        }
        // Migration: allow a player to recover an existing valid item from old
        // physical storage, but never deposit new tagged items or grant another copy.
        if(e.getWhoClicked() instanceof Player p&&!(e instanceof InventoryCreativeEvent)&&p.getGameMode()!=GameMode.CREATIVE
            &&e.getClickedInventory()==e.getView().getTopInventory()&&tagged(e.getCurrentItem())
            &&(e.getClick()==ClickType.LEFT||e.getClick()==ClickType.SHIFT_LEFT)
            &&(e.getCursor()==null||e.getCursor().getType().isAir())
            &&(e.getClickedInventory().getHolder() instanceof org.bukkit.block.Container
                ||e.getClickedInventory().getHolder() instanceof org.bukkit.block.DoubleChest
                ||e.getClickedInventory().getType()==InventoryType.ENDER_CHEST)){
            e.setCancelled(true);
            Set<UUID> seen=new HashSet<>();
            for(ItemStack item:p.getInventory().getContents()){UUID a=id(item,tokenKey),b=id(item,kitKey);if(a!=null)seen.add(a);if(b!=null)seen.add(b);}
            ItemStack restored=canonical(p,e.getCurrentItem(),seen);
            int slot=empty(p);
            if(restored==null){tell(p,"§cKopia, niewłaściwy właściciel lub zużyty przedmiot.");return;}
            if(slot<0){tell(p,"§cZwolnij miejsce w ekwipunku.");return;}
            e.setCurrentItem(null);p.getInventory().setItem(slot,restored);return;
        }
        if(e instanceof InventoryCreativeEvent)return;
        if(!(e.getWhoClicked() instanceof Player p))return;
        ItemStack hot=e.getHotbarButton()>=0?p.getInventory().getItem(e.getHotbarButton()):e.getClick()==ClickType.SWAP_OFFHAND?p.getInventory().getItemInOffHand():null;
        if(!tagged(e.getCurrentItem())&&!tagged(e.getCursor())&&!tagged(hot))return;
        boolean own=e.getClickedInventory() instanceof PlayerInventory;
        boolean outside=e.getRawSlot()==-999;
        boolean personal=Set.of(InventoryType.CRAFTING,InventoryType.CREATIVE).contains(e.getView().getTopInventory().getType());
        if((!own&&!outside)||e.getClick()==ClickType.MIDDLE||e.getClick()==ClickType.DOUBLE_CLICK||e.isShiftClick()&&!personal)e.setCancelled(true);
        if((outside||e.getClick()==ClickType.DROP||e.getClick()==ClickType.CONTROL_DROP)&&
            (id(e.getCurrentItem(),kitKey)!=null||id(e.getCursor(),kitKey)!=null))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void drag(InventoryDragEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof MarketMenu||
            tagged(e.getOldCursor())&&e.getRawSlots().stream().anyMatch(slot->slot<e.getView().getTopInventory().getSize()))e.setCancelled(true);
    }
    @EventHandler public void join(PlayerJoinEvent e){recover(e.getPlayer());}
    @EventHandler public void quit(PlayerQuitEvent e){stop(e.getPlayer(),true);holds.remove(e.getPlayer().getUniqueId());blockedHold.remove(e.getPlayer().getUniqueId());lastMachineClick.remove(e.getPlayer().getUniqueId());lastDealerClick.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void death(PlayerDeathEvent e){e.getEntity().getPersistentDataContainer().remove(blueberryKey);holds.remove(e.getEntity().getUniqueId());blockedHold.remove(e.getEntity().getUniqueId());e.getDrops().removeIf(i->id(i,kitKey)!=null);stop(e.getEntity(),true);}
    @EventHandler public void respawn(PlayerRespawnEvent e){if(jailed(e.getPlayer())&&jail!=null&&jail.location()!=null)e.setRespawnLocation(jail.location());}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void movement(PlayerMoveEvent e){
        if(!jailed(e.getPlayer())||internalTeleport.contains(e.getPlayer().getUniqueId())||e.getTo()==null)return;
        if(jail!=null&&!jail.near(e.getTo(),jailRadius()))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){
        if(jailed(e.getPlayer())&&!internalTeleport.contains(e.getPlayer().getUniqueId()))e.setCancelled(true);
    }
    private float progress(Station s,long now){
        return s.running?(float)Math.max(0,Math.min(1,1-(s.readyAt-now)/(Math.max(1,s.runSeconds)*1000.0))):0;
    }
    private void render(Station s,long now,boolean instant){
        float progress=progress(s,now);
        if(s.plant!=null&&s.plant.isValid()){
            float size=s.running?.17f+.85f*progress:s.prep>=2?.14f:.001f;
            s.plant.setInterpolationDuration(instant?0:8);s.plant.setInterpolationDelay(0);
            s.plant.setTransformation(new Transformation(new Vector3f(0,s.running?.13f+progress*.25f:s.prep>=2?.03f:0,0),new Quaternionf(),new Vector3f(size),new Quaternionf()));
        }
        if(s.soil!=null&&s.soil.isValid()){
            Material ground=s.prep>0?Material.COARSE_DIRT:Material.POLISHED_GRANITE;
            if(s.soil.getBlock().getMaterial()!=ground)s.soil.setBlock(ground.createBlockData());
        }
        if(s.core!=null&&s.core.isValid()&&s.kind!=Kind.POWER){
            if(Set.of(Kind.SCAN,Kind.BEAM,Kind.SEAL,Kind.PRESS).contains(s.kind)&&(instant||s.running)){
                float height=s.running&&now<s.readyAt?.80f+.095f*(float)Math.sin(now*.003):.88f;
                s.core.setInterpolationDuration(instant?0:8);s.core.setInterpolationDelay(0);
                s.core.setTransformation(new Transformation(new Vector3f(0,height-.78f,0),new Quaternionf(),new Vector3f(.58f,.08f,.62f),new Quaternionf()));
            }
            if(s.kind==Kind.REACTOR||s.kind==Kind.TANK2||s.kind==Kind.TANK3){
                float fill=s.running?.03f+progress*.65f:.03f;
                s.core.setInterpolationDuration(instant?0:8);s.core.setInterpolationDelay(0);
                s.core.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.56f,fill,.56f),new Quaternionf()));
            }
            Material mat=s.running&&now>=s.readyAt?Material.LIME_STAINED_GLASS:s.running?Material.MAGENTA_STAINED_GLASS:Material.GRAY_STAINED_GLASS;
            if(s.running&&now<s.readyAt)mat=switch(s.kind){
                case REACTOR->Material.LIGHT_BLUE_CONCRETE;case TANK2->Material.CYAN_CONCRETE;case TANK3->Material.PURPLE_CONCRETE;default->mat;};
            if(s.core.getBlock().getMaterial()!=mat)s.core.setBlock(mat.createBlockData());
        }
        if(s.status!=null&&s.status.isValid()){
            String line=s.kind==Kind.POWER?"§7Gotowe":s.running?(now>=s.readyAt?"§a§lODBIERZ":("§e"+((s.readyAt-now+999)/1000)+" s")):"§7PPM — "+(s.kind==Kind.PLANTER?(s.prep==0?"dodaj ziemię":s.prep==1?"dodaj nasiona":"dodaj wodę"):s.kind==Kind.ROLLER?" włóż krzak":s.kind==Kind.FINISHER?" włóż wsad":" uruchom");
            var component=COLORS.deserialize((s.kind==Kind.PLANTER||s.kind==Kind.ROLLER?"§a§l":"§d§l")+name(s.kind)+(s.hp<2||s.strikes>0?" §c"+(s.hp*4-s.strikes)+"/8":"")+"\n"+line);
            if(!component.equals(s.status.text()))s.status.text(component);
        }
    }
    private boolean struck(Player owner,Station s,long now){
        var attack=s.hit.getLastAttack();
        if(attack==null||s.lastAttack==attack.getTimestamp())return false;
        s.lastAttack=attack.getTimestamp();
        Player who=attack.getPlayer().getPlayer();
        if(who==null||who.equals(owner)||who.isDead()||!canSabotage(who)||jailed(who)||
           !who.hasPermission(USE)||!s.anchor.near(who.getLocation(),4)||now-s.lastDamage<450)return false;
        if(now<s.protectedUntil){tell(who,"§7Ochrona • "+((s.protectedUntil-now+999)/1000)+" s");return false;}
        s.lastDamage=now;s.version++;
        if(++s.strikes==4){s.hp--;s.strikes=0;}
        Location at=s.hit.getLocation();
        at.getWorld().playSound(at,Sound.BLOCK_ANVIL_HIT,.45f,.85f);
        at.getWorld().spawnParticle(Particle.CRIT,at.clone().add(0,.6,0),9,.19,.2,.19,.08);
        int left=s.hp*4-s.strikes;
        tell(who,"§c"+name(s.kind)+" • "+left+"/8");
        if(left==7||left==4||left==0)tell(owner,"§c"+who.getName()+" uderza w "+name(s.kind)+" • "+left+"/8");
        if(left>0)return false;
        at.getWorld().playSound(at,Sound.BLOCK_ANVIL_DESTROY,.55f,1);
        s.clear();return true;
    }
    private void pulse(){
        try{if(enabled())dealerSpawn();else if(!rendered.isEmpty())removeDealer();}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Dealer",ex);}
        long now=System.currentTimeMillis();
        for(Player p:Bukkit.getOnlinePlayers()){
            try{
                Long deadline=p.getPersistentDataContainer().get(blueberryKey,PersistentDataType.LONG);
                if(deadline!=null&&now>=deadline&&!p.isDead()){p.getPersistentDataContainer().remove(blueberryKey);p.setHealth(0);continue;}
                sanitize(p);
                if(jailed(p)){if(!jailEnabled()||jailUntil(p)<=now||jail==null||jail.location()==null){release(p);continue;}if(p.getGameMode()!=GameMode.ADVENTURE)setMode(p);if(!jail.near(p.getLocation(),jailRadius()))tp(p,jail);p.sendActionBar(COLORS.deserialize("§cAreszt §8| §f"+((jailUntil(p)-now+999)/1000)+" s"));continue;}
                Factory f=factories.get(p.getUniqueId());if(f==null)continue;
                if(!enabled()||!jobEnabled(f.job)){stop(p,true);continue;}
                if(p.getGameMode()!=GameMode.SURVIVAL||p.isDead()){stop(p,true);continue;}
                int working=0,ready=0;float best=0;
                for(var iterator=f.stations.iterator();iterator.hasNext();){
                    Station s=iterator.next();
                    if(s.running){if(now>=s.readyAt)ready++;else working++;best=Math.max(best,progress(s,now));}
                    if(!loaded(s.anchor.location()))continue;
                    if(s.hit==null||!s.hit.isValid()||s.parts.stream().anyMatch(x->!x.isValid())){s.clear();spawnStation(s);}
                    if(s.hit!=null&&struck(p,s,now)){iterator.remove();continue;}
                    render(s,now,false);
                    Location l=s.anchor.location();
                    if(s.running&&now<s.readyAt&&s.anchor.near(p.getLocation(),24)){
                        l.getWorld().spawnParticle(f.job==Job.COKE?Particle.ENCHANTMENT_TABLE:f.job==Job.LAB?Particle.WATER_SPLASH:s.kind==Kind.PLANTER?Particle.VILLAGER_HAPPY:Particle.SMOKE_NORMAL,l.clone().add(0,s.kind==Kind.PLANTER?.75:1.04,0),3,.14,.12,.14,.015);
                        if(s.kind!=Kind.PLANTER&&rng.nextInt(8)==0)l.getWorld().playSound(l,Sound.BLOCK_PISTON_CONTRACT,.16f,.8f);
                    }
                }
                f.bar.setTitle("§d"+jobName(f.job)+" §8| §ePracuje "+working+" §8| §aGotowe "+ready+" §8| §cRyzyko "+(jailEnabled()?raidChance(heat(p)):0)+"%");
                f.bar.setProgress(ready>0?1:working>0?best:0);
            }catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd odświeżenia czarnego rynku",ex);}
        }
    }
    private boolean enabled(){return plugin.getConfig().getBoolean("modules.rp",true);}
    private boolean jobEnabled(Job j){return plugin.getConfig().getBoolean("rp.jobs."+j.name().toLowerCase(Locale.ROOT),true);}
    private boolean jailEnabled(){return plugin.getConfig().getBoolean("rp.jail-enabled",true);}
    private void requireEnabled(){if(!enabled())throw new IllegalArgumentException("Czarny rynek jest wyłączony.");}
    private int cfg(String key,int def,int min,int max){return Math.max(min,Math.min(max,plugin.getConfig().getInt("rp."+key,def)));}
    private String kindKey(Kind k){return k.name().toLowerCase(Locale.ROOT);}
    private int basePrice(Kind k){return cfg("buy."+kindKey(k),RpRules.cost(k),1,1000000);}
    private int inputCost(Job j){return j==Job.GROW?basePrice(Kind.SOIL)+basePrice(Kind.SEED)+basePrice(Kind.WATER):basePrice(Kind.CELL)+(j==Job.LAB?basePrice(Kind.CATALYST):0);}
    private int defaultProfit(Job j){Kind k=product(j);return Math.max(1,Math.min(100000,cfg("sell."+kindKey(k),RpRules.sale(k),1,1000000)-inputCost(j)));}
    private int profit(Job j){return cfg("average."+j.name().toLowerCase(Locale.ROOT),defaultProfit(j),1,100000);}
    private int price(Kind k){
        int base=basePrice(k);
        // Keep retail above dealer buyback, even after changing job targets.
        return k==Kind.CRYSTAL||k==Kind.JOINT?retailPrice(base,salePrice(k)):base;
    }
    private int salePrice(Kind k){return switch(k){
        case ARTWORK,RELICBOX->RpRules.sale(k);case COKE->dealerPrice(inputCost(Job.COKE),profit(Job.COKE),false);
        case HERB->dealerPrice(inputCost(Job.GROW),profit(Job.GROW),false);
        case JOINT->dealerPrice(inputCost(Job.GROW),profit(Job.GROW),true);
        case CRYSTAL->dealerPrice(inputCost(Job.LAB),profit(Job.LAB),false);
        case MIST,SPARK->cfg("sell."+kindKey(k),RpRules.sale(k),1,1000000);
        default->0;
    };}
    private int machineSeconds(Kind k){return cfg("duration."+kindKey(k),RpRules.duration(k),1,3600);}
    private int raidChance(int completed){return Math.min(cfg("raid-max",20,0,100),cfg("raid-base",4,0,100)+Math.max(0,Math.min(8,completed))*cfg("raid-step",2,0,100));}
    public String activity(Player p){if(jailed(p))return "Areszt";Factory f=factories.get(p.getUniqueId());return f==null?null:jobName(f.job);}
    public long jailSeconds(Player p){return Math.max(0,(jailUntil(p)-System.currentTimeMillis()+999)/1000);}
    public void settingsChanged(){
        if(!enabled()){holds.clear();removeDealer();}
        for(Player p:Bukkit.getOnlinePlayers()){
            if(jailed(p)&&!jailEnabled())release(p);
            Factory f=factories.get(p.getUniqueId());if(f!=null&&(!enabled()||!jobEnabled(f.job)))stop(p,true);
            if(p.getOpenInventory().getTopInventory().getHolder() instanceof MarketMenu m){
                if(!enabled())p.closeInventory();else drawMenu(p,m);
            }
        }
    }
    public List<pl.gandus.snnc.admin.Option> adminOptions(boolean prices){
        var core=(pl.gandus.snnc.core.CorePlugin)plugin;List<pl.gandus.snnc.admin.Option> result=new ArrayList<>();
        if(prices){
            for(Job j:Job.values())result.add(core.numberOption("rp.average."+j.name().toLowerCase(Locale.ROOT),jobName(j)+" — zysk PLN/cykl",defaultProfit(j),1,100000));
            for(Kind k:Kind.values())if(shop(k)&&k!=Kind.CRYSTAL&&k!=Kind.JOINT)result.add(core.numberOption("rp.buy."+kindKey(k),"Sklep: "+name(k),RpRules.cost(k),1,1000000));
        }else{
            for(Job j:Job.values())result.add(core.booleanOption("rp.jobs."+j.name().toLowerCase(Locale.ROOT),jobName(j),true));
            for(Kind k:List.of(Kind.PLANTER,Kind.REACTOR,Kind.FINISHER,Kind.ROLLER,Kind.BEAM,Kind.PRESS,Kind.CUTTER,Kind.DRYER,Kind.TANK2,Kind.TANK3,Kind.PRISM,Kind.VAULT,Kind.SEAL))result.add(core.numberOption("rp.duration."+kindKey(k),name(k)+" — czas (s)",RpRules.duration(k),1,3600));
            result.add(core.booleanOption("rp.jail-enabled","Areszt i kontrole",true));
            result.add(core.numberOption("rp.jail-radius","Promień aresztu (bloki)",5,3,32));
            result.add(core.numberOption("rp.jail-seconds","Czas aresztu (s)",60,5,3600));
            result.add(core.numberOption("rp.jail-fine","Kara (PLN)",80,0,1000000));
            result.add(core.numberOption("rp.raid-base","Ryzyko podstawowe (%)",4,0,100));
            result.add(core.numberOption("rp.raid-step","Wzrost ryzyka (%)",2,0,100));
            result.add(core.numberOption("rp.raid-max","Maks. ryzyko (%)",20,0,100));
        }return result;
    }
    private boolean tagged(ItemStack st){
        if(st==null||!st.hasItemMeta())return false;
        var data=st.getItemMeta().getPersistentDataContainer();
        return data.has(tokenKey)||data.has(kitKey);
    }
    // The persistent ledger is the authority; the item NBT is only a reference.
    private ItemStack canonical(Player p,ItemStack st,Set<UUID> seen){
        if(!tagged(st))return st;
        UUID token=id(st,tokenKey);Token t=tokens.get(token);
        if(t!=null&&!ground.containsKey(token)&&t.owner.equals(p.getUniqueId())&&(material(t.kind)==st.getType()||t.kind==Kind.VAPE&&st.getType()==Material.BLAZE_ROD)&&seen.add(token))return item(t.kind,token,tokenKey);
        UUID kit=id(st,kitKey);Factory f=factories.get(p.getUniqueId());Kind k=f==null?null:f.kits.get(kit);
        if(k!=null&&material(k)==st.getType()&&seen.add(kit))return item(k,kit,kitKey);
        return null;
    }
    private void sanitize(Player p){
        Set<UUID> seen=new HashSet<>();PlayerInventory inv=p.getInventory();
        int held=inv.getHeldItemSlot();
        for(int n=-1;n<inv.getSize();n++){
            int i=n==-1?held:n;if(n==held)continue;
            ItemStack st=inv.getItem(i);if(!tagged(st))continue;
            ItemStack fixed=canonical(p,st,seen);if(!Objects.equals(st,fixed))inv.setItem(i,fixed);
        }
        ItemStack cursor=p.getItemOnCursor();if(tagged(cursor)){ItemStack fixed=canonical(p,cursor,seen);if(!Objects.equals(cursor,fixed))p.setItemOnCursor(fixed);}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void creativeClone(InventoryCreativeEvent e){
        if(!tagged(e.getCursor())||!(e.getWhoClicked() instanceof Player p))return;
        if(!Set.of(InventoryType.CRAFTING,InventoryType.CREATIVE).contains(e.getView().getTopInventory().getType())||
            !(e.getClickedInventory() instanceof PlayerInventory)&&e.getRawSlot()!=-999){e.setCancelled(true);return;}
        Set<UUID> seen=new HashSet<>();
        for(int i=0;i<p.getInventory().getSize();i++){
            if(e.getClickedInventory() instanceof PlayerInventory&&i==e.getSlot())continue;
            ItemStack item=p.getInventory().getItem(i);UUID a=id(item,tokenKey),b=id(item,kitKey);
            if(a!=null)seen.add(a);if(b!=null)seen.add(b);
        }
        // Creative sends individual slot changes. A request to put an existing
        // token in a different own slot is a MOVE, never a new copy.
        boolean destination=e.getClickedInventory() instanceof PlayerInventory&&e.getSlot()>=0&&e.getSlot()<p.getInventory().getSize();
        ItemStack fixed=canonical(p,e.getCursor(),destination?new HashSet<>():seen);
        if(fixed==null||e.getRawSlot()==-999&&id(fixed,kitKey)!=null){e.setCancelled(true);return;}
        if(destination){
            UUID token=id(fixed,tokenKey),kit=id(fixed,kitKey);
            for(int i=0;i<p.getInventory().getSize();i++)if(i!=e.getSlot()){
                ItemStack other=p.getInventory().getItem(i);
                if(token!=null&&token.equals(id(other,tokenKey))||kit!=null&&kit.equals(id(other,kitKey)))p.getInventory().setItem(i,null);
            }
        }
        e.setCursor(fixed);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void itemSpawn(org.bukkit.event.entity.ItemSpawnEvent e){
        ItemStack st=e.getEntity().getItemStack();if(!tagged(st))return;
        UUID token=id(st,tokenKey);
        if(!tokens.containsKey(token)){e.setCancelled(true);return;}
        UUID entity=e.getEntity().getUniqueId(),old=ground.putIfAbsent(token,entity);
        if(old!=null&&!old.equals(entity)){e.setCancelled(true);return;}
        try{save();}catch(RuntimeException ex){if(old==null)ground.remove(token);e.setCancelled(true);plugin.getLogger().log(Level.WARNING,"Nie zapisano upuszczenia",ex);}
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void despawn(org.bukkit.event.entity.ItemDespawnEvent e){
        UUID token=id(e.getEntity().getItemStack(),tokenKey);
        if(token!=null&&e.getEntity().getUniqueId().equals(ground.get(token))){
            Token old=tokens.remove(token);UUID entity=ground.remove(token);
            try{save();}catch(RuntimeException ex){if(old!=null)tokens.put(token,old);ground.put(token,entity);plugin.getLogger().log(Level.WARNING,"Nie zapisano zniknięcia przedmiotu",ex);}
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void frameLock(PlayerInteractEntityEvent e){
        if(e.getRightClicked() instanceof ItemFrame&&tagged(e.getHand()==EquipmentSlot.HAND?e.getPlayer().getInventory().getItemInMainHand():e.getPlayer().getInventory().getItemInOffHand()))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void merge(org.bukkit.event.entity.ItemMergeEvent e){if(tagged(e.getEntity().getItemStack())||tagged(e.getTarget().getItemStack()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void hopper(InventoryPickupItemEvent e){if(tagged(e.getItem().getItemStack()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void pickup(EntityPickupItemEvent e){
        ItemStack st=e.getItem().getItemStack();if(!tagged(st))return;
        if(!(e.getEntity() instanceof Player p)){e.setCancelled(true);return;}
        UUID token=id(st,tokenKey);Token t=tokens.get(token);
        if(t==null){e.setCancelled(true);e.getItem().remove();return;}
        if(!t.owner.equals(p.getUniqueId())||st.getType()!=material(t.kind)||e.getRemaining()!=0){e.setCancelled(true);return;}
        UUID entity=ground.get(token);
        if(entity!=null&&!entity.equals(e.getItem().getUniqueId())){e.setCancelled(true);e.getItem().remove();return;}
        if(Arrays.stream(p.getInventory().getContents()).anyMatch(x->token.equals(id(x,tokenKey)))||token.equals(id(p.getItemOnCursor(),tokenKey))){e.setCancelled(true);return;}
        if(st.getAmount()!=1){e.setCancelled(true);e.getItem().setItemStack(item(t.kind,token,tokenKey));}
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void picked(EntityPickupItemEvent e){
        UUID token=id(e.getItem().getItemStack(),tokenKey);
        if(token==null||!(e.getEntity() instanceof Player p))return;
        UUID old=ground.remove(token);
        try{save();}catch(RuntimeException ex){if(old!=null)ground.put(token,old);plugin.getLogger().log(Level.WARNING,"Nie zapisano podniesienia",ex);}
        Bukkit.getScheduler().runTask(plugin,()->{if(p.isOnline())sanitize(p);});
    }
    private Kind parseKind(String name){try{return Kind.valueOf(name.toUpperCase(Locale.ROOT));}catch(IllegalArgumentException ex){throw new IllegalArgumentException("Opcje: planter, roller, soil, seed, water, reactor, finisher, cell, catalyst, joint, crystal, vape, vape_red, vape_blue, blinker, blinker_borowka, cigarette.");}}
    public boolean command(CommandSender sender,String cmd,String[] a){
        try{
            Player p=player(sender);
            if(cmd.equals("rpadmin")){
                if(!p.hasPermission(ADMIN))throw new IllegalArgumentException("Brak uprawnień.");
                if(a.length==0)return false;
                if(a[0].equals("dealers")){tell(p,"Dealer główny "+(dealer!=null)+" • "+extra.keySet());return true;}
                if(!factories.isEmpty()&&Set.of("zone","dealer","deldealer","dealers","jail","exit").contains(a[0]))throw new IllegalArgumentException("Najpierw zakończ aktywne fabryki.");
                var previousDealers=new LinkedHashMap<>(extra);Anchor oldZone=zone,oldDealer=dealer,oldJail=jail,oldExit=exit;int oldRadius=radius;
                switch(a[0]){
                    case "zone"->{if(a.length!=2)return false;int r=Integer.parseInt(a[1]);if(r<8||r>1024)throw new IllegalArgumentException("Promień 8–1024.");zone=Anchor.of(p.getLocation());radius=r;}
                    case "dealer"->{
                        Anchor here=Anchor.of(p.getLocation());
                        String key=a.length==1?"main":a[1];
                        if(!"main".equals(key)&&dealer!=null&&dealer.near(p.getLocation(),1.5)||extra.entrySet().stream().anyMatch(pair->!pair.getKey().equals(key)&&pair.getValue().near(p.getLocation(),1.5)))throw new IllegalArgumentException("Za blisko innego dealera.");
                        if(a.length==1)dealer=here;
                        else if(a.length==2&&a[1].matches("[a-z0-9_-]{1,24}")&&!a[1].equals("main")&&(extra.size()<31||extra.containsKey(a[1])))extra.put(a[1],Anchor.of(p.getLocation()));
                        else throw new IllegalArgumentException("Podaj ID a-z, 0-9, _ lub - (limit 31 dodatkowych).");
                    }
                    case "deldealer"->{if(a.length!=2)return false;if(a[1].equals("main"))dealer=null;else if(extra.remove(a[1])==null)throw new IllegalArgumentException("Brak dealera.");}
                    case "jail"->{if(a.length!=1)return false;if(exit!=null&&exit.near(p.getLocation(),6))throw new IllegalArgumentException("Areszt musi być ponad 6 bloków od wyjścia.");jail=Anchor.of(p.getLocation());}
                    case "exit"->{if(a.length!=1)return false;if(jail!=null&&jail.near(p.getLocation(),6))throw new IllegalArgumentException("Wyjście musi być ponad 6 bloków od aresztu.");exit=Anchor.of(p.getLocation());}
                    case "raid"->{if(a.length!=2)return false;Player target=Bukkit.getPlayerExact(a[1]);if(target==null||!factories.containsKey(target.getUniqueId()))throw new IllegalArgumentException("Brak aktywnej fabryki gracza.");arrest(target);return true;}
                    case "release"->{if(a.length!=2)return false;Player target=Bukkit.getPlayerExact(a[1]);if(target==null||!jailed(target))throw new IllegalArgumentException("Gracz musi być online i w areszcie.");release(target);return true;}
                    default->{return false;}
                }
                try{save();}catch(RuntimeException ex){extra.clear();extra.putAll(previousDealers);zone=oldZone;dealer=oldDealer;jail=oldJail;exit=oldExit;radius=oldRadius;throw ex;}
                if(a[0].equals("dealer")||a[0].equals("deldealer"))removeDealer();tell(p,"§aZapisano punkt "+a[0]+".");return true;
            }
            if(!p.hasPermission(USE))throw new IllegalArgumentException("Brak uprawnień.");
            requireEnabled();
            if(a.length==0){openMenu(p);return true;}
            switch(a[0]){
                case "start"->{if(a.length!=2)return false;start(p,Job.valueOf(a[1].toUpperCase(Locale.ROOT)));}
                case "stop"->{if(a.length!=1)return false;if(jailed(p))throw new IllegalArgumentException("Poczekaj na koniec aresztu.");stop(p,true);tell(p,"§7Stanowiska usunięte. Wyprodukowane przedmioty zachowane.");}
                case "buy"->{if(a.length!=2)return false;purchase(p,parseKind(a[1]));}
                default->{return false;}
            }
        }catch(IllegalArgumentException ex){tell(sender,"§c"+ex.getMessage());}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd komendy czarnego rynku",ex);tell(sender,"§cOperacja nieudana.");}
        return true;
    }
    public List<String> complete(CommandSender sender,String cmd,String[] a){
        if(a.length==0)return List.of();List<String> choices=List.of();
        if(cmd.equals("rpadmin")&&sender.hasPermission(ADMIN)&&a.length==1)choices=List.of("zone","dealer","deldealer","dealers","jail","exit","release","raid");
        if(cmd.equals("czarnyrynek")&&sender.hasPermission(USE)){
            if(a.length==1)choices=List.of("start","stop","buy");
            if(a.length==2&&a[0].equals("start"))choices=List.of("lab","grow","coke");
            if(a.length==2&&a[0].equals("buy"))choices=List.of("cutter","dryer","tank2","tank3","prism","vault","beam","press","seal","planter","roller","soil","seed","water","reactor","finisher","cell","catalyst","joint","crystal","vape","vape_red","vape_blue","blinker","blinker_borowka","cigarette");
        }
        String pre=a[a.length-1].toLowerCase(Locale.ROOT);return choices.stream().filter(x->x.startsWith(pre)).toList();
    }
    public void disable(){ticker.cancel();holdTicker.cancel();holds.clear();blockedHold.clear();removeDealer();for(Player p:Bukkit.getOnlinePlayers())try{stop(p,true);}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Czyszczenie czarnego rynku",ex);}factories.values().forEach(f->{f.stations.forEach(Station::clear);f.bar.removeAll();});factories.clear();}
    private static boolean canSabotage(Player p){return p.getGameMode()==GameMode.SURVIVAL||p.getGameMode()==GameMode.CREATIVE;}
}
