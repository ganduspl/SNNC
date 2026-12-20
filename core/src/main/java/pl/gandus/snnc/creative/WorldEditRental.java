package pl.gandus.snnc.creative;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import pl.gandus.snnc.economy.Economy;
import pl.gandus.snnc.economy.MoneyMath;
import java.util.*;
import java.util.logging.Level;

public final class WorldEditRental implements Listener {
    private static final int[] MINUTES = {1,5,10,30,60};
    private static final int[] BUY_SLOTS = {19,20,22,24,25};
    private static final int GUI_SIZE=45;
    private static final String MANAGED = "snnc_we_managed", BYPASS = "we_rent_admin",
        PANEL = "snnc_we_kiosk", LABEL = "snnc_we_label";
    private final JavaPlugin plugin;
    private final Economy economy;
    private final Scoreboard board;
    private final Map<UUID,Long> interactions = new HashMap<>();
    private Settings settings;
    private final Map<UUID,PermissionAttachment> attachments=new HashMap<>();
    private BukkitTask task;
    private boolean unhealthy;
    private record Settings(boolean enabled, Map<Integer,Integer> prices) {}
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        final boolean confirm;
        boolean pending;
        Menu(boolean confirm) { this.confirm=confirm; }
        @Override public Inventory getInventory() { return inventory; }
    }

    public WorldEditRental(JavaPlugin plugin, Economy economy) {
        this.plugin=plugin; this.economy=economy;
        this.board=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard();
        settings=load();
        verifyObjectives();
        refreshPanels();
        Bukkit.getPluginManager().registerEvents(this,plugin);
        task=Bukkit.getScheduler().runTaskTimer(plugin,this::pulse,20L,20L);
    }
    public void settingsChanged(){Settings next=load();verifyObjectives();if(!next.enabled)suspendManaged();settings=next;unhealthy=false;refreshPanels();for(Player p:Bukkit.getOnlinePlayers())safe(p,()->applyAccess(p));}
    public boolean running() { return settings.enabled && !unhealthy && Bukkit.getPluginManager().isPluginEnabled("WorldEdit"); }
    private Settings load() {
        var c=plugin.getConfig();
        Map<Integer,Integer> prices=new LinkedHashMap<>();
        int[] defaults={5,20,35,90,150};
        for(int i=0;i<MINUTES.length;i++) {
            int m=MINUTES[i], price=c.getInt("worldedit-rental.prices."+m,defaults[i]);
            if(price<=0) throw new IllegalArgumentException("Cena musi być dodatnia: "+m+" min.");
            prices.put(m,price);
        }
        return new Settings(c.getBoolean("worldedit-rental.enabled",true),Map.copyOf(prices));
    }
    private Objective objective(String name) {
        Objective obj=board.getObjective(name);
        if(obj==null) obj=board.registerNewObjective(name,"dummy",name);
        if(!"dummy".equals(obj.getCriteria())||!obj.isModifiable())
            throw new IllegalStateException("Objective "+name+" nie jest modyfikowalnym dummy.");
        return obj;
    }
    private void verifyObjectives() { for(String s:List.of("we_time","we_on","we_spent","we_sec")) objective(s); }
    private Score score(Player p,String name) { return objective(name).getScore(p.getName()); }
    private int get(Player p,String name) { return score(p,name).getScore(); }
    private void set(Player p,String name,int value) {
        Score s=score(p,name);
        if(!s.isScoreSet()||s.getScore()!=value) s.setScore(value);
    }
    private int existing(Player p,String name) {
        Objective o=board.getObjective(name);
        return o==null?0:o.getScore(p.getName()).getScore();
    }
    private int time(Player p) { return Math.max(0,get(p,"we_time")); }
    private boolean active(Player p) { return time(p)>0 && get(p,"we_on")==1; }
    private boolean exempt(Player p) { return p.isOp()||p.getScoreboardTags().contains(BYPASS)||p.hasPermission("snnc.werent.bypass"); }
    private boolean job(Player p) { return (p.getScoreboardTags().contains("snnc_job_active")||p.getScoreboardTags().contains("snnc_rp_active"))||existing(p,"dino_praca")>0||existing(p,"dino_tryb")>0; }
    private void tell(CommandSender p,String msg) { p.sendMessage("§b§lWorldEdit §8» §r"+msg); }
    private void playerCheck(Player p) {
        if(!running()) throw new IllegalArgumentException("Wypożyczalnia wyłączona lub brak aktywnego WorldEdit.");
        if(exempt(p)) throw new IllegalArgumentException("Masz niezależne uprawnienia administracyjne (OP lub bypass).");
        if(job(p)) throw new IllegalArgumentException("Najpierw zakończ pracę.");
    }
    private void pricePurchase(Player p,int minutes) {
        playerCheck(p);
        Integer price=settings.prices.get(minutes);
        if(price==null) throw new IllegalArgumentException("Dostępny czas: 1, 5, 10, 30 lub 60 minut.");
        int old=time(p), oldOn=get(p,"we_on"), oldSpent=get(p,"we_spent"), oldBalance=economy.balance(p);
        int next=RentalMath.extend(old,minutes);
        int spent=(int)Math.min(Integer.MAX_VALUE,Math.max(0L,oldSpent)+price);
        // All changes occur on the same server thread; pre-validate both time and wallet.
        MoneyMath.withdraw(oldBalance,price);
        verifyObjectives();
        economy.remove(p,price);
        try {
            set(p,"we_time",next);set(p,"we_on",1);set(p,"we_spent",spent);applyAccess(p);
        } catch(RuntimeException e) {
            economy.set(p,oldBalance);set(p,"we_time",old);set(p,"we_on",oldOn);set(p,"we_spent",oldSpent);applyAccess(p);
            throw e;
        }

        plugin.getLogger().info("WorldEdit purchase "+p.getName()+" "+minutes+" min for "+price+" PLN");
        tell(p,"§aZakupiono §f"+minutes+" min §8| §c-"+price+" PLN §8| §7Czas: §b"+RentalMath.format(next)+" §8| §7Saldo: §a"+economy.balance(p)+" PLN");
        p.playSound(p.getLocation(),Sound.ENTITY_PLAYER_LEVELUP,0.5f,1.5f);
    }
    private void grant(Player p){
        if(attachments.containsKey(p.getUniqueId()))return;
        PermissionAttachment a=p.addAttachment(plugin);
        try{
            for(String node:WorldEditAccess.NODES)a.setPermission(node,true);
            p.recalculatePermissions();
            if(!p.hasPermission("worldedit.region.set"))throw new IllegalStateException("Zewnętrzne uprawnienia blokują wynajem.");
            attachments.put(p.getUniqueId(),a);p.addScoreboardTag(MANAGED);p.updateCommands();
        }catch(RuntimeException ex){attachments.remove(p.getUniqueId());p.removeScoreboardTag(MANAGED);try{p.removeAttachment(a);}catch(RuntimeException ignored){}throw ex;}
    }
    private void revoke(Player p){
        PermissionAttachment a=attachments.remove(p.getUniqueId());
        if(a!=null){try{p.removeAttachment(a);}catch(IllegalArgumentException ignored){}p.recalculatePermissions();p.updateCommands();}
        p.removeScoreboardTag(MANAGED);
    }
    private void applyAccess(Player p){
        if(running()&&!exempt(p)&&!job(p)&&active(p))grant(p);else revoke(p);
    }
    private void status(Player p) {
        tell(p,"§7Czas: §b"+RentalMath.format(time(p))+" §8| §7Saldo: §a"+economy.balance(p)+" PLN §8| "+
             (exempt(p)?"§eADMIN":!running()?"§cNIEDOSTĘPNY":job(p)?"§ePRACA — pauza":attachments.containsKey(p.getUniqueId())?"§aAKTYWNY":"§7PAUZA / NIEAKTYWNY"));
    }
    private void pause(Player p) {
        playerCheck(p);set(p,"we_on",0);applyAccess(p);
        tell(p,"§ePauza. §7Zachowano §b"+RentalMath.format(time(p)));
    }
    private void resume(Player p) {
        playerCheck(p);if(time(p)<=0)throw new IllegalArgumentException("Nie masz kupionego czasu.");
        int oldOn=get(p,"we_on");set(p,"we_on",1);try{applyAccess(p);}catch(RuntimeException ex){set(p,"we_on",oldOn);revoke(p);throw ex;}tell(p,"§aWznowiono. §b"+RentalMath.format(time(p)));
    }
    private void end(Player p) {
        playerCheck(p);set(p,"we_time",0);set(p,"we_on",0);applyAccess(p);tell(p,"§cZakończono. Pozostały czas anulowano bez zwrotu.");
    }
    private void safe(Player p,Runnable action) {
        try{action.run();}
        catch(IllegalArgumentException e){tell(p,"§c"+e.getMessage());p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,0.5f,0.7f);}
        catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"WorldEdit operation failed",e);tell(p,"§cOperacja nie powiodła się. Sprawdź log.");}
    }
    private void pulse() {
        if(!running()){if(!attachments.isEmpty())suspendManaged();return;}
        try{
            for(Player p:Bukkit.getOnlinePlayers()){
                int old=time(p);
                if(get(p,"we_time")<0)set(p,"we_time",0);
                if(old==0&&get(p,"we_on")!=0)set(p,"we_on",0);
                if(!exempt(p)&&!job(p)){
                    // Charge only while the temporary permission attachment is actually installed.
                    int next=RentalMath.tick(old,true,active(p),false,false,attachments.containsKey(p.getUniqueId()));
                    if(next!=old)set(p,"we_time",next);
                    if(old>0&&next==0){
                        set(p,"we_on",0);
                        tell(p,"§cCZAS UPŁYNĄŁ! §7Dostęp odebrany.");
                        p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,0.6f,0.7f);
                    }else{
                        int warning=RentalMath.warning(old,next);
                        if(warning>0)tell(p,"§ePozostało "+(warning>=60?warning/60+" min":warning+" s")+"!");
                    }
                }
                applyAccess(p);
                set(p,"we_sec",RentalMath.seconds(time(p)));
                if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu && !menu.confirm) updateMenu(p,menu);
                if(!exempt(p)&&!job(p)&&nearPanel(p))p.sendActionBar(
                    Component.text(active(p)&&attachments.containsKey(p.getUniqueId())?"WORLDEDIT":"BRAK DOSTĘPU",NamedTextColor.AQUA)
                    .append(Component.text("  |  Czas: ",NamedTextColor.GRAY))
                    .append(Component.text(RentalMath.format(time(p)),NamedTextColor.WHITE))
                    .append(Component.text("  |  Saldo: ",NamedTextColor.GRAY))
                    .append(Component.text(economy.balance(p)+" PLN",NamedTextColor.GREEN)));
            }
        }catch(RuntimeException e){unhealthy=true;suspendManaged();plugin.getLogger().log(Level.SEVERE,"WorldEdit zatrzymane. Sprawdź objectives i wykonaj /werentadmin reload.",e);}
    }
    private boolean nearPanel(Player p) {
        return p.getNearbyEntities(5,5,5).stream().anyMatch(e->e instanceof Interaction && (e.getScoreboardTags().contains(PANEL)||WorldEditWallPanel.own(e)));
    }
    @EventHandler public void join(PlayerJoinEvent e) {
        safe(e.getPlayer(),()->applyAccess(e.getPlayer()));
    }
    @EventHandler public void quit(PlayerQuitEvent e) { interactions.remove(e.getPlayer().getUniqueId());revoke(e.getPlayer()); }
    @EventHandler public void pluginDisabled(PluginDisableEvent e){if(e.getPlugin().getName().equals("WorldEdit"))suspendManaged();}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void gameMode(PlayerGameModeChangeEvent e){
        if(job(e.getPlayer()))revoke(e.getPlayer());
    }
    @EventHandler(priority=EventPriority.LOWEST) public void beforeCommand(PlayerCommandPreprocessEvent e){
        // Revoke stale temporary access before WorldEdit evaluates any command.
        if(attachments.containsKey(e.getPlayer().getUniqueId()))applyAccess(e.getPlayer());
    }

    private ItemStack item(Material mat,String name,String... lore) {
        ItemStack stack=new ItemStack(mat);
        ItemMeta meta=stack.getItemMeta();
        meta.setDisplayName(name);meta.setLore(List.of(lore));stack.setItemMeta(meta);return stack;
    }
    private void updateMenu(Player p,Menu menu) {
        if(menu.confirm)return;
        int balance=economy.balance(p),ticks=time(p);
        menu.inventory.setItem(4,item(Material.DIAMOND,"§b§lTWOJE KONTO","§7Saldo: §a"+balance+" PLN","§7Zapisany czas: §b"+RentalMath.format(ticks)));
        String state=exempt(p)?"§eADMIN":!running()?"§cNIEDOSTĘPNY":job(p)?"§ePRACA":attachments.containsKey(p.getUniqueId())?"§aAKTYWNY":"§7NIEAKTYWNY / PAUZA";
        menu.inventory.setItem(13,item(Material.CLOCK,"§b§l"+RentalMath.format(ticks),state,"§7Czas odliczany tylko podczas aktywnego wynajmu.","§7Wylogowanie nie zabiera czasu."));
        Material[] materials={Material.COPPER_INGOT,Material.IRON_INGOT,Material.GOLD_INGOT,Material.EMERALD,Material.DIAMOND};
        for(int i=0;i<MINUTES.length;i++){
            int m=MINUTES[i],price=settings.prices.get(m);
            menu.inventory.setItem(BUY_SLOTS[i],item(materials[i],"§b§l"+m+" MIN  §8| §a"+price+" PLN",
                "§7Przedłuż o "+m+" min.", "",balance>=price?"§aKliknij, aby kupić":"§cBrakuje "+((long)price-balance)+" PLN"));
        }
    }
    private void open(Player p,boolean confirm) {
        if(!running())throw new IllegalArgumentException("Wypożyczalnia wyłączona lub brak aktywnego WorldEdit.");
        Menu menu=new Menu(confirm);
        menu.inventory=Bukkit.createInventory(menu,confirm?27:GUI_SIZE,confirm?"§4§lZAKOŃCZYĆ WYNAJEM?":"§b§lWorldEdit");
        ItemStack border=item(Material.BLACK_STAINED_GLASS_PANE," ");
        for(int i=0;i<menu.inventory.getSize();i++)menu.inventory.setItem(i,border);
        if(confirm){
            menu.inventory.setItem(11,item(Material.LIME_DYE,"§aPotwierdź","§7Czas przepadnie bez zwrotu."));
            menu.inventory.setItem(13,item(Material.CLOCK,"§cPozostały czas","§f"+RentalMath.format(time(p))));
            menu.inventory.setItem(15,item(Material.RED_DYE,"§cWróć do menu"));
        }else{
            ItemStack accent=item(Material.LIGHT_BLUE_STAINED_GLASS_PANE," ");
            for(int i:new int[]{0,1,7,8,9,17,18,26,27,35,36,37,43,44})menu.inventory.setItem(i,accent);
            menu.inventory.setItem(28,item(Material.LIGHT_BLUE_DYE,"§b§lPAUZA","§7Odbierz tymczasowy dostęp.","§7Zachowaj kupiony czas."));
            menu.inventory.setItem(31,item(Material.LIME_DYE,"§a§lWZNÓW","§7Przywróć tymczasowy dostęp.","§7Kontynuuj odliczanie."));
            menu.inventory.setItem(34,item(Material.BARRIER,"§c§lZAKOŃCZ","§7Anuluj pozostały czas.","§7Wymagane potwierdzenie."));
            menu.inventory.setItem(40,item(Material.OAK_DOOR,"§fZamknij menu","§7Nie zmienia wynajmu."));
            updateMenu(p,menu);
        }
        p.openInventory(menu.inventory);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e) {
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu menu))return;
        e.setCancelled(true);
        if(e instanceof InventoryCreativeEvent||!(e.getWhoClicked() instanceof Player p)||e.getClick()!=ClickType.LEFT||menu.pending)return;
        int slot=e.getRawSlot();if(slot<0||slot>=menu.inventory.getSize())return;
        int chosen=0;for(int i=0;i<BUY_SLOTS.length;i++)if(BUY_SLOTS[i]==slot)chosen=MINUTES[i];
        final int mins=chosen;
        menu.pending=true;
        // Handle inventory changes on the next tick, never within InventoryClickEvent.
        Bukkit.getScheduler().runTask(plugin,()->{
            try{
                if(!p.isOnline()||p.getOpenInventory().getTopInventory().getHolder()!=menu)return;
                safe(p,()->{
                    if(menu.confirm){if(slot==11){end(p);open(p,false);}else if(slot==15)open(p,false);return;}
                    if(mins!=0)pricePurchase(p,mins);
                    else if(slot==28)pause(p);
                    else if(slot==31)resume(p);
                    else if(slot==34){playerCheck(p);open(p,true);}
                    else if(slot==40)p.closeInventory();
                    else if(slot==4||slot==13)status(p);
                });
                if(p.getOpenInventory().getTopInventory().getHolder()==menu&&!menu.confirm)
                    updateMenu(p,menu);
            }finally{menu.pending=false;}
        });
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void creativeClick(InventoryCreativeEvent e) {
        if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void drag(InventoryDragEvent e) {
        if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);
    }
    private void panelClick(PlayerInteractEntityEvent e) {
        if(!(e.getRightClicked() instanceof Interaction))return;
        var tags=e.getRightClicked().getScoreboardTags();
        boolean own=tags.contains(PANEL);
        int option=WorldEditWallPanel.own(e.getRightClicked())?WorldEditWallPanel.option(e.getRightClicked(),WorldEditWallPanel.BUTTON):0;
        if(WorldEditWallPanel.own(e.getRightClicked())&&pl.gandus.snnc.ui.Terminal.compact(e.getRightClicked())){
            option=pl.gandus.snnc.ui.Terminal.key(e.getPlayer(),e.getRightClicked());
            if(option==0){e.setCancelled(true);return;}
        }
        boolean wall=option>0;
        
        if(!own&&option==0)return;
        e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;
        Player p=e.getPlayer();
        if(!p.hasPermission("snnc.werent.use"))return;
        if(p.getLocation().distanceSquared(e.getRightClicked().getLocation())>36)return;
        long now=System.nanoTime();Long prev=interactions.put(p.getUniqueId(),now);
        if(prev!=null&&now-prev<350_000_000L)return;
        if(pl.gandus.snnc.ui.Terminal.compact(e.getRightClicked()))pl.gandus.snnc.ui.Terminal.glow(p,e.getRightClicked(),option,true);
        final int selected=option;
        safe(p,()->{
            if(own){open(p,false);return;}
            if(selected<=5)pricePurchase(p,MINUTES[selected-1]);
            else switch(selected){case 6->{if(wall)open(p,false);else status(p);}case 7->pause(p);case 8->resume(p);case 9->{playerCheck(p);open(p,true);}default->{}}
        });
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){panelClick(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interactAt(PlayerInteractAtEntityEvent e){panelClick(e);}
    private void refreshPanel(Entity e){
        if(!e.isValid())return;
        try{
            WorldEditWallPanel.refresh(e,settings.prices);
            if(e instanceof TextDisplay text&&e.getScoreboardTags().contains(LABEL))
                text.text(Component.text("WorldEdit",NamedTextColor.AQUA).append(Component.text("\nKliknij, aby otworzyć",NamedTextColor.WHITE)));
        }catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Nie odświeżono elementu WorldEdit "+e.getUniqueId(),ex);}
    }
    private void refreshPanels(){
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(WorldEditWallPanel.own(e)||e.getScoreboardTags().contains(LABEL))refreshPanel(e);
        for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu&&!menu.confirm)updateMenu(p,menu);
    }
    @EventHandler public void entitiesLoaded(EntitiesLoadEvent event){
        List<Entity> targets=event.getEntities().stream().filter(e->WorldEditWallPanel.own(e)||e.getScoreboardTags().contains(LABEL)).toList();
        if(!targets.isEmpty())Bukkit.getScheduler().runTask(plugin,()->targets.forEach(this::refreshPanel));
    }
    private Player online(String name){Player p=Bukkit.getPlayerExact(name);if(p==null)throw new IllegalArgumentException("Gracz musi być online.");return p;}
    private Player asPlayer(CommandSender s){if(s instanceof Player p)return p;throw new IllegalArgumentException("Ta komenda wymaga gracza.");}
    private void kiosk(Player p){
        Location loc=p.getLocation().clone();loc.setPitch(0);loc.setYaw(0);
        if(p.getNearbyEntities(3,3,3).stream().anyMatch(e->e.getScoreboardTags().contains(PANEL)||e.getScoreboardTags().contains("snnc_rental_kiosk")))
            throw new IllegalArgumentException("Panel jest już w pobliżu.");
        p.getWorld().spawn(loc,Interaction.class,e->{e.addScoreboardTag(PANEL);e.setInteractionWidth(1f);e.setInteractionHeight(1.5f);e.setResponsive(true);});
        p.getWorld().spawn(loc.clone().add(0,1.7,0),TextDisplay.class,e->{
            e.addScoreboardTag(LABEL);e.setBillboard(Display.Billboard.CENTER);e.setSeeThrough(false);e.setShadowed(true);
            e.text(Component.text("WorldEdit",NamedTextColor.AQUA).append(Component.text("\nKliknij, aby otworzyć",NamedTextColor.WHITE)));
        });
        tell(p,"§aUtworzono panel w tym miejscu.");
    }
    public boolean command(CommandSender sender,String name,String[] args){
        try {
            if(name.equals("werent")){
                Player p=asPlayer(sender);
                if(args.length==0){open(p,false);return true;}
                switch(args[0].toLowerCase(Locale.ROOT)){
                    case "buy"->{if(args.length!=2)return false;pricePurchase(p,MoneyMath.parse(args[1],false));}
                    case "status"->{if(args.length!=1)return false;status(p);}
                    case "pause"->{if(args.length!=1)return false;pause(p);}
                    case "resume"->{if(args.length!=1)return false;resume(p);}
                    case "end"->{if(args.length!=1)return false;playerCheck(p);open(p,true);}
                    default->{return false;}
                }
            }else{
                if(!sender.hasPermission("snnc.werent.admin"))throw new IllegalArgumentException("Brak uprawnień.");
                if(args.length==0)return false;
                switch(args[0].toLowerCase(Locale.ROOT)){
                    case "reload"->{if(args.length!=1)return false;plugin.reloadConfig();Settings next=load();verifyObjectives();suspendManaged();settings=next;unhealthy=false;refreshPanels();tell(sender,"§aWczytano konfigurację WorldEdit.");}
                    case "bypass"->{if(args.length!=3||!Set.of("on","off").contains(args[2]))return false;Player p=online(args[1]);if(args[2].equals("on"))p.addScoreboardTag(BYPASS);else p.removeScoreboardTag(BYPASS);applyAccess(p);tell(sender,"§aBypass "+p.getName()+": "+args[2]);}
                    case "add"->{if(args.length!=3)return false;Player p=online(args[1]);int next=RentalMath.extend(time(p),MoneyMath.parse(args[2],false));set(p,"we_time",next);tell(sender,"§aCzas "+p.getName()+": "+RentalMath.format(next)+" (tryb bez zmian)");}
                    case "panel"->{if(args.length!=1)return false;Player p=asPlayer(sender);WorldEditWallPanel.create(p,settings.prices);tell(sender,"§aUtworzono fizyczny panel 1×1. PPM na wybranym polu.");}
                    case "kiosk"->{if(args.length!=1)return false;kiosk(asPlayer(sender));}
                    case "removepanel"->{if(args.length!=1)return false;Player p=asPlayer(sender);int count=WorldEditWallPanel.removeNearest(p);if(count==0)for(Entity e:p.getNearbyEntities(3,4,3))if(e.getScoreboardTags().contains(PANEL)||e.getScoreboardTags().contains(LABEL)){e.remove();count++;}tell(sender,"§aUsunięto elementy panelu: "+count);}
                    default->{return false;}
                }
            }
        }catch(IllegalArgumentException e){tell(sender,"§c"+e.getMessage());}
         catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"WorldEdit command failed",e);tell(sender,"§cOperacja nieudana. Sprawdź log.");}
        return true;
    }
    public List<String> complete(CommandSender sender,String name,String[] args){
        if(args.length==0)return List.of();
        List<String> opts=List.of();
        if(name.equals("werent")){
            if(args.length==1)opts=List.of("buy","status","pause","resume","end");
            else if(args.length==2&&args[0].equals("buy"))opts=List.of("1","5","10","30","60");
        }else if(sender.hasPermission("snnc.werent.admin")){
            if(args.length==1)opts=List.of("reload","bypass","add","panel","kiosk","removepanel");
            else if(args.length==2&&Set.of("bypass","add").contains(args[0]))opts=Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList();
            else if(args.length==3&&args[0].equals("bypass"))opts=List.of("on","off");
        }
        String prefix=args[args.length-1].toLowerCase(Locale.ROOT);
        return opts.stream().filter(x->x.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
    private void suspendManaged(){
        for(Player p:Bukkit.getOnlinePlayers()){
            try{revoke(p);}catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"Nie odebrano dostępu WorldEdit dla "+p.getName(),e);}
        }
    }
    public void disable(){
        if(task!=null)task.cancel();
        suspendManaged();
        for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)p.closeInventory();
    }
}
