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
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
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
    private static final int CAP=20000, KIT_CHARGE=15;
    private static final LegacyComponentSerializer COLORS=LegacyComponentSerializer.legacySection();
    private final JavaPlugin plugin;private final Economy economy;private final File file;
    private final NamespacedKey tokenKey,kitKey,previousKey,jailKey;
    private final Map<UUID,Token> tokens=new HashMap<>();
    private final Map<UUID,Factory> factories=new HashMap<>();
    private final Map<UUID,Long> cooldown=new HashMap<>(), lastMachineClick=new HashMap<>();
    private final Set<UUID> internalTeleport=new HashSet<>();
    private final Random rng=new Random();
    private final BukkitTask ticker;
    private Anchor zone,dealer,jail,exit;private int radius=32;
    private final List<Entity> dealerParts=new ArrayList<>();private Interaction dealerHit;
    private record Token(UUID owner,Kind kind){}
    private record Anchor(UUID world,double x,double y,double z){
        static Anchor of(Location l){return new Anchor(l.getWorld().getUID(),l.getX(),l.getY(),l.getZ());}
        Location location(){World w=Bukkit.getWorld(world);return w==null?null:new Location(w,x,y,z);}
        boolean near(Location l,double distance){Location a=location();return a!=null&&a.getWorld().equals(l.getWorld())&&a.distanceSquared(l)<=distance*distance;}
    }
    private static final class Station {
        final Kind kind;final Anchor anchor;final List<Entity> parts=new ArrayList<>();Interaction hit;TextDisplay status;ItemDisplay plant;BlockDisplay core;
        Station(Kind k,Location l){kind=k;anchor=Anchor.of(l);}
        void clear(){parts.forEach(Entity::remove);parts.clear();hit=null;status=null;plant=null;core=null;}
    }
    private static final class Factory {
        final Job job;final Map<Kind,Station> stations=new EnumMap<>(Kind.class);
        final Map<UUID,Kind> kits=new HashMap<>();final BossBar bar;
        int charges,completed;long readyAt; boolean running;
        Factory(Job job){this.job=job;bar=Bukkit.createBossBar("Podziemie",BarColor.PURPLE,BarStyle.SEGMENTED_10);}
    }
    public RpModule(JavaPlugin plugin,Economy economy){
        this.plugin=plugin;this.economy=economy;file=new File(plugin.getDataFolder(),"underworld.yml");
        tokenKey=new NamespacedKey(plugin,"rp_token");kitKey=new NamespacedKey(plugin,"rp_kit");previousKey=new NamespacedKey(plugin,"rp_mode");jailKey=new NamespacedKey(plugin,"rp_jail_until");
        load();Bukkit.getPluginManager().registerEvents(this,plugin);
        for(Player p:Bukkit.getOnlinePlayers())recover(p);
        ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::pulse,10,10);
    }
    private void tell(CommandSender p,String text){p.sendMessage("§5§lPodziemie §8» §r"+text);}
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
            zone=readAnchor(y,"zone");dealer=readAnchor(y,"dealer");jail=readAnchor(y,"jail");exit=readAnchor(y,"exit");radius=Math.max(8,Math.min(128,y.getInt("radius",32)));
            var sec=y.getConfigurationSection("tokens");
            if(sec!=null)for(String id:sec.getKeys(false))tokens.put(UUID.fromString(id),new Token(UUID.fromString(y.getString("tokens."+id+".owner")),Kind.valueOf(y.getString("tokens."+id+".kind"))));
            if(tokens.size()>CAP)throw new IllegalArgumentException("Za dużo tokenów");
        }catch(Exception e){throw new IllegalStateException("Nie wczytano underworld.yml; plik pozostawiono.",e);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();writeAnchor(y,"zone",zone);writeAnchor(y,"dealer",dealer);writeAnchor(y,"jail",jail);writeAnchor(y,"exit",exit);y.set("radius",radius);
        tokens.forEach((id,t)->{y.set("tokens."+id+".owner",t.owner.toString());y.set("tokens."+id+".kind",t.kind.name());});
        Path tmp=file.toPath().resolveSibling("underworld.yml.tmp");
        try{Files.createDirectories(file.toPath().getParent());y.save(tmp.toFile());try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}}
        catch(IOException e){throw new IllegalStateException("Zapis podziemia nieudany.",e);}
    }
    private long jailUntil(Player p){Long value=p.getPersistentDataContainer().get(jailKey,PersistentDataType.LONG);return value==null?0:value;}
    private boolean jailed(Player p){return jailUntil(p)>0;}
    private void setMode(Player p){
        if(!p.getPersistentDataContainer().has(previousKey,PersistentDataType.STRING))p.getPersistentDataContainer().set(previousKey,PersistentDataType.STRING,p.getGameMode().name());
        p.addScoreboardTag(TAG);p.setGameMode(GameMode.ADVENTURE);
        if(p.getGameMode()!=GameMode.ADVENTURE)throw new IllegalStateException("Nie można ustawić trybu pracy.");
    }
    private void restore(Player p){
        String mode=p.getPersistentDataContainer().get(previousKey,PersistentDataType.STRING);
        if(mode!=null){if(p.getGameMode()==GameMode.ADVENTURE)try{p.setGameMode(GameMode.valueOf(mode));}catch(IllegalArgumentException ex){p.setGameMode(GameMode.SURVIVAL);}p.getPersistentDataContainer().remove(previousKey);}
        p.removeScoreboardTag(TAG);
    }
    private void tp(Player p,Anchor a){
        Location l=a==null?null:a.location();if(l==null)return;
        internalTeleport.add(p.getUniqueId());try{p.teleport(l);}finally{internalTeleport.remove(p.getUniqueId());}
    }
    private void recover(Player p){
        cleanKits(p);
        if(jailed(p)){if(jailUntil(p)<=System.currentTimeMillis()||jail==null||jail.location()==null)release(p);else{setMode(p);tp(p,jail);}}
        else restore(p);
    }
    private void release(Player p){
        p.getPersistentDataContainer().remove(jailKey);restore(p);tp(p,exit);tell(p,"§aAreszt zakończony.");
    }
    private static Material material(Kind k){return switch(k){
        case POWER->Material.REDSTONE_BLOCK;case REACTOR->Material.IRON_BLOCK;case PLANTER->Material.FLOWER_POT;
        case CRYSTAL->Material.AMETHYST_SHARD;case HERB->Material.FERN;case VAPE->Material.BLAZE_ROD;
        case MIST->Material.LIGHT_BLUE_DYE;case SPARK->Material.PURPLE_DYE;};}
    private static String name(Kind k){return switch(k){
        case POWER->"Moduł zasilania";case REACTOR->"Reaktor RP";case PLANTER->"Moduł uprawy RP";
        case CRYSTAL->"Kryształ RP";case HERB->"Zioło RP";case VAPE->"E-papieros RP";case MIST->"Liquid mgła";case SPARK->"Liquid iskra";};}
    private ItemStack item(Kind k,UUID id,NamespacedKey key){
        ItemStack item=new ItemStack(material(k));ItemMeta meta=item.getItemMeta();
        meta.setDisplayName("§d"+name(k));meta.setLore(List.of("§7Przedmiot rozgrywki RP","§8Identyfikator serwerowy"));
        meta.getPersistentDataContainer().set(key,PersistentDataType.STRING,id.toString());item.setItemMeta(meta);return item;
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
        UUID id=UUID.randomUUID();tokens.put(id,new Token(p.getUniqueId(),k));
        try{save();}catch(RuntimeException e){tokens.remove(id);throw e;}
        p.getInventory().setItem(slot,item(k,id,tokenKey));return id;
    }
    private Token validate(Player p,ItemStack stack){
        UUID id=id(stack,tokenKey);Token t=tokens.get(id);
        if(t==null||!t.owner.equals(p.getUniqueId())||stack.getAmount()!=1||stack.getType()!=material(t.kind))throw new IllegalArgumentException("Nieważny przedmiot RP lub inny właściciel.");
        return t;
    }
    private Token consume(Player p,ItemStack stack){
        Token t=validate(p,stack);UUID id=id(stack,tokenKey);tokens.remove(id);
        try{save();}catch(RuntimeException ex){tokens.put(id,t);throw ex;}
        deleteCopies(p,id,tokenKey);return t;
    }
    private void purchase(Player p,Kind k){
        if(jailed(p))throw new IllegalArgumentException("Jesteś w areszcie.");
        int slot=empty(p);if(slot<0)throw new IllegalArgumentException("Zwolnij miejsce w ekwipunku.");
        if(kit(k)){
            Factory f=factories.get(p.getUniqueId());if(f==null)throw new IllegalArgumentException("Rozpocznij pracę.");
            if(k!=Kind.POWER&&k!=machine(f.job))throw new IllegalArgumentException("To maszyna innej pracy.");
            if(f.stations.containsKey(k)||f.kits.containsValue(k))throw new IllegalArgumentException("Masz już ten moduł.");
            economy.remove(p,cost(k));UUID token=UUID.randomUUID();f.kits.put(token,k);p.getInventory().setItem(slot,item(k,token,kitKey));
        }else{
            if(k!=Kind.VAPE&&k!=Kind.MIST&&k!=Kind.SPARK)throw new IllegalArgumentException("Ten produkt nie jest w sprzedaży.");
            economy.remove(p,cost(k));try{mint(p,k,slot);}catch(RuntimeException ex){economy.add(p,cost(k));throw ex;}
        }
        tell(p,"§aKupiono "+name(k)+" §7−"+cost(k)+" PLN.");
    }
    private void start(Player p,Job job){
        if(jailed(p)||factories.containsKey(p.getUniqueId())||p.getScoreboardTags().contains("snnc_job_active"))throw new IllegalArgumentException("Zakończ poprzednią pracę lub areszt.");
        for(String key:List.of("dino_praca","dino_tryb")){var o=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard().getObjective(key);if(o!=null&&o.getScore(p.getName()).getScore()>0)throw new IllegalArgumentException("Zakończ poprzednią pracę.");}
        if(zone==null||dealer==null||jail==null||exit==null||jail.location()==null||exit.location()==null)throw new IllegalArgumentException("Administrator musi skonfigurować strefę, dealera, areszt i wyjście.");
        if(!zone.near(p.getLocation(),radius)||p.isFlying()||p.getGameMode()==GameMode.SPECTATOR)throw new IllegalArgumentException("Stań w strefie podziemia na ziemi.");
        if(factories.size()>=32)throw new IllegalArgumentException("Limit 32 fabryk.");
        Factory f=new Factory(job);try{setMode(p);factories.put(p.getUniqueId(),f);f.bar.addPlayer(p);}
        catch(RuntimeException e){factories.remove(p.getUniqueId());f.bar.removeAll();restore(p);throw e;}
        tell(p,"§dKup moduł zasilania i "+name(machine(job))+". §7Postaw je PPM na ziemi, do 8 bloków od siebie.");
    }
    private void stop(Player p,boolean restoreMode){
        Factory f=factories.remove(p.getUniqueId());if(f!=null){f.stations.values().forEach(Station::clear);f.bar.removeAll();}cleanKits(p);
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
            if(s.kind==Kind.PLANTER){
                part(s,l,Material.OAK_PLANKS,-.4f,.12f,-.4f,.8f,.3f,.8f);
                part(s,l,Material.MOSS_BLOCK,-.35f,.39f,-.35f,.7f,.13f,.7f);
                s.plant=l.getWorld().spawn(l.clone().add(0,.70,0),ItemDisplay.class,d->{d.setPersistent(false);d.setItemStack(new ItemStack(Material.FERN));d.setBillboard(Display.Billboard.FIXED);d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.3f),new Quaternionf()));});s.parts.add(s.plant);
            }else{
                part(s,l,Material.IRON_BLOCK,-.35f,.12f,-.35f,.7f,.55f,.7f);
                s.core=part(s,l,s.kind==Kind.POWER?Material.REDSTONE_BLOCK:Material.PURPLE_STAINED_GLASS,-.23f,.67f,-.23f,.46f,.35f,.46f);
                part(s,l,Material.GRAY_CONCRETE,-.28f,1.02f,-.28f,.56f,.09f,.56f);
            }
            s.hit=l.getWorld().spawn(l,Interaction.class,d->{d.setPersistent(false);d.setInteractionWidth(.94f);d.setInteractionHeight(1.1f);d.setResponsive(true);});s.parts.add(s.hit);
            s.status=l.getWorld().spawn(l.clone().add(0,1.22,0),TextDisplay.class,d->{d.setPersistent(false);d.setBillboard(Display.Billboard.CENTER);d.setShadowed(true);d.setBackgroundColor(Color.fromARGB(0,0,0,0));d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.45f),new Quaternionf()));});s.parts.add(s.status);
        }catch(RuntimeException e){s.clear();throw e;}
    }
    private void place(Player p,ItemStack held,PlayerInteractEvent e,UUID token){
        Factory f=factories.get(p.getUniqueId());Kind k=f==null?null:f.kits.get(token);
        if(k==null||held.getAmount()!=1||held.getType()!=material(k))throw new IllegalArgumentException("Nieważny zestaw.");
        if(e.getClickedBlock()==null||e.getBlockFace()!=BlockFace.UP)throw new IllegalArgumentException("Kliknij górę pełnego bloku.");
        Block b=e.getClickedBlock();Location l=b.getLocation().add(.5,1.01,.5);
        if(!b.getType().isSolid()||!b.getRelative(0,1,0).isPassable()||!b.getRelative(0,2,0).isPassable()||zone==null||!zone.near(l,radius)||p.getLocation().distanceSquared(l)>25)throw new IllegalArgumentException("Brak wolnej powierzchni w strefie.");
        for(Factory other:factories.values())for(Station s:other.stations.values())if(s.anchor.near(l,1.1))throw new IllegalArgumentException("Miejsce zajęte.");
        if(f.stations.containsKey(k))throw new IllegalArgumentException("Moduł już stoi.");
        Station s=new Station(k,l);spawnStation(s);f.stations.put(k,s);f.kits.remove(token);deleteCopies(p,token,kitKey);
        tell(p,"§aRozstawiono "+name(k)+".");
    }
    private void machineClick(Player p,Factory f,Station s){
        if(s.kind==Kind.POWER){tell(p,"§7Zasilanie gotowe. Wkłady: §f"+f.charges);return;}
        if(f.running){tell(p,"§7Cykl już trwa.");return;}
        Station power=f.stations.get(Kind.POWER);Location l=s.anchor.location();
        if(power==null||l==null||!power.anchor.near(l,8)||!loaded(power.anchor.location()))throw new IllegalArgumentException("Postaw zasilanie do 8 bloków od maszyny.");
        if(f.charges<=0)throw new IllegalArgumentException("Kup wkład: /czarnyrynek buy cell.");
        f.charges--;f.readyAt=System.currentTimeMillis()+seconds(f.job)*1000L;f.running=true;
        tell(p,"§dCykl uruchomiony. Odbierz produkt po zakończeniu.");
    }
    private void collect(Player p,Factory f){
        int slot=empty(p);if(slot<0)throw new IllegalArgumentException("Zwolnij miejsce w ekwipunku.");
        mint(p,product(f.job),slot);f.running=false;f.readyAt=0;f.completed++;
        tell(p,"§aOdebrano "+name(product(f.job))+". §7Możesz sprzedać u dealera.");
        if(raid(f.completed,rng.nextInt(100)))arrest(p);
    }
    private void arrest(Player p){
        if(jail==null||jail.location()==null)return;
        Map<UUID,Token> confiscated=new HashMap<>();
        tokens.entrySet().removeIf(e->{boolean take=e.getValue().owner.equals(p.getUniqueId())&&contraband(e.getValue().kind);if(take)confiscated.put(e.getKey(),e.getValue());return take;});
        try{save();}catch(RuntimeException ex){tokens.putAll(confiscated);throw ex;}
        for(UUID id:confiscated.keySet())deleteCopies(p,id,tokenKey);
        int fine=fine(economy.balance(p));if(fine>0)economy.remove(p,fine);
        stop(p,false);p.getPersistentDataContainer().set(jailKey,PersistentDataType.LONG,System.currentTimeMillis()+60_000L);setMode(p);tp(p,jail);
        p.sendTitle("§c§lKONTROLA","§fAreszt: 60 s | kara "+fine+" PLN",5,50,10);p.playSound(p.getLocation(),Sound.ENTITY_IRON_GOLEM_HURT,.6f,.7f);
        tell(p,"§cZajęto stanowiska i kontrabandę. Kara "+fine+" PLN.");
    }
    private void dealerSpawn(){
        if(dealer==null||!loaded(dealer.location()))return;
        if(dealerHit!=null&&dealerHit.isValid()&&dealerParts.stream().allMatch(Entity::isValid))return;
        removeDealer();Location l=dealer.location();World w=l.getWorld();
        try{
            dealerParts.add(w.spawn(l,ArmorStand.class,a->{a.setPersistent(false);a.setInvulnerable(true);a.setGravity(false);a.setMarker(true);a.setArms(true);a.setBasePlate(false);a.getEquipment().setHelmet(new ItemStack(Material.PLAYER_HEAD));a.getEquipment().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));a.getEquipment().setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));a.getEquipment().setBoots(new ItemStack(Material.LEATHER_BOOTS));}));
            dealerHit=w.spawn(l,Interaction.class,d->{d.setPersistent(false);d.setInteractionWidth(.9f);d.setInteractionHeight(1.8f);d.setResponsive(true);});dealerParts.add(dealerHit);
            dealerParts.add(w.spawn(l.clone().add(0,2.1,0),TextDisplay.class,d->{d.setPersistent(false);d.setBillboard(Display.Billboard.CENTER);d.text(COLORS.deserialize("§5§lDealer\n§7Trzymaj towar i kliknij"));d.setShadowed(true);d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.45f),new Quaternionf()));}));
        }catch(RuntimeException ex){removeDealer();throw ex;}
    }
    private void removeDealer(){dealerParts.forEach(Entity::remove);dealerParts.clear();dealerHit=null;}
    private void sell(Player p){
        if(jailed(p))throw new IllegalArgumentException("Jesteś w areszcie.");
        ItemStack held=p.getInventory().getItemInMainHand();Token t=validate(p,held);int amount=sale(t.kind);
        if(amount<=0)throw new IllegalArgumentException("Dealer skupuje tylko kontrabandę RP.");
        if((long)economy.balance(p)+amount>Integer.MAX_VALUE)throw new IllegalArgumentException("Limit salda.");
        consume(p,held);economy.add(p,amount);tell(p,"§aSprzedano za "+amount+" PLN.");p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,.5f,1.2f);
    }
    private void smoke(Player p,boolean purple){
        Location l=p.getEyeLocation();org.bukkit.util.Vector v=l.getDirection();
        p.getWorld().spawnParticle(Particle.CLOUD,l.clone().add(v.clone().multiply(.7)),20,.15,.12,.15,.025);
        if(purple)p.getWorld().spawnParticle(Particle.SPELL_WITCH,l.clone().add(v.clone().multiply(.8)),9,.2,.13,.2,.01);
    }
    private void useProduct(Player p,ItemStack held){
        if(jailed(p))throw new IllegalArgumentException("Jesteś w areszcie.");
        Token t=validate(p,held);long now=System.currentTimeMillis();if(now<cooldown.getOrDefault(p.getUniqueId(),0L))throw new IllegalArgumentException("Odczekaj chwilę.");
        if(t.kind==Kind.VAPE){
            ItemStack liquid=null;Token found=null;
            for(ItemStack item:p.getInventory().getStorageContents()){UUID id=id(item,tokenKey);Token candidate=tokens.get(id);if(candidate!=null&&candidate.owner.equals(p.getUniqueId())&&(candidate.kind==Kind.MIST||candidate.kind==Kind.SPARK)&&item.getAmount()==1&&item.getType()==material(candidate.kind)){liquid=item;found=candidate;break;}}
            if(liquid==null)throw new IllegalArgumentException("Brak liquidu RP. Kup mist lub spark.");
            consume(p,liquid);smoke(p,found.kind==Kind.SPARK);
            p.addPotionEffect(new PotionEffect(found.kind==Kind.SPARK?PotionEffectType.GLOWING:PotionEffectType.SLOW_FALLING,100,0));cooldown.put(p.getUniqueId(),now+2500L);
        }else if(contraband(t.kind)){
            consume(p,held);smoke(p,t.kind==Kind.CRYSTAL);
            p.addPotionEffect(new PotionEffect(t.kind==Kind.CRYSTAL?PotionEffectType.CONFUSION:PotionEffectType.SLOW,120,0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,80,0));cooldown.put(p.getUniqueId(),now+8000L);
            tell(p,"§7Efekt wyłącznie w grze.");
        }else throw new IllegalArgumentException("Liquid używany jest z e-papierosem RP.");
    }
    private void safe(Player p,Runnable action){try{action.run();}catch(IllegalArgumentException e){tell(p,"§c"+e.getMessage());}catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"Błąd podziemia",e);tell(p,"§cOperacja nieudana.");}}
    @EventHandler(priority=EventPriority.HIGHEST) public void use(PlayerInteractEvent e){
        ItemStack item=e.getItem();UUID kit=id(item,kitKey),token=id(item,tokenKey);
        if(kit==null&&token==null)return;
        e.setUseItemInHand(Event.Result.DENY);e.setUseInteractedBlock(Event.Result.DENY);
        if(e.getHand()!=EquipmentSlot.HAND)return;
        if(e.getAction()!=Action.RIGHT_CLICK_AIR&&e.getAction()!=Action.RIGHT_CLICK_BLOCK)return;
        if(token!=null&&e.getAction()==Action.RIGHT_CLICK_BLOCK&&!e.getPlayer().isSneaking()){tell(e.getPlayer(),"§7Użyj PPM w powietrze lub kucając.");return;}
        if(!e.getPlayer().hasPermission(USE))return;
        safe(e.getPlayer(),()->{if(kit!=null)place(e.getPlayer(),item,e,kit);else useProduct(e.getPlayer(),item);});
    }
    private void interaction(PlayerInteractEntityEvent e){
        if(e.getHand()!=EquipmentSlot.HAND)return;Player p=e.getPlayer();Entity ent=e.getRightClicked();
        if(dealerHit!=null&&dealerHit.equals(ent)){e.setCancelled(true);if(p.hasPermission(USE)&&dealer.near(p.getLocation(),4))safe(p,()->sell(p));return;}
        for(var entry:factories.entrySet())for(Station s:entry.getValue().stations.values())if(ent.equals(s.hit)){
            e.setCancelled(true);if(!entry.getKey().equals(p.getUniqueId())||!p.hasPermission(USE)||!s.anchor.near(p.getLocation(),4))return;
            long tick=System.nanoTime();Long last=lastMachineClick.get(p.getUniqueId());if(last!=null&&tick-last<300_000_000L)return;lastMachineClick.put(p.getUniqueId(),tick);
            Factory f=entry.getValue();safe(p,()->{if(f.running&&System.currentTimeMillis()>=f.readyAt&&s.kind==machine(f.job))collect(p,f);else machineClick(p,f,s);});return;
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){interaction(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interactAt(PlayerInteractAtEntityEvent e){interaction(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void dealerArmor(PlayerArmorStandManipulateEvent e){if(dealerParts.contains(e.getRightClicked()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void placeBlock(BlockPlaceEvent e){if(id(e.getItemInHand(),kitKey)!=null||id(e.getItemInHand(),tokenKey)!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void drop(PlayerDropItemEvent e){if(id(e.getItemDrop().getItemStack(),kitKey)!=null)e.setCancelled(true);}
    private static final class MarketMenu implements InventoryHolder {
        Inventory inventory;
        @Override public Inventory getInventory(){return inventory;}
    }
    private ItemStack menuIcon(Material material,String title,String... lore){
        ItemStack i=new ItemStack(material);ItemMeta meta=i.getItemMeta();meta.setDisplayName(title);meta.setLore(List.of(lore));i.setItemMeta(meta);return i;
    }
    private void openMenu(Player p){
        MarketMenu m=new MarketMenu();m.inventory=Bukkit.createInventory(m,27,"§8Podziemie • Stanowiska i wyposażenie");
        for(int i=0;i<27;i++)m.inventory.setItem(i,menuIcon(Material.BLACK_STAINED_GLASS_PANE," "));
        m.inventory.setItem(1,menuIcon(Material.AMETHYST_SHARD,"§dLaboratorium RP","§7Rozpocznij pracę"));
        m.inventory.setItem(3,menuIcon(Material.FERN,"§aUprawa RP","§7Rozpocznij pracę"));
        m.inventory.setItem(13,menuIcon(Material.REDSTONE_BLOCK,"§cZasilanie","§f45 PLN"));
        m.inventory.setItem(10,menuIcon(Material.IRON_BLOCK,"§dReaktor RP","§f90 PLN"));
        m.inventory.setItem(16,menuIcon(Material.FLOWER_POT,"§aModuł uprawy","§f65 PLN"));
        m.inventory.setItem(11,menuIcon(Material.REDSTONE,"§eWkład do cyklu","§f15 PLN"));
        m.inventory.setItem(19,menuIcon(Material.BLAZE_ROD,"§bE-papieros RP","§f35 PLN"));
        m.inventory.setItem(20,menuIcon(Material.LIGHT_BLUE_DYE,"§bLiquid mgła","§f8 PLN"));
        m.inventory.setItem(21,menuIcon(Material.PURPLE_DYE,"§dLiquid iskra","§f8 PLN"));
        m.inventory.setItem(25,menuIcon(Material.BARRIER,"§cZakończ pracę","§7Maszyny i niewykorzystane wkłady znikną"));
        m.inventory.setItem(4,menuIcon(Material.GOLD_INGOT,"§aSaldo: "+economy.balance(p)+" PLN"));
        p.openInventory(m.inventory);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void craft(PrepareItemCraftEvent e){
        for(ItemStack item:e.getInventory().getMatrix())if(id(item,kitKey)!=null||id(item,tokenKey)!=null){e.getInventory().setResult(null);return;}
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof MarketMenu menu){
            e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player p)||e.getClick()!=ClickType.LEFT)return;
            String[] args=switch(e.getRawSlot()){
                case 1->new String[]{"start","lab"};case 3->new String[]{"start","grow"};case 10->new String[]{"buy","reactor"};case 11->new String[]{"buy","cell"};
                case 13->new String[]{"buy","power"};case 16->new String[]{"buy","planter"};case 19->new String[]{"buy","vape"};
                case 20->new String[]{"buy","mist"};case 21->new String[]{"buy","spark"};case 25->new String[]{"stop"};default->null;};
            if(args!=null)Bukkit.getScheduler().runTask(plugin,()->{if(p.isOnline()&&p.getOpenInventory().getTopInventory().getHolder()==menu){p.closeInventory();command(p,"czarnyrynek",args);}});
            return;
        }
        if(id(e.getCurrentItem(),kitKey)!=null||id(e.getCursor(),kitKey)!=null)e.setCancelled(true);
        if(e.getWhoClicked() instanceof Player p&&e.getHotbarButton()>=0&&id(p.getInventory().getItem(e.getHotbarButton()),kitKey)!=null)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof MarketMenu||id(e.getOldCursor(),kitKey)!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void swap(PlayerSwapHandItemsEvent e){if(id(e.getMainHandItem(),kitKey)!=null||id(e.getOffHandItem(),kitKey)!=null)e.setCancelled(true);}
    @EventHandler public void join(PlayerJoinEvent e){recover(e.getPlayer());}
    @EventHandler public void quit(PlayerQuitEvent e){stop(e.getPlayer(),true);cooldown.remove(e.getPlayer().getUniqueId());lastMachineClick.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void death(PlayerDeathEvent e){e.getDrops().removeIf(i->id(i,kitKey)!=null);stop(e.getEntity(),true);}
    @EventHandler public void respawn(PlayerRespawnEvent e){if(jailed(e.getPlayer())&&jail!=null&&jail.location()!=null)e.setRespawnLocation(jail.location());}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void movement(PlayerMoveEvent e){
        if(!jailed(e.getPlayer())||internalTeleport.contains(e.getPlayer().getUniqueId())||e.getTo()==null)return;
        if(jail!=null&&!jail.near(e.getTo(),5))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){
        if(jailed(e.getPlayer())&&!internalTeleport.contains(e.getPlayer().getUniqueId()))e.setCancelled(true);
    }
    private void pulse(){
        try{dealerSpawn();}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Dealer",ex);}
        long now=System.currentTimeMillis();
        for(Player p:Bukkit.getOnlinePlayers()){
            try{
                if(jailed(p)){if(jailUntil(p)<=now||jail==null||jail.location()==null){release(p);continue;}if(p.getGameMode()!=GameMode.ADVENTURE)setMode(p);if(!jail.near(p.getLocation(),5))tp(p,jail);p.sendActionBar(COLORS.deserialize("§cAreszt §8| §f"+((jailUntil(p)-now+999)/1000)+" s"));continue;}
                Factory f=factories.get(p.getUniqueId());if(f==null)continue;
                if(p.getGameMode()!=GameMode.ADVENTURE||p.isDead()){stop(p,true);continue;}
                for(Station s:f.stations.values()){
                    if(!loaded(s.anchor.location()))continue;
                    if(s.hit==null||!s.hit.isValid()||s.parts.stream().anyMatch(x->!x.isValid())){s.clear();spawnStation(s);}
                    if(s.kind==machine(f.job)){
                        float progress=f.running?(float)Math.max(0,Math.min(1,1-(f.readyAt-now)/(seconds(f.job)*1000.0))):0;
                        if(s.plant!=null&&s.plant.isValid()){
                            float size=.3f+.85f*progress;s.plant.setInterpolationDuration(8);s.plant.setInterpolationDelay(0);
                            s.plant.setTransformation(new Transformation(new Vector3f(0,progress*.18f,0),new Quaternionf(),new Vector3f(size),new Quaternionf()));
                        }
                        if(s.core!=null&&s.core.isValid()){
                            Material mat=f.running&&now>=f.readyAt?Material.LIME_STAINED_GLASS:f.running?Material.MAGENTA_STAINED_GLASS:Material.PURPLE_STAINED_GLASS;
                            if(s.core.getBlock().getMaterial()!=mat)s.core.setBlock(mat.createBlockData());
                        }
                        if(f.running&&now<f.readyAt&&s.anchor.near(p.getLocation(),24))s.anchor.location().getWorld().spawnParticle(s.kind==Kind.PLANTER?Particle.VILLAGER_HAPPY:Particle.SMOKE_NORMAL,s.anchor.location().add(0,1.05,0),3,.14,.12,.14,.015);
                    }
                    if(s.status!=null&&s.status.isValid())s.status.text(COLORS.deserialize("§d"+name(s.kind)+"\n§7"+(s.kind==Kind.POWER?"Wkłady: "+f.charges:f.running?(now>=f.readyAt?"§aOdbierz produkt":((f.readyAt-now+999)/1000)+" s"):"PPM — uruchom")));
                }
                f.bar.setTitle("§d"+f.job+" §8| §7Wkłady "+f.charges+" §8| §cRyzyko "+chance(f.completed+1)+"% §8| §f"+(f.running?now>=f.readyAt?"Odbierz":((f.readyAt-now+999)/1000)+" s":"Gotowość"));
                f.bar.setProgress(f.running?Math.max(0,Math.min(1,1-(f.readyAt-now)/(seconds(f.job)*1000.0))):1);
            }catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd odświeżenia RP",ex);}
        }
    }
    private Kind parseKind(String name){try{return Kind.valueOf(name.toUpperCase(Locale.ROOT));}catch(IllegalArgumentException ex){throw new IllegalArgumentException("Opcje: power, reactor, planter, cell, vape, mist, spark.");}}
    public boolean command(CommandSender sender,String cmd,String[] a){
        try{
            Player p=player(sender);
            if(cmd.equals("rpadmin")){
                if(!p.hasPermission(ADMIN))throw new IllegalArgumentException("Brak uprawnień.");
                if(a.length==0)return false;
                if(!factories.isEmpty()&&Set.of("zone","dealer","jail","exit").contains(a[0]))throw new IllegalArgumentException("Najpierw zakończ aktywne fabryki.");
                Anchor oldZone=zone,oldDealer=dealer,oldJail=jail,oldExit=exit;int oldRadius=radius;
                switch(a[0]){
                    case "zone"->{if(a.length!=2)return false;int r=Integer.parseInt(a[1]);if(r<8||r>128)throw new IllegalArgumentException("Promień 8–128.");zone=Anchor.of(p.getLocation());radius=r;}
                    case "dealer"->{if(a.length!=1)return false;dealer=Anchor.of(p.getLocation());}
                    case "jail"->{if(a.length!=1)return false;if(exit!=null&&exit.near(p.getLocation(),6))throw new IllegalArgumentException("Areszt musi być ponad 6 bloków od wyjścia.");jail=Anchor.of(p.getLocation());}
                    case "exit"->{if(a.length!=1)return false;if(jail!=null&&jail.near(p.getLocation(),6))throw new IllegalArgumentException("Wyjście musi być ponad 6 bloków od aresztu.");exit=Anchor.of(p.getLocation());}
                    case "raid"->{if(a.length!=2)return false;Player target=Bukkit.getPlayerExact(a[1]);if(target==null||!factories.containsKey(target.getUniqueId()))throw new IllegalArgumentException("Brak aktywnej fabryki gracza.");arrest(target);return true;}
                    case "release"->{if(a.length!=2)return false;Player target=Bukkit.getPlayerExact(a[1]);if(target==null||!jailed(target))throw new IllegalArgumentException("Gracz musi być online i w areszcie.");release(target);return true;}
                    default->{return false;}
                }
                try{save();}catch(RuntimeException ex){zone=oldZone;dealer=oldDealer;jail=oldJail;exit=oldExit;radius=oldRadius;throw ex;}
                if(a[0].equals("dealer"))removeDealer();tell(p,"§aZapisano punkt "+a[0]+".");return true;
            }
            if(!p.hasPermission(USE))throw new IllegalArgumentException("Brak uprawnień.");
            if(a.length==0){openMenu(p);return true;}
            switch(a[0]){
                case "start"->{if(a.length!=2)return false;start(p,Job.valueOf(a[1].toUpperCase(Locale.ROOT)));}
                case "stop"->{if(a.length!=1)return false;if(jailed(p))throw new IllegalArgumentException("Poczekaj na koniec aresztu.");stop(p,true);tell(p,"§7Stanowiska usunięte. Wyprodukowane przedmioty zachowane.");}
                case "buy"->{if(a.length!=2)return false;if(a[1].equals("cell")){
                    Factory f=factories.get(p.getUniqueId());if(f==null||jailed(p)||f.charges>=10)throw new IllegalArgumentException("Potrzebujesz aktywnej fabryki (limit 10 wkładów).");
                    economy.remove(p,KIT_CHARGE);f.charges++;tell(p,"§aKupiono wkład za "+KIT_CHARGE+" PLN.");
                }else purchase(p,parseKind(a[1]));}
                default->{return false;}
            }
        }catch(IllegalArgumentException ex){tell(sender,"§c"+ex.getMessage());}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd komendy RP",ex);tell(sender,"§cOperacja nieudana.");}
        return true;
    }
    public List<String> complete(CommandSender sender,String cmd,String[] a){
        if(a.length==0)return List.of();List<String> choices=List.of();
        if(cmd.equals("rpadmin")&&sender.hasPermission(ADMIN)&&a.length==1)choices=List.of("zone","dealer","jail","exit","release","raid");
        if(cmd.equals("czarnyrynek")&&sender.hasPermission(USE)){
            if(a.length==1)choices=List.of("start","stop","buy");
            if(a.length==2&&a[0].equals("start"))choices=List.of("lab","grow");
            if(a.length==2&&a[0].equals("buy"))choices=List.of("power","reactor","planter","cell","vape","mist","spark");
        }
        String pre=a[a.length-1].toLowerCase(Locale.ROOT);return choices.stream().filter(x->x.startsWith(pre)).toList();
    }
    public void disable(){ticker.cancel();removeDealer();for(Player p:Bukkit.getOnlinePlayers())try{stop(p,true);}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Czyszczenie RP",ex);}factories.values().forEach(f->{f.stations.values().forEach(Station::clear);f.bar.removeAll();});factories.clear();}
}
