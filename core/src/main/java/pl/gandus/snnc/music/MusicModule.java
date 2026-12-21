package pl.gandus.snnc.music;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** One server-side sequencer; no command blocks, forced chunks or client mods. */
public final class MusicModule implements Listener {
    private static final String ADMIN="snnc.music.admin", USE="snnc.music.use";
    private static final int CAP=32, TRACK_CAP=200, PAGE=28;
    private static final Sound[] SOUNDS={Sound.BLOCK_NOTE_BLOCK_HARP,Sound.BLOCK_NOTE_BLOCK_BASS,Sound.BLOCK_NOTE_BLOCK_BASEDRUM,Sound.BLOCK_NOTE_BLOCK_SNARE,Sound.BLOCK_NOTE_BLOCK_HAT,Sound.BLOCK_NOTE_BLOCK_GUITAR,Sound.BLOCK_NOTE_BLOCK_FLUTE,Sound.BLOCK_NOTE_BLOCK_BELL,Sound.BLOCK_NOTE_BLOCK_CHIME,Sound.BLOCK_NOTE_BLOCK_XYLOPHONE,Sound.BLOCK_NOTE_BLOCK_IRON_XYLOPHONE,Sound.BLOCK_NOTE_BLOCK_COW_BELL,Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO,Sound.BLOCK_NOTE_BLOCK_BIT,Sound.BLOCK_NOTE_BLOCK_BANJO,Sound.BLOCK_NOTE_BLOCK_PLING};
    private final JavaPlugin plugin;
    private final File file, folder;
    private final Map<String,Track> tracks=new LinkedHashMap<>();
    private final Map<String,Speaker> speakers=new LinkedHashMap<>();
    private final Map<UUID,Speaker> discPlayers=new HashMap<>();
    private final BukkitTask ticker;
    private int refreshClock;
    private record Track(String id,String title,NbsSong song){}
    private static final class Speaker {
        final String id;final UUID world;final int x,y,z;
        final List<String> list=new ArrayList<>();
        int range=32,volume=80,index=0,elapsed=0,frame=0;
        boolean loop=true,playing=false;
        long lastClick=0;
        Speaker(String id,UUID world,int x,int y,int z){this.id=id;this.world=world;this.x=x;this.y=y;this.z=z;}
        Location location(){World w=Bukkit.getWorld(world);return w==null?null:new Location(w,x+.5,y+.5,z+.5);}
        boolean is(Block b){return b.getWorld().getUID().equals(world)&&b.getX()==x&&b.getY()==y&&b.getZ()==z;}
        String current(){return list.isEmpty()?null:list.get(Math.max(0,Math.min(index,list.size()-1)));}
        void reset(){elapsed=frame=0;}
    }
    private enum Page { MAIN, LIST, CATALOG }
    private static final class Menu implements InventoryHolder {
        final String speaker;final Page mode;final int page;final Inventory inventory;
        final Map<Integer,String> items=new HashMap<>();
        Menu(String speaker,Page mode,int page){this.speaker=speaker;this.mode=mode;this.page=page;inventory=Bukkit.createInventory(this,54,"§1Muzyka §8| §0"+speaker);}
        @Override public Inventory getInventory(){return inventory;}
    }
    public MusicModule(JavaPlugin plugin){
        this.plugin=plugin;file=new File(plugin.getDataFolder(),"music.yml");folder=new File(plugin.getDataFolder(),"music/songs");
        reloadTracks();load();
        Bukkit.getPluginManager().registerEvents(this,plugin);
        ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::tick,1,1);
    }
    private boolean enabled(){return plugin.getConfig().getBoolean("modules.music",true);}
    private static int clamp(int x,int a,int b){return Math.max(a,Math.min(b,x));}
    private static String key(String name){return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","-").replaceAll("^-|-$","");}
    private void reloadTracks(){
        Map<String,String> titles=new LinkedHashMap<>();
        try{
            Files.createDirectories(folder.toPath());
            try(BufferedReader r=new BufferedReader(new InputStreamReader(Objects.requireNonNull(plugin.getResource("music/songs/index.txt")),StandardCharsets.UTF_8))){
                for(String line;(line=r.readLine())!=null;){
                    String[] a=line.split("\t",2);if(a.length!=2||!a[0].matches("[a-z0-9-]+"))continue;
                    titles.put(a[0],a[1]);Path target=folder.toPath().resolve(a[0]+".nbs");
                    if(!Files.exists(target))try(InputStream in=Objects.requireNonNull(plugin.getResource("music/songs/"+a[0]+".nbs"))){Files.copy(in,target);}
                }
            }
        }catch(IOException ex){throw new IllegalStateException("Nie skopiowano utworów",ex);}
        File[] files=folder.listFiles(f->f.isFile()&&f.getName().toLowerCase(Locale.ROOT).endsWith(".nbs"));
        if(files==null)throw new IllegalStateException("Nie można odczytać folderu muzyki.");
        Arrays.sort(files,Comparator.<File>comparingInt(f->titles.containsKey(key(f.getName().substring(0,f.getName().length()-4)))?0:1).thenComparing(File::getName));
        Map<String,Track> fresh=new LinkedHashMap<>();int total=0;
        for(File f:files){
            String name=f.getName().substring(0,f.getName().length()-4),id=key(name);
            if(id.isEmpty()||fresh.containsKey(id)||fresh.size()>=TRACK_CAP)continue;
            try(InputStream in=new FileInputStream(f)){
                NbsSong song=NbsSong.read(in);if(total+song.noteCount()>1_500_000)continue;total+=song.noteCount();
                fresh.put(id,new Track(id,titles.getOrDefault(id,name),song));
            }catch(Exception ex){plugin.getLogger().warning("NBS "+name+": "+ex.getMessage());}
        }
        tracks.clear();tracks.putAll(fresh);
        for(Speaker s:speakers.values())s.reset();
        discPlayers.clear();
        plugin.getLogger().info("Muzyka: "+tracks.size()+" utworów NBS, "+total+" nut.");
    }
    private void load(){
        if(!file.exists())return;
        try{
            YamlConfiguration y=new YamlConfiguration();y.load(file);
            var sec=y.getConfigurationSection("speakers");if(sec==null)return;
            for(String id:sec.getKeys(false)){
                if(speakers.size()>=CAP||!id.matches("[a-z0-9_-]{1,24}"))throw new IOException("Nieprawidłowy odtwarzacz");
                String k="speakers."+id+".";
                Speaker s=new Speaker(id,UUID.fromString(y.getString(k+"world")),y.getInt(k+"x"),y.getInt(k+"y"),y.getInt(k+"z"));
                s.range=clamp(y.getInt(k+"range",32),4,128);s.volume=clamp(y.getInt(k+"volume",80),0,100);
                s.loop=y.getBoolean(k+"loop",true);s.list.addAll(y.getStringList(k+"playlist").stream().distinct().limit(TRACK_CAP).toList());
                s.index=clamp(y.getInt(k+"index"),0,Math.max(0,s.list.size()-1));s.playing=y.getBoolean(k+"playing")&&!s.list.isEmpty();speakers.put(id,s);
            }
        }catch(Exception ex){throw new IllegalStateException("Nie wczytano music.yml; plik pozostawiono.",ex);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();
        for(Speaker s:speakers.values()){
            String k="speakers."+s.id+".";
            y.set(k+"world",s.world.toString());y.set(k+"x",s.x);y.set(k+"y",s.y);y.set(k+"z",s.z);
            y.set(k+"range",s.range);y.set(k+"volume",s.volume);y.set(k+"loop",s.loop);y.set(k+"index",s.index);y.set(k+"playing",s.playing);y.set(k+"playlist",s.list);
        }
        Path tmp=file.toPath().resolveSibling("music.yml.tmp");
        try{y.save(tmp.toFile());try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}}
        catch(IOException ex){throw new IllegalStateException("Nie zapisano odtwarzaczy.",ex);}
    }
    private void safeSave(){try{save();}catch(RuntimeException ex){plugin.getLogger().warning(ex.toString());}}
    private String title(String id){Track t=tracks.get(id);return t==null?(id==null?"Brak utworów":id+" (brak pliku)"):t.title;}
    private void step(Speaker s,int direction,boolean manual){
        if(s.list.isEmpty()){s.playing=false;return;}
        int next=s.index+direction;
        if(!manual&&!s.loop&&next>=s.list.size()){s.playing=false;s.reset();}
        else{s.index=Math.floorMod(next,s.list.size());s.reset();}
    }
    private void tick(){
        if(++refreshClock>=20){
            refreshClock=0;
            for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m){
                Speaker s=speakers.get(m.speaker);
                if(s==null||!enabled()||!access(p,s))p.closeInventory();
                else if(m.mode==Page.MAIN)draw(p,s,m);
            }
        }
        if(!enabled()){discPlayers.clear();return;}
        for(Speaker s:speakers.values()){
            if(!s.playing||s.list.isEmpty())continue;
            Location origin=s.location();if(origin==null)continue;
            Track t=tracks.get(s.current());
            if(t==null){step(s,1,false);if(s.list.stream().noneMatch(tracks::containsKey))s.playing=false;safeSave();continue;}
            if(s.elapsed>=t.song.durationTicks()){step(s,1,false);safeSave();continue;}
            playTick(s,origin,t);
        }
        var iter=discPlayers.entrySet().iterator();
        while(iter.hasNext()){
            var entry=iter.next();Speaker s=entry.getValue();Player owner=Bukkit.getPlayer(entry.getKey());Track t=tracks.get(s.current());Location origin=owner==null||!owner.isOnline()||owner.isDead()?null:owner.getEyeLocation();
            if(t==null||origin==null||s.elapsed>=t.song.durationTicks()){iter.remove();continue;}
            playTick(s,origin,t);
        }
    }
    private void playTick(Speaker s,Location origin,Track t){
            List<NbsSong.Frame> frames=t.song.frames();
            if(s.frame<frames.size()&&frames.get(s.frame).tick()<=s.elapsed){
                List<Player> listeners=new ArrayList<>();
                if(s.volume>0)for(Player p:origin.getWorld().getPlayers())if(p.getLocation().distanceSquared(origin)<s.range*s.range)listeners.add(p);
                while(s.frame<frames.size()&&frames.get(s.frame).tick()<=s.elapsed){
                    var notes=frames.get(s.frame++).notes();
                    for(Player p:listeners){
                        Location ears=p.getEyeLocation();double distance=p.getLocation().distance(origin);
                        float gain=(float)(s.volume/100.0*Math.max(0,1-distance/s.range));
                        // Keep the virtual origin close enough for vanilla attenuation while retaining direction.
                        var delta=origin.toVector().subtract(ears.toVector());if(delta.lengthSquared()>16)delta.normalize().multiply(4);
                        Location source=ears.clone().add(delta);
                        for(int i=0;i<Math.min(96,notes.size());i++){var n=notes.get(i);p.playSound(source,SOUNDS[n.instrument()],SoundCategory.RECORDS,gain*n.volume(),n.pitch());}
                    }
                }
            }
            s.elapsed++;
    }
    public Map<String,String> catalog(){
        Map<String,String> result=new LinkedHashMap<>();tracks.forEach((id,t)->result.put(id,t.title));
        return Collections.unmodifiableMap(result);
    }
    public String trackTitle(String id){return title(id);}
    public void checkDisc(Player p,String id){
        if(!enabled()||!p.hasPermission(USE))throw new IllegalArgumentException("Muzyka jest niedostępna.");
        if(!tracks.containsKey(id))throw new IllegalArgumentException("Brak pliku utworu.");
        if(discPlayers.containsKey(p.getUniqueId()))throw new IllegalArgumentException("Płyta już gra. /stopdisc");
        if(discPlayers.size()>=16)throw new IllegalArgumentException("Limit odtwarzanych płyt.");
    }
    private NamespacedKey volumeKey(){return new NamespacedKey(plugin,"disc_volume");}
    private int discVolume(Player p){
        return clamp(p.getPersistentDataContainer().getOrDefault(volumeKey(),org.bukkit.persistence.PersistentDataType.INTEGER,20),0,100);
    }
    public int cycleVolume(Player p){
        int v=(discVolume(p)+10)%110;
        p.getPersistentDataContainer().set(volumeKey(),org.bukkit.persistence.PersistentDataType.INTEGER,v);
        Speaker active=discPlayers.get(p.getUniqueId());
        if(active!=null)active.volume=v;
        return v;
    }
    public void playDisc(Player p,String id){
        checkDisc(p,id);
        Location l=p.getLocation();
        Speaker s=new Speaker("disc",l.getWorld().getUID(),l.getBlockX(),l.getBlockY(),l.getBlockZ());
        s.range=24;s.volume=discVolume(p);s.loop=false;s.playing=true;s.list.add(id);
        discPlayers.put(p.getUniqueId(),s);
    }
    public boolean stopDisc(Player p){return discPlayers.remove(p.getUniqueId())!=null;}
    private void msg(CommandSender p,String s){p.sendMessage("§bMuzyka §8» §r"+s);}
    private Speaker find(Block b){return speakers.values().stream().filter(s->s.is(b)).findFirst().orElse(null);}
    private Speaker require(String id){Speaker s=speakers.get(id);if(s==null)throw new IllegalArgumentException("Nie ma odtwarzacza: "+id);return s;}
    private boolean access(Player p,Speaker s){Location l=s.location();return p.hasPermission(ADMIN)||p.hasPermission(USE)&&l!=null&&l.getWorld().equals(p.getWorld())&&l.distanceSquared(p.getLocation())<=36;}
    private void add(Speaker s,String id){if(!tracks.containsKey(id))throw new IllegalArgumentException("Nieznany utwór.");if(!s.list.contains(id)&&s.list.size()<TRACK_CAP)s.list.add(id);}
    private void addAll(Speaker s){for(String id:tracks.keySet())add(s,id);}
    public boolean command(CommandSender sender,String cmd,String[] a){
        try{
            if(!enabled()&&!sender.hasPermission(ADMIN))throw new IllegalArgumentException("Muzyka jest wyłączona.");
            if(cmd.equals("music")){
                if(!(sender instanceof Player p))throw new IllegalArgumentException("Tylko w grze.");
                Speaker s=a.length==1?require(a[0]):speakers.values().stream().filter(x->x.location()!=null&&x.location().getWorld().equals(p.getWorld())&&x.location().distanceSquared(p.getLocation())<=36).min(Comparator.comparingDouble(x->x.location().distanceSquared(p.getLocation()))).orElseThrow(()->new IllegalArgumentException("Podejdź do odtwarzacza."));
                if(!access(p,s))throw new IllegalArgumentException("Podejdź do odtwarzacza.");open(p,s,Page.MAIN,0);return true;
            }
            if(!sender.hasPermission(ADMIN))return true;
            if(a.length==0)return false;
            if(a[0].equals("reload")){reloadTracks();msg(sender,"Wczytano "+tracks.size()+" utworów.");return true;}
            if(a[0].equals("list")){msg(sender,"Odtwarzacze: "+String.join(", ",speakers.keySet()));return true;}
            if(a.length<2)return false;
            if(a[0].equals("create")){
                if(!(sender instanceof Player p))throw new IllegalArgumentException("Tylko w grze.");
                String id=a[1].toLowerCase(Locale.ROOT);if(!id.matches("[a-z0-9_-]{1,24}")||speakers.containsKey(id)||speakers.size()>=CAP)throw new IllegalArgumentException("Nieprawidłowy ID, zajęty lub limit 32.");
                Block b=p.getTargetBlockExact(6);if(b==null||b.getType()!=Material.JUKEBOX)throw new IllegalArgumentException("Postaw szafę grającą (jukebox) i spójrz na nią.");
                if(find(b)!=null)throw new IllegalArgumentException("Ten blok już jest odtwarzaczem.");
                Speaker s=new Speaker(id,b.getWorld().getUID(),b.getX(),b.getY(),b.getZ());
                if(a.length==3)s.range=clamp(Integer.parseInt(a[2]),4,128);
                speakers.put(id,s);try{save();}catch(RuntimeException ex){speakers.remove(id);throw ex;}open(p,s,Page.MAIN,0);return true;
            }
            Speaker s=require(a[1]);switch(a[0]){
                case "addall"->addAll(s);
                case "add"->{if(a.length!=3)return false;add(s,a[2]);}
                case "play"->{if(s.list.isEmpty())throw new IllegalArgumentException("Najpierw dodaj utwory.");s.playing=true;}
                case "pause"->s.playing=false;
                case "next"->step(s,1,true);
                case "prev"->step(s,-1,true);
                case "volume"->{if(a.length!=3)return false;s.volume=clamp(Integer.parseInt(a[2]),0,100);}
                case "range"->{if(a.length!=3)return false;s.range=clamp(Integer.parseInt(a[2]),4,128);}
                case "loop"->{if(a.length!=3||!Set.of("on","off").contains(a[2]))return false;s.loop=a[2].equals("on");}
                case "remove"->speakers.remove(s.id);
                default->{return false;}
            }
            save();msg(sender,"§aZapisano: "+s.id);
        }catch(RuntimeException ex){msg(sender,"§c"+ex.getMessage());}
        return true;
    }
    public List<String> complete(CommandSender p,String cmd,String[] a){
        if(a.length==0)return List.of();List<String> choices=List.of();
        if(cmd.equals("music")&&a.length==1)choices=speakers.values().stream().filter(s->p instanceof Player player&&access(player,s)).map(s->s.id).toList();
        if(cmd.equals("musicadmin")&&p.hasPermission(ADMIN)){
            if(a.length==1)choices=List.of("create","list","reload","addall","add","play","pause","next","prev","volume","range","loop","remove");
            if(a.length==2&&!Set.of("create","reload","list").contains(a[0]))choices=new ArrayList<>(speakers.keySet());
            if(a.length==3&&a[0].equals("add"))choices=new ArrayList<>(tracks.keySet());
            if(a.length==3&&a[0].equals("loop"))choices=List.of("on","off");
        }
        return choices.stream().filter(s->s.startsWith(a[a.length-1].toLowerCase(Locale.ROOT))).toList();
    }
    private ItemStack icon(Material mat,String name,String... lore){ItemStack st=new ItemStack(mat);ItemMeta m=st.getItemMeta();m.setDisplayName(name);m.setLore(Arrays.asList(lore));st.setItemMeta(m);return st;}
    private void open(Player p,Speaker s,Page mode,int page){Menu m=new Menu(s.id,mode,Math.max(0,page));draw(p,s,m);p.openInventory(m.inventory);}
    private void draw(Player p,Speaker s,Menu m){
        Inventory i=m.inventory;i.clear();m.items.clear();
        for(int slot=0;slot<54;slot++)if(slot<9||slot>=45||slot%9==0||slot%9==8)i.setItem(slot,icon(Material.GRAY_STAINED_GLASS_PANE," "));
        i.setItem(4,icon(Material.JUKEBOX,"§b§l"+s.id,"§7Teraz: §f"+title(s.current()),s.playing?"§aOdtwarzanie":"§ePauza","§7Głośność: §f"+s.volume+"%","§7Zasięg: §f"+s.range+" bloków"));
        if(m.mode==Page.MAIN){
            i.setItem(20,icon(Material.ARROW,"§bPoprzedni utwór"));i.setItem(22,icon(Material.MUSIC_DISC_CAT,"§a"+title(s.current()),"§7"+(s.list.isEmpty()?0:s.index+1)+" / "+s.list.size()));i.setItem(24,icon(Material.ARROW,"§bNastępny utwór"));
            if(p.hasPermission(ADMIN)){
                i.setItem(10,icon(Material.LEVER,s.playing?"§ePauza":"§aOdtwarzaj"));i.setItem(13,icon(Material.REPEATER,"§bPętla: "+(s.loop?"§aON":"§cOFF")));i.setItem(16,icon(Material.BOOK,"§bPlaylista","§7Edytuj kolejność i utwory"));
                i.setItem(28,icon(Material.NOTE_BLOCK,"§cGłośność −10%"));i.setItem(30,icon(Material.NOTE_BLOCK,"§aGłośność +10%"));i.setItem(32,icon(Material.COMPASS,"§cZasięg −8"));i.setItem(34,icon(Material.COMPASS,"§aZasięg +8"));
                i.setItem(40,icon(Material.CHEST,"§aDodaj muzykę","§7Katalog "+tracks.size()+" utworów"));
            }
        }else{
            List<String> entries=m.mode==Page.LIST?s.list:new ArrayList<>(tracks.keySet());
            int at=m.page*PAGE;
            for(int r=1;r<=4;r++)for(int c=1;c<=7;c++){
                if(at>=entries.size())break;String id=entries.get(at++);int slot=r*9+c;m.items.put(slot,id);
                i.setItem(slot,icon(m.mode==Page.CATALOG&&s.list.contains(id)?Material.LIME_DYE:Material.MUSIC_DISC_13,"§f"+title(id),m.mode==Page.CATALOG?"§7Kliknij, aby dodać":"§7LPM: wybierz | PPM: usuń",m.mode==Page.LIST?"§7Shift+LPM/PPM: przesuń w górę/dół":"§8"+id));
            }
            i.setItem(45,icon(Material.BARRIER,"§cPowrót"));if(m.page>0)i.setItem(47,icon(Material.ARROW,"§bPoprzednia strona"));if((m.page+1)*PAGE<entries.size())i.setItem(51,icon(Material.ARROW,"§bNastępna strona"));
            if(m.mode==Page.CATALOG){i.setItem(49,icon(Material.EMERALD,"§aDodaj wszystkie"));i.setItem(53,icon(Material.HOPPER,"§bWczytaj nowe pliki"));}
            else i.setItem(49,icon(Material.CHEST,"§aKatalog utworów"));
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEvent e){
        if(e.getHand()!=EquipmentSlot.HAND||e.getAction()!=Action.RIGHT_CLICK_BLOCK)return;
        Speaker s=find(e.getClickedBlock());if(s==null)return;e.setCancelled(true);Player p=e.getPlayer();
        if(enabled()&&access(p,s))open(p,s,Page.MAIN,0);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;e.setCancelled(true);
        if(e instanceof InventoryCreativeEvent||!(e.getWhoClicked() instanceof Player p)||e.getRawSlot()<0||e.getRawSlot()>=54||!Set.of(ClickType.LEFT,ClickType.RIGHT,ClickType.SHIFT_LEFT,ClickType.SHIFT_RIGHT).contains(e.getClick()))return;
        int slot=e.getRawSlot();ClickType click=e.getClick();String chosen=m.items.get(slot);
        Bukkit.getScheduler().runTask(plugin,()->{
            if(!p.isOnline()||p.getOpenInventory().getTopInventory().getHolder()!=m)return;
            Speaker s=speakers.get(m.speaker);boolean admin=p.hasPermission(ADMIN);
            if(s==null||!enabled()||!access(p,s)){p.closeInventory();return;}
            try{
                if(m.mode==Page.MAIN){
                    if(slot==20||slot==24){long now=System.currentTimeMillis();if(!admin&&now-s.lastClick<2000)return;s.lastClick=now;step(s,slot==20?-1:1,true);}
                    else if(admin)switch(slot){
                        case 10->{if(!s.list.isEmpty())s.playing=!s.playing;}
                        case 13->s.loop=!s.loop;
                        case 16->{open(p,s,Page.LIST,0);return;}
                        case 28->s.volume=clamp(s.volume-10,0,100);case 30->s.volume=clamp(s.volume+10,0,100);
                        case 32->s.range=clamp(s.range-8,4,128);case 34->s.range=clamp(s.range+8,4,128);
                        case 40->{open(p,s,Page.CATALOG,0);return;}
                        default->{return;}
                    }else return;
                }else if(admin){
                    if(slot==45){open(p,s,Page.MAIN,0);return;}
                    if(slot==47&&m.page>0){open(p,s,m.mode,m.page-1);return;}
                    if(slot==51&&(m.page+1)*PAGE<(m.mode==Page.LIST?s.list.size():tracks.size())){open(p,s,m.mode,m.page+1);return;}
                    if(m.mode==Page.CATALOG){
                        if(slot==49)addAll(s);else if(slot==53)reloadTracks();else if(chosen!=null)add(s,chosen);else return;
                    }else{
                        if(slot==49){open(p,s,Page.CATALOG,0);return;}
                        int pos=s.list.indexOf(chosen);if(pos<0)return;String current=s.current();
                        if(click==ClickType.LEFT){s.index=pos;s.playing=true;s.reset();}
                        else if(click==ClickType.RIGHT){s.list.remove(pos);if(s.list.isEmpty()){s.playing=false;s.index=0;s.reset();}else if(Objects.equals(current,chosen)){s.index=Math.min(pos,s.list.size()-1);s.reset();}else s.index=s.list.indexOf(current);}
                        else{int target=pos+(click==ClickType.SHIFT_LEFT?-1:1);if(target>=0&&target<s.list.size()){Collections.swap(s.list,pos,target);s.index=s.list.indexOf(current);}}
                    }
                }else return;
                save();draw(p,s,m);p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,.3f,1.1f);
            }catch(RuntimeException ex){msg(p,"§c"+ex.getMessage());}
        });
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void breakBlock(BlockBreakEvent e){if(find(e.getBlock())!=null){e.setCancelled(true);msg(e.getPlayer(),"§7Najpierw usuń odtwarzacz przez /musicadmin remove <id>.");}}
    @EventHandler(ignoreCancelled=true) public void explode(EntityExplodeEvent e){e.blockList().removeIf(b->find(b)!=null);}
    @EventHandler(ignoreCancelled=true) public void explodeBlock(BlockExplodeEvent e){e.blockList().removeIf(b->find(b)!=null);}
    @EventHandler(ignoreCancelled=true) public void piston(BlockPistonExtendEvent e){if(e.getBlocks().stream().anyMatch(b->find(b)!=null))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void retract(BlockPistonRetractEvent e){if(e.getBlocks().stream().anyMatch(b->find(b)!=null))e.setCancelled(true);}
    public void disable(){ticker.cancel();safeSave();}
}
