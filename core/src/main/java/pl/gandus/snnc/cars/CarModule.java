package pl.gandus.snnc.cars;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import pl.gandus.snnc.admin.Option;
import pl.gandus.snnc.core.CorePlugin;
import pl.gandus.snnc.economy.Economy;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static pl.gandus.snnc.cars.CarRules.*;

/** Vanilla horse steering and collision, custom display models, UUID-owned garage. */
public final class CarModule implements Listener {
    private static final String USE="snnc.cars.use",ADMIN="snnc.cars.admin";
    private static final int CAP=20000, ACTIVE_CAP=24;
    private static final int[] SLOTS={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
    private final CorePlugin plugin;private final Economy economy;private final File file;private final NamespacedKey entityKey;
    private final Map<UUID,Car> cars=new LinkedHashMap<>();
    private final Map<UUID,Ride> rides=new HashMap<>();
    private final Map<UUID,Long> clicks=new HashMap<>();
    private final BukkitTask ticker;private int clock;private boolean dirty,spawning;
    private enum Page{SHOP,GARAGE,ADMIN}
    private static final class Car{
        final UUID id,owner;final String ownerName;final Model model;double fuel,condition;
        Car(UUID id,UUID owner,String ownerName,Model model,double fuel,double condition){this.id=id;this.owner=owner;this.ownerName=ownerName;this.model=model;this.fuel=fuel;this.condition=condition;}
    }
    private record Part(BlockDisplay display,Vector3f offset,Vector3f size){}
    private static final class Ride{
        final Car car;Horse horse;Interaction hit;final List<Part> parts=new ArrayList<>();
        Location last,visual;double kmh,attr=.06;int crashCooldown,parkedTicks;boolean driving;
        Ride(Car c){car=c;}
    }
    private static final class Menu implements InventoryHolder {
        final UUID owner;final Page type;final Inventory inventory;int page;boolean pending;
        final Map<Integer,String> items=new HashMap<>();
        Menu(Player p,Page type){owner=p.getUniqueId();this.type=type;inventory=Bukkit.createInventory(this,54,switch(type){case SHOP->"§8Salon §8| §bJędrzejowice";case GARAGE->"§8Garaż §8| §bTwoje auta";case ADMIN->"§8Administracja §8| §bPojazdy";});}
        @Override public Inventory getInventory(){return inventory;}
    }
    public CarModule(CorePlugin plugin,Economy economy){
        this.plugin=plugin;this.economy=economy;file=new File(plugin.getDataFolder(),"vehicles.yml");entityKey=new NamespacedKey(plugin,"car_entity");
        load();for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(e.getPersistentDataContainer().has(entityKey))e.remove();
        Bukkit.getPluginManager().registerEvents(this,plugin);ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::tick,1,1);
    }
    private boolean enabled(){return plugin.getConfig().getBoolean("modules.cars",true);}
    private boolean salon(){return enabled()&&plugin.getConfig().getBoolean("cars.salon-enabled",true);}
    private int cfg(String path,int def,int min,int max){return Math.max(min,Math.min(max,plugin.getConfig().getInt("cars."+path,def)));}
    private int price(Model m){return cfg("models."+m.key()+".price",m.price,1,100000000);}
    private int speed(Model m){return cfg("models."+m.key()+".speed",m.speed,10,90);}
    private boolean available(Model m){return plugin.getConfig().getBoolean("cars.models."+m.key()+".enabled",true);}
    private static void tell(CommandSender p,String msg){p.sendMessage("§b§lPojazdy §8» §r"+msg);}
    private void load(){
        if(!file.exists())return;
        try{
            YamlConfiguration y=new YamlConfiguration();y.load(file);var sec=y.getConfigurationSection("cars");
            if(sec!=null)for(String id:sec.getKeys(false)){
                String k="cars."+id+".";UUID uuid=UUID.fromString(id),owner=UUID.fromString(y.getString(k+"owner"));Model model=Model.valueOf(y.getString(k+"model"));
                cars.put(uuid,new Car(uuid,owner,y.getString(k+"owner-name",owner.toString()),model,clamp(y.getDouble(k+"fuel",model.tank),0,model.tank),clamp(y.getDouble(k+"condition",100),0,100)));
            }
            if(cars.size()>CAP)throw new IOException("Limit pojazdów przekroczony.");
        }catch(Exception ex){throw new IllegalStateException("Nie odczytano vehicles.yml; plik pozostawiono.",ex);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();
        cars.forEach((id,c)->{String k="cars."+id+".";y.set(k+"owner",c.owner.toString());y.set(k+"owner-name",c.ownerName);y.set(k+"model",c.model.name());y.set(k+"fuel",c.fuel);y.set(k+"condition",c.condition);});
        Path tmp=file.toPath().resolveSibling("vehicles.yml.tmp");
        try{Files.createDirectories(file.toPath().getParent());y.save(tmp.toFile());try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}dirty=false;}
        catch(IOException ex){throw new IllegalStateException("Nie zapisano pojazdów.",ex);}
    }
    private void safeSave(){try{save();}catch(RuntimeException ex){dirty=true;plugin.getLogger().warning(ex.toString());}}
    private void requireUse(Player p){if(!enabled()||!p.hasPermission(USE))throw new IllegalArgumentException("Pojazdy są niedostępne.");}
    private void requireOwner(Player p,Car c){if(c==null||!c.owner.equals(p.getUniqueId()))throw new IllegalArgumentException("To nie jest Twój samochód.");}
    private Ride active(Car c){Ride r=rides.get(c.owner);return r!=null&&r.car.id.equals(c.id)?r:null;}
    private String shortId(Car c){return c.id.toString().substring(0,8);}
    private void purchase(Player p,Model m){
        requireUse(p);if(!salon()||!available(m))throw new IllegalArgumentException("Model niedostępny.");
        if(cars.size()>=CAP||cars.values().stream().filter(c->c.owner.equals(p.getUniqueId())).count()>=cfg("max-owned",8,1,28))throw new IllegalArgumentException("Limit samochodów.");
        int price=price(m);economy.remove(p,price);UUID id=UUID.randomUUID();Car c=new Car(id,p.getUniqueId(),p.getName(),m,m.tank,100);cars.put(id,c);
        try{save();}catch(RuntimeException e){cars.remove(id);economy.add(p,price);throw e;}
        tell(p,"§aKupiono "+m.title+" za "+price+" PLN. §7Otwórz /garaz.");
        p.playSound(p.getLocation(),Sound.ENTITY_PLAYER_LEVELUP,.5f,1.3f);
    }
    private void service(Player p,Car c,boolean repair){
        requireUse(p);requireOwner(p,c);if(active(c)!=null)throw new IllegalArgumentException("Najpierw zaparkuj samochód w garażu.");
        double old=repair?c.condition:c.fuel;int amount=repair?cost(100-c.condition,cfg("repair-price",12,0,100000)):cost(c.model.tank-c.fuel,cfg("fuel-price",8,0,100000));
        if((repair?100:c.model.tank)-old<.0001){tell(p,"§7Nie wymaga obsługi.");return;}
        if(amount>0)economy.remove(p,amount);if(repair)c.condition=100;else c.fuel=c.model.tank;
        try{save();}catch(RuntimeException ex){if(repair)c.condition=old;else c.fuel=old;if(amount>0)economy.add(p,amount);throw ex;}
        tell(p,"§a"+(repair?"Naprawiono":"Zatankowano")+" za "+amount+" PLN.");
    }
    private static boolean loaded(Location l){return l.getWorld()!=null&&l.getWorld().isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4);}
    private static boolean safeBlock(Location l){return loaded(l)&&l.getWorld().getWorldBorder().isInside(l)&&l.getBlockY()>=l.getWorld().getMinHeight()&&l.getBlockY()<l.getWorld().getMaxHeight()&&l.getBlock().isPassable()&&!l.getBlock().isLiquid();}
    private boolean spawnClear(Location l,Player p){
        if(!loaded(l)||!l.clone().subtract(0,.15,0).getBlock().getType().isSolid())return false;
        for(double x:new double[]{-.7,.7})for(double z:new double[]{-1,1}){
            Location ground=l.clone().add(x,-.1,z);if(!loaded(ground)||!ground.getBlock().getType().isSolid())return false;
        }
        // Conservative square includes the complete model during a turn.
        for(double x=-1.25;x<=1.26;x+=.5)for(double z=-1.25;z<=1.26;z+=.5)for(double y=.05;y<2;y+=.75)
            if(!safeBlock(l.clone().add(x,y,z)))return false;
        for(Entity e:l.getWorld().getNearbyEntities(l,1.6,1.2,1.6))if(e instanceof LivingEntity&&e!=p||e instanceof Interaction&&e.getPersistentDataContainer().has(entityKey))return false;
        return l.distanceSquared(p.getLocation())>4;
    }
    private Location spawnPoint(Player p){
        Location base=p.getLocation();Vector f=new Location(base.getWorld(),0,0,0,base.getYaw(),0).getDirection();if(f.lengthSquared()<.001)f=new Vector(0,0,1);f.normalize();
        for(double distance:new double[]{3.5,4.5,5.5})for(int dy:new int[]{0,1,-1}){
            Location l=base.clone().add(f.clone().multiply(distance));l.setY(Math.floor(base.getY())+dy);l.setPitch(0);
            if(spawnClear(l,p))return l;
        }
        throw new IllegalArgumentException("Brak wolnego, płaskiego miejsca przed graczem (3×3).");
    }
    private void mark(Entity e,Car c){e.getPersistentDataContainer().set(entityKey,PersistentDataType.STRING,c.id.toString());e.setPersistent(false);e.setInvulnerable(true);}
    private void part(Ride r,Material material,float x,float y,float z,float sx,float sy,float sz,boolean light){
        BlockDisplay d=r.horse.getWorld().spawn(r.horse.getLocation(),BlockDisplay.class,e->{mark(e,r.car);e.setBlock(material.createBlockData());e.setInterpolationDuration(2);e.setViewRange(1.2f);e.setShadowRadius(0);if(light)e.setBrightness(new Display.Brightness(15,15));});
        r.parts.add(new Part(d,new Vector3f(x,y,z),new Vector3f(sx,sy,sz)));
    }
    private void buildModel(Ride r){
        Model m=r.car.model;Material paint=switch(m){case CITY->Material.YELLOW_CONCRETE;case SEDAN->Material.LIGHT_BLUE_CONCRETE;case SUV->Material.GREEN_CONCRETE;case SPORT->Material.RED_CONCRETE;case SUPER->Material.ORANGE_CONCRETE;case VAN->Material.WHITE_CONCRETE;};
        float length=m==Model.VAN?1.43f:m==Model.CITY?1.15f:1.32f;
        float roof=m==Model.SUV||m==Model.VAN?1.35f:1.14f;
        part(r,paint,-.73f,.30f,-length,1.46f,.48f,length*2,false);
        part(r,Material.GRAY_CONCRETE,-.68f,.18f,-length,1.36f,.15f,length*2,false);
        part(r,Material.BLACK_STAINED_GLASS,-.64f,.78f,-.58f,1.28f,roof-.65f,1.10f,false);
        part(r,paint,-.68f,roof,-.62f,1.36f,.12f,1.18f,false);
        if(m==Model.VAN)part(r,paint,-.68f,.78f,-length,1.36f,.65f,.7f,false);
        if(m==Model.SPORT||m==Model.SUPER)part(r,Material.BLACK_CONCRETE,-.68f,.93f,-length,1.36f,.11f,.24f,false);
        for(float x:new float[]{-.86f,.60f})for(float z:new float[]{-length+.2f,length-.63f})
            part(r,Material.BLACK_CONCRETE,x,.04f,z,.26f,.49f,.45f,false);
        for(float x:new float[]{-.65f,.29f}){
            part(r,Material.SEA_LANTERN,x,.49f,length-.03f,.36f,.19f,.065f,true);
            part(r,Material.REDSTONE_BLOCK,x,.48f,-length-.035f,.36f,.17f,.065f,true);
        }
        part(r,Material.IRON_BLOCK,-.27f,.37f,length+.035f,.54f,.11f,.045f,false);
        r.hit=r.horse.getWorld().spawn(r.horse.getLocation(),Interaction.class,e->{mark(e,r.car);e.setInteractionWidth(1.8f);e.setInteractionHeight(1.4f);e.setResponsive(true);});
        updateModel(r,true);
    }
    private void updateModel(Ride r,boolean force){
        Location l=r.horse.getLocation();Location old=r.visual;
        if(!force&&old!=null&&old.getWorld().equals(l.getWorld())&&old.distanceSquared(l)<.0004&&Math.abs(old.getYaw()-l.getYaw())<.7)return;
        Quaternionf q=new Quaternionf().rotateY((float)-Math.toRadians(l.getYaw()));Location anchor=l.clone();anchor.setYaw(0);anchor.setPitch(0);
        for(Part part:r.parts){
            if(!part.display.isValid())throw new IllegalStateException("Brak elementu modelu.");
            part.display.teleport(anchor);
            part.display.setInterpolationDelay(0);
            part.display.setTransformation(new Transformation(new Vector3f(part.offset).rotate(q),new Quaternionf(q),new Vector3f(part.size),new Quaternionf()));
        }
        if(r.hit==null||!r.hit.isValid())throw new IllegalStateException("Brak hitboxa.");
        r.hit.teleport(anchor);r.visual=l;
    }
    private void spawn(Player p,Car c){
        requireUse(p);requireOwner(p,c);
        if(p.isDead()||p.getGameMode()==GameMode.SPECTATOR||p.isInsideVehicle()||p.getScoreboardTags().contains("snnc_job_active")||p.getScoreboardTags().contains("snnc_rp_active"))throw new IllegalArgumentException("Nie możesz teraz przywołać samochodu.");
        Ride existing=rides.get(p.getUniqueId());if(existing!=null){
            if(existing.car==c&&existing.horse.isValid()&&existing.horse.getWorld().equals(p.getWorld())&&existing.horse.getLocation().distanceSquared(p.getLocation())<25){mount(p,existing);return;}
            throw new IllegalArgumentException("Masz już przywołane auto. /auto park");
        }
        if(rides.size()>=cfg("max-active",16,1,ACTIVE_CAP))throw new IllegalArgumentException("Limit aktywnych samochodów.");
        if(!canDrive(c.fuel,c.condition))throw new IllegalArgumentException("Najpierw zatankuj lub napraw pojazd.");
        Location l=spawnPoint(p);Ride r=new Ride(c);
        spawning=true;try{
            r.horse=l.getWorld().spawn(l,Horse.class,h->{
                mark(h,c);h.setAdult();h.setAgeLock(true);h.setTamed(true);h.setOwner(p);h.setAI(false);h.setSilent(true);h.setRemoveWhenFarAway(false);h.setBreed(false);h.setInvisible(true);
                h.getInventory().setSaddle(new ItemStack(Material.SADDLE));h.setJumpStrength(0);
                h.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED).setBaseValue(.06);
            });
            r.last=r.horse.getLocation();buildModel(r);rides.put(c.owner,r);
            tell(p,"§aSamochód przywołany. Kliknij PPM lub wpisz /auto enter, aby wsiąść.");
        }catch(RuntimeException ex){rides.remove(c.owner);destroy(r);throw ex;}finally{spawning=false;}
    }
    private void mount(Player p,Ride r){
        requireUse(p);requireOwner(p,r.car);
        if(p.isInsideVehicle()||p.isDead()||p.getGameMode()==GameMode.SPECTATOR||p.getScoreboardTags().contains("snnc_job_active")||p.getScoreboardTags().contains("snnc_rp_active")||!r.horse.isValid()||r.horse.getWorld()!=p.getWorld()||r.horse.getLocation().distanceSquared(p.getLocation())>25)throw new IllegalArgumentException("Podejdź do swojego samochodu.");
        if(!r.horse.getPassengers().isEmpty())throw new IllegalArgumentException("Pojazd jest zajęty.");
        if(!canDrive(r.car.fuel,r.car.condition))throw new IllegalArgumentException("Brak paliwa lub awaria. /auto park");
        r.horse.setAI(true);r.attr=.06;r.horse.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED).setBaseValue(r.attr);
        if(!r.horse.addPassenger(p)){r.horse.setAI(false);throw new IllegalArgumentException("Nie można wsiąść.");}
        r.parkedTicks=0;r.driving=true;r.last=r.horse.getLocation();tell(p,"§7WASD — jazda, mysz — kierunek, Shift — wysiądź.");
        p.playSound(p.getLocation(),Sound.BLOCK_PISTON_EXTEND,.4f,.55f);
    }
    private void destroy(Ride r){
        if(r.horse!=null){r.horse.eject();r.horse.remove();}
        if(r.hit!=null)r.hit.remove();for(Part part:r.parts)part.display.remove();r.parts.clear();
    }
    private void park(UUID owner,boolean announce){
        Ride r=rides.remove(owner);if(r==null)return;destroy(r);dirty=true;safeSave();
        Player p=Bukkit.getPlayer(owner);if(announce&&p!=null)tell(p,"§7"+r.car.model.title+" wrócił do garażu.");
    }
    private Ride byEntity(Entity e){
        if(e==null)return null;String id=e.getPersistentDataContainer().get(entityKey,PersistentDataType.STRING);if(id==null)return null;
        for(Ride r:rides.values())if(r.car.id.toString().equals(id)&&(e.equals(r.horse)||e.equals(r.hit)||r.parts.stream().anyMatch(part->e.equals(part.display))))return r;return null;
    }
    private boolean blockedAhead(Location l){
        Vector direction=l.getDirection().setY(0);if(direction.lengthSquared()<.001)return false;
        Location front=l.clone().add(direction.normalize().multiply(1.3)).add(0,.5,0);
        return loaded(front)&&!front.getBlock().isPassable();
    }
    private void tick(){
        clock++;
        for(Ride r:new ArrayList<>(rides.values()))try{
            Player p=Bukkit.getPlayer(r.car.owner);
            if(!enabled()||p==null||!p.isOnline()||!p.hasPermission(USE)||p.isDead()||r.horse==null||!r.horse.isValid()||p.getGameMode()==GameMode.SPECTATOR||p.getScoreboardTags().contains("snnc_job_active")||p.getScoreboardTags().contains("snnc_rp_active")){park(r.car.owner,false);continue;}
            Location l=r.horse.getLocation();
            if(!loaded(l)||l.getWorld()!=p.getWorld()||l.distanceSquared(p.getLocation())>96*96||l.getBlock().isLiquid()||l.clone().add(0,.7,0).getBlock().isLiquid()||!l.getWorld().getWorldBorder().isInside(l)||l.getY()<l.getWorld().getMinHeight()+1){park(r.car.owner,true);continue;}
            for(Entity passenger:new ArrayList<>(r.horse.getPassengers()))if(!passenger.equals(p))r.horse.removePassenger(passenger);
            boolean driver=r.horse.getPassengers().contains(p);
            if(!driver){
                if(r.driving){r.driving=false;r.horse.setAI(false);r.horse.setVelocity(new Vector());r.kmh=0;dirty=true;safeSave();}
                if(++r.parkedTicks>20*cfg("park-timeout",120,10,1800)){park(r.car.owner,true);continue;}
                r.last=l;if(clock%2==0)updateModel(r,false);continue;
            }
            r.driving=true;r.parkedTicks=0;
            double distance=r.last==null||r.last.getWorld()!=l.getWorld()?0:Math.hypot(l.getX()-r.last.getX(),l.getZ()-r.last.getZ());
            r.last=l;
            if(distance>8){park(r.car.owner,true);tell(p,"§cZatrzymano pojazd po nienaturalnym przemieszczeniu.");continue;}
            double measured=distance*72,previous=r.kmh;r.kmh=previous*.65+measured*.35;
            if(distance>.003){r.car.fuel=fuel(r.car.fuel,distance,cfg("consumption",16,1,200));dirty=true;}
            double max=movementAttribute(speed(r.car.model),r.car.condition);
            double target=distance>.015?max:.06;
            if(!canDrive(r.car.fuel,r.car.condition))target=0;
            r.attr=accelerate(r.attr,target,.008);r.horse.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED).setBaseValue(r.attr);
            if(!canDrive(r.car.fuel,r.car.condition)){r.horse.setVelocity(new Vector());park(r.car.owner,true);tell(p,"§cBrak paliwa lub uszkodzenie. Obsłuż auto w /garaz.");continue;}
            if(r.crashCooldown>0)r.crashCooldown--;
            if(previous>20&&measured<3&&blockedAhead(l)&&r.crashCooldown==0){
                r.car.condition=Math.max(0,r.car.condition-damage(previous));r.crashCooldown=30;dirty=true;
                p.playSound(l,Sound.BLOCK_ANVIL_LAND,.5f,.8f);
            }
            if(clock%2==0)updateModel(r,false);
            if(clock%5==0)p.sendActionBar(LegacyComponentSerializer.legacySection().deserialize("§b§l"+Math.round(r.kmh)+" km/h §8| §e⛽ "+String.format(Locale.ROOT,"%.1f",r.car.fuel)+" L §8| §aStan "+Math.round(r.car.condition)+"%"));
            if(clock%12==0&&distance>.015)l.getWorld().playSound(l,Sound.BLOCK_PISTON_CONTRACT,Math.min(.4f,.12f+(float)r.kmh/200),(float)Math.min(1.3,.55+r.kmh/100));
        }catch(RuntimeException ex){plugin.getLogger().warning("Pojazd "+r.car.id+": "+ex);park(r.car.owner,true);}
        if(dirty&&clock%200==0)safeSave();
    }
    private static ItemStack icon(Material m,String name,String... lore){ItemStack st=new ItemStack(m);ItemMeta meta=st.getItemMeta();meta.setDisplayName(name);meta.setLore(Arrays.asList(lore));meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);st.setItemMeta(meta);return st;}
    private static Material modelIcon(Model m){return switch(m){case CITY->Material.YELLOW_CONCRETE;case SEDAN->Material.LIGHT_BLUE_CONCRETE;case SUV->Material.GREEN_CONCRETE;case SPORT->Material.RED_CONCRETE;case SUPER->Material.ORANGE_CONCRETE;case VAN->Material.WHITE_CONCRETE;};}
    private void open(Player p,Page page){
        if(page==Page.ADMIN){if(!p.hasPermission(ADMIN)&&!p.hasPermission("snnc.admin.settings"))throw new IllegalArgumentException("Brak uprawnień.");}
        else {requireUse(p);if(page==Page.SHOP&&!salon())throw new IllegalArgumentException("Salon jest zamknięty.");}
        Menu m=new Menu(p,page);draw(p,m);p.openInventory(m.inventory);
    }
    public void openSalon(Player p){open(p,Page.SHOP);}
    public void openAdmin(Player p){open(p,Page.ADMIN);}
    private void draw(Player p,Menu m){
        Inventory i=m.inventory;i.clear();m.items.clear();
        for(int s=0;s<54;s++)if(s<9||s>=45||s%9==0||s%9==8)i.setItem(s,icon(s==0||s==8||s==45||s==53?Material.CYAN_STAINED_GLASS_PANE:Material.BLACK_STAINED_GLASS_PANE," "));
        i.setItem(4,icon(Material.MINECART,m.type==Page.SHOP?"§b§lSALON SAMOCHODOWY":m.type==Page.GARAGE?"§b§lTWÓJ GARAŻ":"§b§lWSZYSTKIE POJAZDY"));
        i.setItem(8,icon(Material.GOLD_INGOT,"§a"+economy.balance(p)+" PLN"));
        if(m.type==Page.SHOP){
            int pos=0;for(Model model:Model.values())if(available(model)){
                int slot=19+pos++;m.items.put(slot,model.name());i.setItem(slot,icon(modelIcon(model),"§b§l"+model.title,"§a"+price(model)+" PLN","§7Prędkość docelowa: "+speed(model)+" km/h","§7Zbiornik: "+model.tank+" L","§eLPM — kup"));
            }
            i.setItem(49,icon(Material.CHEST,"§bOtwórz garaż","§7Twoje zakupione auta"));
        }else{
            List<Car> list=cars.values().stream().filter(c->m.type==Page.ADMIN||c.owner.equals(p.getUniqueId())).toList();int max=Math.max(0,(list.size()-1)/SLOTS.length);m.page=Math.max(0,Math.min(max,m.page));
            for(int n=0;n<SLOTS.length&&m.page*SLOTS.length+n<list.size();n++){
                Car c=list.get(m.page*SLOTS.length+n);int slot=SLOTS[n];m.items.put(slot,c.id.toString());
                i.setItem(slot,icon(modelIcon(c.model),"§b§l"+c.model.title+" §7#"+shortId(c),
                    m.type==Page.ADMIN?"§7Właściciel: "+c.ownerName:"§7Właściciel: Ty",
                    "§ePaliwo: "+String.format(Locale.ROOT,"%.1f",c.fuel)+"/"+c.model.tank+" L","§aStan: "+Math.round(c.condition)+"%",
                    active(c)==null?"§7W garażu":"§bNa mapie",m.type==Page.ADMIN?"§eLPM — zaparkuj | Shift+LPM — serwis":"§eLPM — przywołaj / wsiądź",
                    m.type==Page.ADMIN?"§7Serwis bez opłaty (admin)":"§ePPM — zatankuj | Shift+PPM — napraw",
                    m.type==Page.GARAGE?"§7Tankowanie: "+cost(c.model.tank-c.fuel,cfg("fuel-price",8,0,100000))+" PLN | naprawa: "+cost(100-c.condition,cfg("repair-price",12,0,100000))+" PLN":"§8"+c.id));
            }
            if(m.page>0)i.setItem(45,icon(Material.ARROW,"§bPoprzednia strona"));if(m.page<max)i.setItem(53,icon(Material.ARROW,"§bNastępna strona"));
            i.setItem(49,icon(m.type==Page.ADMIN?Material.PAPER:Material.BARRIER,m.type==Page.ADMIN?"§7Strona "+(m.page+1)+"/"+(max+1):"§cZaparkuj aktywny samochód"));
            if(m.type==Page.GARAGE)i.setItem(48,icon(Material.EMERALD,"§bSalon"));
        }
        i.setItem(46,icon(Material.OAK_DOOR,"§7Zamknij"));
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;e.setCancelled(true);
        if(e instanceof InventoryCreativeEvent||m.pending||!(e.getWhoClicked() instanceof Player p)||!m.owner.equals(p.getUniqueId())||e.getRawSlot()<0||e.getRawSlot()>=54||!Set.of(ClickType.LEFT,ClickType.RIGHT,ClickType.SHIFT_LEFT,ClickType.SHIFT_RIGHT).contains(e.getClick()))return;
        int slot=e.getRawSlot();String selected=m.items.get(slot);ClickType c=e.getClick();m.pending=true;
        Bukkit.getScheduler().runTask(plugin,()->{try{
            if(!p.isOnline()||p.getOpenInventory().getTopInventory().getHolder()!=m)return;
            if(m.type==Page.ADMIN){if(!p.hasPermission(ADMIN)&&!p.hasPermission("snnc.admin.settings"))return;}else requireUse(p);
            if(slot==46){p.closeInventory();return;}
            if(m.type==Page.SHOP){
                if(slot==49){open(p,Page.GARAGE);return;}
                if(selected!=null&&c==ClickType.LEFT)purchase(p,Model.valueOf(selected));
            }else if(slot==45)m.page--;else if(slot==53)m.page++;
            else if(m.type==Page.GARAGE&&slot==49)park(p.getUniqueId(),true);
            else if(m.type==Page.GARAGE&&slot==48){open(p,Page.SHOP);return;}
            else if(selected!=null){
                Car car=cars.get(UUID.fromString(selected));if(car==null)throw new IllegalArgumentException("Nie ma pojazdu.");
                if(m.type==Page.ADMIN){
                    if(c==ClickType.LEFT){if(active(car)!=null)park(car.owner,true);}
                    else if(c==ClickType.SHIFT_LEFT){if(active(car)!=null)park(car.owner,true);double f=car.fuel,h=car.condition;car.fuel=car.model.tank;car.condition=100;try{save();}catch(RuntimeException ex){car.fuel=f;car.condition=h;throw ex;}plugin.getLogger().info(p.getName()+" serwis pojazdu "+car.id);}
                }else{requireOwner(p,car);if(c==ClickType.LEFT){spawn(p,car);p.closeInventory();return;}else if(c==ClickType.RIGHT||c==ClickType.SHIFT_RIGHT)service(p,car,c==ClickType.SHIFT_RIGHT);}
            }
            draw(p,m);p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,.3f,1.2f);
        }catch(RuntimeException ex){tell(p,"§c"+ex.getMessage());draw(p,m);}finally{m.pending=false;}});
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void horseInventory(InventoryOpenEvent e){if(e.getInventory().getHolder() instanceof Entity ent&&byEntity(ent)!=null)e.setCancelled(true);}
    private void interact(PlayerInteractEntityEvent e){
        Entity ent=e.getRightClicked();if(!ent.getPersistentDataContainer().has(entityKey))return;e.setCancelled(true);Ride r=byEntity(ent);if(r==null||e.getHand()!=EquipmentSlot.HAND)return;
        long now=System.nanoTime();Long last=clicks.put(e.getPlayer().getUniqueId(),now);if(last!=null&&now-last<350_000_000L)return;
        try{mount(e.getPlayer(),r);}catch(RuntimeException ex){tell(e.getPlayer(),"§c"+ex.getMessage());}
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void interactEntity(PlayerInteractEntityEvent e){interact(e);}
    @EventHandler(priority=EventPriority.HIGHEST) public void interactAt(PlayerInteractAtEntityEvent e){interact(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void mountGuard(org.spigotmc.event.entity.EntityMountEvent e){
        if(!e.getMount().getPersistentDataContainer().has(entityKey))return;
        Ride r=byEntity(e.getMount());
        if(r==null||!e.getMount().equals(r.horse)||!(e.getEntity() instanceof Player p)||!r.car.owner.equals(p.getUniqueId())||!enabled()||!p.hasPermission(USE))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void entitySpawn(EntitySpawnEvent e){if(e.getEntity().getPersistentDataContainer().has(entityKey)&&!spawning&&byEntity(e.getEntity())==null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void leash(PlayerLeashEntityEvent e){if(e.getEntity().getPersistentDataContainer().has(entityKey))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void horseTeleport(EntityTeleportEvent e){if(e.getEntity() instanceof Horse&&e.getEntity().getPersistentDataContainer().has(entityKey))e.setCancelled(true);}
    @EventHandler public void jump(HorseJumpEvent e){if(byEntity(e.getEntity())!=null)e.setCancelled(true);}
    @EventHandler public void damageEntity(EntityDamageEvent e){if(e.getEntity().getPersistentDataContainer().has(entityKey))e.setCancelled(true);}
    @EventHandler public void deathEntity(EntityDeathEvent e){Ride r=byEntity(e.getEntity());if(r!=null){e.getDrops().clear();e.setDroppedExp(0);park(r.car.owner,true);}}
    @EventHandler public void quit(PlayerQuitEvent e){park(e.getPlayer().getUniqueId(),false);clicks.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void death(PlayerDeathEvent e){park(e.getEntity().getUniqueId(),false);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){if(rides.containsKey(e.getPlayer().getUniqueId()))Bukkit.getScheduler().runTask(plugin,()->park(e.getPlayer().getUniqueId(),false));}
    @EventHandler public void unload(ChunkUnloadEvent e){
        for(Ride r:new ArrayList<>(rides.values()))if(r.horse.getWorld().equals(e.getWorld())&&r.horse.getLocation().getBlockX()>>4==e.getChunk().getX()&&r.horse.getLocation().getBlockZ()>>4==e.getChunk().getZ())park(r.car.owner,false);
    }
    @EventHandler public void entities(EntitiesLoadEvent e){for(Entity ent:e.getEntities())if(ent.getPersistentDataContainer().has(entityKey)&&byEntity(ent)==null)ent.remove();}
    public List<Option> adminOptions(){
        List<Option> out=new ArrayList<>();out.add(plugin.booleanOption("cars.salon-enabled","Salon — otwarty",true));
        out.add(plugin.numberOption("cars.fuel-price","Cena paliwa PLN/L",8,0,100000));out.add(plugin.numberOption("cars.repair-price","Naprawa PLN/%",12,0,100000));
        out.add(plugin.numberOption("cars.consumption","Litry / 1000 bloków",16,1,200));out.add(plugin.numberOption("cars.max-owned","Limit aut na gracza",8,1,28));
        out.add(plugin.numberOption("cars.max-active","Limit aktywnych aut",16,1,ACTIVE_CAP));out.add(plugin.numberOption("cars.park-timeout","Auto powraca do garażu po (s)",120,10,1800));
        for(Model model:Model.values()){
            String k="cars.models."+model.key()+".";
            out.add(plugin.booleanOption(k+"enabled",model.title+" — sprzedaż",true));out.add(plugin.numberOption(k+"price",model.title+" — PLN",model.price,1,100000000));out.add(plugin.numberOption(k+"speed",model.title+" — km/h",model.speed,10,90));
        }
        return out;
    }
    public boolean command(CommandSender sender,String cmd,String[] a){
        try{
            if(cmd.equals("caradmin")){
                if(!sender.hasPermission(ADMIN)&&!sender.hasPermission("snnc.admin.settings"))throw new IllegalArgumentException("Brak uprawnień.");
                if(a.length==0&&sender instanceof Player p){openAdmin(p);return true;}
                if(a.length==1&&a[0].equals("list")){tell(sender,"Pojazdy: "+cars.size()+" | aktywne: "+rides.size());return true;}
                if(a.length==2&&a[0].equals("park")){Player p=Bukkit.getPlayerExact(a[1]);if(p==null)throw new IllegalArgumentException("Gracz offline.");park(p.getUniqueId(),true);return true;}
                return false;
            }
            if(!(sender instanceof Player p))throw new IllegalArgumentException("Komenda wymaga gracza.");
            if(cmd.equals("carshop")&&a.length==0){openSalon(p);return true;}
            if(cmd.equals("garaz")&&a.length==0){open(p,Page.GARAGE);return true;}
            if(cmd.equals("auto")){
                if(a.length==0){open(p,Page.GARAGE);return true;}
                if(a.length==1&&a[0].equals("park")){park(p.getUniqueId(),true);return true;}
                if(a.length==1&&a[0].equals("enter")){
                    requireUse(p);Ride r=rides.get(p.getUniqueId());if(r==null)throw new IllegalArgumentException("Najpierw przywołaj auto z garażu.");mount(p,r);return true;
                }
                if(a.length==1&&a[0].equals("horn")){
                    requireUse(p);Ride r=rides.get(p.getUniqueId());if(r==null||!r.horse.getPassengers().contains(p))throw new IllegalArgumentException("Nie prowadzisz.");
                    long now=System.nanoTime();Long last=clicks.put(p.getUniqueId(),now);if(last==null||now-last>1_000_000_000L)r.horse.getWorld().playSound(r.horse.getLocation(),Sound.ITEM_GOAT_HORN_SOUND_0,.55f,1.1f);return true;
                }
            }
        }catch(RuntimeException ex){tell(sender,"§c"+ex.getMessage());return true;}
        return false;
    }
    public List<String> complete(CommandSender p,String cmd,String[] a){
        if(a.length==0)return List.of();List<String> values=cmd.equals("auto")&&a.length==1?List.of("park","horn","enter"):cmd.equals("caradmin")&&a.length==1?List.of("list","park"):cmd.equals("caradmin")&&a.length==2&&a[0].equals("park")?Bukkit.getOnlinePlayers().stream().map(Player::getName).toList():List.of();
        return values.stream().filter(s->s.toLowerCase(Locale.ROOT).startsWith(a[a.length-1].toLowerCase(Locale.ROOT))).toList();
    }
    public void disable(){ticker.cancel();for(Ride r:new ArrayList<>(rides.values()))destroy(r);rides.clear();if(dirty)safeSave();}
}
