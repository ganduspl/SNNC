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
    private final NamespacedKey pointKey, kindKey, previousKey;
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
    private record Point(String id,String site,Role role,UUID world,double x,double y,double z,BlockFace face,Material item){
        Location location(){World w=Bukkit.getWorld(world);return w==null?null:new Location(w,x,y,z);}
        boolean near(Player p,double distance){Location l=location();return l!=null&&p.getWorld().equals(l.getWorld())&&p.getLocation().distanceSquared(l)<=distance*distance;}
    }
    private record Streak(String site,int count,long last){}
    private static final class Session {
        final Site site; final Point target,pickup; final long deadline; final BossBar bar;
        boolean collected; int hits; long lastHit;
        Session(Site s,Point target,Point pickup,long now,BossBar bar){
            site=s;this.target=target;this.pickup=pickup;deadline=now+s.pay.seconds()*SECOND;this.bar=bar;collected=pickup==null;
        }
        Point next(){return collected?target:pickup;}
    }

    public JobModule(JavaPlugin plugin,Economy economy){
        this.plugin=plugin;this.economy=economy;
        board=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard();
        pointKey=new NamespacedKey(plugin,"job_point");kindKey=new NamespacedKey(plugin,"job_kind");previousKey=new NamespacedKey(plugin,"job_previous_mode");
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
                points.put(id,new Point(id,s.id,r,world,x,yy,z,face,item));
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
            y.set(k+"x",p.x);y.set(k+"y",p.y);y.set(k+"z",p.z);y.set(k+"face",p.face.name());y.set(k+"item",p.item.name());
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
        if(p.role==Role.RANKING&&e instanceof TextDisplay d)ranks.put(e.getUniqueId(),d);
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
            case PAPER->"Przesyłka";case CHEST->"Paczka";case COAL->"Węgiel";case RAW_IRON->"Żelazo";case RAW_GOLD->"Złoto";case DIAMOND->"Diament";
            default->m.name().toLowerCase(Locale.ROOT).replace('_',' ');
        };
    }
    private static Material defaultItem(Type type,Role role){
        if(role==Role.START)return Material.CLOCK;
        if(role==Role.RANKING)return Material.GOLD_INGOT;
        return switch(type){case DINO->Material.APPLE;case WAREHOUSE->Material.CHEST;case COURIER->Material.PAPER;case MINE->Material.COAL;};
    }
    private String label(Point p){
        Site s=site(p.site);
        return switch(p.role){
            case START->"§b§l"+s.type.title.toUpperCase(Locale.ROOT)+"\n§aRozpocznij pracę\n§7"+s.id;
            case PICKUP->"§e§lODBIÓR\n§f"+itemName(p.item);
            case TARGET->switch(s.type){
                case DINO->"§a§lREGAŁ\n§f"+itemName(p.item);
                case WAREHOUSE->"§b§lODŁÓŻ\n§f"+itemName(p.item);
                case COURIER->"§b§lADRES DOSTAWY\n§7"+p.id;
                case MINE->"§b§lWYDOBYCIE\n§f"+itemName(p.item);
            };
            case RANKING->"§b§l"+s.type.title;
        };
    }
    private Location outward(Point p,double n){return Objects.requireNonNull(p.location()).add(p.face.getDirection().multiply(n));}
    private void format(TextDisplay d,Point p,String value,float scale){
        d.text(COLORS.deserialize(value));d.setBillboard(p.face==BlockFace.UP?Display.Billboard.CENTER:Display.Billboard.FIXED);
        d.setBackgroundColor(Color.fromARGB(0,0,0,0));d.setDefaultBackground(false);d.setShadowed(true);d.setSeeThrough(false);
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
            TextDisplay d=w.spawn(text,TextDisplay.class,e->{mark(e,p,"text");format(e,p,label(p),p.role==Role.RANKING?.78f:.48f);});
            created.add(d);register(d);
            if(p.role!=Role.RANKING){
                Location icon=outward(p,floor?.44:.18).add(0,floor?0:-.16,0);
                if(!floor)icon.setDirection(p.face.getDirection());
                created.add(w.spawn(icon,ItemDisplay.class,e->{
                    mark(e,p,"item");e.setItemStack(new ItemStack(p.item));e.setBillboard(floor?Display.Billboard.VERTICAL:Display.Billboard.FIXED);
                    e.setBrightness(new Display.Brightness(15,15));e.setViewRange(.65f);
                    e.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.55f),new Quaternionf()));
                }));
                Location hit=outward(p,floor?.01:-.31).add(0,floor?0:-.43,0);
                created.add(w.spawn(hit,Interaction.class,e->{mark(e,p,"hit");e.setInteractionWidth(.86f);e.setInteractionHeight(floor?.85f:.86f);e.setResponsive(true);}));
            }
        }catch(RuntimeException ex){for(Entity e:created){ranks.remove(e.getUniqueId());e.remove();}throw ex;}
    }
    private void removeEntities(String id){
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(id.equals(pointId(e))){ranks.remove(e.getUniqueId());e.remove();}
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

    private boolean legacyJob(Player p){
        for(String name:List.of("dino_praca","dino_tryb")){Objective o=board.getObjective(name);if(o!=null&&o.getScore(p.getName()).getScore()>0)return true;}return false;
    }
    private void recover(Player p){
        String before=p.getPersistentDataContainer().get(previousKey,PersistentDataType.STRING);
        if(before!=null){
            try{if(p.getGameMode()==GameMode.ADVENTURE)p.setGameMode(GameMode.valueOf(before));}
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
        if(legacyJob(p))throw new IllegalArgumentException("Najpierw zakończ poprzednią pracę Dino.");
        if(p.getGameMode()==GameMode.SPECTATOR||p.isFlying()||!p.isOnGround()||p.isInsideVehicle())throw new IllegalArgumentException("Stań na ziemi poza pojazdem.");
        if(cooldown.containsKey(p.getUniqueId())&&now<cooldown.get(p.getUniqueId()))throw new IllegalArgumentException("Odczekaj 3 s między zadaniami.");
        Site s=site(start.site);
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
        Session session=new Session(s,target,pickup,now,bar);
        p.getPersistentDataContainer().set(previousKey,PersistentDataType.STRING,p.getGameMode().name());
        p.addScoreboardTag(WORK_TAG);
        try{
            p.setGameMode(GameMode.ADVENTURE);if(p.getGameMode()!=GameMode.ADVENTURE)throw new IllegalStateException("Nie można ustawić Adventure.");
            sessions.put(p.getUniqueId(),session);bar.addPlayer(p);update(p,session,now);
            tell(p,"§aZadanie rozpoczęte! §7"+instruction(session)+coordinates(session.next()));
            p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.45f,1.3f);
        }catch(RuntimeException ex){sessions.remove(p.getUniqueId());bar.removeAll();recover(p);throw ex;}
    }
    private String coordinates(Point p){return " §8| §7XYZ: §f"+(int)Math.floor(p.x)+" "+(int)Math.floor(p.y)+" "+(int)Math.floor(p.z);}
    private String instruction(Session s){
        if(!s.collected)return "Odbierz "+itemName(s.pickup.item)+" z magazynu";
        return switch(s.site.type){
            case DINO->"Odłóż "+itemName(s.target.item)+" na właściwy regał";
            case WAREHOUSE->"Odnieś "+itemName(s.target.item)+" do strefy odkładania";
            case COURIER->"Dostarcz przesyłkę do "+s.target.id;
            case MINE->"Wydobądź "+itemName(s.target.item)+" ("+s.hits+"/3)";
        };
    }
    private void update(Player p,Session s,long now){
        int left=remaining(s.deadline,now);
        Location loc=s.next().location();
        String distance=loc!=null&&loc.getWorld().equals(p.getWorld())?" | "+(int)Math.ceil(loc.distance(p.getLocation()))+" m":"";
        s.bar.setTitle("§b"+instruction(s)+" §8| §f"+left+" s"+distance);
        s.bar.setProgress(Math.max(0,Math.min(1,(s.deadline-now)/(double)(s.site.pay.seconds()*SECOND))));
        s.bar.setColor(left<=5?BarColor.RED:left<=10?BarColor.YELLOW:BarColor.BLUE);
    }
    private void finish(Player p,Session s,boolean success,long now,String reason){
        // Consume session first: repeated clicks cannot pay the same task twice.
        if(!sessions.remove(p.getUniqueId(),s))return;
        cooldown.put(p.getUniqueId(),now+3*SECOND);
        s.bar.removeAll();
        try{
            if(success){
                Streak old=streaks.get(p.getUniqueId());
                int streak=nextStreak(old!=null&&old.site.equals(s.site.id)&&now-old.last<=120*SECOND?old.count:0);
                int reward=pay(s.site.pay,remaining(s.deadline,now),streak);
                Score type=objective(s.site.type.objective).getScore(p.getName()), all=objective("job_all").getScore(p.getName());
                int oldType=type.getScore(),oldAll=all.getScore(),oldBalance=economy.balance(p);
                int newType=(int)Math.min(Integer.MAX_VALUE,Math.max(0L,oldType)+reward),newAll=(int)Math.min(Integer.MAX_VALUE,Math.max(0L,oldAll)+reward);
                economy.add(p,reward);
                try{type.setScore(newType);all.setScore(newAll);}
                catch(RuntimeException e){economy.set(p,oldBalance);type.setScore(oldType);all.setScore(oldAll);throw e;}
                streaks.put(p.getUniqueId(),new Streak(s.site.id,streak,now));
                tell(p,"§a+ "+reward+" PLN §8| §7Seria: §f"+streak+" §8| §7Saldo: §a"+economy.balance(p)+" PLN");
                p.sendTitle("§a§lZADANIE WYKONANE","§f+"+reward+" PLN",5,40,10);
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
        if(now>=s.deadline){finish(p,s,false,now,"Czas minął.");return false;}
        if(p.getGameMode()!=GameMode.ADVENTURE||!p.getWorld().getUID().equals(s.target.world)||p.isDead()){
            finish(p,s,false,now,"Zadanie przerwane.");return false;
        }
        return true;
    }
    private void click(PlayerInteractEntityEvent e){
        if(!(e.getRightClicked() instanceof Interaction hit))return;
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
            if(!s.next().id.equals(id)){tell(p,"§cTo nie jest Twój punkt. §7"+instruction(s));return;}
            if(!s.collected){
                s.collected=true;tell(p,"§aOdebrano wirtualną paczkę. §7"+instruction(s)+coordinates(s.next()));
                p.playSound(p.getLocation(),Sound.BLOCK_BARREL_OPEN,.35f,1.2f);update(p,s,now);return;
            }
            if(s.site.type==Type.MINE){
                if(s.hits>0&&now-s.lastHit<600_000_000L)return;
                s.lastHit=now;s.hits++;p.playSound(p.getLocation(),Sound.BLOCK_STONE_HIT,.45f,.9f);
                if(s.hits<3){update(p,s,now);return;}
            }
            finish(p,s,true,now,"");
        }catch(IllegalArgumentException ex){tell(p,"§c"+ex.getMessage());}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd zadania",ex);tell(p,"§cOperacja nieudana. Sprawdź log serwera.");}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){click(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interactAt(PlayerInteractAtEntityEvent e){click(e);}
    private void cancel(Player p,String reason){Session s=sessions.get(p.getUniqueId());if(s!=null)finish(p,s,false,System.nanoTime(),reason);}
    @EventHandler public void quit(PlayerQuitEvent e){cancel(e.getPlayer(),"Wylogowanie.");clicks.remove(e.getPlayer().getUniqueId());streaks.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void join(PlayerJoinEvent e){recover(e.getPlayer());}
    @EventHandler public void death(PlayerDeathEvent e){cancel(e.getEntity(),"Śmierć.");}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){
        if(e.getTo()==null)return;
        if(e.getFrom().getWorld()!=e.getTo().getWorld()||e.getFrom().distanceSquared(e.getTo())>1)cancel(e.getPlayer(),"Teleportacja.");
    }
    private void pulse(){
        long now=System.nanoTime();
        for(UUID id:new ArrayList<>(sessions.keySet())){
            Player p=Bukkit.getPlayer(id);Session s=sessions.get(id);
            if(s==null)continue;if(p==null){s.bar.removeAll();sessions.remove(id);continue;}
            try{if(active(p,s,now))update(p,s,now);}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd odświeżenia pracy",ex);cancel(p,"Błąd zadania.");}
        }
        cooldown.values().removeIf(end->end<=now);
        streaks.values().removeIf(s->now-s.last>120*SECOND);
    }
    private static Player player(CommandSender sender){if(sender instanceof Player p)return p;throw new IllegalArgumentException("Komenda wymaga gracza.");}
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
                case "settings"->{
                    if(a.length!=5)return false;Site s=site(a[1]);requireIdle(s.id);Pay pay=new Pay(integer(a[2]),integer(a[3]),integer(a[4]));
                    sites.put(s.id,new Site(s.id,s.type,pay));try{save();}catch(RuntimeException e){sites.put(s.id,s);throw e;}
                    tell(sender,"§aUstawiono "+pay.seconds()+" s | "+pay.base()+" PLN + "+pay.bonus()+" PLN/s.");
                }
                case "list"->{
                    if(a.length>2)return false;
                    if(a.length==1){for(Site s:sites.values())tell(sender,"§f"+s.id+" §8| §b"+s.type.title+" §7("+s.pay.seconds()+" s)");if(sites.isEmpty())tell(sender,"§7Brak prac.");}
                    else{Site s=site(a[1]);tell(sender,"§f"+s.id+" §7"+s.pay.seconds()+" s | "+s.pay.base()+" PLN + "+s.pay.bonus()+" PLN/s");
                        for(Point p:points.values())if(p.site.equals(s.id))tell(sender,"§b"+p.id+" §f"+p.role+" §7"+p.item+" @ "+(int)Math.floor(p.x)+" "+(int)Math.floor(p.y)+" "+(int)Math.floor(p.z));}
                }
                case "remove"->{
                    if(a.length!=2)return false;Point p=points.get(a[1]);if(p==null)throw new IllegalArgumentException("Nieznane ID punktu. Użyj /jobadmin list <praca>.");
                    requireIdle(p.site);points.remove(p.id);try{save();}catch(RuntimeException e){points.put(p.id,p);throw e;}removeEntities(p.id);tell(sender,"§aUsunięto punkt "+p.id+".");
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
            if(a.length==1)opts=List.of("create","point","settings","list","remove","repair","delete");
            else if(a.length==2&&Set.of("point","settings","list","delete").contains(a[0]))opts=new ArrayList<>(sites.keySet());
            else if(a.length==2&&Set.of("remove","repair").contains(a[0]))opts=new ArrayList<>(points.keySet());
            else if(a.length==3&&a[0].equals("create"))opts=Arrays.stream(Type.values()).map(t->t.name().toLowerCase(Locale.ROOT)).toList();
            else if(a.length==3&&a[0].equals("point")&&sites.containsKey(a[1]))opts=Arrays.stream(Role.values()).filter(r->allowed(sites.get(a[1]).type,r)).map(r->r.name().toLowerCase(Locale.ROOT)).toList();
            else if(a.length==4&&a[0].equals("point"))opts=List.of("apple","chicken","cod","milk_bucket","bread","carrot","chest","paper","coal","raw_iron","raw_gold","diamond");
        }
        String prefix=a[a.length-1].toLowerCase(Locale.ROOT);return opts.stream().filter(x->x.startsWith(prefix)).toList();
    }
    public void disable(){
        ticker.cancel();
        for(Player p:Bukkit.getOnlinePlayers())try{cancel(p,"Restart serwera.");}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Nie przywrócono trybu gracza",ex);}
        sessions.values().forEach(s->s.bar.removeAll());sessions.clear();
    }
}
