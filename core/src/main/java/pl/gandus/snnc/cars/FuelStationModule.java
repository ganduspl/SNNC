package pl.gandus.snnc.cars;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import pl.gandus.snnc.admin.Option;
import pl.gandus.snnc.core.CorePlugin;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static pl.gandus.snnc.cars.FuelRules.*;

public final class FuelStationModule implements Listener {
    private static final String ADMIN="snnc.fuel.admin", USE="snnc.cars.use";
    private static final LegacyComponentSerializer TEXT=LegacyComponentSerializer.legacySection();
    private final CorePlugin core;private final CarModule cars;private final File file;private final NamespacedKey boardKey;
    private final Map<String,Station> stations=new LinkedHashMap<>();
    private final Map<Point,Endpoint> points=new HashMap<>();
    private final Map<Point,TextDisplay> boards=new HashMap<>();
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final Map<UUID,Long> lastLiter=new HashMap<>();
    private final BukkitTask ticker;private long clock;
    private record Point(UUID world,int x,int y,int z){
        static Point of(Block b){return new Point(b.getWorld().getUID(),b.getX(),b.getY(),b.getZ());}
        Location center(){World w=Bukkit.getWorld(world);return w==null?null:new Location(w,x+.5,y+.5,z+.5);}
    }
    private record Station(String id,UUID world,double x,double y,double z,int radius){
        boolean contains(Location l){return l!=null&&l.getWorld()!=null&&l.getWorld().getUID().equals(world)&&Math.abs(l.getY()-y)<=12&&Math.hypot(l.getX()-x,l.getZ()-z)<=radius;}
    }
    private enum Type{PUMP,CASH,BOARD}
    private record Endpoint(String station,Type type,Grade grade,BlockFace face){}
    private static final class Session{
        final Point point;long pulse;
        Session(Point point,long pulse){this.point=point;this.pulse=pulse;}
    }
    public FuelStationModule(CorePlugin core,CarModule cars){
        this.core=core;this.cars=cars;file=new File(core.getDataFolder(),"fuel-stations.yml");boardKey=new NamespacedKey(core,"fuel_board");
        load();
        for(World w:Bukkit.getWorlds())for(TextDisplay d:w.getEntitiesByClass(TextDisplay.class))if(d.getPersistentDataContainer().has(boardKey))d.remove();
        Bukkit.getPluginManager().registerEvents(this,core);
        ticker=Bukkit.getScheduler().runTaskTimer(core,this::tick,5,5);
    }
    private int fillDefault(){int old=core.getConfig().getInt("fuel.litre-ticks",20);return old==20?8:Math.max(3,Math.min(100,old));}
    private int cfg(String k,int d,int min,int max){return Math.max(min,Math.min(max,core.getConfig().getInt("fuel."+k,d)));}
    private boolean enabled(){return core.getConfig().getBoolean("fuel.enabled",true)&&core.getConfig().getBoolean("modules.cars",true);}
    private int price(Grade g){return cfg("prices."+g.key(),g==Grade.PB95?Math.max(1,Math.min(10000,core.getConfig().getInt("cars.fuel-price",8))):g.price,1,10000);}
    private void msg(CommandSender p,String s){p.sendMessage("§a§lStacja paliw §8» §r"+s);}
    private void load(){
        if(!file.exists())return;
        try{
            YamlConfiguration y=new YamlConfiguration();y.load(file);
            var sec=y.getConfigurationSection("stations");
            if(sec!=null)for(String id:sec.getKeys(false)){
                if(!id.matches("[a-z0-9_-]{1,24}")||stations.size()>=32)throw new IOException("Nieprawidłowa stacja");
                String k="stations."+id+".";
                Station s=new Station(id,UUID.fromString(y.getString(k+"world")),y.getDouble(k+"x"),y.getDouble(k+"y"),y.getDouble(k+"z"),y.getInt(k+"radius"));
                if(!Double.isFinite(s.x)||!Double.isFinite(s.y)||!Double.isFinite(s.z)||s.radius<8||s.radius>128)throw new IOException("Nieprawidłowy obszar stacji");
                stations.put(id,s);
            }
            var ep=y.getConfigurationSection("points");
            if(ep!=null)for(String id:ep.getKeys(false)){
                String k="points."+id+".";Point p=new Point(UUID.fromString(y.getString(k+"world")),y.getInt(k+"x"),y.getInt(k+"y"),y.getInt(k+"z"));
                String station=y.getString(k+"station");Type type=Type.valueOf(y.getString(k+"type"));Grade g=type==Type.PUMP?Grade.valueOf(y.getString(k+"grade")):null;
                BlockFace face=BlockFace.valueOf(y.getString(k+"face","SOUTH"));
                if(!stations.containsKey(station)||points.containsKey(p)||points.size()>=256)throw new IOException("Nieprawidłowy punkt stacji");
                points.put(p,new Endpoint(station,type,g,face));
            }
        }catch(Exception e){throw new IllegalStateException("Nie odczytano fuel-stations.yml; plik pozostawiono.",e);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();
        stations.forEach((id,s)->{String k="stations."+id+".";y.set(k+"world",s.world.toString());y.set(k+"x",s.x);y.set(k+"y",s.y);y.set(k+"z",s.z);y.set(k+"radius",s.radius);});
        int i=0;for(var entry:points.entrySet()){
            Point p=entry.getKey();Endpoint e=entry.getValue();String k="points."+(i++)+".";
            y.set(k+"world",p.world.toString());y.set(k+"x",p.x);y.set(k+"y",p.y);y.set(k+"z",p.z);y.set(k+"station",e.station);y.set(k+"type",e.type.name());y.set(k+"face",e.face.name());if(e.grade!=null)y.set(k+"grade",e.grade.name());
        }
        try{Files.createDirectories(file.toPath().getParent());Path tmp=file.toPath().resolveSibling("fuel-stations.yml.tmp");y.save(tmp.toFile());try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}}
        catch(IOException e){throw new IllegalStateException("Nie zapisano stacji.",e);}
    }
    private Station requireStation(String id){Station s=stations.get(id);if(s==null)throw new IllegalArgumentException("Nie ma stacji "+id+".");return s;}
    private String boardText(Endpoint e){
        if(e.type==Type.PUMP)return "§a§l"+e.grade.label+"\n§f"+price(e.grade)+" PLN/L\n§7Przytrzymaj PPM";
        if(e.type==Type.CASH)return "§a§lKASA\n§fPPM — zapłać za paliwo";
        return "§a§lSTACJA PALIW\n§8────────────\n§fPb 95  §a"+price(Grade.PB95)+" PLN/L\n§fPb 98  §a"+price(Grade.PB98)+" PLN/L\n§fDiesel  §e"+price(Grade.DIESEL)+" PLN/L";
    }
    private final Map<Point,List<Entity>> models=new HashMap<>();
    private final Map<UUID,Point> pumpHits=new HashMap<>();
    private void clearModel(List<Entity> list){
        for(Entity e:list){pumpHits.remove(e.getUniqueId());e.remove();}
    }
    private void detail(List<Entity> list,Location origin,BlockFace f,Material material,double right,double y,double front,float w,float h,float depth){
        float sx=f.getModX()==0?w:depth,sz=f.getModZ()==0?w:depth;
        // Anchor at the real block to keep every part in the same chunk.
        list.add(origin.getWorld().spawn(origin,BlockDisplay.class,d->{
            d.setPersistent(false);d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.6f);
            d.setBlock(material.createBlockData());
            d.setTransformation(new Transformation(new Vector3f((float)(right*f.getModZ()+front*f.getModX())-sx/2,
                (float)y,(float)(-right*f.getModX()+front*f.getModZ())-sz/2),
                new Quaternionf(),new Vector3f(sx,h,sz),new Quaternionf()));
        }));
    }
    private void model(Point point,Endpoint ep){
        if(ep.type==Type.BOARD||models.containsKey(point))return;
        Location c=point.center();if(c==null||!c.getBlock().getRelative(0,1,0).isPassable())return;
        BlockFace f=ep.face.getModY()==0?ep.face:BlockFace.SOUTH;
        boolean pump=ep.type==Type.PUMP;
        Material stripe=!pump?Material.LIGHT_BLUE_CONCRETE:switch(ep.grade){
            case PB95->Material.LIME_CONCRETE;case PB98->Material.GREEN_CONCRETE;case DIESEL->Material.YELLOW_CONCRETE;};
        List<Entity> list=new ArrayList<>();
        try{
            detail(list,c,f,Material.POLISHED_BLACKSTONE,0,.50,0,.86f,.11f,.77f);
            detail(list,c,f,stripe,0,.61,0,.83f,.045f,.74f);
            detail(list,c,f,Material.LIGHT_GRAY_CONCRETE,0,.655,0,.78f,pump?.68f:.34f,.52f);
            detail(list,c,f,Material.BLACK_CONCRETE,0,.71,.265,.70f,pump?.43f:.23f,.025f);
            if(pump){
                detail(list,c,f,stripe,0,1.33,0,.91f,.09f,.69f);
                detail(list,c,f,Material.BLACK_CONCRETE,.44,.03,.54,.06f,1.15f,.065f);
                detail(list,c,f,Material.BLACK_CONCRETE,.33,.01,.54,.28f,.065f,.065f);
                detail(list,c,f,Material.BLACK_CONCRETE,.22,.07,.54,.055f,.58f,.065f);
                detail(list,c,f,stripe,.22,.65,.54,.11f,.25f,.11f);
                for(int i=0;i<3;i++)detail(list,c,f,stripe,-.22+i*.19,1.19,.28,.11f,.045f,.03f);
            }else{
                detail(list,c,f,Material.BLACK_CONCRETE,0,.655,.38,.72f,.035f,.19f);
                for(int i=0;i<4;i++)detail(list,c,f,i==3?stripe:Material.IRON_BLOCK,-.24+.16*i,.69,.38,.12f,.025f,.10f);
            }
            Interaction h=c.getWorld().spawn(c.clone().add(0,.5,0),Interaction.class,d->{
                d.setPersistent(false);d.setInteractionWidth(.92f);d.setInteractionHeight(pump?.94f:.54f);d.setResponsive(true);});
            list.add(h);pumpHits.put(h.getUniqueId(),point);models.put(point,list);
        }catch(RuntimeException ex){clearModel(list);throw ex;}
    }
    private void useModel(PlayerInteractEntityEvent e){
        Point point=pumpHits.get(e.getRightClicked().getUniqueId());if(point==null)return;
        e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;
        Endpoint ep=points.get(point);if(ep==null)return;
        UUID id=e.getPlayer().getUniqueId();
        if(Objects.equals(taps.put(id,clock),clock))return;
        use(e.getPlayer(),point,ep);
    }
    private final Map<UUID,Long> taps=new HashMap<>();
    @EventHandler public void modelClick(PlayerInteractEntityEvent e){useModel(e);}
    @EventHandler public void modelAt(PlayerInteractAtEntityEvent e){useModel(e);}
    @EventHandler public void leaveModel(PlayerQuitEvent e){taps.remove(e.getPlayer().getUniqueId());}
    private void refreshBoards(){
        models.entrySet().removeIf(x->{
            if(points.containsKey(x.getKey())&&x.getValue().stream().allMatch(Entity::isValid))return false;
            clearModel(x.getValue());return true;
        });
        boards.entrySet().removeIf(x->{if(!points.containsKey(x.getKey())||!x.getValue().isValid()){x.getValue().remove();return true;}return false;});
        for(var entry:points.entrySet()){
            Point p=entry.getKey();Endpoint e=entry.getValue();Location l=p.center();if(l==null||!l.getWorld().isChunkLoaded(p.x>>4,p.z>>4))continue;
            boolean hadModel=models.containsKey(p);
            model(p,e);
            if(!hadModel&&models.containsKey(p)&&boards.containsKey(p))boards.remove(p).remove();
            TextDisplay d=boards.get(p);
            if(d==null){
                if(e.type==Type.BOARD){l.add(e.face.getDirection().multiply(.515)).subtract(0,.35,0);l.setDirection(e.face.getDirection());}
                else if(models.containsKey(p)){
                    BlockFace front=e.face.getModY()==0?e.face:BlockFace.SOUTH;
                    l.add(front.getDirection().multiply(.292)).add(0,e.type==Type.PUMP?.795:.76,0);
                    l.setDirection(front.getDirection());
                }else l.add(0,.65,0);
                final boolean fixed=e.type==Type.BOARD||models.containsKey(p);
                final float scale=e.type==Type.BOARD?1.8f:fixed?(e.type==Type.PUMP?.295f:.195f):.45f;
                d=l.getWorld().spawn(l,TextDisplay.class,t->{t.getPersistentDataContainer().set(boardKey,PersistentDataType.BYTE,(byte)1);t.setPersistent(false);t.setBillboard(fixed?Display.Billboard.FIXED:Display.Billboard.VERTICAL);t.setBackgroundColor(Color.fromARGB(210,14,24,20));t.setShadowed(true);t.setLineWidth(240);t.setBrightness(new Display.Brightness(15,15));t.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(scale,scale,scale),new Quaternionf()));});
                boards.put(p,d);
            }
            var text=TEXT.deserialize(boardText(e));if(!text.equals(d.text()))d.text(text);
        }
    }
    private boolean canUse(Player p){return p.hasPermission(USE)&&!p.isDead()&&!p.isInsideVehicle()&&p.getGameMode()!=GameMode.SPECTATOR&&core.jailSeconds(p)==0;}
    private boolean near(Player p,Point point,double range){Location l=point.center();return l!=null&&l.getWorld()==p.getWorld()&&l.distanceSquared(p.getLocation())<=range*range;}
    private boolean validPump(Player p,Point point,Endpoint ep){
        if(!enabled()||ep==null||ep.type!=Type.PUMP||!canUse(p)||!near(p,point,4.5)||!p.getInventory().getItemInMainHand().getType().isAir())return false;
        Station s=stations.get(ep.station);return s!=null&&s.contains(p.getLocation())&&point.center().getBlock().getType().isSolid();
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void interact(PlayerInteractEvent event){
        if(event.getAction()!=Action.RIGHT_CLICK_BLOCK||event.getClickedBlock()==null)return;
        Point point=Point.of(event.getClickedBlock());Endpoint ep=points.get(point);if(ep==null||ep.type==Type.BOARD)return;
        event.setCancelled(true);if(event.getHand()!=EquipmentSlot.HAND)return;
        use(event.getPlayer(),point,ep);
    }
    private void use(Player p,Point point,Endpoint ep){
        UUID id=p.getUniqueId();
        try{
            if(!canUse(p)||!near(p,point,4.5))throw new IllegalArgumentException("Nie możesz teraz korzystać ze stacji.");
            if(ep.type==Type.CASH){
                sessions.remove(id);CarModule.FuelBill b=cars.fuelBill(id);
                if(b==null){msg(p,"§7Nie masz rachunku.");return;}
                if(!b.caught()&&!b.station().equals(ep.station))throw new IllegalArgumentException("Zapłać w kasie stacji "+b.station()+".");
                int paid=cars.payFuel(p,false);msg(p,"§aZapłacono "+paid+" PLN. Dziękujemy!");p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,.65f,1.3f);return;
            }
            if(!validPump(p,point,ep))throw new IllegalArgumentException("Wysiądź, podejdź z pustą ręką do dystrybutora.");
            if(points.entrySet().stream().noneMatch(x->x.getValue().type==Type.CASH&&x.getValue().station.equals(ep.station)))throw new IllegalArgumentException("Stacja nie ma jeszcze kasy.");
            var bill=cars.fuelBill(id);
            if(bill!=null&&(bill.caught()||!bill.station().equals(ep.station)))throw new IllegalArgumentException("Najpierw opłać wcześniejszy rachunek.");
            CarModule.FuelVehicle v=cars.fuelVehicle(p);
            if(v==null||!v.stopped()||v.occupied()||!stations.get(ep.station).contains(v.location())||v.location().distanceSquared(point.center())>Math.pow(cfg("pump-distance",5,3,10),2))throw new IllegalArgumentException("Zaparkuj własne auto obok dystrybutora i wysiądź.");
            for(var x:sessions.entrySet())if(!x.getKey().equals(id)&&x.getValue().point.equals(point)&&clock-x.getValue().pulse<=10)throw new IllegalArgumentException("Dystrybutor zajęty.");
            Session ses=sessions.get(id);if(ses==null||!ses.point.equals(point)){ses=new Session(point,clock);sessions.put(id,ses);}else ses.pulse=clock;
        }catch(RuntimeException e){msg(p,"§c"+e.getMessage());sessions.remove(id);}
    }
    private void tick(){
        clock+=5;
        if(clock%20==0)try{refreshBoards();}catch(RuntimeException e){core.getLogger().warning("Tablice paliw: "+e);}
        for(Player p:Bukkit.getOnlinePlayers()){
            UUID id=p.getUniqueId();
            try{
                var b=cars.fuelBill(id);
                if(b!=null&&!b.caught()){
                    Station s=stations.get(b.station());CarModule.FuelVehicle v=cars.fuelVehicle(p);
                    boolean outside=s==null||!s.contains(p.getLocation())||v!=null&&v.id().equals(b.car())&&!s.contains(v.location());
                    if(outside){
                        sessions.remove(id);
                        boolean caught=FuelRules.detected(cfg("detection",50,0,100),java.util.concurrent.ThreadLocalRandom.current().nextInt(100));
                        b=cars.departFuel(id,caught,cfg("fine",250,0,1000000),core.getConfig().getBoolean("fuel.jail-enabled",true));
                        if(caught){
                            msg(p,"§cWykryto odjazd bez zapłaty. Rachunek i mandat: "+b.amount()+" PLN.");
                            int paid=cars.payFuel(p,true);msg(p,"§ePobrano "+paid+" PLN. Resztę zapłać przy dowolnej kasie.");
                            b=cars.fuelBill(id);
                        }else msg(p,"§7Nie wykryto odjazdu bez zapłaty.");
                    }
                }
                if(b!=null&&b.jailPending()&&!p.isDead()){
                    cars.parkForFuelArrest(p);
                    boolean jailed=core.fuelArrest(p,cfg("jail-seconds",120,5,3600));
                    cars.finishFuelJail(id);
                    if(!jailed)msg(p,"§eAreszt wyłączony lub nie skonfigurowano więzienia; mandat pozostaje.");
                }
                Session ses=sessions.get(id);if(ses==null)continue;Endpoint ep=points.get(ses.point);
                if(!validPump(p,ses.point,ep)||clock-ses.pulse>10&&!p.isSneaking()){sessions.remove(id);var bill=cars.fuelBill(id);if(bill!=null&&!bill.caught())msg(p,"§eTankowanie przerwane. Kasa: "+bill.amount()+" PLN.");continue;}
                // Sneak is a reliable hold alternative for clients that do not repeat block-use packets.
                if(p.isSneaking())ses.pulse=clock;
                if(clock-lastLiter.getOrDefault(id,-100L)<cfg("fill-ticks",fillDefault(),3,100))continue;
                CarModule.FuelVehicle v=cars.fuelVehicle(p);
                if(v==null||!stations.get(ep.station).contains(v.location()))throw new IllegalArgumentException("Auto musi stać w strefie stacji.");
                CarModule.FuelResult result=cars.dispense(p,ep.station,ses.point.center(),ep.grade,price(ep.grade),cfg("pump-distance",5,3,10));
                lastLiter.put(id,clock);
                p.sendActionBar(TEXT.deserialize("§a§l"+ep.grade.label+" §8| §f"+String.format(Locale.ROOT,"%.1f",result.tank())+" L §8| §eDo zapłaty "+result.amount()+" PLN"));
                p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_HAT,.45f,.8f);
                if(result.tank()>=v.capacity()-.000001){sessions.remove(id);msg(p,"§aBak pełny. Udaj się do kasy: "+result.amount()+" PLN.");}
            }catch(RuntimeException e){sessions.remove(id);msg(p,"§c"+e.getMessage());}
        }
    }
    @EventHandler public void quit(PlayerQuitEvent e){sessions.remove(e.getPlayer().getUniqueId());lastLiter.remove(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void breakBlock(BlockBreakEvent e){if(points.containsKey(Point.of(e.getBlock()))){e.setCancelled(true);msg(e.getPlayer(),"§cNajpierw usuń punkt poleceniem /fueladmin removeblock.");}}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void explode(BlockExplodeEvent e){e.blockList().removeIf(b->points.containsKey(Point.of(b)));}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void explode(org.bukkit.event.entity.EntityExplodeEvent e){e.blockList().removeIf(b->points.containsKey(Point.of(b)));}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void piston(BlockPistonExtendEvent e){if(e.getBlocks().stream().anyMatch(b->points.containsKey(Point.of(b))||points.containsKey(Point.of(b.getRelative(e.getDirection())))))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void piston(BlockPistonRetractEvent e){if(e.getBlocks().stream().anyMatch(b->points.containsKey(Point.of(b))||points.containsKey(Point.of(b.getRelative(e.getDirection())))))e.setCancelled(true);}
    @EventHandler public void entities(EntitiesLoadEvent e){for(Entity x:e.getEntities())if(x instanceof TextDisplay&&x.getPersistentDataContainer().has(boardKey)&&!boards.containsValue(x))x.remove();}
    public List<Option> adminOptions(){
        List<Option> out=new ArrayList<>();out.add(core.booleanOption("fuel.enabled","Stacje — tankowanie",true));
        for(Grade g:Grade.values())out.add(core.numberOption("fuel.prices."+g.key(),g.label+" PLN/L",price(g),1,10000));
        out.add(core.numberOption("fuel.detection","Wykrycie odjazdu (%)",50,0,100));out.add(core.numberOption("fuel.fine","Mandat dodatkowy PLN",250,0,1000000));out.add(core.booleanOption("fuel.jail-enabled","Areszt za odjazd",true));out.add(core.numberOption("fuel.jail-seconds","Areszt za paliwo (s)",120,5,3600));out.add(core.numberOption("fuel.pump-distance","Zasięg pompy (bloki)",5,3,10));out.add(core.numberOption("fuel.fill-ticks","Ticki na litr (20 = 1 s)",fillDefault(),3,100));return out;
    }
    public boolean status(CommandSender sender){
        if(!(sender instanceof Player p)){msg(sender,"§cKomenda wymaga gracza.");return true;}
        CarModule.FuelBill b=cars.fuelBill(p.getUniqueId());
        if(b==null)msg(p,"§7Nie masz nieopłaconego rachunku.");
        else msg(p,"§e"+String.format(Locale.ROOT,"%.1f",b.liters())+" L §8| §f"+b.amount()+" PLN §8| §7"+(b.caught()?"Dług — zapłać przy dowolnej kasie":"Stacja: "+b.station()+" — zapłać w kasie"));
        return true;
    }
    public boolean command(CommandSender sender,String[] a){
        if(!sender.hasPermission(ADMIN)&&!sender.hasPermission("snnc.admin.settings"))return true;
        try{
            if(a.length==0){msg(sender,"§7/fueladmin station <id> [promień] | pump <id> <pb95|pb98|diesel> | cash <id> | board <id> | removeblock | remove <id> | list");return true;}
            if(a[0].equals("list")){for(Station s:stations.values())msg(sender,s.id+" §7| r="+s.radius+" | punkty "+points.values().stream().filter(e->e.station.equals(s.id)).count());return true;}
            if(!(sender instanceof Player p))throw new IllegalArgumentException("Wymaga gracza.");
            if(a[0].equals("station")&&(a.length==2||a.length==3)){
                String id=a[1].toLowerCase(Locale.ROOT);if(!id.matches("[a-z0-9_-]{1,24}")||stations.containsKey(id)||stations.size()>=32)throw new IllegalArgumentException("Nieprawidłowe lub zajęte ID stacji.");
                int radius=a.length==3?Integer.parseInt(a[2]):20;if(radius<8||radius>128)throw new IllegalArgumentException("Promień 8–128.");
                Location l=p.getLocation();Station s=new Station(id,l.getWorld().getUID(),l.getX(),l.getY(),l.getZ(),radius);stations.put(id,s);try{save();}catch(RuntimeException e){stations.remove(id);throw e;}msg(p,"§aUtworzono stację "+id+" (r="+radius+").");return true;
            }
            if(a[0].equals("remove")&&a.length==2){
                Station s=requireStation(a[1]);if(cars.stationHasBills(s.id))throw new IllegalArgumentException("Stacja ma nieopłacone rachunki.");Map<Point,Endpoint> old=new HashMap<>();points.entrySet().removeIf(x->{if(x.getValue().station.equals(s.id)){old.put(x.getKey(),x.getValue());return true;}return false;});stations.remove(s.id);try{save();}catch(RuntimeException e){points.putAll(old);stations.put(s.id,s);throw e;}refreshBoards();msg(p,"§aUsunięto stację.");return true;
            }
            var hit=p.rayTraceBlocks(7);if(hit==null||hit.getHitBlock()==null)throw new IllegalArgumentException("Spójrz na blok z maksymalnie 7 kratek.");Point point=Point.of(hit.getHitBlock());
            if(a[0].equals("removeblock")&&a.length==1){Endpoint old=points.get(point);if(old==null)throw new IllegalArgumentException("Nie ma punktu.");
                if(old.type==Type.CASH&&cars.stationHasBills(old.station)&&points.values().stream().filter(e->e.type==Type.CASH&&e.station.equals(old.station)).count()==1)throw new IllegalArgumentException("Nie usuwaj ostatniej kasy z rachunkami.");
                points.remove(point);try{save();}catch(RuntimeException e){points.put(point,old);throw e;}refreshBoards();msg(p,"§aUsunięto punkt.");return true;}
            if(!Set.of("pump","cash","board").contains(a[0])||a.length!=(a[0].equals("pump")?3:2))return false;
            Station station=requireStation(a[1]);if(!station.contains(point.center())||points.containsKey(point)||points.size()>=256||!hit.getHitBlock().getType().isSolid())throw new IllegalArgumentException("Punkt musi być na wolnym pełnym bloku w strefie stacji.");
            Type type=Type.valueOf(a[0].toUpperCase(Locale.ROOT));Grade grade=type==Type.PUMP?Grade.valueOf(a[2].toUpperCase(Locale.ROOT)):null;
            BlockFace face=hit.getHitBlockFace();if(type==Type.BOARD&&(face==null||face.getModY()!=0))throw new IllegalArgumentException("Spójrz na pionową ścianę.");
            Endpoint ep=new Endpoint(station.id,type,grade,face==null||face.getModY()!=0?p.getFacing().getOppositeFace():face);points.put(point,ep);try{save();}catch(RuntimeException e){points.remove(point);throw e;}refreshBoards();msg(p,"§aDodano "+type.name()+" na stacji "+station.id+".");return true;
        }catch(RuntimeException e){msg(sender,"§c"+e.getMessage());return true;}
    }
    public List<String> complete(String[] a){
        List<String> opts=a.length==1?List.of("station","pump","cash","board","removeblock","remove","list"):a.length==2&&Set.of("pump","cash","board","remove").contains(a[0])?new ArrayList<>(stations.keySet()):a.length==3&&a[0].equals("pump")?List.of("pb95","pb98","diesel"):List.of();
        return opts.stream().filter(s->s.startsWith(a[a.length-1].toLowerCase(Locale.ROOT))).toList();
    }
    public void disable(){ticker.cancel();models.values().forEach(this::clearModel);models.clear();taps.clear();boards.values().forEach(Entity::remove);boards.clear();sessions.clear();}
}
