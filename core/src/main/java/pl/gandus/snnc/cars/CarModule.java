package pl.gandus.snnc.cars;

import org.bukkit.*;
import io.papermc.paper.entity.TeleportFlag;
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

/** Server-authoritative longitudinal physics, steering packet input and UUID-owned garage. */
public final class CarModule implements Listener {
    private static final String USE="snnc.cars.use",ADMIN="snnc.cars.admin";
    private static final int CAP=20000, ACTIVE_CAP=24;
    private static final int[] SLOTS={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
    private final CorePlugin plugin;private final Economy economy;private final File file;private final NamespacedKey entityKey;
    private final Map<UUID,Car> cars=new LinkedHashMap<>();
    private final Map<UUID,Ride> rides=new HashMap<>();
    private final Map<UUID,FuelBill> bills=new HashMap<>();
    private static final double SEAT_DROP=.32;
    public record FuelBill(String station,UUID car,double liters,int amount,boolean caught,boolean jailPending){}
    public record FuelVehicle(UUID id,Location location,double liters,int capacity,boolean stopped,boolean occupied,String fuelType){}
    public record FuelResult(double liters,double tank,int amount){}
    private Location chassis(Ride r){return r.horse.getLocation().add(0,SEAT_DROP,0);}
    private final Map<UUID,Long> clicks=new HashMap<>();
    private final BukkitTask ticker;private int clock;private boolean dirty,spawning;
    private enum Page{SHOP,GARAGE,ADMIN,TUNE}
    private static final Material[] COLORS={Material.WHITE_CONCRETE,Material.BLACK_CONCRETE,Material.GRAY_CONCRETE,Material.RED_CONCRETE,Material.BLUE_CONCRETE,Material.LIGHT_BLUE_CONCRETE,Material.YELLOW_CONCRETE,Material.GREEN_CONCRETE,Material.ORANGE_CONCRETE,Material.PURPLE_CONCRETE,Material.PINK_CONCRETE,Material.CYAN_CONCRETE};
    private static final String[] COLOR_NAMES={"Biały","Czarny","Szary","Czerwony","Granatowy","Błękitny","Żółty","Zielony","Pomarańczowy","Fioletowy","Różowy","Turkusowy"};
    private static final String[] EXHAUST_NAMES={"Standardowy","Dym sportowy","Płomień","Niebieski płomień"};
    private static final class Car{
        final UUID id,owner;final String ownerName;final Model model;double fuel,condition;int color=-1,exhaust,engine,grip;boolean spoiler,neon;
        Car(UUID id,UUID owner,String ownerName,Model model,double fuel,double condition){this.id=id;this.owner=owner;this.ownerName=ownerName;this.model=model;this.fuel=fuel;this.condition=condition;}
    }
    private record Part(BlockDisplay display,Vector3f offset,Vector3f size,Vector3f pivot,boolean spin){}
    private static final class Ride{
        final Car car;ArmorStand horse;SteeringInput input;Interaction hit;final List<Part> parts=new ArrayList<>();
        Location last,visual;double kmh,vertical,yaw,slip;int crashCooldown,parkedTicks;boolean driving,moving,nearMechanic;
        final Set<UUID> keys=new HashSet<>();
        final Map<Integer,ArmorStand> seats=new HashMap<>();
        UUID driverId,boarding;
        final DriftRun run=new DriftRun();
        boolean linked,failedLink,impact;
        double pitch,roll,steer,spin,lastPitch,lastRoll,lastSteer,lastSpin;
        int notice;String message="";
        Ride(Car c){car=c;}
    }
    private static final class Menu implements InventoryHolder {
        final UUID owner;final Page type;final Inventory inventory;int page;boolean pending;UUID tuning;Interaction bay;
        final Map<Integer,String> items=new HashMap<>();
        Menu(Player p,Page type){owner=p.getUniqueId();this.type=type;inventory=Bukkit.createInventory(this,54,switch(type){case SHOP->"§8Salon §8| §bJędrzejowice";case GARAGE->"§8Garaż §8| §bTwoje auta";case ADMIN->"§8Administracja §8| §bPojazdy";case TUNE->"§8Warsztat §8| §bTuning";});}
        @Override public Inventory getInventory(){return inventory;}
    }
    public CarModule(CorePlugin plugin,Economy economy){
        this.plugin=plugin;this.economy=economy;file=new File(plugin.getDataFolder(),"vehicles.yml");entityKey=new NamespacedKey(plugin,"car_entity");
        load();
        try{scores=new DriftScores(plugin.getDataFolder().toPath().resolve("drift.tsv"));}
        catch(IOException|IllegalArgumentException ex){plugin.getLogger().severe("Ranking driftu wyłączony. Sprawdź drift.tsv "+ex);}
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities()){
            if(e.getPersistentDataContainer().has(entityKey))e.remove();else trackBoard(e);
        }
        Bukkit.getPluginManager().registerEvents(this,plugin);ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::tick,1,1);
    }
    private DriftScores scores;
    private boolean refreshBoards;
    private static final List<String> SORTS=List.of("punkty","liczba","czas","rekord");
    private final Map<TextDisplay,String> boards=new HashMap<>();
    private void saveScores(){
        if(scores!=null&&scores.dirty)try{scores.save();}
        catch(IOException ex){plugin.getLogger().severe("Błąd zapisu driftów "+ex);}
    }
    private void trackBoard(Entity entity){
        if(entity instanceof TextDisplay d)for(String key:SORTS)
            if(d.getScoreboardTags().contains("snnc_drift_"+key)){
                boards.put(d,key);refreshBoards=true;return;
            }
    }
    @EventHandler public void forgetBoards(EntitiesUnloadEvent event){
        for(Entity e:event.getEntities())if(e instanceof TextDisplay d)boards.remove(d);
    }
    private void renderBoards(){
        if(!refreshBoards||scores==null)return;
        refreshBoards=false;
        Map<String,String> labels=new HashMap<>();
        boards.keySet().removeIf(d->!d.isValid());
        boards.forEach((d,key)->d.text(LegacyComponentSerializer.legacySection().deserialize(labels.computeIfAbsent(key,scores::board))));
    }
    private void boardCommand(Player p,String[] a){
        var ray=p.rayTraceBlocks(7);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null||ray.getHitBlockFace().getModY()!=0)
            throw new IllegalArgumentException("Spójrz na środkowy blok ściany.");
        var normal=ray.getHitBlockFace().getDirection();
        Location pos=ray.getHitBlock().getLocation().add(.5,.5,.5).add(normal.clone().multiply(.54)).setDirection(normal);
        TextDisplay found=boards.keySet().stream().filter(d->d.isValid()&&d.getWorld()==p.getWorld()&&d.getLocation().distanceSquared(pos)<.04).findFirst().orElse(null);
        if(a[0].equals("removedriftboard")){
            if(found==null)throw new IllegalArgumentException("Tu nie ma tablicy.");
            boards.remove(found);found.remove();tell(p,"§aUsunięto tablicę.");return;
        }
        if(scores==null)throw new IllegalArgumentException("Ranking niedostępny.");
        String key=a.length==2?a[1]:"punkty";
        if(!SORTS.contains(key))throw new IllegalArgumentException("Wybierz "+SORTS);
        if(found!=null)throw new IllegalArgumentException("Tu już jest tablica.");
        TextDisplay d=p.getWorld().spawn(pos,TextDisplay.class,t->{
            t.addScoreboardTag("snnc_drift_"+key);t.setPersistent(true);
            t.setBillboard(Display.Billboard.FIXED);t.setLineWidth(320);t.setShadowed(true);
            t.setBackgroundColor(Color.fromARGB(200,13,17,26));t.setBrightness(new Display.Brightness(15,15));
            t.setTransformation(new Transformation(new Vector3f(0,-1.34f,0),new Quaternionf(),new Vector3f(.82f),new Quaternionf()));
        });
        trackBoard(d);tell(p,"§aPostawiono TOP 10 • "+key);
    }
    private boolean enabled(){return plugin.getConfig().getBoolean("modules.cars",true);}
    private boolean salon(){return enabled()&&plugin.getConfig().getBoolean("cars.salon-enabled",true);}
    private int cfg(String path,int def,int min,int max){return Math.max(min,Math.min(max,plugin.getConfig().getInt("cars."+path,def)));}
    private int price(Model m){return cfg("models."+m.key()+".price",m.price,1,100000000);}
    private int speed(Model m){return cfg("models."+m.key()+".speed",m.speed,10,220);}
    private boolean available(Model m){return plugin.getConfig().getBoolean("cars.models."+m.key()+".enabled",true);}
    private static void tell(CommandSender p,String msg){p.sendMessage("§b§lPojazdy §8» §r"+msg);}
    private void load(){
        if(!file.exists())return;
        try{
            YamlConfiguration y=new YamlConfiguration();y.load(file);var sec=y.getConfigurationSection("cars");
            if(sec!=null)for(String id:sec.getKeys(false)){
                String k="cars."+id+".";UUID uuid=UUID.fromString(id),owner=UUID.fromString(y.getString(k+"owner"));Model model=Model.valueOf(y.getString(k+"model"));
                Car c=new Car(uuid,owner,y.getString(k+"owner-name",owner.toString()),model,clamp(y.getDouble(k+"fuel",model.tank),0,model.tank),clamp(y.getDouble(k+"condition",100),0,100));
                c.grip=Math.max(-2,Math.min(3,y.getInt(k+"grip")));c.color=Math.max(-1,Math.min(COLORS.length-1,y.getInt(k+"color",-1)));c.exhaust=Math.max(0,Math.min(3,y.getInt(k+"exhaust")));c.engine=Math.max(0,Math.min(3,y.getInt(k+"engine")));c.spoiler=y.getBoolean(k+"spoiler");c.neon=y.getBoolean(k+"neon");cars.put(uuid,c);
            }
            if(cars.size()>CAP)throw new IOException("Limit pojazdów przekroczony.");
            var debts=y.getConfigurationSection("fuel-bills");
            if(debts!=null)for(String owner:debts.getKeys(false)){
                UUID uid=UUID.fromString(owner);String k="fuel-bills."+owner+".",station=y.getString(k+"station");
                UUID car=UUID.fromString(y.getString(k+"car"));double liters=y.getDouble(k+"liters");int amount=y.getInt(k+"amount");
                if(station==null||!station.matches("[a-z0-9_-]{1,24}")||!Double.isFinite(liters)||liters<0||amount<0||cars.get(car)==null||!cars.get(car).owner.equals(uid))throw new IOException("Nieprawidłowy rachunek paliwa");
                bills.put(uid,new FuelBill(station,car,liters,amount,y.getBoolean(k+"caught"),y.getBoolean(k+"jail-pending")));
            }
        }catch(Exception ex){throw new IllegalStateException("Nie odczytano vehicles.yml; plik pozostawiono.",ex);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();
        cars.forEach((id,c)->{String k="cars."+id+".";y.set(k+"owner",c.owner.toString());y.set(k+"owner-name",c.ownerName);y.set(k+"model",c.model.name());y.set(k+"fuel",c.fuel);y.set(k+"condition",c.condition);y.set(k+"color",c.color);y.set(k+"exhaust",c.exhaust);y.set(k+"engine",c.engine);y.set(k+"grip",c.grip);y.set(k+"spoiler",c.spoiler);y.set(k+"neon",c.neon);});
        bills.forEach((id,b)->{String k="fuel-bills."+id+".";y.set(k+"station",b.station);y.set(k+"car",b.car.toString());y.set(k+"liters",b.liters);y.set(k+"amount",b.amount);y.set(k+"caught",b.caught);y.set(k+"jail-pending",b.jailPending);});
        Path tmp=file.toPath().resolveSibling("vehicles.yml.tmp");
        try{Files.createDirectories(file.toPath().getParent());y.save(tmp.toFile());try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}dirty=false;}
        catch(IOException ex){throw new IllegalStateException("Nie zapisano pojazdów.",ex);}
    }
    public FuelBill fuelBill(UUID player){return bills.get(player);}
    public boolean stationHasBills(String id){return bills.values().stream().anyMatch(b->b.station.equals(id));}
    public FuelVehicle fuelVehicle(Player p){
        Ride r=rides.get(p.getUniqueId());
        if(r==null||r.horse==null||!r.horse.isValid())return null;
        return new FuelVehicle(r.car.id,chassis(r),r.car.fuel,r.car.model.tank,Math.abs(r.kmh)<.1&&Math.abs(r.vertical)<.01,!r.seats.isEmpty()||r.horse.getPassengers().stream().anyMatch(Player.class::isInstance),FuelRules.diesel(r.car.model)?"Diesel":"Pb 95 / Pb 98");
    }
    public FuelResult dispense(Player p,String station,Location pump,FuelRules.Grade grade,int price,double radius){
        requireUse(p);Ride r=rides.get(p.getUniqueId());FuelVehicle v=fuelVehicle(p);
        if(v==null||r==null||!v.stopped||v.occupied||v.location.getWorld()!=pump.getWorld()||v.location.distanceSquared(pump)>radius*radius)throw new IllegalArgumentException("Zaparkuj swoje auto obok dystrybutora i wysiądź.");
        if(!FuelRules.compatible(r.car.model,grade))throw new IllegalArgumentException("To auto wymaga "+v.fuelType+".");
        FuelBill old=bills.get(p.getUniqueId());
        if(old!=null&&(old.caught||!old.station.equals(station)||!old.car.equals(r.car.id)))throw new IllegalArgumentException("Najpierw opłać poprzedni rachunek.");
        double liters=FuelRules.amount(r.car.fuel,r.car.model.tank);if(liters<.000001)throw new IllegalArgumentException("Bak jest pełny.");
        int charge=FuelRules.cost(liters,price);int total=Math.addExact(old==null?0:old.amount,charge);
        FuelBill next=new FuelBill(station,r.car.id,(old==null?0:old.liters)+liters,total,false,false);
        double original=r.car.fuel;r.car.fuel=Math.min(r.car.model.tank,original+liters);bills.put(p.getUniqueId(),next);
        try{save();}catch(RuntimeException ex){r.car.fuel=original;restoreBill(p.getUniqueId(),old);throw ex;}
        r.parkedTicks=0;
        return new FuelResult(liters,r.car.fuel,total);
    }
    private void restoreBill(UUID id,FuelBill old){if(old==null)bills.remove(id);else bills.put(id,old);}
    public FuelBill departFuel(UUID id,boolean detected,int fine,boolean jail){
        FuelBill old=bills.get(id);if(old==null||old.caught)return old;
        FuelBill next=detected?new FuelBill(old.station,old.car,old.liters,FuelRules.penalty(old.amount,fine),true,jail):null;
        restoreBill(id,next);try{save();}catch(RuntimeException ex){restoreBill(id,old);throw ex;}return next;
    }
    public int payFuel(Player p,boolean partial){
        UUID id=p.getUniqueId();FuelBill old=bills.get(id);if(old==null)return 0;
        int available=Math.max(0,economy.balance(p));if(!partial&&available<old.amount)throw new IllegalArgumentException("Brakuje "+(old.amount-available)+" PLN na zapłatę.");
        int paid=Math.min(available,old.amount);
        if(paid>0)economy.remove(p,paid);
        int left=old.amount-paid;FuelBill next=left==0&&!old.jailPending?null:new FuelBill(old.station,old.car,old.liters,left,old.caught,old.jailPending);
        restoreBill(id,next);try{save();}catch(RuntimeException ex){restoreBill(id,old);if(paid>0)economy.add(p,paid);throw ex;}
        return paid;
    }
    public void finishFuelJail(UUID id){
        FuelBill old=bills.get(id);if(old==null||!old.jailPending)return;
        restoreBill(id,old.amount==0?null:new FuelBill(old.station,old.car,old.liters,old.amount,old.caught,false));
        try{save();}catch(RuntimeException ex){restoreBill(id,old);throw ex;}
    }
    public void parkForFuelArrest(Player p){park(p.getUniqueId(),false);}
    private void safeSave(){try{save();}catch(RuntimeException ex){dirty=true;plugin.getLogger().warning(ex.toString());}}
    private void requireUse(Player p){if(!enabled()||!p.hasPermission(USE))throw new IllegalArgumentException("Pojazdy są niedostępne.");}
    private void requireOwner(Player p,Car c){if(c==null||!c.owner.equals(p.getUniqueId()))throw new IllegalArgumentException("To nie jest Twój samochód.");}
    private Ride active(Car c){Ride r=rides.get(c.owner);return r!=null&&r.car.id.equals(c.id)?r:null;}
    private String shortId(Car c){return c.id.toString().substring(0,8);}
    private void purchase(Player p,Model m){
        requireUse(p);if(!plugin.nearCarDealer(p)||!salon()||!available(m))throw new IllegalArgumentException("Model niedostępny.");
        if(cars.size()>=CAP||cars.values().stream().filter(c->c.owner.equals(p.getUniqueId())).count()>=cfg("max-owned",8,1,28))throw new IllegalArgumentException("Limit samochodów.");
        int price=price(m);economy.remove(p,price);UUID id=UUID.randomUUID();Car c=new Car(id,p.getUniqueId(),p.getName(),m,m.tank,100);cars.put(id,c);
        try{save();}catch(RuntimeException e){cars.remove(id);economy.add(p,price);throw e;}
        tell(p,"§aKupiono "+m.title+" za "+price+" PLN. §7Otwórz /garaz.");
        p.playSound(p.getLocation(),Sound.ENTITY_PLAYER_LEVELUP,.5f,1.3f);
    }
    private void service(Player p,Car c,boolean repair){service(p,c,repair,null);}
    private void service(Player p,Car c,boolean repair,Interaction bay){
        requireUse(p);requireOwner(p,c);if(!repair)throw new IllegalArgumentException("Tankowanie tylko na stacji paliw.");if(bay==null)throw new IllegalArgumentException("Naprawa tylko u mechanika.");checkBay(p,bay,c.id);
        double old=repair?c.condition:c.fuel;int amount=repair?cost(100-c.condition,cfg("repair-price",12,0,100000)):cost(c.model.tank-c.fuel,cfg("fuel-price",8,0,100000));
        if((repair?100:c.model.tank)-old<.0001){tell(p,"§7Nie wymaga obsługi.");return;}
        if(amount>0)economy.remove(p,amount);if(repair)c.condition=100;else c.fuel=c.model.tank;
        try{save();}catch(RuntimeException ex){if(repair)c.condition=old;else c.fuel=old;if(amount>0)economy.add(p,amount);throw ex;}
        tell(p,"§a"+(repair?"Naprawiono":"Zatankowano")+" za "+amount+" PLN.");
    }
    private static boolean loaded(Location l){return l.getWorld()!=null&&l.getWorld().isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4);}
    private static boolean safeBlock(Location l){return loaded(l)&&l.getWorld().getWorldBorder().isInside(l)&&l.getBlockY()>=l.getWorld().getMinHeight()&&l.getBlockY()<l.getWorld().getMaxHeight()&&l.getBlock().isPassable()&&!l.getBlock().isLiquid();}
    private static Location local(Location l,double x,double y,double z){
        double a=Math.toRadians(l.getYaw()),sin=Math.sin(a),cos=Math.cos(a);
        return l.clone().add(x*cos-z*sin,y,x*sin+z*cos);
    }
    private boolean bodyClear(Location l,Model m){
        // Oriented chassis rectangle vs block collision bounds. No diagonal strafing,
        // and a swept sequence of these checks prevents skipping through a wall.
        double a=Math.toRadians(l.getYaw()),sin=Math.sin(a),cos=Math.cos(a);
        double w=m.width+.08,len=m.length+.06,rx=Math.abs(cos)*w+Math.abs(sin)*len,rz=Math.abs(sin)*w+Math.abs(cos)*len;
        double low=l.getY()+.14,high=l.getY()+m.height;
        World world=l.getWorld();if(world==null||low<world.getMinHeight()||high>=world.getMaxHeight())return false;
        for(double x:new double[]{-w,w})for(double z:new double[]{-len,len}){Location q=local(l,x,0,z);if(!loaded(q)||!world.getWorldBorder().isInside(q))return false;}
        for(int x=(int)Math.floor(l.getX()-rx);x<=Math.floor(l.getX()+rx);x++)
            for(int z=(int)Math.floor(l.getZ()-rz);z<=Math.floor(l.getZ()+rz);z++){
                if(!world.isChunkLoaded(x>>4,z>>4))return false;
                for(int y=(int)Math.floor(low);y<=Math.floor(high);y++){
                    Block b=world.getBlockAt(x,y,z);if(b.isPassable()&&!b.isLiquid())continue;
                    var box=b.isLiquid()?new org.bukkit.util.BoundingBox(x,y,z,x+1,y+1,z+1):b.getBoundingBox();
                    if(box.getMaxY()<=low||box.getMinY()>=high)continue;
                    double dx=(box.getMinX()+box.getMaxX())*.5-l.getX(),dz=(box.getMinZ()+box.getMaxZ())*.5-l.getZ();
                    double bx=box.getWidthX()*.5,bz=box.getWidthZ()*.5;
                    if(Math.abs(dx)>=rx+bx||Math.abs(dz)>=rz+bz)continue;
                    if(Math.abs(dx*cos+dz*sin)>=w+bx*Math.abs(cos)+bz*Math.abs(sin))continue;
                    if(Math.abs(-dx*sin+dz*cos)>=len+bx*Math.abs(sin)+bz*Math.abs(cos))continue;
                    return false;
                }
            }
        return true;
    }
    private boolean otherCar(Location l,Ride self,Model m){
        for(Ride r:rides.values())if(r!=self&&r.horse!=null&&r.horse.isValid()&&r.horse.getWorld()==l.getWorld()){
            Location at=chassis(r);Model n=r.car.model;
            if(l.getY()+m.height<=at.getY()||at.getY()+n.height<=l.getY())continue;
            if(rectanglesOverlap(l.getX(),l.getZ(),l.getYaw(),m.width+.1,m.length+.1,at.getX(),at.getZ(),at.getYaw(),n.width+.1,n.length+.1))return true;
        }
        return false;
    }
    private double floor(Location l,double up,double down){
        double best=Double.NEGATIVE_INFINITY;
        for(int y=(int)Math.floor(l.getY()+up);y>=Math.floor(l.getY()-down)-1;y--){
            Location q=l.clone();q.setY(y+.01);if(!loaded(q)||y<q.getWorld().getMinHeight()||y>=q.getWorld().getMaxHeight())continue;
            Block b=q.getBlock();if(b.isPassable()||b.isLiquid())continue;
            var box=b.getBoundingBox();double top=box.getMaxY();
            if(top<=l.getY()+up+.001&&top>=l.getY()-down&&l.getX()>=box.getMinX()&&l.getX()<=box.getMaxX()&&l.getZ()>=box.getMinZ()&&l.getZ()<=box.getMaxZ())best=Math.max(best,top);
        }
        return best;
    }
    private boolean spawnClear(Location l,Player p,Model m){
        if(!loaded(l)||!Double.isFinite(floor(l,.05,.22))||!bodyClear(l,m)||otherCar(l,null,m))return false;
        for(double x:new double[]{-m.width*.75,m.width*.75})for(double z:new double[]{-m.length*.75,m.length*.75})
            if(!Double.isFinite(floor(local(l,x,0,z),.05,.22)))return false;
        for(Entity e:l.getWorld().getNearbyEntities(l,m.width,1.4,m.length))if(e instanceof LivingEntity&&e!=p)return false;
        return l.distanceSquared(p.getLocation())>9;
    }
    private Location spawnPoint(Player p,Model m){
        Location base=p.getLocation();Vector f=new Location(base.getWorld(),0,0,0,base.getYaw(),0).getDirection().normalize();
        for(double distance:new double[]{4.5,5.5,6.5})for(int dy:new int[]{0,1,-1}){
            Location l=base.clone().add(f.clone().multiply(distance));l.setY(Math.floor(base.getY())+dy);l.setPitch(0);
            if(spawnClear(l,p,m))return l;
        }
        throw new IllegalArgumentException("Brak wolnego, płaskiego miejsca przed graczem (około 5×5).");
    }
    private void mark(Entity e,Car c){e.getPersistentDataContainer().set(entityKey,PersistentDataType.STRING,c.id.toString());e.setPersistent(false);e.setInvulnerable(true);}
    private void part(Ride r,Material material,float x,float y,float z,float sx,float sy,float sz,boolean light){
        BlockDisplay d=r.horse.getWorld().spawn(new Location(r.horse.getWorld(),r.horse.getLocation().getX(),r.horse.getLocation().getY(),r.horse.getLocation().getZ()),BlockDisplay.class,e->{mark(e,r.car);e.setBlock(material.createBlockData());e.setInterpolationDuration(1);e.setViewRange(1.2f);e.setShadowRadius(0);if(light)e.setBrightness(new Display.Brightness(15,15));});
        r.parts.add(new Part(d,new Vector3f(x,y,z),new Vector3f(sx,sy,sz),null,false));
    }
    private void buildModel(Ride r){
        Model m=r.car.model;Material paint=paint(r.car);
        float w=(float)m.width,l=(float)m.length,h=(float)m.height;
        float cabinFront=m.style==4||m.style==3?.48f:m.style==7?.72f:1.04f;
        float cabinBack=switch(m.style){case 5,11->-.25f;case 7->-.52f;case 6,2->-1.10f;case 0->-.8f;case 9->-.65f;default->-.90f;};
        float belt=m.style==2||m.style==5||m.style==11?.98f:.78f;
        part(r,Material.GRAY_CONCRETE,-w+.10f,.22f,-l,w*2-.20f,.22f,l*2,false);
        part(r,paint,-w,.44f,-l,w*2,belt-.44f,l*2,false);
        // Seat / body are separate; transparent side windows leave the rider visible.
        part(r,paint,-w+.10f,belt,cabinFront,w*2-.2f,.15f,l-cabinFront,false);
        part(r,paint,-w+.10f,belt,-l,w*2-.2f,.15f,Math.max(.15f,cabinBack+l),false);
        if(m.style!=9){
            part(r,Material.GRAY_STAINED_GLASS,-w+.18f,belt,cabinFront-.09f,w*2-.36f,h-belt-.14f,.10f,false);
            part(r,Material.GRAY_STAINED_GLASS,-w+.18f,belt,cabinBack,w*2-.36f,h-belt-.14f,.10f,false);
            for(float x:new float[]{-w+.10f,w-.20f})
                part(r,Material.GRAY_STAINED_GLASS,x,belt,cabinBack+.1f,.10f,h-belt-.14f,cabinFront-cabinBack-.2f,false);
            part(r,paint,-w+.09f,h-.14f,cabinBack,w*2-.18f,.14f,cabinFront-cabinBack,false);
        }else{
            part(r,Material.GRAY_STAINED_GLASS,-w+.12f,belt,cabinFront,w*2-.24f,.72f,.09f,false);
            part(r,Material.BLACK_CONCRETE,-w+.25f,belt,-.48f,w*2-.5f,.66f,.28f,false);
        }
        if(m.style==5||m.style==11){
            part(r,paint,-w+.04f,belt,-l,w*2-.08f,h-belt-.04f,l+cabinBack,false);
            if(m.style==11)part(r,Material.LIGHT_GRAY_CONCRETE,-w-.04f,h-.12f,-l,w*2+.08f,.18f,l+cabinBack,false);
        }
        if(m.style==7){
            part(r,paint,-w,belt,-l,.18f,.37f,l+cabinBack,false);part(r,paint,w-.18f,belt,-l,.18f,.37f,l+cabinBack,false);
            part(r,paint,-w,belt,-l,w*2,.37f,.18f,false);
        }
        if(m.style==8)part(r,Material.BLACK_CONCRETE,-.38f,belt+.15f,cabinFront+.12f,.76f,.15f,l-cabinFront-.25f,false);
        if(m.style==3||m.style==4||r.car.spoiler){
            part(r,Material.BLACK_CONCRETE,-w+.1f,belt+.28f,-l+.06f,w*2-.2f,.13f,.32f,false);
            for(float x:new float[]{-w+.25f,w-.4f})part(r,Material.BLACK_CONCRETE,x,belt,-l+.14f,.15f,.28f,.15f,false);
        }
        for(float x:new float[]{-w-.10f,w-.18f})for(float z:new float[]{-l+.30f,l-.94f}){
            part(r,Material.BLACK_CONCRETE,x,.04f,z,.28f,.69f,.64f,false);wheel(r,x,z,false);
            part(r,Material.IRON_BLOCK,x<0?x-.015f:x+.28f,.19f,z+.14f,.025f,.38f,.36f,false);wheel(r,x,z,true);
        }
        for(float x:new float[]{-w+.10f,w-.58f}){
            part(r,Material.SEA_LANTERN,x,.54f,l-.02f,.48f,.19f,.065f,true);
            part(r,Material.REDSTONE_BLOCK,x,.54f,-l-.03f,.48f,.19f,.065f,true);
        }
        part(r,Material.BLACK_CONCRETE,-.46f,.49f,l+.015f,.92f,.27f,.07f,false);
        part(r,Material.IRON_BLOCK,-.30f,.32f,-l-.045f,.60f,.15f,.06f,false);
        // The cabin and glass keep their original height.
        for(int side:new int[]{-1,1}){
            float edge=side<0?-w-.035f:w-.045f;
            part(r,Material.BLACK_CONCRETE,edge,.29f,-l+.98f,.08f,.13f,2*l-1.96f,false);
            part(r,Material.POLISHED_BLACKSTONE,side<0?-w-.18f:w-.06f,belt+.17f,cabinFront-.23f,.24f,.13f,.19f,false);
        }
        if(m==Model.SPORT||m==Model.SUPER||m==Model.ROADSTER)
            part(r,Material.BLACK_CONCRETE,-w,.25f,l-.10f,2*w,.09f,.23f,false);
        else if(m==Model.SUV||m==Model.PICKUP||m==Model.TRUCK)
            part(r,Material.POLISHED_ANDESITE,-w+.10f,.31f,l-.04f,2*w-.20f,.17f,.19f,false);
        else part(r,Material.LIGHT_GRAY_CONCRETE,-.40f,.59f,l+.09f,.8f,.055f,.025f,false);
        r.hit=r.horse.getWorld().spawn(r.horse.getLocation(),Interaction.class,e->{mark(e,r.car);e.setInteractionWidth(w*2+.25f);e.setInteractionHeight(h);e.setResponsive(true);});
        attach(r);updateModel(r,true);
    }
    private Entity mountingPart;
    private void wheel(Ride r,float x,float z,boolean spin){
        Part p=r.parts.remove(r.parts.size()-1);
        r.parts.add(new Part(p.display,p.offset,p.size,new Vector3f(x+.14f,.385f,z+.32f),spin));
    }
    private void detach(Ride r){
        r.linked=false;
        for(Part part:r.parts)if(r.horse.equals(part.display.getVehicle()))r.horse.removePassenger(part.display);
        r.visual=null;
    }
    private void attach(Ride r){
        if(!plugin.getConfig().getBoolean("cars.smooth-model",true)||r.failedLink)return;
        try{
            for(Part part:r.parts){
                mountingPart=part.display;
                if(!r.horse.addPassenger(part.display))throw new IllegalStateException("Odrzucono pasażera modelu");
            }
            r.linked=true;
        }catch(RuntimeException ex){
            r.failedLink=true;detach(r);plugin.getLogger().warning("Model w trybie zgodności: "+ex);
        }finally{mountingPart=null;}
    }
    private void updateModel(Ride r,boolean force){
        Location l=chassis(r),old=r.visual;
        boolean moved=old==null||old.distanceSquared(l)>.0000001;
        boolean turn=force||old==null||Math.abs(old.getYaw()-l.getYaw())>.001;
        boolean tilt=turn||r.pitch!=r.lastPitch||r.roll!=r.lastRoll;
        boolean wheels=turn||r.steer!=r.lastSteer||r.spin!=r.lastSpin;
        if(!moved&&!tilt&&!wheels&&!r.impact)return;
        Quaternionf yaw=new Quaternionf().rotateY((float)-Math.toRadians(l.getYaw()));
        Quaternionf body=new Quaternionf(yaw).rotateX((float)r.pitch).rotateZ((float)r.roll);
        Location anchor=l.clone();anchor.setYaw(0);anchor.setPitch(0);
        Vector3f center=new Vector3f(0,.55f,0);
        float offset=r.linked?(float)(SEAT_DROP-r.horse.getHeight()*.75):0;
        int duration=force?0:DriftRun.smoothing(r.kmh,r.impact);
        for(Part part:r.parts){
            BlockDisplay d=part.display;
            if(!d.isValid())throw new IllegalStateException("Brak elementu modelu.");
            if(!r.linked&&(moved||force))d.teleport(anchor);
            boolean wheel=part.pivot!=null;
            if(!r.impact&&!(wheel?wheels:tilt))continue;
            Vector3f pivot=wheel?part.pivot:center;
            Quaternionf rotation=wheel?new Quaternionf(yaw):new Quaternionf(body);
            if(wheel&&pivot.z>0)rotation.rotateY((float)r.steer);
            if(part.spin)rotation.rotateX((float)r.spin);
            Vector3f pos=new Vector3f(part.offset).sub(pivot).rotate(rotation)
                .add(new Vector3f(pivot).rotate(yaw)).add(0,offset,0);
            d.setInterpolationDuration(duration);d.setInterpolationDelay(0);
            d.setTransformation(new Transformation(pos,rotation,new Vector3f(part.size),new Quaternionf()));
        }
        if(r.hit==null||!r.hit.isValid())throw new IllegalStateException("Brak hitboxa.");
        if(moved||force)r.hit.teleport(anchor);
        r.visual=l;r.lastPitch=r.pitch;r.lastRoll=r.roll;r.lastSpin=r.spin;r.lastSteer=r.steer;
    }
    private void spawn(Player p,Car c){
        requireUse(p);requireOwner(p,c);
        if(p.isDead()||p.getGameMode()==GameMode.SPECTATOR||p.isInsideVehicle()||plugin.jailSeconds(p)>0)throw new IllegalArgumentException("Nie możesz teraz przywołać samochodu.");
        Ride existing=rides.get(p.getUniqueId());if(existing!=null){
            if(existing.car==c&&existing.horse.isValid()&&existing.horse.getWorld().equals(p.getWorld())&&existing.horse.getLocation().distanceSquared(p.getLocation())<25){mount(p,existing);return;}
            throw new IllegalArgumentException("Masz już przywołane auto. /auto park");
        }
        if(rides.size()>=cfg("max-active",16,1,ACTIVE_CAP))throw new IllegalArgumentException("Limit aktywnych samochodów.");
        if(c.condition<=.0001)tell(p,"§eAwaria • przywołaj obok mechanika, aby naprawić.");
        Location l=spawnPoint(p,c.model);Ride r=new Ride(c);
        spawning=true;try{
            r.horse=l.getWorld().spawn(l.clone().subtract(0,SEAT_DROP,0),ArmorStand.class,h->{
                mark(h,c);h.setSmall(true);h.setVisible(false);h.setBasePlate(false);h.setArms(false);h.setGravity(false);h.setSilent(true);h.setCollidable(false);
            });
            r.yaw=l.getYaw();
            r.last=chassis(r);buildModel(r);rides.put(c.owner,r);
            tell(p,"§aSamochód przywołany. Kliknij PPM lub wpisz /auto enter, aby wsiąść.");
        }catch(RuntimeException ex){rides.remove(c.owner);destroy(r);throw ex;}finally{spawning=false;}
    }
    private final Map<UUID,Integer> bumped=new HashMap<>();
    private boolean mayDrive(Ride r,Player p){
        return r.car.owner.equals(p.getUniqueId())||r.keys.contains(p.getUniqueId());
    }
    private Location chair(Ride r,int index,Location l){
        return local(l,index==2?.59:-.59,-SEAT_DROP,index==0?.08:-.82);
    }
    private void rideAlong(Player p,Ride r){
        if(Math.abs(r.kmh)>3)throw new IllegalArgumentException("Poczekaj na zatrzymanie.");
        int n=0;while(r.seats.containsKey(n))n++;
        if(n>=CarRules.capacity(r.car.model)-1)throw new IllegalArgumentException("Brak wolnych miejsc.");
        Location pos=chair(r,n,chassis(r));
        if(!safeBlock(pos.clone().add(0,1.3,0)))throw new IllegalArgumentException("Brak miejsca.");
        spawning=true;
        try{
            ArmorStand seat=pos.getWorld().spawn(pos,ArmorStand.class,a->{
                mark(a,r.car);a.setSmall(true);a.setVisible(false);a.setGravity(false);a.setSilent(true);a.setCollidable(false);
            });
            r.seats.put(n,seat);
            try{
                r.boarding=p.getUniqueId();
                if(!seat.addPassenger(p))throw new IllegalArgumentException("Nie można wsiąść.");
            }catch(RuntimeException ex){r.seats.remove(n);seat.remove();throw ex;}
            finally{r.boarding=null;}
            tell(p,"§bPasażer • Shift, aby wysiąść");
        }finally{spawning=false;}
    }
    private void passengers(Ride r,Location next){
        var it=r.seats.entrySet().iterator();
        while(it.hasNext()){
            var pair=it.next();ArmorStand a=pair.getValue();
            Location dest=chair(r,pair.getKey(),next);
            List<Entity> riders=a.getPassengers();
            if(!a.isValid()||riders.size()!=1||!(riders.get(0) instanceof Player guest)||!guest.isOnline()
                ||guest.isDead()||plugin.jailSeconds(guest)>0||guest.getGameMode()==GameMode.SPECTATOR||
                !safeBlock(dest.clone().add(0,1.3,0))||(!dest.equals(a.getLocation())&&!a.teleport(dest,TeleportFlag.EntityState.RETAIN_PASSENGERS))){
                a.eject();a.remove();it.remove();
            }
        }
    }
    private void bump(Ride r,Location l,double travelled){
        if(Math.abs(r.kmh)<12||travelled<.01||!plugin.getConfig().getBoolean("cars.push-players",true))return;
        Model model=r.car.model;double reach=model.length+travelled+1;
        double yaw=Math.toRadians(l.getYaw()),sin=Math.sin(yaw),cos=Math.cos(yaw);
        for(Player target:l.getWorld().getPlayers()){
            if(l.distanceSquared(target.getLocation())>reach*reach||target.isInsideVehicle()||target.isFlying()||target.isDead()||!target.isCollidable()||target.getGameMode()!=GameMode.SURVIVAL||
                plugin.jailSeconds(target)>0||clock-bumped.getOrDefault(target.getUniqueId(),clock-20)<18)continue;
            Location point=target.getLocation();double x=point.getX()-l.getX(),z=point.getZ()-l.getZ();
            double forward=Math.signum(r.kmh)*(z*cos-x*sin),side=x*cos+z*sin;
            if(point.getY()>l.getY()+1.4||point.getY()<l.getY()-1.6||Math.abs(side)>model.width+.24||
                forward>model.length+.32||forward<model.length-travelled-.55)continue;
            double power=Math.copySign(Math.min(.64,Math.abs(r.kmh)/145),r.kmh);
            target.setVelocity(new Vector(-sin*power,.18,cos*power));
            bumped.put(target.getUniqueId(),clock);r.kmh*=.90;
        }
    }
    private void mount(Player p,Ride r){
        requireUse(p);
        if(p.isInsideVehicle()||p.isDead()||p.getGameMode()==GameMode.SPECTATOR||plugin.jailSeconds(p)>0||!r.horse.isValid()||r.horse.getWorld()!=p.getWorld()||r.horse.getLocation().distanceSquared(p.getLocation())>25)throw new IllegalArgumentException("Podejdź do swojego samochodu.");
        if(Math.abs(r.kmh)>3)throw new IllegalArgumentException("Poczekaj na zatrzymanie auta.");
        if(!mayDrive(r,p)||r.horse.getPassengers().stream().anyMatch(Player.class::isInstance)){rideAlong(p,r);return;}
        if(r.input!=null)throw new IllegalArgumentException("Poczekaj chwilę.");
        if(r.car.condition<=.0001)throw new IllegalArgumentException("Awaria. /auto park");
        if(r.car.fuel<=.0001)tell(p,"§eBrak paliwa — zatankuj na stacji.");
        SteeringInput input=new SteeringInput();
        try{input.install(p);}catch(Exception ex){input.close();plugin.getLogger().warning("Sterowanie: "+ex);throw new IllegalArgumentException("Nie udało się podłączyć sterowania samochodu.");}
        boolean mounted=r.horse.addPassenger(p);
        if(!mounted&&r.linked){detach(r);r.failedLink=true;updateModel(r,true);mounted=r.horse.addPassenger(p);}
        if(!mounted){input.close();throw new IllegalArgumentException("Nie można wsiąść.");}
        r.driverId=p.getUniqueId();r.input=input;r.parkedTicks=0;r.driving=true;r.last=chassis(r);tell(p,"§7W — gaz, S — hamulec/cofanie, A/D — skręt, spacja — ręczny, Shift — wysiądź.");
        p.playSound(p.getLocation(),Sound.BLOCK_PISTON_EXTEND,.4f,.55f);
    }
    private void destroy(Ride r){
        if(r.input!=null){r.input.close();r.input=null;}
        r.seats.values().forEach(a->{a.eject();a.remove();});r.seats.clear();if(r.horse!=null){r.horse.eject();r.horse.remove();}
        if(r.hit!=null)r.hit.remove();for(Part part:r.parts)part.display.remove();r.parts.clear();
    }
    private void park(UUID owner,boolean announce){
        Ride r=rides.remove(owner);if(r==null)return;destroy(r);dirty=true;safeSave();
        Player p=Bukkit.getPlayer(owner);if(announce&&p!=null)tell(p,"§7"+r.car.model.title+" wrócił do garażu.");
    }
    private Ride byEntity(Entity e){
        if(e==null)return null;String id=e.getPersistentDataContainer().get(entityKey,PersistentDataType.STRING);if(id==null)return null;
        for(Ride r:rides.values())if(r.car.id.toString().equals(id)&&(e.equals(r.horse)||e.equals(r.hit)||r.seats.containsValue(e)||r.parts.stream().anyMatch(part->e.equals(part.display))))return r;return null;
    }
    private void tick(){
        clock++;if(clock%100==0)saveScores();if(clock%10==0)renderBoards();
        for(Ride r:new ArrayList<>(rides.values()))try{
            Player owner=Bukkit.getPlayer(r.car.owner);
            if(owner==null||owner.isDead()||plugin.jailSeconds(owner)>0){park(r.car.owner,false);continue;}
            Player actual=r.driverId==null?null:Bukkit.getPlayer(r.driverId);
            Player p=actual!=null&&r.horse.equals(actual.getVehicle())?actual:owner;
            if(!enabled()||p==null||!p.isOnline()||!p.hasPermission(USE)||p.isDead()||r.horse==null||!r.horse.isValid()||p.getGameMode()==GameMode.SPECTATOR||plugin.jailSeconds(p)>0){park(r.car.owner,false);continue;}
            Location l=chassis(r);
            if(!loaded(l)||l.getWorld()!=p.getWorld()||l.distanceSquared(p.getLocation())>192*192||l.getBlock().isLiquid()||!l.getWorld().getWorldBorder().isInside(l)||l.getY()<l.getWorld().getMinHeight()+1){park(r.car.owner,true);continue;}
            List<Entity> passengers=r.horse.getPassengers();
            boolean driver=passengers.contains(p);
            if(r.linked&&passengers.size()!=(driver?1:0)+r.parts.size()){detach(r);r.failedLink=true;}
            for(Entity passenger:passengers)if(!passenger.equals(p)&&!(passenger instanceof BlockDisplay&&r.linked))r.horse.removePassenger(passenger);
            if(!driver&&r.input!=null){r.notice=0;r.input.close();r.input=null;r.driving=false;r.driverId=null;r.run.clear();dirty=true;}
            if(driver||!r.seats.isEmpty())r.parkedTicks=0;
            else if(Math.abs(r.kmh)<.1&&++r.parkedTicks>20*cfg("park-timeout",120,10,1800)){park(r.car.owner,true);continue;}
            SteeringInput.Keys keys=driver&&r.input!=null?r.input.get():new SteeringInput.Keys(0,0,false,false,0);
            if(driver&&keys.exit()){
                if(r.horse.removePassenger(p)){driver=false;if(r.input!=null){r.input.close();r.input=null;}r.driving=false;r.driverId=null;r.notice=0;r.run.clear();keys=new SteeringInput.Keys(0,0,false,false,0);dirty=true;}
            }
            Model m=r.car.model;
            double max=Math.min(250,speed(m)*(1+.08*r.car.engine))*(.45+.55*r.car.condition/100);
            double previous=r.kmh;
            boolean drifting=driver&&keys.brake()&&Math.abs(keys.side())>.1&&r.kmh>=25&&Math.abs(r.vertical)<.01;
            r.slip=slip(r.slip,r.kmh,keys.side(),drifting,r.car.grip);
            double throttle=drifting?0:keys.forward();
            r.kmh=drive(r.kmh,throttle,keys.brake()&&!drifting,max,CarRules.accelerationFor(m,cfg("acceleration-percent",115,50,200))*(1+.18*r.car.engine),driver&&canDrive(r.car.fuel,r.car.condition));
            if(drifting)r.kmh=Math.max(0,r.kmh-.17);
            double nextYaw=(r.yaw+steering(r.kmh,keys.side())*(drifting?1.7:1+.04*Math.max(0,r.car.grip)))%360;
            Location rotated=l.clone();rotated.setYaw((float)nextYaw);
            if(Math.abs(nextYaw-r.yaw)>.001&&bodyClear(rotated,m)&&!otherCar(rotated,r,m))r.yaw=nextYaw;
            l.setYaw((float)r.yaw);l.setPitch(0);
            double delta=r.kmh/72d;
            double distance=0;boolean impact=false;
            Location next=l.clone();
            int steps=Math.max(1,(int)Math.ceil(Math.abs(delta)/.22));
            for(int step=0;step<steps&&Math.abs(delta)>.0001;step++){
                Location heading=next.clone();heading.setYaw((float)(r.yaw+r.slip));
                Location trial=local(heading,0,0,delta/steps);trial.setYaw((float)r.yaw);
                double ground=floor(trial,.55,.18);
                if(Double.isFinite(ground)&&ground>trial.getY())trial.setY(ground);
                if(!bodyClear(trial,m)||otherCar(trial,r,m)){impact=true;break;}
                next=trial;distance+=Math.abs(delta/steps);
            }
            double ground=floor(next,.04,Math.max(.14,-r.vertical+.10));
            if(Double.isFinite(ground)&&next.getY()-ground<Math.max(.14,-r.vertical+.10)){
                next.setY(ground);r.vertical=0;
            }else{
                r.vertical=Math.max(-.72,r.vertical-.045);Location fall=next.clone().add(0,r.vertical,0);
                if(bodyClear(fall,m))next=fall;else r.vertical=0;
            }
            if(r.crashCooldown>0)r.crashCooldown--;
            if(impact){
                double hit=Math.max(Math.abs(previous),Math.abs(r.kmh));r.kmh=0;r.slip=0;
                if(hit>12&&r.crashCooldown==0){r.car.condition=Math.max(0,r.car.condition-damage(hit));r.crashCooldown=20;dirty=true;l.getWorld().playSound(l,Sound.BLOCK_ANVIL_LAND,.55f,.8f);}
            }
            if(distance>.0001&&driver){r.car.fuel=fuel(r.car.fuel,distance*(Math.abs(keys.forward())>.05?1:.15),cfg("consumption",16,1,200));dirty=true;}
            if(!loaded(next)||!next.getWorld().getWorldBorder().isInside(next)||next.getY()<next.getWorld().getMinHeight()+1){park(r.car.owner,true);continue;}
            next.setYaw((float)r.yaw);
            Location seat=next.clone().subtract(0,SEAT_DROP,0);
            if(!seat.equals(r.horse.getLocation())){r.moving=true;boolean success;try{success=r.horse.teleport(seat,TeleportFlag.EntityState.RETAIN_PASSENGERS);}finally{r.moving=false;}if(!success){park(r.car.owner,true);continue;}}
            passengers(r,next);bump(r,next,distance);r.impact=impact;
            r.pitch=impact?0:DriftRun.damp(r.pitch,Math.max(-.035,Math.min(.045,(previous-r.kmh)*.042)));
            r.roll=impact?0:DriftRun.damp(r.roll,keys.side()*Math.min(.048,Math.abs(r.kmh)*.00055));
            r.steer=DriftRun.damp(r.steer,keys.side()*.43);
            r.spin=(r.spin+Math.copySign(Math.min(1.15,distance/.34),previous==0?r.kmh:previous))%(Math.PI*2);
            r.last=next;updateModel(r,false);
            if(r.notice>0)r.notice--;
            if(scores!=null){
                DriftRun.Result result=r.run.step(driver,canDrive(r.car.fuel,r.car.condition),
                    r.vertical==0&&Double.isFinite(ground),impact,drifting,r.kmh,r.slip,distance);
                if(result!=null){
                    int before=scores.get(p.getUniqueId()).level();
                    var score=scores.add(p.getUniqueId(),p.getName(),result);
                    r.notice=45;r.message="§a+"+result.points()+" XP §7• §f"+DriftScores.duration(result.ticks())+" §bLv."+score.level();
                    boolean up=score.level()>before;
                    if(up)tell(p,"§6§lDRIFT §fAwans na poziom §e"+score.level()+"!");
                    p.playSound(p.getLocation(),up?Sound.ENTITY_PLAYER_LEVELUP:Sound.ENTITY_EXPERIENCE_ORB_PICKUP,.45f,1.3f);
                    refreshBoards=true;
                }
            }

            if(Math.abs(r.slip)>6&&distance>.01){
                if(clock%3==0)for(int side:new int[]{-1,1})next.getWorld().spawnParticle(Particle.CLOUD,local(next,side*m.width,.17,-m.length+.48),2,.09,.04,.09,.014);
                if(clock%12==0)next.getWorld().playSound(next,Sound.BLOCK_FIRE_EXTINGUISH,.22f,1.65f);
            }
            if(driver&&clock%20==0){
                Location stoppedAt=next;
                r.nearMechanic=Math.abs(r.kmh)<.1&&stoppedAt.getWorld().getNearbyEntities(stoppedAt,6,6,6).stream()
                    .anyMatch(e->e instanceof Interaction&&e.getScoreboardTags().contains(MECH)&&e.getLocation().distanceSquared(stoppedAt)<=36);
            }
            if(clock%5==0&&driver&&r.nearMechanic&&Math.abs(r.kmh)<.1)
                p.sendActionBar(LegacyComponentSerializer.legacySection().deserialize("§6§lMECHANIK  §fShift • Wysiądź   §7|   §fPPM na kowadle • Naprawa i tuning"));
            else if(clock%5==0&&driver)p.sendActionBar(LegacyComponentSerializer.legacySection().deserialize("§b§l"+Math.round(Math.abs(r.kmh))+" km/h §8| §e⛽ "+String.format(Locale.ROOT,"%.1f",r.car.fuel)+" L §8| §aStan "+Math.round(r.car.condition)+"% §8| §7"+(r.run.ticks>0?"§dDRIFT §f"+DriftScores.duration(r.run.ticks)+" §6×"+DriftRun.multiplier(r.run.ticks)+" §a"+r.run.points+" XP":r.notice>0?r.message:drifting?"§dDRIFT":keys.brake()?"HAMULEC":r.kmh<-.15?"R":Math.abs(keys.forward())>.05?"D":"N")));
            if(clock%10==0&&Math.abs(r.kmh)>1)next.getWorld().playSound(next,Sound.BLOCK_PISTON_CONTRACT,Math.min(.5f,.12f+(float)Math.abs(r.kmh)/300),(float)Math.min(1.7,.50+Math.abs(r.kmh)/100));
            if(clock%4==0&&Math.abs(r.kmh)>1){
                Particle particle=switch(r.car.exhaust){case 1->Particle.SMOKE_LARGE;case 2->Particle.FLAME;case 3->Particle.SOUL_FIRE_FLAME;default->Particle.SMOKE_NORMAL;};
                next.getWorld().spawnParticle(particle,local(next,.45,.36,-m.length-.17),r.car.exhaust==0?1:3,.08,.05,.08,.015);
            }
            if(r.car.neon&&clock%5==0)next.getWorld().spawnParticle(Particle.REDSTONE,local(next,0,.1,0),5,m.width,.03,m.length*.65,0,new Particle.DustOptions(Color.AQUA,.75f));
        }catch(RuntimeException ex){plugin.getLogger().warning("Pojazd "+r.car.id+": "+ex);park(r.car.owner,true);}
        if(dirty&&clock%200==0)safeSave();
    }
    private static ItemStack icon(Material m,String name,String... lore){ItemStack st=new ItemStack(m);ItemMeta meta=st.getItemMeta();meta.setDisplayName(name);meta.setLore(Arrays.asList(lore));meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);st.setItemMeta(meta);return st;}
    private static Material modelIcon(Model m){return switch(m){case CITY->Material.YELLOW_CONCRETE;case SEDAN->Material.LIGHT_BLUE_CONCRETE;case SUV->Material.GREEN_CONCRETE;case SPORT->Material.RED_CONCRETE;case SUPER->Material.ORANGE_CONCRETE;case VAN,TRUCK->Material.WHITE_CONCRETE;case HATCH->Material.CYAN_CONCRETE;case PICKUP->Material.BROWN_CONCRETE;case MUSCLE->Material.BLACK_CONCRETE;case ROADSTER->Material.PINK_CONCRETE;case LUXURY->Material.GRAY_CONCRETE;};}
    private static Material paint(Car c){return c.color<0?modelIcon(c.model):COLORS[c.color];}
    private void open(Player p,Page page){
        if(page==Page.ADMIN){if(!p.hasPermission(ADMIN)&&!p.hasPermission("snnc.admin.settings"))throw new IllegalArgumentException("Brak uprawnień.");}
        else {requireUse(p);if(page==Page.SHOP&&(!salon()||!plugin.nearCarDealer(p)))throw new IllegalArgumentException("Salon jest zamknięty.");}
        Menu m=new Menu(p,page);draw(p,m);p.openInventory(m.inventory);
    }
    public void openSalon(Player p){open(p,Page.SHOP);}
    public void openAdmin(Player p){open(p,Page.ADMIN);}
    private void openTune(Player p,Car c){
        requireUse(p);requireOwner(p,c);
        if(active(c)!=null)throw new IllegalArgumentException("Schowaj auto przed tuningiem.");
        Menu menu=new Menu(p,Page.TUNE);menu.tuning=c.id;draw(p,menu);p.openInventory(menu.inventory);
    }
    private void drawTune(Player p,Menu m,Inventory i){
        Car c=cars.get(m.tuning);if(c==null||!c.owner.equals(p.getUniqueId()))return;
        i.setItem(4,icon(paint(c),"§b§l"+c.model.title+" §8| §fWarsztat","§7Prędkość: "+Math.min(250,Math.round(speed(c.model)*(1+.08*c.engine)))+" km/h","§7Silnik "+c.engine+"/3"));
        for(int n=0;n<COLORS.length;n++){
            int slot=SLOTS[n];m.items.put(slot,"color:"+n);
            i.setItem(slot,icon(COLORS[n],"§f"+COLOR_NAMES[n],c.color==n?"§aZałożony":"§e"+cfg("paint-price",350,0,1000000)+" PLN"));
        }
        for(int n=0;n<4;n++){
            int slot=28+n;m.items.put(slot,"exhaust:"+n);
            i.setItem(slot,icon(new Material[]{Material.COAL,Material.CAMPFIRE,Material.BLAZE_POWDER,Material.SOUL_CAMPFIRE}[n],"§b"+EXHAUST_NAMES[n],c.exhaust==n?"§aZałożony":"§e"+(n==0?0:cfg("exhaust-price",750,0,1000000))+" PLN"));
        }
        m.items.put(43,"less-grip");
        i.setItem(43,icon(Material.RABBIT_FOOT,"§6§lDrift §8• §fZmniejsz przyczepność",
            "§7Poziom: §f"+c.grip+" §8(-2 do +3)","§7Niższy poziom wydłuża poślizg.",
            c.grip<=-2?"§6Maksymalny poślizg":"§eLPM §fObniż o 1 bez zwrotu",
            "§7Powrót do 0 z minusa jest darmowy."));
        m.items.put(34,"grip");
        i.setItem(34,icon(Material.BLACK_DYE,"§b§lOpony  §f"+c.grip+"/3","§7Wyższa przyczepność skraca poślizg","§7i ułatwia wyjście z zakrętu.","§8","§eLPM  §fZwiększ  §a"+(c.grip==3?"MAX":c.grip<0?"0 PLN":cfg("grip-price",1200,0,1000000)+" PLN"),"§ePPM  §fZmniejsz bez zwrotu","§7Poziomy +1 do +3 są płatne"));
        m.items.put(33,"engine");i.setItem(33,icon(Material.PISTON,"§bSilnik "+c.engine+"/3","§7+18% przyspieszenia / poziom","§7+8% prędkości / poziom",c.engine==3?"§aMaksymalny poziom":"§e"+cfg("engine-price",3500,0,1000000)*(c.engine+1)+" PLN"));
        m.items.put(37,"spoiler");i.setItem(37,icon(Material.IRON_TRAPDOOR,"§bSpoiler",c.spoiler?"§aZałożony — kliknij, aby zdjąć":"§e"+cfg("spoiler-price",800,0,1000000)+" PLN"));
        m.items.put(39,"neon");i.setItem(39,icon(Material.SEA_LANTERN,"§bNeon pod autem",c.neon?"§aWłączony — kliknij, aby zdjąć":"§e"+cfg("neon-price",1000,0,1000000)+" PLN"));
        m.items.put(41,"color:-1");i.setItem(41,icon(modelIcon(c.model),"§7Lakier fabryczny","§aBezpłatnie"));
        if(m.bay!=null){
            m.items.put(38,"repair");
            i.setItem(38,icon(Material.ANVIL,"§a§lNapraw pojazd","§7Stan §f"+Math.round(c.condition)+"%","§eLPM §f"+cost(100-c.condition,cfg("repair-price",12,0,100000))+" PLN"));
        }
        i.setItem(49,icon(Material.ARROW,"§bWróć do garażu"));
    }
    private void tune(Player p,Car c,String choice,Interaction bay){
        requireUse(p);requireOwner(p,c);if(bay!=null)checkBay(p,bay,c.id);else if(active(c)!=null)throw new IllegalArgumentException("Schowaj samochód.");
        int oldGrip=c.grip,grip=c.grip;int oldColor=c.color,oldExhaust=c.exhaust,oldEngine=c.engine;boolean oldSpoiler=c.spoiler,oldNeon=c.neon;
        int color=oldColor,exhaust=oldExhaust,engine=oldEngine,amount=0;boolean spoiler=oldSpoiler,neon=oldNeon;
        if(choice.startsWith("color:")){
            color=Integer.parseInt(choice.substring(6));if(color< -1||color>=COLORS.length)return;if(color==oldColor)return;amount=color<0?0:cfg("paint-price",350,0,1000000);
        }else if(choice.startsWith("exhaust:")){
            exhaust=Integer.parseInt(choice.substring(8));if(exhaust<0||exhaust>3||exhaust==oldExhaust)return;amount=exhaust==0?0:cfg("exhaust-price",750,0,1000000);
        }else if(choice.equals("grip")||choice.equals("less-grip")){
            if(choice.equals("grip")){if(grip>=3)return;grip++;amount=grip<=0?0:cfg("grip-price",1200,0,1000000);}
            else{if(grip<=-2)return;grip--;}
        }else if(choice.equals("engine")){
            if(engine>=3)return;engine++;amount=cfg("engine-price",3500,0,1000000)*engine;
        }else if(choice.equals("spoiler")){spoiler=!spoiler;amount=spoiler?cfg("spoiler-price",800,0,1000000):0;}
        else if(choice.equals("neon")){neon=!neon;amount=neon?cfg("neon-price",1000,0,1000000):0;}else return;
        if(amount>0)economy.remove(p,amount);
        c.grip=grip;c.color=color;c.exhaust=exhaust;c.engine=engine;c.spoiler=spoiler;c.neon=neon;
        try{save();}catch(RuntimeException e){c.grip=oldGrip;c.color=oldColor;c.exhaust=oldExhaust;c.engine=oldEngine;c.spoiler=oldSpoiler;c.neon=oldNeon;if(amount>0)economy.add(p,amount);throw e;}
        tell(p,"§aZapisano tuning. §7Koszt: "+amount+" PLN.");p.playSound(p.getLocation(),Sound.BLOCK_ANVIL_USE,.25f,1.3f);
    }
    private void draw(Player p,Menu m){
        Inventory i=m.inventory;i.clear();m.items.clear();
        for(int s=0;s<54;s++)if(s<9||s>=45||s%9==0||s%9==8)i.setItem(s,icon(s==0||s==8||s==45||s==53?Material.CYAN_STAINED_GLASS_PANE:Material.BLACK_STAINED_GLASS_PANE," "));
        i.setItem(4,icon(Material.MINECART,m.type==Page.SHOP?"§b§lSALON SAMOCHODOWY":m.type==Page.GARAGE?"§b§lTWÓJ GARAŻ":"§b§lWSZYSTKIE POJAZDY"));
        i.setItem(8,icon(Material.GOLD_INGOT,"§a"+economy.balance(p)+" PLN"));
        for(int border:new int[]{3,5,47,51})i.setItem(border,icon(m.type==Page.TUNE?Material.PURPLE_STAINED_GLASS_PANE:Material.LIGHT_BLUE_STAINED_GLASS_PANE," "));
        if(m.type==Page.TUNE){drawTune(p,m,i);}
        else if(m.type==Page.SHOP){
            int pos=0;int[] showroom={10,12,14,16,19,21,23,25,28,30,32,34};
            i.setItem(4,icon(Material.BOOK,"§b§lSALON  §8/  §fOferta","§7Wybierz model, aby zobaczyć cenę.","§7Zakupu dokonasz przy sprzedawcy."));
            for(Model model:Arrays.stream(Model.values()).sorted(Comparator.comparingInt(this::price)).toList())if(available(model)){
                int slot=showroom[pos++];m.items.put(slot,model.name());i.setItem(slot,icon(modelIcon(model),"§b§l"+model.title,"§8"+(FuelRules.diesel(model)?"DIESEL":"BENZYNA")+"  •  "+model.tank+" L"," ","§7Prędkość  §f"+speed(model)+" km/h","§7Przyspieszenie  §f"+String.format(Locale.ROOT,"%.1f",CarRules.accelerationFor(model,cfg("acceleration-percent",115,50,200)))+" km/h/s"," ",(economy.balance(p)>=price(model)?"§a":"§c")+String.format(Locale.FRANCE,"%,d",price(model))+" PLN","§eLPM  §fKup samochód"));
            }
            i.setItem(49,icon(Material.CHEST,"§bOtwórz garaż","§7Twoje zakupione auta"));
        }else{
            List<Car> list=cars.values().stream().filter(c->m.type==Page.ADMIN||c.owner.equals(p.getUniqueId())).toList();int max=Math.max(0,(list.size()-1)/SLOTS.length);m.page=Math.max(0,Math.min(max,m.page));
            for(int n=0;n<SLOTS.length&&m.page*SLOTS.length+n<list.size();n++){
                Car c=list.get(m.page*SLOTS.length+n);int slot=SLOTS[n];m.items.put(slot,c.id.toString());
                i.setItem(slot,icon(paint(c),"§b§l"+c.model.title+" §7#"+shortId(c),
                    m.type==Page.ADMIN?"§7Właściciel: "+c.ownerName:"§7Właściciel: Ty",
                    "§bSilnik §f"+c.engine+"/3   §bOpony §f"+c.grip+"/3"," ","§ePaliwo: "+String.format(Locale.ROOT,"%.1f",c.fuel)+"/"+c.model.tank+" L","§aStan: "+Math.round(c.condition)+"%",
                    active(c)==null?"§7W garażu":"§bNa mapie",m.type==Page.ADMIN?"§eLPM — zaparkuj | naprawy u mechanika":"§eLPM — przywołaj | Shift+LPM — tuning",
                    m.type==Page.ADMIN?"§7Obsługa w warsztacie":"§eNaprawa u mechanika • paliwo na stacji",
                    m.type==Page.GARAGE?"§7"+(FuelRules.diesel(c.model)?"Diesel":"Pb 95 / Pb 98")+" | Naprawa: "+cost(100-c.condition,cfg("repair-price",12,0,100000))+" PLN":"§8"+c.id));
            }
            if(m.page>0)i.setItem(45,icon(Material.ARROW,"§bPoprzednia strona"));if(m.page<max)i.setItem(53,icon(Material.ARROW,"§bNastępna strona"));
            i.setItem(49,icon(m.type==Page.ADMIN?Material.PAPER:Material.BARRIER,m.type==Page.ADMIN?"§7Strona "+(m.page+1)+"/"+(max+1):"§cZaparkuj aktywny samochód"));
            if(m.type==Page.GARAGE)i.setItem(48,icon(Material.ANVIL,"§bWarsztat","§7Shift + LPM na schowanym aucie","§7Kupno aut u sprzedawcy w salonie"));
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
            if(m.type==Page.TUNE){
                if(slot==49){open(p,Page.GARAGE);return;}
                Car vehicle=cars.get(m.tuning);requireOwner(p,vehicle);
                Ride ride=m.bay==null?null:checkBay(p,m.bay,m.tuning);
                if("repair".equals(selected)&&ride!=null&&c==ClickType.LEFT){
                    service(p,vehicle,true,m.bay);
                    p.playSound(p.getLocation(),Sound.BLOCK_ANVIL_USE,.35f,1.3f);
                }else if("grip".equals(selected)&&c==ClickType.RIGHT)tune(p,vehicle,"less-grip",m.bay);
                else if(selected!=null&&c==ClickType.LEFT){
                    tune(p,vehicle,selected,m.bay);
                    if(ride!=null&&(selected.startsWith("color:")||selected.equals("neon")||selected.equals("spoiler")))repaint(ride);
                }
            }
            else if(m.type==Page.SHOP){
                if(slot==49){open(p,Page.GARAGE);return;}
                if(selected!=null&&c==ClickType.LEFT)purchase(p,Model.valueOf(selected));
            }else if(slot==45)m.page--;else if(slot==53)m.page++;
            else if(m.type==Page.GARAGE&&slot==49)park(p.getUniqueId(),true);

            else if(selected!=null){
                Car car=cars.get(UUID.fromString(selected));if(car==null)throw new IllegalArgumentException("Nie ma pojazdu.");
                if(m.type==Page.ADMIN){
                    if(c==ClickType.LEFT){if(active(car)!=null)park(car.owner,true);}
                }else{requireOwner(p,car);if(c==ClickType.LEFT){spawn(p,car);p.closeInventory();return;}else if(c==ClickType.SHIFT_LEFT){openTune(p,car);return;}else if(c==ClickType.RIGHT||c==ClickType.SHIFT_RIGHT)service(p,car,c==ClickType.SHIFT_RIGHT);}
            }
            draw(p,m);p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,.3f,1.2f);
        }catch(RuntimeException ex){tell(p,"§c"+ex.getMessage());draw(p,m);}finally{m.pending=false;}});
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void horseInventory(InventoryOpenEvent e){if(e.getInventory().getHolder() instanceof Entity ent&&byEntity(ent)!=null)e.setCancelled(true);}
    private static final String MECH="snnc_mechanic_v19";
    private void mechanicPoint(Player p,boolean remove){
        var ray=p.rayTraceBlocks(7);
        if(ray==null||ray.getHitBlock()==null)throw new IllegalArgumentException("Wskaż blok stanowiska.");
        Block b=ray.getHitBlock();
        Location pos=b.getLocation().add(.5,1.01,.5);
        World w=p.getWorld();
        List<Entity> existing=w.getNearbyEntities(pos,.43,2,.43).stream()
            .filter(e->e.getScoreboardTags().contains(MECH)&&e.getLocation().getY()>=pos.getY()-.02&&e.getLocation().getY()<pos.getY()+1.8).toList();
        if(remove){if(existing.isEmpty())throw new IllegalArgumentException("Wskaż podstawę mechanika.");
            existing.forEach(Entity::remove);tell(p,"§aUsunięto stanowisko.");return;}
        if(!existing.isEmpty()||!b.getType().isSolid()||!b.getRelative(0,1,0).isPassable()||!b.getRelative(0,2,0).isPassable())
            throw new IllegalArgumentException("Potrzebne dwa wolne bloki nad podstawą.");
        List<Entity> created=new ArrayList<>();
        try{
            created.add(w.spawn(pos,Interaction.class,h->{h.addScoreboardTag(MECH);h.setPersistent(true);h.setInteractionWidth(.95f);h.setInteractionHeight(1.38f);h.setResponsive(true);}));
            for(int i=0;i<4;i++){
                final int j=i;
                created.add(w.spawn(pos.clone().add(0,new double[]{0,.12,.76,.82}[j],0),BlockDisplay.class,d->{
                    d.addScoreboardTag(MECH);d.setPersistent(true);
                    d.setBlock(new Material[]{Material.BLACK_CONCRETE,Material.POLISHED_DEEPSLATE,Material.ORANGE_CONCRETE,Material.ANVIL}[j].createBlockData());
                    float side=j==1?.73f:.88f, height=new float[]{.12f,.64f,.06f,.55f}[j];
                    d.setTransformation(new Transformation(new Vector3f(-side/2,0,-side/2),new Quaternionf(),new Vector3f(side,height,side),new Quaternionf()));
                }));
            }
            created.add(w.spawn(pos.clone().add(0,1.48,0),TextDisplay.class,d->{
                d.addScoreboardTag(MECH);d.setPersistent(true);d.setBillboard(Display.Billboard.VERTICAL);
                d.text(LegacyComponentSerializer.legacySection().deserialize("§6§lMECHANIK\n§fPPM • Naprawa i tuning"));
                d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.52f),new Quaternionf()));
            }));
        }catch(RuntimeException ex){created.forEach(Entity::remove);throw ex;}
        tell(p,"§aPostawiono mechanika. Podjedź na 6 bloków i wysiądź.");
    }
    private Ride checkBay(Player p,Interaction bay,UUID car){
        requireUse(p);
        if(!bay.isValid()||!bay.getScoreboardTags().contains(MECH)||bay.getWorld()!=p.getWorld()
            ||bay.getLocation().distanceSquared(p.getLocation())>25||p.isInsideVehicle()||p.isDead()||p.getGameMode()==GameMode.SPECTATOR)
            throw new IllegalArgumentException("Wysiądź i podejdź do stanowiska.");
        FuelVehicle v=fuelVehicle(p);
        if(v==null||!v.id().equals(car)||!v.stopped()||v.occupied()||v.location().getWorld()!=bay.getWorld()
            ||v.location().distanceSquared(bay.getLocation())>36)
            throw new IllegalArgumentException("Zatrzymaj własne auto do 6 bloków od mechanika i wysiądź.");
        Ride r=rides.get(p.getUniqueId());r.parkedTicks=0;return r;
    }
    private void workshop(Player p,Interaction bay){
        Ride r=rides.get(p.getUniqueId());
        if(r==null)throw new IllegalArgumentException("Podjedź własnym autem do mechanika.");
        checkBay(p,bay,r.car.id);
        Menu m=new Menu(p,Page.TUNE);m.bay=bay;m.tuning=r.car.id;draw(p,m);p.openInventory(m.inventory);
    }
    private void repaint(Ride r){
        r.linked=false;
        if(r.hit!=null)r.hit.remove();
        for(Part part:r.parts)part.display.remove();
        r.parts.clear();
        spawning=true;try{buildModel(r);}catch(RuntimeException ex){
            park(r.car.owner,false);plugin.getLogger().warning("Model po tuningu: "+ex);
            throw new IllegalArgumentException("Zapisano tuning. Auto wróciło do garażu po błędzie modelu.");
        }finally{spawning=false;}
    }
    private void interact(PlayerInteractEntityEvent e){
        if(e.getRightClicked() instanceof Interaction bay&&bay.getScoreboardTags().contains(MECH)){
            e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;
            Player user=e.getPlayer();long time=System.nanoTime();Long prior=clicks.put(user.getUniqueId(),time);
            if(prior!=null&&time-prior<300_000_000L)return;
            try{workshop(user,bay);}catch(RuntimeException ex){tell(user,"§c"+ex.getMessage());}return;
        }
        Entity ent=e.getRightClicked();if(!ent.getPersistentDataContainer().has(entityKey))return;e.setCancelled(true);Ride r=byEntity(ent);if(r==null||e.getHand()!=EquipmentSlot.HAND)return;
        long now=System.nanoTime();Long last=clicks.put(e.getPlayer().getUniqueId(),now);if(last!=null&&now-last<350_000_000L)return;
        try{mount(e.getPlayer(),r);}catch(RuntimeException ex){tell(e.getPlayer(),"§c"+ex.getMessage());}
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void interactEntity(PlayerInteractEntityEvent e){interact(e);}
    @EventHandler(priority=EventPriority.HIGHEST) public void interactAt(PlayerInteractAtEntityEvent e){interact(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void mountGuard(org.spigotmc.event.entity.EntityMountEvent e){
        if(e.getEntity().equals(mountingPart))return;
        if(!e.getMount().getPersistentDataContainer().has(entityKey))return;
        Ride r=byEntity(e.getMount());
        if(r==null||!(e.getEntity() instanceof Player p)||!enabled()||!p.hasPermission(USE)||plugin.jailSeconds(p)>0||
          !(e.getMount().equals(r.horse)?mayDrive(r,p):r.seats.containsValue(e.getMount())&&p.getUniqueId().equals(r.boarding)))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void entitySpawn(EntitySpawnEvent e){if(e.getEntity().getPersistentDataContainer().has(entityKey)&&!spawning&&byEntity(e.getEntity())==null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void leash(PlayerLeashEntityEvent e){if(e.getEntity().getPersistentDataContainer().has(entityKey))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void horseTeleport(EntityTeleportEvent e){Ride r=byEntity(e.getEntity());if(r!=null&&e.getEntity().equals(r.horse)&&!r.moving)e.setCancelled(true);}
    @EventHandler public void manipulate(PlayerArmorStandManipulateEvent e){if(e.getRightClicked().getPersistentDataContainer().has(entityKey))e.setCancelled(true);}
    @EventHandler public void damageEntity(EntityDamageEvent e){if(e.getEntity().getPersistentDataContainer().has(entityKey))e.setCancelled(true);}
    @EventHandler public void deathEntity(EntityDeathEvent e){Ride r=byEntity(e.getEntity());if(r!=null){e.getDrops().clear();e.setDroppedExp(0);park(r.car.owner,true);}}
    @EventHandler public void quit(PlayerQuitEvent e){park(e.getPlayer().getUniqueId(),false);clicks.remove(e.getPlayer().getUniqueId());bumped.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void death(PlayerDeathEvent e){park(e.getEntity().getUniqueId(),false);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){Ride r=rides.get(e.getPlayer().getUniqueId());if(r!=null&&!r.moving)Bukkit.getScheduler().runTask(plugin,()->park(e.getPlayer().getUniqueId(),false));}
    @EventHandler public void unload(ChunkUnloadEvent e){
        for(Ride r:new ArrayList<>(rides.values()))if(r.horse.getWorld().equals(e.getWorld())&&r.horse.getLocation().getBlockX()>>4==e.getChunk().getX()&&r.horse.getLocation().getBlockZ()>>4==e.getChunk().getZ())park(r.car.owner,false);
    }
    @EventHandler public void entities(EntitiesLoadEvent e){for(Entity ent:e.getEntities())if(ent.getPersistentDataContainer().has(entityKey)&&byEntity(ent)==null)ent.remove();else trackBoard(ent);}
    public List<Option> adminOptions(){
        List<Option> out=new ArrayList<>();out.add(plugin.booleanOption("cars.push-players","Odpychanie pieszych",true));out.add(plugin.booleanOption("cars.smooth-model","Płynny model auta",true));out.add(plugin.booleanOption("cars.salon-enabled","Salon — otwarty",true));
        out.add(plugin.numberOption("cars.repair-price","Naprawa PLN/%",12,0,100000));
        out.add(plugin.numberOption("cars.acceleration-percent","Przyspieszenie wszystkich aut (%)",115,50,200));
        out.add(plugin.numberOption("cars.grip-price","Przyczepność — PLN za poziom",1200,0,1000000));out.add(plugin.numberOption("cars.paint-price","Lakier — PLN",350,0,1000000));out.add(plugin.numberOption("cars.exhaust-price","Wydech — PLN",750,0,1000000));out.add(plugin.numberOption("cars.engine-price","Silnik — PLN / poziom",3500,0,1000000));out.add(plugin.numberOption("cars.spoiler-price","Spoiler — PLN",800,0,1000000));out.add(plugin.numberOption("cars.neon-price","Neon — PLN",1000,0,1000000));
        out.add(plugin.numberOption("cars.consumption","Litry / 1000 bloków",16,1,200));out.add(plugin.numberOption("cars.max-owned","Limit aut na gracza",8,1,28));
        out.add(plugin.numberOption("cars.max-active","Limit aktywnych aut",16,1,ACTIVE_CAP));out.add(plugin.numberOption("cars.park-timeout","Auto powraca do garażu po (s)",120,10,1800));
        for(Model model:Model.values()){
            String k="cars.models."+model.key()+".";
            out.add(plugin.booleanOption(k+"enabled",model.title+" — sprzedaż",true));out.add(plugin.numberOption(k+"price",model.title+" — PLN",model.price,1,100000000));out.add(plugin.numberOption(k+"speed",model.title+" — km/h",model.speed,10,220));
        }
        return out;
    }
    public boolean command(CommandSender sender,String cmd,String[] a){
        try{
            if(cmd.equals("caradmin")){
                if(!sender.hasPermission(ADMIN)&&!sender.hasPermission("snnc.admin.settings"))throw new IllegalArgumentException("Brak uprawnień.");
                if(a.length>=1&&a.length<=2&&sender instanceof Player admin&&Set.of("driftboard","removedriftboard").contains(a[0])){
                    boardCommand(admin,a);return true;
                }
                if(a.length==1&&sender instanceof Player operator&&Set.of("mechanic","removemechanic").contains(a[0])){
                    mechanicPoint(operator,a[0].equals("removemechanic"));return true;
                }
                if(a.length==0&&sender instanceof Player p){openAdmin(p);return true;}
                if(a.length==1&&a[0].equals("list")){tell(sender,"Pojazdy: "+cars.size()+" | aktywne: "+rides.size());return true;}
                if(a.length==2&&a[0].equals("park")){Player p=Bukkit.getPlayerExact(a[1]);if(p==null)throw new IllegalArgumentException("Gracz offline.");park(p.getUniqueId(),true);return true;}
                return false;
            }
            if(!(sender instanceof Player p))throw new IllegalArgumentException("Komenda wymaga gracza.");

            if(cmd.equals("garaz")&&a.length==0){open(p,Page.GARAGE);return true;}
            if(cmd.equals("auto")){
                if(a.length==1&&a[0].equals("empty")){
                    requireUse(p);Ride r=rides.get(p.getUniqueId());
                    if(r==null||Math.abs(r.kmh)>.1)throw new IllegalArgumentException("Najpierw zatrzymaj swój pojazd.");
                    r.seats.values().forEach(seat->{seat.eject();seat.remove();});r.seats.clear();
                    if(r.driverId!=null&&!r.driverId.equals(r.car.owner)){
                        Player driver=Bukkit.getPlayer(r.driverId);if(driver!=null)r.horse.removePassenger(driver);
                    }
                    tell(p,"§aPasażerowie wysiedli.");return true;
                }
                if(a.length>=1&&a[0].equals("keys")){
                    requireUse(p);Ride r=rides.get(p.getUniqueId());
                    if(r==null)throw new IllegalArgumentException("Najpierw przywołaj swój samochód.");
                    if(a.length==1){tell(p,"Klucze • "+r.keys.stream().map(id->Bukkit.getOfflinePlayer(id).getName()).toList());return true;}
                    if(a.length==2&&a[1].equals("clear")){
                        if(r.driverId!=null&&!r.driverId.equals(r.car.owner))throw new IllegalArgumentException("Najpierw niech kierowca wysiądzie.");
                        r.keys.clear();tell(p,"Cofnięto klucze.");return true;
                    }
                    if(a.length!=3||!Set.of("give","revoke").contains(a[1]))throw new IllegalArgumentException("/auto keys give|revoke <nick>");
                    Player other=Bukkit.getPlayerExact(a[2]);
                    if(other==null||other.equals(p))throw new IllegalArgumentException("Wybierz innego gracza online.");
                    if(a[1].equals("give")){
                        if(p.getWorld()!=other.getWorld()||p.getLocation().distanceSquared(other.getLocation())>36)throw new IllegalArgumentException("Podejdź do gracza na 6 bloków.");
                        r.keys.add(other.getUniqueId());tell(other,"§aOtrzymujesz klucze do "+r.car.model.title+" do zaparkowania. PPM na auto.");
                    }else{
                        if(other.getUniqueId().equals(r.driverId))throw new IllegalArgumentException("Kierowca musi najpierw wysiąść.");
                        r.keys.remove(other.getUniqueId());tell(other,"Cofnięto klucze.");
                    }
                    tell(p,"§aZaktualizowano dostęp • "+other.getName());return true;
                }
                if(a.length>=1&&a.length<=2&&Set.of("top","drift").contains(a[0])){
                    if(!p.hasPermission(USE))throw new IllegalArgumentException("Brak uprawnień.");
                    if(scores==null)throw new IllegalArgumentException("Ranking niedostępny.");
                    var stat=scores.get(p.getUniqueId());
                    if(a[0].equals("top"))p.sendMessage(scores.board(a.length==2?a[1]:"punkty"));
                    else tell(p,"§6§lDRIFT §bLv."+stat.level()+" §f"+stat.points()+" / "+DriftRun.next(stat.points())+
                        " XP\n§7Drifty §e"+stat.runs()+" §7• Łącznie §e"+DriftScores.duration(stat.ticks())+" §7• Rekord §e"+DriftScores.duration(stat.best()));
                    return true;
                }
                if(a.length==0){open(p,Page.GARAGE);return true;}
                if(a.length==1&&a[0].equals("park")){park(p.getUniqueId(),true);return true;}
                if(a.length==1&&a[0].equals("exit")){if(byEntity(p.getVehicle())!=null)p.leaveVehicle();return true;}
                if(a.length==1&&a[0].equals("enter")){
                    requireUse(p);Ride r=rides.get(p.getUniqueId());if(r==null)throw new IllegalArgumentException("Najpierw przywołaj auto z garażu.");mount(p,r);return true;
                }
                if(a.length==1&&a[0].equals("horn")){
                    requireUse(p);Ride r=byEntity(p.getVehicle());if(r==null||!r.horse.getPassengers().contains(p))throw new IllegalArgumentException("Nie prowadzisz.");
                    long now=System.nanoTime();Long last=clicks.put(p.getUniqueId(),now);if(last==null||now-last>1_000_000_000L)r.horse.getWorld().playSound(r.horse.getLocation(),Sound.ITEM_GOAT_HORN_SOUND_0,.55f,1.1f);return true;
                }
            }
        }catch(RuntimeException ex){tell(sender,"§c"+ex.getMessage());return true;}
        return false;
    }
    public List<String> complete(CommandSender p,String cmd,String[] a){
        if(a.length==0)return List.of();List<String> values=a.length==2&&a[0].equals("keys")?List.of("give","revoke","clear"):a.length==3&&a[0].equals("keys")?Bukkit.getOnlinePlayers().stream().map(Player::getName).toList():a.length==2&&Set.of("top","driftboard").contains(a[0])?SORTS:cmd.equals("auto")&&a.length==1?List.of("park","horn","enter","exit","drift","top","keys","empty"):cmd.equals("caradmin")&&a.length==1?List.of("list","park","mechanic","removemechanic","driftboard","removedriftboard"):cmd.equals("caradmin")&&a.length==2&&a[0].equals("park")?Bukkit.getOnlinePlayers().stream().map(Player::getName).toList():List.of();
        return values.stream().filter(s->s.toLowerCase(Locale.ROOT).startsWith(a[a.length-1].toLowerCase(Locale.ROOT))).toList();
    }
    public void disable(){ticker.cancel();saveScores();for(Ride r:new ArrayList<>(rides.values()))destroy(r);rides.clear();if(dirty)safeSave();}
}
