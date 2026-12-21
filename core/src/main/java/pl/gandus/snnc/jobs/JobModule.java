package pl.gandus.snnc.jobs;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.boss.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;
import org.bukkit.util.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import pl.gandus.snnc.economy.Economy;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Level;
import static pl.gandus.snnc.jobs.JobMath.*;

public final class JobModule implements Listener {
    public static final String WORK_TAG="snnc_job_active";
    private static final String USE="snnc.jobs.use", ADMIN="snnc.jobs.admin";
    private static final long SECOND=1_000_000_000L;
    private static final LegacyComponentSerializer COLORS=LegacyComponentSerializer.legacySection();
    private final JavaPlugin plugin;
    private final Economy economy;
    private final Scoreboard board;
    private final NamespacedKey pointKey, kindKey, previousKey, cargoKey;
    private final File file;
    private final Map<String,Site> sites=new LinkedHashMap<>();
    private final Map<String,Point> points=new LinkedHashMap<>();
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final Map<UUID,Long> cooldown=new HashMap<>(), clicks=new HashMap<>();
    private final Map<UUID,Streak> streaks=new HashMap<>();
    private final Map<UUID,TextDisplay> ranks=new HashMap<>();
    private final Random rng=new Random();
    private final BukkitTask ticker;
    private record Site(String id,Type type,Pay pay){}
    private record Point(String id,String site,Role role,UUID world,double x,double y,double z,BlockFace face,Material item,String shelf){
        Point(String id,String site,Role role,UUID world,double x,double y,double z,BlockFace face,Material item){this(id,site,role,world,x,y,z,face,item,"");}
        Location location(){World w=Bukkit.getWorld(world);return w==null?null:new Location(w,x,y,z);}
        boolean near(Player p,double distance){Location l=location();return l!=null&&p.getWorld().equals(l.getWorld())&&p.getLocation().distanceSquared(l)<=distance*distance;}
    }
    private record Streak(String site,int count,long last){}
    private static final class Session {
        final Site site; final int average; final Point start,target,pickup; final long deadline; final BossBar bar;
        boolean collected; long lastHint; BlockDisplay marker; String markerPoint;
        final UUID token=UUID.randomUUID(); JobPuzzle puzzle; int lastSecond=-1; long lastGuiClick; PhysicalWork physical; Material equipment;
        Session(Site s,Point start,Point target,Point pickup,long now,BossBar bar,int average){
            site=s;this.average=average;this.start=start;this.target=target;this.pickup=pickup;deadline=now+s.pay.seconds()*SECOND;this.bar=bar;collected=pickup==null;
        }
        Point next(){return collected?target:pickup;}
    }

    public JobModule(JavaPlugin plugin,Economy economy){
        this.plugin=plugin;this.economy=economy;
        board=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard();
        pointKey=new NamespacedKey(plugin,"job_point");kindKey=new NamespacedKey(plugin,"job_kind");previousKey=new NamespacedKey(plugin,"job_previous_mode");cargoKey=new NamespacedKey(plugin,"job_cargo");
        file=new File(plugin.getDataFolder(),"jobs.yml");
        for(Type t:Type.values())objective(t.objective);
        objective("job_all");
        load();
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())register(e);
        for(Player p:Bukkit.getOnlinePlayers())recover(p);
        refreshRanks();
        Bukkit.getPluginManager().registerEvents(this,plugin);
        ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::pulse,5,5);
    }
    private Objective objective(String name){
        Objective o=board.getObjective(name);
        if(o==null)o=board.registerNewObjective(name,"dummy",name);
        if(!"dummy".equals(o.getCriteria())||!o.isModifiable())throw new IllegalStateException("Nieprawidłowy objective "+name);
        return o;
    }
    private static void tell(CommandSender p,String text){p.sendMessage("§b§lPraca §8» §r"+text);}
    private static <E extends Enum<E>> E parse(Class<E> c,String s){try{return Enum.valueOf(c,s.toUpperCase(Locale.ROOT));}catch(RuntimeException e){throw new IllegalArgumentException("Nieznana opcja: "+s);}}
    private static int integer(String s){try{return Integer.parseInt(s);}catch(NumberFormatException e){throw new IllegalArgumentException("Podaj liczbę całkowitą.");}}
    private Site site(String id){Site s=sites.get(id);if(s==null)throw new IllegalArgumentException("Nieznana praca: "+id);return s;}
    private void load(){
        if(!file.exists())return;
        try{
            YamlConfiguration y=new YamlConfiguration();y.load(file);
            var ss=y.getConfigurationSection("sites");
            if(ss!=null)for(String id:ss.getKeys(false)){
                if(!id.matches("[a-z0-9_-]{1,24}"))throw new IllegalArgumentException("Niepoprawne ID pracy");
                String k="sites."+id+".";
                Type t=parse(Type.class,y.getString(k+"type",""));
                sites.put(id,new Site(id,t,new Pay(y.getInt(k+"seconds"),y.getInt(k+"base"),y.getInt(k+"bonus"))));
            }
            var ps=y.getConfigurationSection("points");
            if(ps!=null)for(String id:ps.getKeys(false)){
                String k="points."+id+".";
                Site s=site(y.getString(k+"site",""));Role r=parse(Role.class,y.getString(k+"role",""));
                UUID world=UUID.fromString(y.getString(k+"world",""));
                double x=y.getDouble(k+"x"), yy=y.getDouble(k+"y"),z=y.getDouble(k+"z");
                if(!Double.isFinite(x)||!Double.isFinite(yy)||!Double.isFinite(z)||!allowed(s.type,r))throw new IllegalArgumentException("Nieprawidłowy punkt "+id);
                BlockFace face=parse(BlockFace.class,y.getString(k+"face",""));
                Material item=Material.valueOf(y.getString(k+"item",""));
                if(!validFace(face)||!item.isItem()||item.isAir())throw new IllegalArgumentException("Nieprawidłowy punkt "+id);
                points.put(id,new Point(id,s.id,r,world,x,yy,z,face,item,y.getString(k+"shelf","")));
            }
        }catch(Exception e){throw new IllegalStateException("Nie można wczytać jobs.yml; nie nadpisano pliku.",e);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();
        for(Site s:sites.values()){
            String k="sites."+s.id+".";
            y.set(k+"type",s.type.name());y.set(k+"seconds",s.pay.seconds());y.set(k+"base",s.pay.base());y.set(k+"bonus",s.pay.bonus());
        }
        for(Point p:points.values()){
            String k="points."+p.id+".";
            y.set(k+"site",p.site);y.set(k+"role",p.role.name());y.set(k+"world",p.world.toString());
            y.set(k+"x",p.x);y.set(k+"y",p.y);y.set(k+"z",p.z);y.set(k+"face",p.face.name());y.set(k+"item",p.item.name());if(!p.shelf.isEmpty())y.set(k+"shelf",p.shelf);
        }
        Path tmp=file.toPath().resolveSibling("jobs.yml.tmp");
        try{
            Files.createDirectories(file.toPath().getParent());y.save(tmp.toFile());
            try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}
        }catch(IOException e){throw new IllegalStateException("Nie zapisano jobs.yml",e);}
    }
    private String pointId(Entity e){return e.getPersistentDataContainer().get(pointKey,PersistentDataType.STRING);}
    private void mark(Entity e,Point p,String kind){
        e.getPersistentDataContainer().set(pointKey,PersistentDataType.STRING,p.id);
        e.getPersistentDataContainer().set(kindKey,PersistentDataType.STRING,kind);
        e.setPersistent(true);e.addScoreboardTag("snnc_job");
    }
    private void register(Entity e){
        String id=pointId(e);if(id==null)return;
        Point p=points.get(id);
        if(p==null){e.remove();return;}
        if(e instanceof TextDisplay sign && p.role!=Role.RANKING)
            format(sign,p,label(p),p.shelf.isEmpty()?.48f:.35f);
        if(p.role==Role.RANKING&&e instanceof TextDisplay d)ranks.put(e.getUniqueId(),d);
        if(p.role==Role.TARGET||p.role==Role.PICKUP){
            Type t=site(p.site).type;
            if(t==Type.CLEANER){if(e instanceof TextDisplay||e instanceof ItemDisplay)e.remove();}
            else if(t==Type.MINE||t==Type.WAREHOUSE||t==Type.TRASH){
                if(e instanceof TextDisplay)e.remove();
                if(e instanceof ItemDisplay d){
                    d.setItemStack(new ItemStack(t==Type.MINE?PhysicalWork.ore(p.item):t==Type.TRASH?Material.COMPOSTER:Material.CHEST));
                    d.setBillboard(Display.Billboard.FIXED);d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                    d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(t==Type.MINE?1.35f:1.1f),new Quaternionf()));
                }
            }
        }
    }
    @EventHandler public void loadEntities(EntitiesLoadEvent e){
        List<Entity> targets=e.getEntities().stream().filter(x->pointId(x)!=null).toList();
        if(!targets.isEmpty())Bukkit.getScheduler().runTask(plugin,()->{for(Entity x:targets)if(x.isValid())register(x);refreshRanks();});
    }
    @EventHandler public void unload(EntitiesUnloadEvent e){for(Entity x:e.getEntities())ranks.remove(x.getUniqueId());}
    private static boolean validFace(BlockFace f){return Set.of(BlockFace.NORTH,BlockFace.SOUTH,BlockFace.EAST,BlockFace.WEST,BlockFace.UP).contains(f);}
    private static String itemName(Material m){
        return switch(m){
            case CHICKEN->"Kurczak";case COD->"Ryba";case MILK_BUCKET->"Mleko";case BREAD->"Chleb";case CARROT->"Marchew";case APPLE->"Jabłko";
            case POTATO->"Ziemniaki";case BEETROOT->"Buraki";case MELON_SLICE->"Arbuz";case SWEET_BERRIES->"Jagody";case PUMPKIN->"Dynia";case PORKCHOP->"Wieprzowina";case BEEF->"Wołowina";case SALMON->"Łosoś";case MUTTON->"Baranina";case RABBIT->"Królik";case EGG->"Jajka";case COOKIE->"Ciastka";case CAKE->"Ciasto";case SUGAR->"Cukier";case WHEAT->"Mąka / zboże";case HONEY_BOTTLE->"Miód";case DRIED_KELP->"Wodorosty";case IRON_PICKAXE->"Kilof";case BRUSH->"Miotła";case PAPER->"Przesyłka";case CHEST->"Paczka";case COAL->"Węgiel";case RAW_IRON->"Żelazo";case RAW_GOLD->"Złoto";case DIAMOND->"Diament";
            default->m.name().toLowerCase(Locale.ROOT).replace('_',' ');
        };
    }
    private static Material defaultItem(Type type,Role role){
        if(role==Role.START)return Material.CLOCK;
        if(role==Role.RANKING)return Material.GOLD_INGOT;
        return switch(type){case DINO->Material.APPLE;case WAREHOUSE->Material.CHEST;case COURIER->Material.PAPER;case MINE->Material.COAL;case TRASH->Material.COMPOSTER;case CLEANER->Material.BRUSH;};
    }
    private static String accent(Type t){
        return switch(t){
            case DINO->"§a";case COURIER->"§6";case WAREHOUSE->"§e";
            case MINE->"§b";case CLEANER->"§d";case TRASH->"§2";
        };
    }
    private String label(Point p){
        Site s=site(p.site);
        return switch(p.role){
            case START->accent(s.type)+"§l◆ "+s.type.title.toUpperCase(Locale.ROOT)+" ◆\n§f"+s.pay.seconds()+" s  §8•  §a~"+average(s)+" PLN\n§ePPM §7• Rozpocznij";
            case PICKUP->"§e§lODBIÓR\n§f"+itemName(p.item);
            case TARGET->switch(s.type){
                case DINO->p.shelf.isEmpty()?"§a§lREGAŁ\n§f"+itemName(p.item):"§a▪ §f"+itemName(p.item);
                case WAREHOUSE->"§b§lODŁÓŻ\n§f"+itemName(p.item);
                case COURIER->"§6§lDOSTAWA\n§fPPM §7• Przekaż paczkę";
                case MINE->"§b§lWYDOBYCIE\n§f"+itemName(p.item);
                case TRASH->"§a§lSORTOWNIA\n§7Segregacja odpadów";
                case CLEANER->"§b§lSPRZĄTANIE\n§7Wyczyść stanowisko";
            };
            case RANKING->"§b§l"+s.type.title;
        };
    }
    private Location outward(Point p,double n){return Objects.requireNonNull(p.location()).add(p.face.getDirection().multiply(n));}
    private void format(TextDisplay d,Point p,String value,float scale){
        d.text(COLORS.deserialize(value));d.setBillboard(p.face==BlockFace.UP?Display.Billboard.CENTER:Display.Billboard.FIXED);
        d.setBackgroundColor(Color.fromARGB(158,10,17,25));d.setDefaultBackground(false);d.setShadowed(true);d.setSeeThrough(false);
        d.setLineWidth(230);d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.8f);
        d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(scale),new Quaternionf()));
    }
    private void spawn(Point p){
        Location base=Objects.requireNonNull(p.location(),"Świat niewczytany");
        World w=base.getWorld();List<Entity> created=new ArrayList<>();
        boolean floor=p.face==BlockFace.UP;
        try{
            Location text=outward(p,floor?1.05:.10).add(0,floor?0:.30,0);
            if(!floor)text.setDirection(p.face.getDirection());
            if(p.role==Role.RANKING){text=outward(p,.08).add(0,-.8,0);if(!floor)text.setDirection(p.face.getDirection());}
            TextDisplay d=w.spawn(text,TextDisplay.class,e->{mark(e,p,"text");format(e,p,label(p),p.role==Role.RANKING?.78f:p.shelf.isEmpty()?.48f:.35f);});
            created.add(d);register(d);
            if(p.role!=Role.RANKING){
                Location icon=outward(p,floor?.44:.18).add(0,floor?0:-.16,0);
                if(!floor)icon.setDirection(p.face.getDirection());
                ItemDisplay model=w.spawn(icon,ItemDisplay.class,e->{
                    mark(e,p,"item");e.setItemStack(new ItemStack(p.item));e.setBillboard(floor?Display.Billboard.VERTICAL:Display.Billboard.FIXED);
                    e.setBrightness(new Display.Brightness(15,15));e.setViewRange(.65f);
                    e.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.55f),new Quaternionf()));
                });created.add(model);register(model);
                Location hit=outward(p,floor?.01:-.31).add(0,floor?0:-.43,0);
                created.add(w.spawn(hit,Interaction.class,e->{mark(e,p,"hit");e.setInteractionWidth(.86f);e.setInteractionHeight(floor?.85f:.86f);e.setResponsive(true);}));
            }
        }catch(RuntimeException ex){for(Entity e:created){ranks.remove(e.getUniqueId());e.remove();}throw ex;}
    }
    private void removeEntities(String id){
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(id.equals(pointId(e))){ranks.remove(e.getUniqueId());e.remove();}
    }
    private static final Map<String,List<Material>> SHELVES=Map.of(
        "food",List.of(Material.CHICKEN,Material.COD,Material.MILK_BUCKET,Material.BREAD,Material.CARROT,Material.APPLE),
        "meat",List.of(Material.CHICKEN,Material.BEEF,Material.PORKCHOP,Material.MUTTON,Material.RABBIT,Material.SALMON),
        "produce",List.of(Material.CARROT,Material.POTATO,Material.BEETROOT,Material.PUMPKIN,Material.MELON_SLICE,Material.SWEET_BERRIES),
        "bakery",List.of(Material.BREAD,Material.COOKIE,Material.CAKE,Material.PUMPKIN_PIE,Material.WHEAT,Material.SUGAR),
        "pantry",List.of(Material.HONEY_BOTTLE,Material.DRIED_KELP,Material.EGG,Material.MUSHROOM_STEW,Material.BEETROOT_SOUP,Material.COCOA_BEANS),
        "fruit",List.of(Material.APPLE,Material.MELON_SLICE,Material.SWEET_BERRIES,Material.GLOW_BERRIES,Material.CHORUS_FRUIT,Material.GOLDEN_APPLE)
    );
    private String newPointId(){String id;do{id=UUID.randomUUID().toString().substring(0,8);}while(points.containsKey(id));return id;}
    private void addShelf(Player p,Site s,List<Material> items){
        if(s.type!=Type.DINO)throw new IllegalArgumentException("Regały 3×2 dostępne są dla pracy DINO.");
        if(items.size()!=6||new HashSet<>(items).size()!=6||items.stream().anyMatch(m->m==null||!m.isItem()||m.isAir()))throw new IllegalArgumentException("Podaj sześć różnych przedmiotów.");
        if(points.size()>1994)throw new IllegalArgumentException("Limit 2000 punktów.");
        RayTraceResult ray=p.rayTraceBlocks(8,FluidCollisionMode.NEVER);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null||!validFace(ray.getHitBlockFace())||ray.getHitBlockFace()==BlockFace.UP)throw new IllegalArgumentException("Spójrz na dolny lewy blok regału 3×2, na pionowej ścianie.");
        Block anchor=ray.getHitBlock();BlockFace face=ray.getHitBlockFace();World w=anchor.getWorld();
        int rightX=face.getModZ(),rightZ=-face.getModX();
        List<Location> locations=new ArrayList<>();
        for(int row=0;row<2;row++)for(int col=0;col<3;col++){
            int x=anchor.getX()+col*rightX,y=anchor.getY()+row,z=anchor.getZ()+col*rightZ;
            if(y<w.getMinHeight()||y>=w.getMaxHeight()||!w.isChunkLoaded(x>>4,z>>4)||!w.isChunkLoaded((x+face.getModX())>>4,(z+face.getModZ())>>4))throw new IllegalArgumentException("Wczytaj cały regał.");
            Block block=w.getBlockAt(x,y,z);
            if(!block.getType().isSolid()||!block.getRelative(face).isPassable())throw new IllegalArgumentException("Potrzebujesz odsłoniętych sześciu pełnych bloków 3×2.");
            Location l=block.getLocation().add(.5,.5,.5).add(face.getDirection().multiply(.515));
            for(Point point:points.values())if(point.world.equals(w.getUID())&&point.location()!=null&&point.location().distanceSquared(l)<.95*.95)throw new IllegalArgumentException("W tym obszarze jest już punkt pracy.");
            locations.add(l);
        }
        String group="shelf-"+UUID.randomUUID().toString().substring(0,8);
        List<Point> added=new ArrayList<>();
        try{
            for(int i=0;i<6;i++){
                Location l=locations.get(i);Point point=new Point(newPointId(),s.id,Role.TARGET,w.getUID(),l.getX(),l.getY(),l.getZ(),face,items.get(i),group);
                points.put(point.id,point);added.add(point);spawn(point);
            }
            save();
        }catch(RuntimeException ex){for(Point point:added){points.remove(point.id);removeEntities(point.id);}throw ex;}
        tell(p,"§aDodano regał 3×2 z 6 produktami. §7ID: §f"+group);
    }

    private void addPoint(Player player,Site s,Role role,Material item){
        if(!allowed(s.type,role))throw new IllegalArgumentException("PICKUP dostępny tylko dla magazynu.");
        if(points.size()>=2000)throw new IllegalArgumentException("Limit 2000 punktów.");
        RayTraceResult ray=player.rayTraceBlocks(8,FluidCollisionMode.NEVER);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null||!validFace(ray.getHitBlockFace()))throw new IllegalArgumentException("Spójrz na górną lub boczną powierzchnię bloku.");
        Block b=ray.getHitBlock();BlockFace f=ray.getHitBlockFace();
        if(!b.getType().isSolid()||!b.getRelative(f).isPassable())throw new IllegalArgumentException("Wybierz odsłoniętą pełną powierzchnię.");
        if(role==Role.RANKING&&f==BlockFace.UP)throw new IllegalArgumentException("Ranking postaw na ścianie.");
        Location loc=b.getLocation().add(.5,.5,.5).add(f.getDirection().multiply(.515));
        for(Point p:points.values())if(p.world.equals(b.getWorld().getUID())&&p.location()!=null&&p.location().distanceSquared(loc)<.95*.95)
            throw new IllegalArgumentException("Punkt pracy już znajduje się w tym miejscu.");
        String id;do{id=UUID.randomUUID().toString().substring(0,8);}while(points.containsKey(id));
        Point p=new Point(id,s.id,role,b.getWorld().getUID(),loc.getX(),loc.getY(),loc.getZ(),f,item);
        points.put(id,p);
        try{spawn(p);save();}catch(RuntimeException e){points.remove(id);removeEntities(id);throw e;}
        refreshRanks();tell(player,"§aDodano "+role.name().toLowerCase(Locale.ROOT)+" §f"+id+" §7w "+s.id+".");
    }
    private void refreshRanks(){
        Map<Type,String> texts=new EnumMap<>(Type.class);
        ranks.values().removeIf(d->!d.isValid());
        for(TextDisplay d:ranks.values()){
            Point p=points.get(pointId(d));if(p==null)continue;Type t=site(p.site).type;
            String value=texts.computeIfAbsent(t,type->{
                Objective o=objective(type.objective);
                List<String> top=board.getEntries().stream().filter(n->o.getScore(n).isScoreSet()&&o.getScore(n).getScore()>0)
                    .sorted(Comparator.<String>comparingInt(n->o.getScore(n).getScore()).reversed().thenComparing(String::compareToIgnoreCase)).limit(5).toList();
                StringBuilder sb=new StringBuilder("§b§l"+type.title.toUpperCase(Locale.ROOT)+"\n§7Najwięcej zarobione");
                if(top.isEmpty())sb.append("\n§7Brak wyników");
                else for(int i=0;i<top.size();i++)sb.append("\n§b").append(i+1).append(". §f").append(top.get(i)).append(" §a").append(o.getScore(top.get(i)).getScore()).append(" PLN");
                return sb.toString();
            });d.text(COLORS.deserialize(value));
        }
    }

    private static int emptyHotbar(Player p){
        for(int i=0;i<9;i++){ItemStack item=p.getInventory().getItem(i);if(item==null||item.getType().isAir())return i;}
        return -1;
    }
    private String cargo(ItemStack item){
        if(item==null||!item.hasItemMeta())return null;
        return item.getItemMeta().getPersistentDataContainer().get(cargoKey,PersistentDataType.STRING);
    }
    private boolean matchesCargo(ItemStack item,Session s){
        return item!=null&&item.getType()==s.equipment&&item.getAmount()==1&&s.token.toString().equals(cargo(item));
    }
    private boolean hasCargo(Player p,Session s){
        int count=0;for(ItemStack item:p.getInventory().getContents())if(matchesCargo(item,s))count++;
        return count==1;
    }
    private void giveCargo(Player p,Session s,int slot){
        ItemStack before=p.getInventory().getItem(slot);
        if(before!=null&&!before.getType().isAir())throw new IllegalArgumentException("Zwolnij miejsce na towar.");
        ItemStack item=new ItemStack(s.equipment);ItemMeta meta=item.getItemMeta();
        meta.setDisplayName("§a"+itemName(s.equipment)+" §8• §7Wyposażenie pracy");
        meta.setLore(List.of("§7Używaj przy punktach pracy.","§cNie można wynieść poza zadanie."));
        meta.getPersistentDataContainer().set(cargoKey,PersistentDataType.STRING,s.token.toString());item.setItemMeta(meta);
        p.getInventory().setItem(slot,item);p.getInventory().setHeldItemSlot(slot);
    }
    private void cleanCargo(Player p){
        for(int i=0;i<p.getInventory().getSize();i++)if(cargo(p.getInventory().getItem(i))!=null)p.getInventory().setItem(i,null);
        if(cargo(p.getItemOnCursor())!=null)p.setItemOnCursor(null);
    }
    private boolean carrying(Player p){Session s=sessions.get(p.getUniqueId());return s!=null&&s.equipment!=null;}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void dropCargo(PlayerDropItemEvent e){
        if(cargo(e.getItemDrop().getItemStack())!=null)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void swapCargo(PlayerSwapHandItemsEvent e){
        if(cargo(e.getMainHandItem())!=null||cargo(e.getOffHandItem())!=null)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void useCargo(PlayerInteractEvent e){
        if(cargo(e.getItem())!=null){e.setUseItemInHand(Event.Result.DENY);e.setUseInteractedBlock(Event.Result.DENY);}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void placeCargo(BlockPlaceEvent e){if(cargo(e.getItemInHand())!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void consumeCargo(PlayerItemConsumeEvent e){if(cargo(e.getItem())!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void useCargoEntity(PlayerInteractEntityEvent e){
        ItemStack held=e.getHand()==EquipmentSlot.HAND?e.getPlayer().getInventory().getItemInMainHand():e.getPlayer().getInventory().getItemInOffHand();
        Session s=sessions.get(e.getPlayer().getUniqueId());boolean own=s!=null&&s.physical!=null&&s.physical.owns(e.getRightClicked());
        if(cargo(held)!=null&&!own&&(!(e.getRightClicked() instanceof Interaction)||pointId(e.getRightClicked())==null))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void useCargoEntityAt(PlayerInteractAtEntityEvent e){useCargoEntity(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void armorCargo(PlayerArmorStandManipulateEvent e){if(cargo(e.getPlayerItem())!=null)e.setCancelled(true);}
    private void clearMarker(Session s){if(s.marker!=null){s.marker.remove();s.marker=null;}s.markerPoint=null;}
    private void guide(Player p,Session s,long now){
        if(s.lastHint!=0&&now-s.lastHint<450_000_000L)return;s.lastHint=now;
        Point point=s.next();Location target=point.location();
        if(target==null||!target.getWorld().equals(p.getWorld())){clearMarker(s);return;}
        double distance=target.distance(p.getLocation());
        // Private directional dots near the player, even while the destination is far away.
        if(distance<=3 && s.physical==null){
            p.spawnParticle(Particle.END_ROD,outward(point,.26),3,.14,.12,.14,.008);
        }
        if(distance>3){
            Location origin=p.getLocation().add(0,1.05,0);
            org.bukkit.util.Vector direction=target.toVector().subtract(origin.toVector()).normalize();
            for(int i=1;i<=5;i++)p.spawnParticle(Particle.END_ROD,origin.clone().add(direction.clone().multiply(i*.48)),1,0,0,0,0);
        }
        if(!point.id.equals(s.markerPoint)||s.marker!=null&&!s.marker.isValid())clearMarker(s);
        if(s.physical!=null&&distance<5){clearMarker(s);return;}
        if(distance>64||!target.getWorld().isChunkLoaded(target.getBlockX()>>4,target.getBlockZ()>>4)){clearMarker(s);return;}
        if(s.marker==null){
            Location loc=outward(point,.24).add(-.18,point.face==BlockFace.UP?.55:-.18,-.18);
            if(!loc.getWorld().isChunkLoaded(loc.getBlockX()>>4,loc.getBlockZ()>>4))return;
            s.marker=loc.getWorld().spawn(loc,BlockDisplay.class,d->{
                d.setVisibleByDefault(false);d.setPersistent(false);d.setBlock(Material.LIME_STAINED_GLASS.createBlockData());
                d.setGlowing(true);d.setGlowColorOverride(Color.LIME);d.setBrightness(new Display.Brightness(15,15));
                d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.36f),new Quaternionf()));
            });
            s.markerPoint=point.id;p.showEntity(plugin,s.marker);
        }
        p.spawnParticle(Particle.VILLAGER_HAPPY,outward(point,.4).add(0,.35,0),4,.3,.3,.3,0);
    }
    private static final class JobMenu implements InventoryHolder {
        final Session session;final JobPuzzle puzzle;Inventory inv;
        JobMenu(Session s){session=s;puzzle=s.puzzle;}
        @Override public Inventory getInventory(){return inv;}
    }
    private static ItemStack icon(Material m,String text,String... lore){
        ItemStack i=new ItemStack(m);ItemMeta meta=i.getItemMeta();meta.setDisplayName(text);
        if(lore.length>0)meta.setLore(List.of(lore));i.setItemMeta(meta);return i;
    }
    private void openPuzzle(Player p,Session s){
        if(s.puzzle==null)s.puzzle=new JobPuzzle(s.site.type,rng);
        if(s.puzzle.complete()){
            if(s.site.type==Type.WAREHOUSE&&!s.collected){s.collected=true;s.puzzle=null;clearMarker(s);tell(p,"§aPaczka posortowana. §7"+instruction(s));update(p,s,System.nanoTime());}
            else finish(p,s,true,System.nanoTime(),"");return;
        }
        JobMenu menu=new JobMenu(s);
        String title=switch(s.site.type){case MINE->"§8Kopalnia • Odkrywaj kamień";case WAREHOUSE->"§8Magazyn • Sortuj paczki";case TRASH->"§8♻ Sortownia  §2• §8Wybierz pojemnik";case CLEANER->"§8Sprzątanie • Usuń brud";default->throw new IllegalStateException();};
        menu.inv=Bukkit.createInventory(menu,27,title);render(menu);p.openInventory(menu.inv);
    }
    private void render(JobMenu menu){
        JobPuzzle q=menu.puzzle;Inventory inv=menu.inv;
        for(int i=0;i<27;i++)inv.setItem(i,icon(Material.GRAY_STAINED_GLASS_PANE," "));
        if(q.type==Type.MINE){
            Material ore=switch(menu.session.target.item){
                case DIAMOND->Material.DIAMOND_ORE;case COAL->Material.COAL_ORE;
                case RAW_IRON,IRON_INGOT->Material.IRON_ORE;case RAW_GOLD,GOLD_INGOT->Material.GOLD_ORE;
                case RAW_COPPER,COPPER_INGOT->Material.COPPER_ORE;case EMERALD->Material.EMERALD_ORE;
                case REDSTONE->Material.REDSTONE_ORE;case LAPIS_LAZULI->Material.LAPIS_ORE;
                default->menu.session.target.item;
            };
            for(int i=0;i<q.size();i++)inv.setItem(i,!q.cleared(i)?icon(Material.STONE,"§7Kliknij, aby rozkuć"):
                q.value(i)==1?icon(ore,"§aZnaleziono rudę"):icon(Material.COBBLESTONE,"§7Pusta skała"));
        }else if(q.type==Type.WAREHOUSE){
            Material wanted=menu.session.pickup.item;
            List<Material> wrong=List.of(Material.BARREL,Material.PAPER,Material.CHEST,Material.BOOK,Material.COAL).stream().filter(m->m!=wanted).toList();
            for(int i=0;i<q.size();i++)inv.setItem(i,q.cleared(i)?icon(Material.LIME_STAINED_GLASS_PANE,"§aSpakowano"):
                q.value(i)==1?icon(wanted,"§f"+itemName(wanted)):icon(wrong.get(i%wrong.size()),"§7Inny produkt"));
            inv.setItem(13,icon(wanted,"§bWybierz 3 × "+itemName(wanted)));
        }else if(q.type==Type.TRASH){
            Material[] trash={Material.PAPER,Material.GLASS_BOTTLE,Material.ROTTEN_FLESH};
            String[] names={"Papier","Szkło","Odpady zmieszane"};
            for(int i=0;i<6;i++)inv.setItem(19+i+(i>=3?1:0),icon(i<q.progress()?Material.LIME_STAINED_GLASS_PANE:Material.BLACK_STAINED_GLASS_PANE,i<q.progress()?"§a✓ Posortowano":"§7Do sortowania"));
            if(!q.complete())inv.setItem(4,icon(trash[q.value(q.progress())],"§f"+names[q.value(q.progress())],"§7Wybierz odpowiedni pojemnik"));
            inv.setItem(10,icon(Material.BLUE_WOOL,"§bPAPIER"));inv.setItem(13,icon(Material.GREEN_WOOL,"§aSZKŁO"));inv.setItem(16,icon(Material.GRAY_WOOL,"§7ZMIESZANE"));
        }else{
            for(int i=0;i<q.size();i++)inv.setItem(i,q.value(i)==1&&!q.cleared(i)?icon(Material.MUD,"§6Brud — kliknij"):
                icon(Material.WHITE_CONCRETE,"§fCzysta powierzchnia"));
        }
        inv.setItem(22,icon(q.complete()?Material.LIME_DYE:Material.CLOCK,"§bPostęp: §f"+q.progress()+"/"+q.goal(),"§7Czas widoczny na pasku zadania"));
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void menuClick(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;
        if(!(e.getView().getTopInventory().getHolder() instanceof JobMenu menu)){
            if(carrying(p)||cargo(e.getCurrentItem())!=null||cargo(e.getCursor())!=null)e.setCancelled(true);return;
        }
        e.setCancelled(true);
        if(e.getClick()!=ClickType.LEFT&&e.getClick()!=ClickType.RIGHT)return;
        Session s=sessions.get(p.getUniqueId());long now=System.nanoTime();
        if(s==null||s!=menu.session||s.puzzle!=menu.puzzle||now>=s.deadline||p.getGameMode()!=GameMode.SURVIVAL||!s.next().near(p,4.5))return;
        if(s.lastGuiClick!=0&&now-s.lastGuiClick<140_000_000L)return;
        int slot=e.getRawSlot();if(slot<0||slot>=menu.inv.getSize())return;
        int index=slot;
        if(s.puzzle.type==Type.TRASH)index=switch(slot){case 10->0;case 13->1;case 16->2;default->-1;};
        JobPuzzle.Result result=s.puzzle.click(index);
        if(result==JobPuzzle.Result.IGNORED)return;s.lastGuiClick=now;
        if(result==JobPuzzle.Result.WRONG){p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,.4f,.8f);return;}
        p.playSound(p.getLocation(),s.puzzle.type==Type.MINE?Sound.BLOCK_STONE_BREAK:Sound.BLOCK_NOTE_BLOCK_PLING,.38f,1.2f);
        render(menu);
        if(result==JobPuzzle.Result.COMPLETE)Bukkit.getScheduler().runTask(plugin,()->{
            if(sessions.get(p.getUniqueId())!=s||s.puzzle!=menu.puzzle||!active(p,s,System.nanoTime())||!s.next().near(p,4.5))return;
            if(p.getOpenInventory().getTopInventory().getHolder() instanceof JobMenu)p.closeInventory();
            if(s.site.type==Type.WAREHOUSE&&!s.collected){
                s.collected=true;s.puzzle=null;clearMarker(s);tell(p,"§aPaczka posortowana. §7"+instruction(s));update(p,s,System.nanoTime());
            }else finish(p,s,true,System.nanoTime(),"");
        });
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void menuDrag(InventoryDragEvent e){
        if(e.getWhoClicked() instanceof Player p&&(e.getView().getTopInventory().getHolder() instanceof JobMenu||carrying(p)||cargo(e.getOldCursor())!=null))e.setCancelled(true);
    }

    private boolean legacyJob(Player p){
        for(String name:List.of("dino_praca","dino_tryb")){Objective o=board.getObjective(name);if(o!=null&&o.getScore(p.getName()).getScore()>0)return true;}return false;
    }
    private void recover(Player p){
        cleanCargo(p);
        String before=p.getPersistentDataContainer().get(previousKey,PersistentDataType.STRING);
        if(before!=null){
            try{if(p.getGameMode()==GameMode.ADVENTURE||p.getGameMode()==GameMode.SURVIVAL)p.setGameMode(GameMode.valueOf(before));}
            catch(IllegalArgumentException ex){p.setGameMode(GameMode.SURVIVAL);}
            p.getPersistentDataContainer().remove(previousKey);
        }
        p.removeScoreboardTag(WORK_TAG);
    }
    private boolean validTarget(Point start,Point p,Role role){
        return p.site.equals(start.site)&&p.role==role&&p.world.equals(start.world)
            && p.location()!=null&&p.location().distanceSquared(start.location())>=9;
    }
    private void start(Player p,Point start,long now){
        if(sessions.containsKey(p.getUniqueId()))throw new IllegalArgumentException("Masz już aktywne zadanie.");
        if(p.getScoreboardTags().contains("snnc_rp_active"))throw new IllegalArgumentException("Najpierw zakończ pracę podziemia lub areszt.");
        if(legacyJob(p))throw new IllegalArgumentException("Najpierw zakończ poprzednią pracę Dino.");
        if(p.getGameMode()==GameMode.SPECTATOR||p.isFlying()||!p.isOnGround()||p.isInsideVehicle())throw new IllegalArgumentException("Stań na ziemi poza pojazdem.");
        if(cooldown.containsKey(p.getUniqueId())&&now<cooldown.get(p.getUniqueId()))throw new IllegalArgumentException("Odczekaj 3 s między zadaniami.");
        Site s=site(start.site);
        if(!enabled(s))throw new IllegalArgumentException("Ta praca jest wyłączona.");
        boolean needs=s.type==Type.DINO||s.type==Type.MINE||s.type==Type.CLEANER||s.type==Type.WAREHOUSE;
        int cargoSlot=needs?emptyHotbar(p):-1;
        if(needs&&cargoSlot<0)throw new IllegalArgumentException("Zwolnij przynajmniej jedno miejsce na pasku przedmiotów.");
        List<Point> targets=points.values().stream().filter(x->validTarget(start,x,Role.TARGET)).toList();
        if(targets.isEmpty())throw new IllegalArgumentException("Brak punktów TARGET w tym świecie (min. 3 bloki od startu).");
        Point pickup=null,target;
        if(s.type==Type.WAREHOUSE){
            List<Point> candidates=targets;
            List<Point> pickups=points.values().stream().filter(x->validTarget(start,x,Role.PICKUP)&&candidates.stream().anyMatch(t->t.item==x.item&&t.location().distanceSquared(x.location())>=9)).toList();
            if(pickups.isEmpty())throw new IllegalArgumentException("Magazyn wymaga PICKUP i TARGET tego samego produktu, oddalonych min. 3 bloki.");
            pickup=pickups.get(rng.nextInt(pickups.size()));Point chosen=pickup;
            targets=targets.stream().filter(x->x.item==chosen.item&&x.location().distanceSquared(chosen.location())>=9).toList();
        }
        target=targets.get(rng.nextInt(targets.size()));
        BossBar bar=Bukkit.createBossBar("",BarColor.BLUE,BarStyle.SEGMENTED_10);
        Session session=new Session(s,start,target,pickup,now,bar,average(s));
        p.getPersistentDataContainer().set(previousKey,PersistentDataType.STRING,p.getGameMode().name());
        p.addScoreboardTag(WORK_TAG);
        try{
            p.setGameMode(GameMode.SURVIVAL);if(p.getGameMode()!=GameMode.SURVIVAL)throw new IllegalStateException("Nie można ustawić Survival.");
            sessions.put(p.getUniqueId(),session);
            session.equipment=switch(s.type){case DINO->target.item;case MINE->Material.IRON_PICKAXE;case CLEANER->Material.BRUSH;default->null;};
            if(session.equipment!=null)giveCargo(p,session,cargoSlot);
            if(s.type==Type.MINE||s.type==Type.CLEANER||s.type==Type.WAREHOUSE)
                session.physical=new PhysicalWork(s.type==Type.MINE?PhysicalWork.Kind.ORE:s.type==Type.CLEANER?PhysicalWork.Kind.LITTER:PhysicalWork.Kind.CRATE);
            bar.addPlayer(p);update(p,session,now);
            tell(p,accent(s.type)+"§l"+s.type.title+" §8› §f"+instruction(session));
            String tip=switch(s.type){
                case DINO->"PPM na produkcie z towarem w ręce";
                case MINE->"Rozbij złoża wydanym kilofem";
                case WAREHOUSE->"Klikaj skrzynie, potem dostarcz ładunek";
                case CLEANER->"Zbierz odpady miotłą";
                case TRASH->"PPM na kompostowniku";
                case COURIER->"Podążaj za światłami i kliknij cel";
            };
            p.sendActionBar(COLORS.deserialize(accent(s.type)+"◆ §f"+tip));
            p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.45f,1.3f);
        }catch(RuntimeException ex){sessions.remove(p.getUniqueId());bar.removeAll();clearMarker(session);if(session.physical!=null)session.physical.clear();recover(p);throw ex;}
    }
    private String instruction(Session s){
        if(!s.collected)return "Załaduj skrzynie "+(s.physical==null?0:s.physical.total()-s.physical.remaining())+"/3";
        return switch(s.site.type){
            case DINO->"Odłóż "+itemName(s.target.item)+" na właściwy regał";
            case WAREHOUSE->"Odnieś "+itemName(s.target.item)+" do strefy odkładania";
            case COURIER->"Dostarcz przesyłkę do celu";
            case MINE->"Wykop złoża "+(s.physical==null?0:s.physical.total()-s.physical.remaining())+"/3";
            case TRASH->"Posegreguj odpady "+(s.puzzle==null?0:s.puzzle.progress())+"/6";
            case CLEANER->"Zbierz śmieci "+(s.physical==null?0:s.physical.total()-s.physical.remaining())+"/6";
        };
    }
    private void update(Player p,Session s,long now){
        int left=remaining(s.deadline,now);
        Location loc=s.next().location();
        String distance=s.site.type!=Type.DINO&&loc!=null&&loc.getWorld().equals(p.getWorld())?" | "+(int)Math.ceil(loc.distance(p.getLocation()))+" m":"";
        if(left!=s.lastSecond){
            s.lastSecond=left;
            if(left>0&&left<=3)p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_HAT,.32f,1.7f);
        }
        s.bar.setTitle(accent(s.site.type)+"§l"+s.site.type.title+"  §8│  §f"+instruction(s)
            +"  §8│  "+(left<=5?"§c":left<=10?"§e":"§a")+left+" s§7"+distance);
        s.bar.setProgress(Math.max(0,Math.min(1,(s.deadline-now)/(double)(s.site.pay.seconds()*SECOND))));
        s.bar.setColor(left<=5?BarColor.RED:left<=10?BarColor.YELLOW:switch(s.site.type){
            case DINO,TRASH->BarColor.GREEN;case CLEANER->BarColor.PINK;
            case WAREHOUSE,COURIER->BarColor.YELLOW;case MINE->BarColor.BLUE;
        });
        if(s.site.type!=Type.DINO)guide(p,s,now);
        else if(loc!=null&&loc.getWorld().equals(p.getWorld())&&loc.distanceSquared(p.getLocation())<16
                &&now-s.lastHint>450_000_000L){
            s.lastHint=now;
            p.spawnParticle(Particle.VILLAGER_HAPPY,outward(s.target,.3),3,.14,.12,.14,0);
        }
        if(s.physical!=null)s.physical.update(plugin,p,Objects.requireNonNull(s.next().location()),s.next().item);
    }
    private void finish(Player p,Session s,boolean success,long now,String reason){
        // Consume session first: repeated clicks cannot pay the same task twice.
        if(!sessions.remove(p.getUniqueId(),s))return;
        cooldown.put(p.getUniqueId(),now+3*SECOND);
        s.bar.removeAll();clearMarker(s);if(s.physical!=null)s.physical.clear();
        if(p.getOpenInventory().getTopInventory().getHolder() instanceof JobMenu)p.closeInventory();
        try{
            if(success){
                Streak old=streaks.get(p.getUniqueId());
                int streak=nextStreak(old!=null&&old.site.equals(s.site.id)&&now-old.last<=120*SECOND?old.count:0);
                int reward=averagePay(s.average,s.site.pay.seconds(),remaining(s.deadline,now),streak);
                Score type=objective(s.site.type.objective).getScore(p.getName()), all=objective("job_all").getScore(p.getName());
                int oldType=type.getScore(),oldAll=all.getScore(),oldBalance=economy.balance(p);
                int newType=(int)Math.min(Integer.MAX_VALUE,Math.max(0L,oldType)+reward),newAll=(int)Math.min(Integer.MAX_VALUE,Math.max(0L,oldAll)+reward);
                economy.add(p,reward);
                try{type.setScore(newType);all.setScore(newAll);}
                catch(RuntimeException e){economy.set(p,oldBalance);type.setScore(oldType);all.setScore(oldAll);throw e;}
                streaks.put(p.getUniqueId(),new Streak(s.site.id,streak,now));
                tell(p,"§a+ "+reward+" PLN §8| §7Seria: §f"+streak+" §8| §7Saldo: §a"+economy.balance(p)+" PLN");
                String done=switch(s.site.type){
                    case DINO->"TOWAR NA PÓŁCE";case MINE->"ZŁOŻA WYDOBYTE";
                    case COURIER->"PACZKA DOSTARCZONA";case CLEANER->"TEREN CZYSTY";
                    case TRASH->"ODPADY POSORTOWANE";case WAREHOUSE->"ŁADUNEK ODŁOŻONY";
                };
                p.sendActionBar(COLORS.deserialize(accent(s.site.type)+done+"  §a+"+reward+" PLN  §8•  §fSeria §e×"+streak));
                p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,.5f,1.1f);
                p.spawnParticle(Particle.VILLAGER_HAPPY,p.getLocation().add(0,1.2,0),12,.4,.4,.4,0);
                refreshRanks();
            }else{
                streaks.remove(p.getUniqueId());tell(p,"§c"+reason+" §7Bez wypłaty.");
                p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,.35f,.7f);
            }
        }finally{recover(p);}
    }
    private boolean active(Player p,Session s,long now){
        if(!enabled(s.site)){finish(p,s,false,now,"Praca wyłączona.");return false;}
        if(now>=s.deadline){finish(p,s,false,now,"Czas minął.");return false;}
        if(p.getGameMode()!=GameMode.SURVIVAL||!p.getWorld().getUID().equals(s.target.world)||p.isDead()){
            finish(p,s,false,now,"Zadanie przerwane.");return false;
        }
        if(s.equipment!=null&&!hasCargo(p,s)){finish(p,s,false,now,"Brak towaru.");return false;}
        return true;
    }
    private void click(PlayerInteractEntityEvent e){
        if(!(e.getRightClicked() instanceof Interaction hit))return;
        Player worker=e.getPlayer();Session work=sessions.get(worker.getUniqueId());
        if(work!=null&&work.physical!=null&&work.physical.owns(hit)){
            e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;
            long time=System.nanoTime();Long prev=clicks.get(worker.getUniqueId());if(prev!=null&&time-prev<350_000_000L)return;
            clicks.put(worker.getUniqueId(),time);
            if(!active(worker,work,time))return;
            if(work.equipment!=null&&!matchesCargo(worker.getInventory().getItemInMainHand(),work)){tell(worker,"§eTrzymaj wyposażenie pracy.");return;}
            if(work.physical.hit(worker,hit)&&work.physical.remaining()==0)completePhysical(worker,work,time);
            return;
        }
        String id=pointId(hit);if(id==null)return;e.setCancelled(true);
        if(e.getHand()!=EquipmentSlot.HAND)return;
        Player p=e.getPlayer();Point point=points.get(id);
        if(point==null||!p.hasPermission(USE)||!point.near(p,4.5)||p.getEyeLocation().distanceSquared(hit.getLocation())>25)return;
        long now=System.nanoTime();Long last=clicks.get(p.getUniqueId());if(last!=null&&now-last<250_000_000L)return;
        clicks.put(p.getUniqueId(),now);
        try{
            if(point.role==Role.START){start(p,point,now);return;}
            Session s=sessions.get(p.getUniqueId());
            if(s==null)throw new IllegalArgumentException("Najpierw rozpocznij pracę.");
            if(!active(p,s,now))return;
            boolean correct=s.next().id.equals(id)||s.site.type==Type.DINO&&point.item==s.target.item&&validTarget(s.start,point,Role.TARGET);
            if(!correct){p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,.28f,.8f);tell(p,"§cTo nie jest Twój punkt. §7"+instruction(s));return;}
            if(s.equipment!=null&&!matchesCargo(p.getInventory().getItemInMainHand(),s)){
                tell(p,"§eTrzymaj wydany towar w głównej ręce.");return;
            }
            if(s.physical!=null){
                if(s.physical.ready()&&s.physical.remaining()==0)completePhysical(p,s,now);
                else tell(p,s.physical.ready()?"§7Klikaj fizyczne obiekty w pobliżu, nie znacznik.":"§cBrak wolnej powierzchni na obiekty w pobliżu punktu. Zgłoś administratorowi.");
                return;
            }
            if(s.site.type==Type.TRASH){openPuzzle(p,s);return;}
            finish(p,s,true,now,"");
        }catch(IllegalArgumentException ex){tell(p,"§c"+ex.getMessage());}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd zadania",ex);tell(p,"§cOperacja nieudana. Sprawdź log serwera.");}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void physicalDamage(EntityDamageByEntityEvent e){
        if(!(e.getDamager() instanceof Player p))return;
        Session s=sessions.get(p.getUniqueId());
        if(s!=null&&s.physical!=null&&s.physical.owns(e.getEntity())){
            e.setCancelled(true);long now=System.nanoTime();Long prev=clicks.get(p.getUniqueId());
            if(prev!=null&&now-prev<350_000_000L)return;clicks.put(p.getUniqueId(),now);
            if(active(p,s,now)&&(s.equipment==null||matchesCargo(p.getInventory().getItemInMainHand(),s))&&s.physical.hit(p,e.getEntity())&&s.physical.remaining()==0)completePhysical(p,s,now);
        }else if(cargo(p.getInventory().getItemInMainHand())!=null)e.setCancelled(true);
    }
    private void completePhysical(Player p,Session s,long now){
        if(s.site.type==Type.WAREHOUSE&&!s.collected){
            int slot=emptyHotbar(p);if(slot<0){tell(p,"§cZwolnij slot i kliknij punkt odbioru.");return;}
            s.equipment=Material.CHEST;giveCargo(p,s,slot);
            p.playSound(p.getLocation(),Sound.BLOCK_CHEST_CLOSE,.45f,1.2f);s.physical.clear();s.physical=null;s.collected=true;clearMarker(s);tell(p,"§aSkrzynie załadowane. Odnieś skrzynię do celu.");
        }else finish(p,s,true,now,"");
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){click(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interactAt(PlayerInteractAtEntityEvent e){click(e);}
    private void cancel(Player p,String reason){Session s=sessions.get(p.getUniqueId());if(s!=null)finish(p,s,false,System.nanoTime(),reason);}
    @EventHandler public void quit(PlayerQuitEvent e){cancel(e.getPlayer(),"Wylogowanie.");clicks.remove(e.getPlayer().getUniqueId());streaks.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void join(PlayerJoinEvent e){recover(e.getPlayer());}
    @EventHandler public void death(PlayerDeathEvent e){e.getDrops().removeIf(item->cargo(item)!=null);cancel(e.getEntity(),"Śmierć.");}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){
        if(e.getTo()==null)return;
        if(e.getFrom().getWorld()!=e.getTo().getWorld()||e.getFrom().distanceSquared(e.getTo())>1)cancel(e.getPlayer(),"Teleportacja.");
    }
    private void pulse(){
        long now=System.nanoTime();
        for(UUID id:new ArrayList<>(sessions.keySet())){
            Player p=Bukkit.getPlayer(id);Session s=sessions.get(id);
            if(s==null)continue;if(p==null){s.bar.removeAll();clearMarker(s);if(s.physical!=null)s.physical.clear();sessions.remove(id);continue;}
            try{if(!enabled(s.site)){cancel(p,"Praca wyłączona.");continue;}if(active(p,s,now)){if(p.getOpenInventory().getTopInventory().getHolder() instanceof JobMenu&&!s.next().near(p,4.5))p.closeInventory();update(p,s,now);}}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd odświeżenia pracy",ex);cancel(p,"Błąd zadania.");}
        }
        cooldown.values().removeIf(end->end<=now);
        streaks.values().removeIf(s->now-s.last>120*SECOND);
    }
    private static Player player(CommandSender sender){if(sender instanceof Player p)return p;throw new IllegalArgumentException("Komenda wymaga gracza.");}
    private boolean enabled(Site s){return plugin.getConfig().getBoolean("modules.jobs",true)&&plugin.getConfig().getBoolean("jobs.enabled."+s.id,true);}
    public String activity(Player p){Session s=sessions.get(p.getUniqueId());return s==null?null:s.site.type.title;}
    public void settingsChanged(){
        for(World world:Bukkit.getWorlds())for(TextDisplay sign:world.getEntitiesByClass(TextDisplay.class)){
            String key=pointId(sign);
            Point point=key==null?null:points.get(key);
            if(point!=null&&point.role==Role.START)format(sign,point,label(point),.48f);
        }
        for(Player p:Bukkit.getOnlinePlayers()){Session s=sessions.get(p.getUniqueId());if(s!=null&&!enabled(s.site))cancel(p,"Praca wyłączona.");}}
    private int defaultAverage(Site s){return switch(s.type){
        case DINO->65;case CLEANER->105;case TRASH->140;case WAREHOUSE->165;case MINE->135;case COURIER->280;
    };}
    public void applyPay23(){
        for(Site site:sites.values())plugin.getConfig().set("jobs.average."+site.id,defaultAverage(site));
    }
    private int average(Site s){return Math.max(1,Math.min(100000,plugin.getConfig().getInt("jobs.average."+s.id,defaultAverage(s))));}
    public List<pl.gandus.snnc.admin.Option> adminOptions(){
        List<pl.gandus.snnc.admin.Option> result=new ArrayList<>();
        for(Site s:sites.values()){
            String id=s.id;String key="jobs."+id+".";
            result.add(((pl.gandus.snnc.core.CorePlugin)plugin).booleanOption("jobs.enabled."+id,s.type.title+" ("+id+")",true));
            result.add(new pl.gandus.snnc.admin.Option(key+"seconds",id+" — czas (s)",5,600,()->site(id).pay.seconds(),v->editPay(id,0,v)));
            result.add(((pl.gandus.snnc.core.CorePlugin)plugin).numberOption("jobs.average."+id,id+" — średnio PLN/zadanie",defaultAverage(s),1,100000));
        }return result;
    }
    private void editPay(String id,int field,int value){
        Site s=site(id);Pay p=s.pay;Pay next=new Pay(field==0?value:p.seconds(),field==1?value:p.base(),field==2?value:p.bonus());
        sites.put(id,new Site(s.id,s.type,next));try{save();}catch(RuntimeException e){sites.put(id,s);throw e;}
        // Existing sessions keep the terms on which they started.
    }
    private void requireIdle(String id){if(sessions.values().stream().anyMatch(s->s.site.id.equals(id)))throw new IllegalArgumentException("Poczekaj na zakończenie aktywnych zadań w tej pracy.");}
    public boolean command(CommandSender sender,String name,String[] a){
        try{
            if(name.equals("praca")){
                if(!sender.hasPermission(USE))throw new IllegalArgumentException("Brak uprawnień.");
                Player p=player(sender);
                if(a.length==1&&a[0].equalsIgnoreCase("stop")){if(!sessions.containsKey(p.getUniqueId()))tell(p,"§7Nie pracujesz.");else cancel(p,"Zrezygnowano.");return true;}
                Session s=sessions.get(p.getUniqueId());
                tell(p,s==null?"§7Kliknij PPM na punkcie rozpoczęcia pracy. §f/praca stop §7— rezygnacja.": "§f"+instruction(s)+" §8| §b"+remaining(s.deadline,System.nanoTime())+" s");return true;
            }
            if(!sender.hasPermission(ADMIN))throw new IllegalArgumentException("Brak uprawnień.");
            if(a.length==0)return false;
            switch(a[0].toLowerCase(Locale.ROOT)){
                case "create"->{
                    if(a.length!=3)return false;
                    String id=a[1].toLowerCase(Locale.ROOT);if(!id.matches("[a-z0-9_-]{1,24}")||sites.containsKey(id)||sites.size()>=100)throw new IllegalArgumentException("ID 1–24 znaki [a-z0-9_-], unikatowe (limit 100 prac).");
                    Type t=parse(Type.class,a[2]);sites.put(id,new Site(id,t,new Pay(t.seconds,t.base,t.bonus)));
                    try{save();}catch(RuntimeException e){sites.remove(id);throw e;}tell(sender,"§aUtworzono pracę "+id+" ("+t.title+").");
                }
                case "point"->{
                    if(a.length<3||a.length>4)return false;Site s=site(a[1]);requireIdle(s.id);Role r=parse(Role.class,a[2]);
                    Material item=a.length==4?Material.matchMaterial(a[3]):defaultItem(s.type,r);
                    if(item==null||item.isAir()||!item.isItem())throw new IllegalArgumentException("Nieprawidłowy materiał Minecraft.");
                    addPoint(player(sender),s,r,item);
                }
                case "shelf"->{
                    if(a.length!=3&&a.length!=8)return false;Site s=site(a[1]);requireIdle(s.id);
                    List<Material> items;
                    if(a.length==3){items=SHELVES.get(a[2].toLowerCase(Locale.ROOT));if(items==null)throw new IllegalArgumentException("Kategorie: food, meat, produce, bakery, pantry, fruit.");}
                    else {items=new ArrayList<>();for(int i=2;i<8;i++){Material m=Material.matchMaterial(a[i]);if(m==null)throw new IllegalArgumentException("Nieznany przedmiot: "+a[i]);items.add(m);}}
                    addShelf(player(sender),s,items);
                }
                case "settings"->{
                    if(a.length!=5)return false;Site s=site(a[1]);requireIdle(s.id);Pay pay=new Pay(integer(a[2]),integer(a[3]),integer(a[4]));
                    sites.put(s.id,new Site(s.id,s.type,pay));try{save();}catch(RuntimeException e){sites.put(s.id,s);throw e;}
                    tell(sender,"§aUstawiono "+pay.seconds()+" s | "+pay.base()+" PLN + "+pay.bonus()+" PLN/s.");
                }
                case "list"->{
                    if(a.length>2)return false;
                    if(a.length==1){for(Site s:sites.values())tell(sender,"§f"+s.id+" §8| §b"+s.type.title+" §7("+s.pay.seconds()+" s)");if(sites.isEmpty())tell(sender,"§7Brak prac.");}
                    else{Site s=site(a[1]);tell(sender,"§f"+s.id+" §7"+s.pay.seconds()+" s | "+average(s)+" PLN średnio/zadanie");
                        for(Point p:points.values())if(p.site.equals(s.id))tell(sender,"§b"+p.id+" §f"+p.role+" §7"+p.item+(p.shelf.isEmpty()?"":" ["+p.shelf+"]")+" @ "+(int)Math.floor(p.x)+" "+(int)Math.floor(p.y)+" "+(int)Math.floor(p.z));}
                }
                case "remove"->{
                    if(a.length!=2)return false;
                    List<Point> removed=points.values().stream().filter(p->p.id.equals(a[1])||!p.shelf.isEmpty()&&p.shelf.equals(a[1])).toList();
                    if(removed.isEmpty())throw new IllegalArgumentException("Nieznane ID punktu/regału. Użyj /jobadmin list <praca>.");
                    for(Point p:removed)requireIdle(p.site);for(Point p:removed)points.remove(p.id);
                    try{save();}catch(RuntimeException e){for(Point p:removed)points.put(p.id,p);throw e;}
                    for(Point p:removed)removeEntities(p.id);tell(sender,"§aUsunięto "+removed.size()+" punktów.");
                }
                case "delete"->{
                    if(a.length!=2)return false;Site s=site(a[1]);requireIdle(s.id);
                    if(points.values().stream().anyMatch(p->p.site.equals(s.id)))throw new IllegalArgumentException("Najpierw usuń punkty tej pracy.");
                    sites.remove(s.id);try{save();}catch(RuntimeException e){sites.put(s.id,s);throw e;}tell(sender,"§aUsunięto pracę "+s.id+".");
                }
                case "repair"->{
                    if(a.length!=2)return false;Point p=points.get(a[1]);if(p==null)throw new IllegalArgumentException("Nieznane ID punktu.");requireIdle(p.site);
                    Location l=p.location();if(l==null||!l.getWorld().isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4))throw new IllegalArgumentException("Podejdź do punktu i wczytaj jego obszar.");
                    Location hit=outward(p,p.face==BlockFace.UP?.01:-.31);
                    if(!l.getWorld().isChunkLoaded(hit.getBlockX()>>4,hit.getBlockZ()>>4))throw new IllegalArgumentException("Wczytaj również blok za punktem.");
                    removeEntities(p.id);spawn(p);refreshRanks();tell(sender,"§aOdtworzono punkt.");
                }
                default->{return false;}
            }
        }catch(IllegalArgumentException ex){tell(sender,"§c"+ex.getMessage());}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd administracji pracami",ex);tell(sender,"§cOperacja nieudana. Sprawdź log serwera.");}
        return true;
    }
    public List<String> complete(CommandSender sender,String name,String[] a){
        if(a.length==0)return List.of();List<String> opts=List.of();
        if(name.equals("praca")&&a.length==1)opts=List.of("status","stop");
        else if(sender.hasPermission(ADMIN)){
            if(a.length==1)opts=List.of("create","point","shelf","settings","list","remove","repair","delete");
            else if(a.length==2&&Set.of("point","shelf","settings","list","delete").contains(a[0]))opts=new ArrayList<>(sites.keySet());
            else if(a.length==2&&Set.of("remove","repair").contains(a[0])){opts=new ArrayList<>(points.keySet());if(a[0].equals("remove"))opts.addAll(points.values().stream().map(Point::shelf).filter(x->!x.isEmpty()).distinct().toList());}
            else if(a.length==3&&a[0].equals("shelf"))opts=new ArrayList<>(SHELVES.keySet());
            else if(a.length==3&&a[0].equals("create"))opts=Arrays.stream(Type.values()).map(t->t.name().toLowerCase(Locale.ROOT)).toList();
            else if(a.length==3&&a[0].equals("point")&&sites.containsKey(a[1]))opts=Arrays.stream(Role.values()).filter(r->allowed(sites.get(a[1]).type,r)).map(r->r.name().toLowerCase(Locale.ROOT)).toList();
            else if(a.length==4&&a[0].equals("point"))opts=List.of("apple","chicken","cod","milk_bucket","bread","carrot","chest","paper","coal","raw_iron","raw_gold","diamond");
        }
        String prefix=a[a.length-1].toLowerCase(Locale.ROOT);return opts.stream().filter(x->x.startsWith(prefix)).toList();
    }
    public void disable(){
        ticker.cancel();
        for(Player p:Bukkit.getOnlinePlayers())try{cancel(p,"Restart serwera.");}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Nie przywrócono trybu gracza",ex);}
        sessions.values().forEach(s->{s.bar.removeAll();clearMarker(s);if(s.physical!=null)s.physical.clear();});sessions.clear();
    }
}
