package pl.gandus.snnc.shops;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import pl.gandus.snnc.economy.Economy;
import pl.gandus.snnc.music.MusicModule;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static pl.gandus.snnc.shops.DiscLedger.*;

public final class ShopModule implements Listener {
    private static final String USE="snnc.shop.use",ADMIN="snnc.shop.admin";
    private static final int MAX_DISCS=20000, PAGE=28;
    private static final int[] SLOTS={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
    private static final Material[] DISCS={Material.MUSIC_DISC_13,Material.MUSIC_DISC_CAT,Material.MUSIC_DISC_BLOCKS,Material.MUSIC_DISC_CHIRP,Material.MUSIC_DISC_FAR,Material.MUSIC_DISC_MALL,Material.MUSIC_DISC_MELLOHI,Material.MUSIC_DISC_STAL,Material.MUSIC_DISC_STRAD,Material.MUSIC_DISC_WARD,Material.MUSIC_DISC_WAIT,Material.MUSIC_DISC_PIGSTEP,Material.MUSIC_DISC_OTHERSIDE,Material.MUSIC_DISC_RELIC};
    enum Shop {
        MARKET("§5§lCzarny rynek",Villager.Profession.NITWIT),
        DISCS("§b§lSklep muzyczny",Villager.Profession.LIBRARIAN),
        PARTICLES("§d§lSklep particles",Villager.Profession.CLERIC),
        CARS("§b§lSalon samochodowy",Villager.Profession.ARMORER);
        final String title;final Villager.Profession profession;
        Shop(String title,Villager.Profession profession){this.title=title;this.profession=profession;}
    }
    private enum Effect {
        HEARTS("Serca",Material.POPPY,600,Particle.HEART),
        NOTES("Muzyczne nuty",Material.NOTE_BLOCK,700,Particle.NOTE),
        SPARKS("Iskry",Material.BLAZE_POWDER,850,Particle.ELECTRIC_SPARK),
        MAGIC("Magiczna aura",Material.ENCHANTED_BOOK,1000,Particle.ENCHANTMENT_TABLE),
        SNOW("Śnieżny pierścień",Material.SNOWBALL,1100,Particle.SNOWFLAKE),
        FLAME("Płomienie",Material.FIRE_CHARGE,1300,Particle.FLAME),
        SOUL("Duchowy ogień",Material.SOUL_LANTERN,1500,Particle.SOUL_FIRE_FLAME),
        PORTAL("Portal",Material.ENDER_PEARL,1700,Particle.PORTAL),
        CHERRY("Kwiaty wiśni",Material.CHERRY_LEAVES,1900,Particle.CHERRY_LEAVES),
        CLOUD("Chmura",Material.WHITE_WOOL,2000,Particle.CLOUD),
        TOTEM("Złota aura",Material.TOTEM_OF_UNDYING,2600,Particle.TOTEM),
        STARS("Gwiazdy",Material.NETHER_STAR,3200,Particle.END_ROD);
        final String title;final Material icon;final int price;final Particle particle;
        Effect(String t,Material i,int p,Particle particle){title=t;icon=i;price=p;this.particle=particle;}
    }
    private record Anchor(Shop type,UUID world,double x,double y,double z,float yaw){
        Location location(){World w=Bukkit.getWorld(world);return w==null?null:new Location(w,x,y,z,yaw,0);}
    }
    private static final class Menu implements InventoryHolder {
        final Shop shop;final UUID owner;final Inventory inventory;int page;boolean pending;
        final Map<Integer,String> items=new HashMap<>();
        Menu(Shop shop,Player p){this.shop=shop;owner=p.getUniqueId();inventory=Bukkit.createInventory(this,54,shop.title);}
        @Override public Inventory getInventory(){return inventory;}
    }
    private final JavaPlugin plugin;private final Economy economy;private final MusicModule music;
    private final File file;private final NamespacedKey discKey,npcKey;
    private final Map<UUID,Disc> discs=new HashMap<>();
    private final Map<UUID,Set<Effect>> owned=new HashMap<>();
    private final Map<UUID,Effect> active=new HashMap<>();
    private final Map<String,Anchor> anchors=new LinkedHashMap<>();
    private final Map<String,Villager> npcs=new HashMap<>();
    private final Map<UUID,Long> npcClicks=new HashMap<>(),discClicks=new HashMap<>();
    private final BukkitTask ticker;private int clock;
    public ShopModule(JavaPlugin plugin,Economy economy,MusicModule music){
        this.plugin=plugin;this.economy=economy;this.music=music;
        file=new File(plugin.getDataFolder(),"shops.yml");discKey=new NamespacedKey(plugin,"shop_disc");npcKey=new NamespacedKey(plugin,"shop_npc");
        load();Bukkit.getPluginManager().registerEvents(this,plugin);
        // Non-persistent NPCs are recreated from their saved anchors, never duplicated.
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(e.getPersistentDataContainer().has(npcKey))e.remove();
        ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::pulse,1,5);
    }
    private boolean enabled(){return plugin.getConfig().getBoolean("modules.shops",true);}
    private int discPrice(){return DiscLedger.price(plugin.getConfig().getInt("shops.disc-price",2000));}
    private static void tell(CommandSender p,String msg){p.sendMessage("§b§lSklep §8» §r"+msg);}
    private void load(){
        if(!file.exists())return;
        try{
            YamlConfiguration y=new YamlConfiguration();y.load(file);
            var ds=y.getConfigurationSection("discs");
            if(ds!=null)for(String id:ds.getKeys(false)){
                String k="discs."+id+".";int n=y.getInt(k+"uses");
                if(n<1||n>USES)throw new IOException("Nieprawidłowa trwałość płyty.");
                discs.put(UUID.fromString(id),new Disc(UUID.fromString(y.getString(k+"owner")),Objects.requireNonNull(y.getString(k+"track")),n));
            }
            if(discs.size()>MAX_DISCS)throw new IOException("Limit płyt.");
            var ps=y.getConfigurationSection("particles");
            if(ps!=null)for(String id:ps.getKeys(false)){
                UUID uuid=UUID.fromString(id);Set<Effect> set=EnumSet.noneOf(Effect.class);
                for(String e:y.getStringList("particles."+id+".owned"))set.add(Effect.valueOf(e));
                owned.put(uuid,set);String current=y.getString("particles."+id+".active");
                if(current!=null&&set.contains(Effect.valueOf(current)))active.put(uuid,Effect.valueOf(current));
            }
            var ns=y.getConfigurationSection("npcs");
            if(ns!=null)for(String id:ns.getKeys(false)){
                if(!id.matches("[a-z0-9_-]{1,24}")||anchors.size()>=64)throw new IOException("Błędny NPC.");
                String k="npcs."+id+".";
                anchors.put(id,new Anchor(Shop.valueOf(y.getString(k+"type")),UUID.fromString(y.getString(k+"world")),y.getDouble(k+"x"),y.getDouble(k+"y"),y.getDouble(k+"z"),(float)y.getDouble(k+"yaw")));
            }
        }catch(Exception ex){throw new IllegalStateException("shops.yml nie został odczytany; nie nadpisano pliku.",ex);}
    }
    private void save(){
        YamlConfiguration y=new YamlConfiguration();
        discs.forEach((id,d)->{String k="discs."+id+".";y.set(k+"owner",d.owner().toString());y.set(k+"track",d.track());y.set(k+"uses",d.uses());});
        owned.forEach((id,set)->{String k="particles."+id+".";y.set(k+"owned",set.stream().map(Enum::name).toList());Effect e=active.get(id);if(e!=null)y.set(k+"active",e.name());});
        anchors.forEach((id,a)->{String k="npcs."+id+".";y.set(k+"type",a.type.name());y.set(k+"world",a.world.toString());y.set(k+"x",a.x);y.set(k+"y",a.y);y.set(k+"z",a.z);y.set(k+"yaw",a.yaw);});
        Path tmp=file.toPath().resolveSibling("shops.yml.tmp");
        try{Files.createDirectories(file.toPath().getParent());y.save(tmp.toFile());try{Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}}
        catch(IOException ex){throw new IllegalStateException("Nie zapisano sklepu.",ex);}
    }
    private static Material discMaterial(String id){return DISCS[Math.floorMod(id.hashCode(),DISCS.length)];}
    private static ItemStack icon(Material m,String name,String... lore){
        ItemStack st=new ItemStack(m);ItemMeta meta=st.getItemMeta();meta.setDisplayName(name);meta.setLore(Arrays.asList(lore));meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);st.setItemMeta(meta);return st;
    }
    private ItemStack item(UUID id,Disc d){
        ItemStack st=icon(discMaterial(d.track()),"§b§l"+(music==null?d.track():music.trackTitle(d.track())),"§7Płyta NBS","§aPozostało odtworzeń: §f"+d.uses()+"/"+USES,"§7PPM w powietrze — odtwórz","§bShift + PPM • głośność","§7Dźwięk podąża za Tobą | 24 bloki","§7/stopdisc","§8Przypisana do właściciela");
        ItemMeta meta=st.getItemMeta();meta.getPersistentDataContainer().set(discKey,PersistentDataType.STRING,id.toString());st.setItemMeta(meta);return st;
    }
    private boolean tagged(ItemStack st){return st!=null&&st.hasItemMeta()&&st.getItemMeta().getPersistentDataContainer().has(discKey);}
    private UUID id(ItemStack st){
        if(!tagged(st))return null;try{return UUID.fromString(st.getItemMeta().getPersistentDataContainer().get(discKey,PersistentDataType.STRING));}catch(RuntimeException ex){return null;}
    }
    private ItemStack canonical(Player p,ItemStack st,Set<UUID> seen){
        UUID id=id(st);Disc d=discs.get(id);
        return accepts(d,p.getUniqueId())&&st.getType()==discMaterial(d.track())&&seen.add(id)?item(id,d):null;
    }
    private void sanitize(Player p){
        Set<UUID> seen=new HashSet<>();PlayerInventory inv=p.getInventory();int held=inv.getHeldItemSlot();
        for(int n=-1;n<inv.getSize();n++){
            int i=n<0?held:n;if(n==held)continue;ItemStack st=inv.getItem(i);if(tagged(st)){ItemStack fixed=canonical(p,st,seen);if(!Objects.equals(st,fixed))inv.setItem(i,fixed);}
        }
        ItemStack cursor=p.getItemOnCursor();if(tagged(cursor)){ItemStack fixed=canonical(p,cursor,seen);if(!Objects.equals(cursor,fixed))p.setItemOnCursor(fixed);}
    }
    private void clearCopies(Player p,UUID id){
        for(int i=0;i<p.getInventory().getSize();i++)if(id.equals(id(p.getInventory().getItem(i))))p.getInventory().setItem(i,null);
        if(id.equals(id(p.getItemOnCursor())))p.setItemOnCursor(null);
    }
    private void buyDisc(Player p,String track){
        if(music==null||!p.hasPermission("snnc.music.use")||!plugin.getConfig().getBoolean("modules.music",true)||!music.catalog().containsKey(track))throw new IllegalArgumentException("Utwór niedostępny.");
        if(discs.size()>=MAX_DISCS)throw new IllegalArgumentException("Limit wydanych płyt.");
        int slot=p.getInventory().firstEmpty();if(slot<0||slot>=36)throw new IllegalArgumentException("Zwolnij miejsce w ekwipunku.");
        int price=discPrice();economy.remove(p,price);
        UUID id=UUID.randomUUID();Disc d=new Disc(p.getUniqueId(),track,USES);discs.put(id,d);
        try{save();}catch(RuntimeException ex){discs.remove(id);economy.add(p,price);throw ex;}
        p.getInventory().setItem(slot,item(id,d));tell(p,"§aKupiono płytę za "+price+" PLN.");
    }
    private String effectKey(Effect e){return "shops.particles."+e.name().toLowerCase(Locale.ROOT)+".";}
    private int effectPrice(Effect e){return Math.max(0,Math.min(1000000,plugin.getConfig().getInt(effectKey(e)+"price",e.price)));}
    private boolean effectEnabled(Effect e){return plugin.getConfig().getBoolean(effectKey(e)+"enabled",true);}
    private int effectOrder(Effect e){return Math.max(1,Math.min(100,plugin.getConfig().getInt(effectKey(e)+"order",e.ordinal()+1)));}
    private List<Effect> orderedEffects(){return Arrays.stream(Effect.values()).sorted(Comparator.comparingInt(this::effectOrder).thenComparingInt(Effect::ordinal)).toList();}
    private int rank(Effect e){return orderedEffects().indexOf(e)+1;}
    private void reorder(Effect e,int pos){
        List<Effect> order=new ArrayList<>(orderedEffects());order.remove(e);order.add(pos-1,e);
        ((pl.gandus.snnc.core.CorePlugin)plugin).setParticleOrder(order.stream().map(x->x.name().toLowerCase(Locale.ROOT)).toList());
    }
    private boolean npcEnabled(String id){return plugin.getConfig().getBoolean("shops.npc-enabled."+id,true);}
    public List<pl.gandus.snnc.admin.Option> particleOptions(){
        var core=(pl.gandus.snnc.core.CorePlugin)plugin;List<pl.gandus.snnc.admin.Option> result=new ArrayList<>();
        for(Effect e:Effect.values()){
            String k=effectKey(e);result.add(core.booleanOption(k+"enabled",e.title+" — dostępność",true));
            result.add(core.numberOption(k+"price",e.title+" — cena PLN",e.price,0,1000000));
            result.add(new pl.gandus.snnc.admin.Option(k+"order",e.title+" — pozycja w sklepie",1,Effect.values().length,()->rank(e),v->reorder(e,v)));
        }
        return result;
    }
    public List<pl.gandus.snnc.admin.Option> npcOptions(){
        var core=(pl.gandus.snnc.core.CorePlugin)plugin;List<pl.gandus.snnc.admin.Option> result=new ArrayList<>();
        anchors.forEach((id,a)->result.add(core.booleanOption("shops.npc-enabled."+id,"NPC "+id+" ("+a.type.name()+")",true)));return result;
    }
    private void chooseEffect(Player p,Effect effect){
        if(!effectEnabled(effect))throw new IllegalArgumentException("Efekt jest wyłączony.");
        int price=effectPrice(effect);
        UUID id=p.getUniqueId();Set<Effect> set=owned.computeIfAbsent(id,k->EnumSet.noneOf(Effect.class));Effect before=active.get(id);
        boolean buy=!set.contains(effect);
        if(buy){if(price>0)economy.remove(p,price);set.add(effect);}
        if(!buy&&before==effect)active.remove(id);else active.put(id,effect);
        try{save();}catch(RuntimeException ex){if(buy){set.remove(effect);if(price>0)economy.add(p,price);}if(before==null)active.remove(id);else active.put(id,before);throw ex;}
        tell(p,buy?"§aKupiono i włączono "+effect.title+"!":active.containsKey(id)?"§aWłączono "+effect.title:"§7Wyłączono efekt.");
    }
    private void off(Player p){Effect old=active.remove(p.getUniqueId());try{save();}catch(RuntimeException ex){if(old!=null)active.put(p.getUniqueId(),old);throw ex;}}
    private void open(Player p,Shop shop){
        if(!enabled()||!p.hasPermission(USE))throw new IllegalArgumentException("Sklep niedostępny.");
        if(shop==Shop.MARKET){p.performCommand("ep");return;}
        if(shop==Shop.CARS){((pl.gandus.snnc.core.CorePlugin)plugin).openCarShop(p);return;}
        Menu m=new Menu(shop,p);draw(p,m);p.openInventory(m.inventory);
    }
    private void draw(Player p,Menu m){
        m.inventory.clear();m.items.clear();Inventory inv=m.inventory;
        Material accent=m.shop==Shop.DISCS?Material.CYAN_STAINED_GLASS_PANE:Material.PURPLE_STAINED_GLASS_PANE;
        for(int i=0;i<54;i++)if(i<9||i>=45||i%9==0||i%9==8)
            inv.setItem(i,icon(i==0||i==8||i==45||i==53?accent:Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,icon(m.shop==Shop.DISCS?Material.JUKEBOX:Material.NETHER_STAR,m.shop.title,
            m.shop==Shop.DISCS?"§7Katalog utworów NBS · 10 odtworzeń":"§7Kosmetyki · kup raz, używaj bez limitu"));
        inv.setItem(8,icon(Material.GOLD_INGOT,"§a§l"+economy.balance(p)+" PLN","§7Twoje saldo"));
        if(m.shop==Shop.DISCS){
            List<Map.Entry<String,String>> catalog=music==null?List.of():new ArrayList<>(music.catalog().entrySet());int max=Math.max(0,(catalog.size()-1)/PAGE);m.page=Math.max(0,Math.min(max,m.page));
            for(int i=0;i<PAGE&&m.page*PAGE+i<catalog.size();i++){
                var song=catalog.get(m.page*PAGE+i);int slot=SLOTS[i];m.items.put(slot,song.getKey());
                inv.setItem(slot,icon(discMaterial(song.getKey()),"§b§l"+song.getValue(),"§7Płyta muzyczna NBS","§a"+discPrice()+" PLN","§7Trwałość: §f10 odtworzeń","§eLPM — kup"));
            }
            if(m.page>0)inv.setItem(45,icon(Material.ARROW,"§bPoprzednia strona"));
            if(m.page<max)inv.setItem(53,icon(Material.ARROW,"§bNastępna strona"));
            inv.setItem(49,icon(Material.BOOK,"§fStrona "+(m.page+1)+"/"+(max+1),"§7Utworów: "+catalog.size(),"§7Użycie: PPM w powietrze"));
        }else{
            Set<Effect> set=owned.getOrDefault(p.getUniqueId(),Set.of());int i=0;
            for(Effect effect:orderedEffects().stream().filter(this::effectEnabled).toList()){
                int slot=SLOTS[i++];m.items.put(slot,effect.name());boolean purchased=set.contains(effect),on=active.get(p.getUniqueId())==effect;
                inv.setItem(slot,icon(effect.icon,(on?"§a§l":"§d§l")+effect.title,on?"§aAKTYWNY":purchased?"§aPOSIADASZ":"§a"+effectPrice(effect)+" PLN",on?"§eLPM — wyłącz":purchased?"§eLPM — włącz":"§eLPM — kup i włącz","§7Efekt wyłącznie kosmetyczny"));
            }
            inv.setItem(49,icon(Material.BARRIER,"§cWyłącz particles","§7Nie tracisz zakupionych efektów"));
        }
        inv.setItem(46,icon(Material.OAK_DOOR,"§7Zamknij"));
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof Menu m){
            e.setCancelled(true);if(e instanceof InventoryCreativeEvent||m.pending||!(e.getWhoClicked() instanceof Player p)||!m.owner.equals(p.getUniqueId())||e.getClick()!=ClickType.LEFT||e.getRawSlot()<0||e.getRawSlot()>=54)return;
            int slot=e.getRawSlot();String chosen=m.items.get(slot);m.pending=true;
            Bukkit.getScheduler().runTask(plugin,()->{try{
                if(!p.isOnline()||!enabled()||!p.hasPermission(USE)||p.getOpenInventory().getTopInventory().getHolder()!=m)return;
                if(slot==46){p.closeInventory();return;}
                if(m.shop==Shop.DISCS){if(slot==45)m.page--;else if(slot==53)m.page++;else if(chosen!=null)buyDisc(p,chosen);}
                else if(slot==49)off(p);else if(chosen!=null)chooseEffect(p,Effect.valueOf(chosen));
                draw(p,m);p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,.3f,1.3f);
            }catch(RuntimeException ex){tell(p,"§c"+ex.getMessage());draw(p,m);}finally{m.pending=false;}});return;
        }
        if(e instanceof InventoryCreativeEvent||!(e.getWhoClicked() instanceof Player p))return;
        ItemStack hot=e.getHotbarButton()>=0?p.getInventory().getItem(e.getHotbarButton()):e.getClick()==ClickType.SWAP_OFFHAND?p.getInventory().getItemInOffHand():null;
        if(!tagged(e.getCursor())&&!tagged(e.getCurrentItem())&&!tagged(hot))return;
        boolean personal=Set.of(InventoryType.CRAFTING,InventoryType.CREATIVE).contains(e.getView().getTopInventory().getType());
        if(!(e.getClickedInventory() instanceof PlayerInventory)||e.isShiftClick()&&!personal||Set.of(ClickType.MIDDLE,ClickType.DOUBLE_CLICK,ClickType.DROP,ClickType.CONTROL_DROP).contains(e.getClick()))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void creative(InventoryCreativeEvent e){
        if(!tagged(e.getCursor())||!(e.getWhoClicked() instanceof Player p))return;
        if(!Set.of(InventoryType.CRAFTING,InventoryType.CREATIVE).contains(e.getView().getTopInventory().getType())||
            !(e.getClickedInventory() instanceof PlayerInventory)||e.getSlot()<0||e.getSlot()>=p.getInventory().getSize()){e.setCancelled(true);return;}
        ItemStack fixed=canonical(p,e.getCursor(),new HashSet<>());if(fixed==null){e.setCancelled(true);return;}
        UUID token=id(fixed);
        for(int i=0;i<p.getInventory().getSize();i++)if(i!=e.getSlot()&&token.equals(id(p.getInventory().getItem(i))))p.getInventory().setItem(i,null);
        e.setCursor(fixed);
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu||tagged(e.getOldCursor())&&e.getRawSlots().stream().anyMatch(slot->slot<e.getView().getTopInventory().getSize()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void drop(PlayerDropItemEvent e){if(tagged(e.getItemDrop().getItemStack()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void spawnItem(ItemSpawnEvent e){if(tagged(e.getEntity().getItemStack()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void hopper(InventoryPickupItemEvent e){if(tagged(e.getItem().getItemStack()))e.setCancelled(true);}
    @EventHandler public void craft(PrepareItemCraftEvent e){for(ItemStack st:e.getInventory().getMatrix())if(tagged(st)){e.getInventory().setResult(null);return;}}
    @EventHandler public void death(PlayerDeathEvent e){
        if(e.getKeepInventory())return;
        Set<UUID> seen=new HashSet<>();Iterator<ItemStack> it=e.getDrops().iterator();while(it.hasNext()){
            ItemStack st=it.next();if(!tagged(st))continue;ItemStack fixed=canonical(e.getEntity(),st,seen);it.remove();if(fixed!=null)e.getItemsToKeep().add(fixed);
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void play(PlayerInteractEvent e){
        if(!tagged(e.getItem()))return;e.setUseItemInHand(Event.Result.DENY);e.setUseInteractedBlock(Event.Result.DENY);
        if(e.getHand()!=EquipmentSlot.HAND||e.getAction()!=Action.RIGHT_CLICK_AIR&&!(e.getPlayer().isSneaking()&&e.getAction()==Action.RIGHT_CLICK_BLOCK))return;
        Player p=e.getPlayer();long now=System.nanoTime();Long prev=discClicks.put(p.getUniqueId(),now);if(prev!=null&&now-prev<350_000_000L)return;
        try{
            if(!enabled()||!p.hasPermission(USE)||music==null)throw new IllegalArgumentException("Sklep lub muzyka wyłączone.");
            sanitize(p);ItemStack held=p.getInventory().getItemInMainHand();UUID id=id(held);Disc d=discs.get(id);
            if(d==null||!d.owner().equals(p.getUniqueId())||held.getAmount()!=1)throw new IllegalArgumentException("Nieważna płyta.");
            if(p.isSneaking()){
                int v=music.cycleVolume(p);
                tell(p,"§b♫ Głośność płyt §f"+v+"% §8│ §b"+"▰".repeat(v/10)+"§8"+"▰".repeat(10-v/10));return;
            }
            music.checkDisc(p,d.track());
            Disc next=consume(discs,id,p.getUniqueId());
            try{save();}catch(RuntimeException ex){discs.put(id,d);throw ex;}
            clearCopies(p,id);if(next.uses()>0)p.getInventory().setItemInMainHand(item(id,next));
            music.playDisc(p,d.track());tell(p,"§bGra: §f"+music.trackTitle(d.track())+" §8| §7Pozostało: "+next.uses()+"/"+USES);
        }catch(RuntimeException ex){tell(p,"§c"+ex.getMessage());}
    }
    public boolean nearCarDealer(Player p){
        if(!enabled()||!p.hasPermission(USE))return false;
        for(var e:npcs.entrySet()){
            Villager v=e.getValue();Anchor a=anchors.get(e.getKey());
            if(a!=null&&a.type==Shop.CARS&&npcEnabled(e.getKey())&&v.isValid()&&p.getWorld()==v.getWorld()&&p.getLocation().distanceSquared(v.getLocation())<=25)return true;
        }
        return false;
    }
    private void npcInteraction(PlayerInteractEntityEvent e){
        Player p=e.getPlayer();Entity ent=e.getRightClicked();
        if(tagged(e.getHand()==EquipmentSlot.HAND?p.getInventory().getItemInMainHand():p.getInventory().getItemInOffHand())&&(ent instanceof ItemFrame||ent instanceof ArmorStand))e.setCancelled(true);
        String id=ent.getPersistentDataContainer().get(npcKey,PersistentDataType.STRING);if(id==null)return;
        e.setCancelled(true);Anchor a=anchors.get(id);
        if(e.getHand()!=EquipmentSlot.HAND||a==null||!npcEnabled(id)||!ent.equals(npcs.get(id))||p.getLocation().distanceSquared(ent.getLocation())>25)return;
        long now=System.nanoTime();Long last=npcClicks.put(p.getUniqueId(),now);if(last!=null&&now-last<350_000_000L)return;
        try{open(p,a.type);}catch(RuntimeException ex){tell(p,"§c"+ex.getMessage());}
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void interact(PlayerInteractEntityEvent e){npcInteraction(e);}
    @EventHandler(priority=EventPriority.HIGHEST) public void interactAt(PlayerInteractAtEntityEvent e){npcInteraction(e);}
    @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();npcClicks.remove(id);discClicks.remove(id);if(music!=null)music.stopDisc(e.getPlayer());}
    private void removeNpc(String id){Villager v=npcs.remove(id);if(v!=null)v.remove();}
    private void refreshNpcs(){
        for(var entry:anchors.entrySet()){
            String id=entry.getKey();Anchor a=entry.getValue();Location l=a.location();
            if(!enabled()||!npcEnabled(id)||l==null||!l.getWorld().isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4)){removeNpc(id);continue;}
            Villager v=npcs.get(id);if(v!=null&&v.isValid())continue;removeNpc(id);
            Villager created=l.getWorld().spawn(l,Villager.class,n->{n.setPersistent(false);n.setRemoveWhenFarAway(false);n.setAI(false);n.setGravity(false);n.setInvulnerable(true);n.setSilent(true);n.setCollidable(false);n.setProfession(a.type.profession);n.setCustomName(a.type.title);n.setCustomNameVisible(true);n.getPersistentDataContainer().set(npcKey,PersistentDataType.STRING,id);});
            npcs.put(id,created);
        }
    }
    private void pulse(){
        clock+=5;if(clock%20==5){try{refreshNpcs();}catch(RuntimeException ex){plugin.getLogger().warning("NPC: "+ex.getMessage());}}
        for(Player p:Bukkit.getOnlinePlayers()){
            if(clock%20==5)sanitize(p);
            if(!enabled()||p.isDead()||p.getGameMode()==GameMode.SPECTATOR||!p.hasPermission(USE))continue;
            Effect effect=active.get(p.getUniqueId());if(effect==null||!effectEnabled(effect))continue;
            double angle=clock*.12;Location l=p.getLocation();
            for(int i=0;i<3;i++){double a=angle+i*Math.PI*2/3;l.getWorld().spawnParticle(effect.particle,l.clone().add(Math.cos(a)*.75,.65+.35*Math.sin(a),Math.sin(a)*.75),1,0,0,0,0);}
        }
    }
    public boolean command(CommandSender sender,String cmd,String[] a){
        try{
            if(!(sender instanceof Player p))throw new IllegalArgumentException("Komenda wymaga gracza.");
            if(cmd.equals("shopadmin")){
                if(!p.hasPermission(ADMIN))throw new IllegalArgumentException("Brak uprawnień.");
                if((a.length==2||a.length==3)&&a[0].equals("npc")){
                    Shop shop=Shop.valueOf(a[1].toUpperCase(Locale.ROOT));String id=a.length==3?a[2].toLowerCase(Locale.ROOT):a[1].toLowerCase(Locale.ROOT);
                    if(!id.matches("[a-z0-9_-]{1,24}")||!anchors.containsKey(id)&&anchors.size()>=64)throw new IllegalArgumentException("ID 1–24 znaki lub limit NPC.");
                    Location l=p.getLocation();Anchor old=anchors.put(id,new Anchor(shop,l.getWorld().getUID(),l.getX(),l.getY(),l.getZ(),l.getYaw()));
                    try{save();}catch(RuntimeException ex){if(old==null)anchors.remove(id);else anchors.put(id,old);throw ex;}
                    removeNpc(id);refreshNpcs();tell(p,"§aUstawiono NPC "+id+".");return true;
                }
                if(a.length==2&&a[0].equals("remove")){
                    Anchor old=anchors.remove(a[1]);if(old==null)throw new IllegalArgumentException("Nieznany NPC.");
                    try{save();}catch(RuntimeException ex){anchors.put(a[1],old);throw ex;}removeNpc(a[1]);tell(p,"§aUsunięto NPC.");return true;
                }
                if(a.length==1&&a[0].equals("list")){tell(p,"NPC: "+String.join(", ",anchors.keySet()));return true;}return false;
            }
            if(!p.hasPermission(USE))throw new IllegalArgumentException("Brak uprawnień.");
            if(cmd.equals("stopdisc")){tell(p,music!=null&&music.stopDisc(p)?"§aMuzyka zatrzymana.":"§7Żadna płyta nie gra.");return true;}
            if(cmd.equals("particles")&&a.length==1&&a[0].equals("off")){off(p);tell(p,"§7Wyłączono particles.");return true;}
            if(a.length!=0)return false;open(p,cmd.equals("discshop")?Shop.DISCS:Shop.PARTICLES);
        }catch(RuntimeException ex){tell(sender,"§c"+ex.getMessage());}
        return true;
    }
    public List<String> complete(CommandSender sender,String cmd,String[] a){
        if(a.length==0)return List.of();List<String> choices=List.of();
        if(cmd.equals("shopadmin")&&sender.hasPermission(ADMIN)){
            if(a.length==1)choices=List.of("npc","remove","list");if(a.length==2&&a[0].equals("npc"))choices=List.of("market","discs","particles","cars");if(a.length==2&&a[0].equals("remove"))choices=new ArrayList<>(anchors.keySet());
        }else if(cmd.equals("particles")&&a.length==1)choices=List.of("off");
        return choices.stream().filter(s->s.startsWith(a[a.length-1].toLowerCase(Locale.ROOT))).toList();
    }
    public void disable(){ticker.cancel();new ArrayList<>(npcs.keySet()).forEach(this::removeNpc);}
}
