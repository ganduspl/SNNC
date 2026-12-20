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
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import pl.gandus.snnc.economy.Economy;
import pl.gandus.snnc.economy.MoneyMath;
import java.util.*;
import java.util.logging.Level;

public final class CreativeRental implements Listener {
    private static final int[] MINUTES = {1,5,10,30,60};
    private static final int[] BUY_SLOTS = {19,20,22,24,25};
    private static final int GUI_SIZE=45;
    private static final String MANAGED = "snnc_creative_managed", BYPASS = "cr_admin",
        PANEL = "snnc_rental_kiosk", LABEL = "snnc_rental_label";
    private final JavaPlugin plugin;
    private final Economy economy;
    private final Scoreboard board;
    private final Map<UUID,Long> interactions = new HashMap<>();
    private Settings settings;
    private BukkitTask task;
    private boolean unhealthy;
    private record Settings(boolean enabled, boolean enforce, Map<Integer,Integer> prices,
        String world, double x,double y,double z,double radius, boolean legacy) {}
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        final boolean confirm;
        boolean pending;
        Menu(boolean confirm) { this.confirm=confirm; }
        @Override public Inventory getInventory() { return inventory; }
    }

    public CreativeRental(JavaPlugin plugin, Economy economy) {
        this.plugin=plugin; this.economy=economy;
        this.board=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard();
        settings=load();
        verifyObjectives();
        refreshPanels();
        Bukkit.getPluginManager().registerEvents(this,plugin);
        task=Bukkit.getScheduler().runTaskTimer(plugin,this::pulse,20L,20L);
    }
    public void settingsChanged(){Settings next=load();verifyObjectives();if(!next.enabled)suspendManaged();settings=next;unhealthy=false;refreshPanels();}
    public boolean running() { return settings.enabled && !unhealthy; }
    private Settings load() {
        var c=plugin.getConfig();
        Map<Integer,Integer> prices=new LinkedHashMap<>();
        int[] defaults={5,20,35,90,150};
        for(int i=0;i<MINUTES.length;i++) {
            int m=MINUTES[i], price=c.getInt("creative.prices."+m,defaults[i]);
            if(price<=0) throw new IllegalArgumentException("Cena musi być dodatnia: "+m+" min.");
            prices.put(m,price);
        }
        double x=c.getDouble("creative.legacy-panel.x",81.5), y=c.getDouble("creative.legacy-panel.y",-58.5),
            z=c.getDouble("creative.legacy-panel.z",306.15), r=c.getDouble("creative.legacy-panel.radius",5);
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||!Double.isFinite(r)||r<0||r>32)
            throw new IllegalArgumentException("Nieprawidłowe współrzędne/promień panelu.");
        return new Settings(c.getBoolean("creative.enabled",true),c.getBoolean("creative.enforce-survival",true),
            Map.copyOf(prices),c.getString("creative.legacy-panel.world","world"),x,y,z,r,c.getBoolean("creative.legacy-interactions",true));
    }
    private Objective objective(String name) {
        Objective obj=board.getObjective(name);
        if(obj==null) obj=board.registerNewObjective(name,"dummy",name);
        if(!"dummy".equals(obj.getCriteria())||!obj.isModifiable())
            throw new IllegalStateException("Objective "+name+" nie jest modyfikowalnym dummy.");
        return obj;
    }
    private void verifyObjectives() { for(String s:List.of("cr_time","cr_on","cr_spent","cr_sec")) objective(s); }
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
    private int time(Player p) { return Math.max(0,get(p,"cr_time")); }
    private boolean active(Player p) { return time(p)>0 && get(p,"cr_on")==1; }
    private boolean exempt(Player p) { return p.getScoreboardTags().contains(BYPASS)||p.hasPermission("snnc.creative.bypass"); }
    private boolean job(Player p) { return (p.getScoreboardTags().contains("snnc_job_active")||p.getScoreboardTags().contains("snnc_rp_active"))||existing(p,"dino_praca")>0||existing(p,"dino_tryb")>0; }
    private void tell(CommandSender p,String msg) { p.sendMessage("§b§lCreative §8» §r"+msg); }
    private void playerCheck(Player p) {
        if(!running()) throw new IllegalArgumentException("Wypożyczalnia jest wyłączona.");
        if(exempt(p)) throw new IllegalArgumentException("Masz wyjątek administracyjny. Wyłącz go, aby korzystać z wypożyczalni.");
        if(job(p)) throw new IllegalArgumentException("Najpierw zakończ pracę.");
    }
    private void pricePurchase(Player p,int minutes) {
        playerCheck(p);
        Integer price=settings.prices.get(minutes);
        if(price==null) throw new IllegalArgumentException("Dostępny czas: 1, 5, 10, 30 lub 60 minut.");
        int old=time(p), oldOn=get(p,"cr_on"), oldSpent=get(p,"cr_spent"), oldBalance=economy.balance(p);
        int next=RentalMath.extend(old,minutes);
        int spent=(int)Math.min(Integer.MAX_VALUE,Math.max(0L,oldSpent)+price);
        // All changes occur on the same server thread; pre-validate both time and wallet.
        MoneyMath.withdraw(oldBalance,price);
        verifyObjectives();
        economy.remove(p,price);
        try {
            set(p,"cr_time",next);set(p,"cr_on",1);set(p,"cr_spent",spent);
        } catch(RuntimeException e) {
            economy.set(p,oldBalance);set(p,"cr_time",old);set(p,"cr_on",oldOn);set(p,"cr_spent",oldSpent);
            throw e;
        }
        p.addScoreboardTag(MANAGED);
        applyMode(p);
        plugin.getLogger().info("Creative purchase "+p.getName()+" "+minutes+" min for "+price+" PLN");
        tell(p,"§aZakupiono §f"+minutes+" min §8| §c-"+price+" PLN §8| §7Czas: §b"+RentalMath.format(next)+" §8| §7Saldo: §a"+economy.balance(p)+" PLN");
        p.playSound(p.getLocation(),Sound.ENTITY_PLAYER_LEVELUP,0.5f,1.5f);
    }
    private void survival(Player p) {
        if(p.getGameMode()!=GameMode.CREATIVE) return;
        boolean air=p.isFlying()||!p.isOnGround();
        if(air&&!p.hasPotionEffect(PotionEffectType.SLOW_FALLING))
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING,200,0,false,false,true));
        p.setGameMode(GameMode.SURVIVAL);
        p.setFallDistance(0);
    }
    private void applyMode(Player p) {
        if(exempt(p)||job(p)) return;
        if(active(p)) {
            p.addScoreboardTag(MANAGED);
            if(p.getGameMode()!=GameMode.CREATIVE) p.setGameMode(GameMode.CREATIVE);
        } else if(settings.enforce||p.getScoreboardTags().contains(MANAGED)) {
            if(p.getGameMode()!=GameMode.SPECTATOR && p.getGameMode()!=GameMode.ADVENTURE) survival(p);
            if(time(p)==0&&p.getGameMode()!=GameMode.CREATIVE) p.removeScoreboardTag(MANAGED);
        }
    }
    private void status(Player p) {
        tell(p,"§7Czas: §b"+RentalMath.format(time(p))+" §8| §7Saldo: §a"+economy.balance(p)+" PLN §8| "+
             (exempt(p)?"§eADMIN":job(p)?"§ePRACA — pauza":active(p)?"§aAKTYWNY":"§7PAUZA/SURVIVAL"));
    }
    private void pause(Player p) {
        playerCheck(p);set(p,"cr_on",0);applyMode(p);
        tell(p,"§ePauza. §7Zachowano §b"+RentalMath.format(time(p)));
    }
    private void resume(Player p) {
        playerCheck(p);if(time(p)<=0)throw new IllegalArgumentException("Nie masz kupionego czasu.");
        set(p,"cr_on",1);p.addScoreboardTag(MANAGED);applyMode(p);tell(p,"§aWznowiono. §b"+RentalMath.format(time(p)));
    }
    private void end(Player p) {
        playerCheck(p);set(p,"cr_time",0);set(p,"cr_on",0);applyMode(p);tell(p,"§cZakończono. Pozostały czas anulowano bez zwrotu.");
    }
    private void safe(Player p,Runnable action) {
        try{action.run();}
        catch(IllegalArgumentException e){tell(p,"§c"+e.getMessage());p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,0.5f,0.7f);}
        catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"Creative operation failed",e);tell(p,"§cOperacja nie powiodła się. Sprawdź log.");}
    }
    private void pulse() {
        if(!running()){if(!settings.enabled)suspendManaged();return;}
        try{
            for(Player p:Bukkit.getOnlinePlayers()){
                int old=time(p);
                if(get(p,"cr_time")<0)set(p,"cr_time",0);
                if(old==0&&get(p,"cr_on")!=0)set(p,"cr_on",0);
                if(!exempt(p)&&!job(p)){
                    // Charge only time already spent in the correct mode, not the initial mode change.
                    int next=RentalMath.tick(old,true,active(p),false,false,p.getGameMode()==GameMode.CREATIVE);
                    if(next!=old)set(p,"cr_time",next);
                    if(old>0&&next==0){
                        set(p,"cr_on",0);
                        tell(p,"§cCZAS UPŁYNĄŁ! §7Powrót do Survivalu.");
                        p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,0.6f,0.7f);
                    }else{
                        int warning=RentalMath.warning(old,next);
                        if(warning>0)tell(p,"§ePozostało "+(warning>=60?warning/60+" min":warning+" s")+"!");
                    }
                    applyMode(p);
                }
                set(p,"cr_sec",RentalMath.seconds(time(p)));
                if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu && !menu.confirm) updateMenu(p,menu);
                if(!exempt(p)&&!job(p)&&nearPanel(p))p.sendActionBar(
                    Component.text(active(p)?"CREATIVE":"SURVIVAL",NamedTextColor.AQUA)
                    .append(Component.text("  |  Czas: ",NamedTextColor.GRAY))
                    .append(Component.text(RentalMath.format(time(p)),NamedTextColor.WHITE))
                    .append(Component.text("  |  Saldo: ",NamedTextColor.GRAY))
                    .append(Component.text(economy.balance(p)+" PLN",NamedTextColor.GREEN)));
            }
        }catch(RuntimeException e){unhealthy=true;suspendManaged();plugin.getLogger().log(Level.SEVERE,"Creative zatrzymane. Sprawdź objectives i wykonaj /creativeadmin reload.",e);}
    }
    private boolean nearPanel(Player p) {
        Location loc=p.getLocation();
        if(p.getWorld().getName().equals(settings.world)&&settings.radius>0){
            double dx=loc.getX()-settings.x,dy=loc.getY()-settings.y,dz=loc.getZ()-settings.z;
            if(dx*dx+dy*dy+dz*dz<=settings.radius*settings.radius)return true;
        }
        return p.getNearbyEntities(5,5,5).stream().anyMatch(e->e instanceof Interaction && (e.getScoreboardTags().contains(PANEL)||WallPanel.own(e)));
    }
    @EventHandler public void join(PlayerJoinEvent e) {
        if(running())safe(e.getPlayer(),()->applyMode(e.getPlayer()));else if(!settings.enabled)safe(e.getPlayer(),()->suspendPlayer(e.getPlayer()));
    }
    @EventHandler public void quit(PlayerQuitEvent e) { interactions.remove(e.getPlayer().getUniqueId()); }

    private ItemStack item(Material mat,String name,String... lore) {
        ItemStack stack=new ItemStack(mat);
        ItemMeta meta=stack.getItemMeta();
        meta.setDisplayName(name);meta.setLore(List.of(lore));stack.setItemMeta(meta);return stack;
    }
    private void updateMenu(Player p,Menu menu) {
        if(menu.confirm)return;
        int balance=economy.balance(p),ticks=time(p);
        menu.inventory.setItem(4,item(Material.DIAMOND,"§b§lTWOJE KONTO","§7Saldo: §a"+balance+" PLN","§7Zapisany czas: §b"+RentalMath.format(ticks)));
        String state=exempt(p)?"§eADMIN":job(p)?"§ePRACA":active(p)?"§aAKTYWNY":"§7SURVIVAL / PAUZA";
        menu.inventory.setItem(13,item(Material.CLOCK,"§b§l"+RentalMath.format(ticks),state,"§7Czas odliczany tylko podczas gry.","§7Wylogowanie nie zabiera czasu."));
        Material[] materials={Material.COPPER_INGOT,Material.IRON_INGOT,Material.GOLD_INGOT,Material.EMERALD,Material.DIAMOND};
        for(int i=0;i<MINUTES.length;i++){
            int m=MINUTES[i],price=settings.prices.get(m);
            menu.inventory.setItem(BUY_SLOTS[i],item(materials[i],"§b§l"+m+" MIN  §8| §a"+price+" PLN",
                "§7Przedłuż o "+m+" min.", "",balance>=price?"§aKliknij, aby kupić":"§cBrakuje "+((long)price-balance)+" PLN"));
        }
    }
    private void open(Player p,boolean confirm) {
        if(!running())throw new IllegalArgumentException("Wypożyczalnia jest wyłączona.");
        Menu menu=new Menu(confirm);
        menu.inventory=Bukkit.createInventory(menu,confirm?27:GUI_SIZE,confirm?"§4§lZAKOŃCZYĆ WYNAJEM?":"§b§lCreative");
        ItemStack border=item(Material.BLACK_STAINED_GLASS_PANE," ");
        for(int i=0;i<menu.inventory.getSize();i++)menu.inventory.setItem(i,border);
        if(confirm){
            menu.inventory.setItem(11,item(Material.LIME_DYE,"§aPotwierdź","§7Czas przepadnie bez zwrotu."));
            menu.inventory.setItem(13,item(Material.CLOCK,"§cPozostały czas","§f"+RentalMath.format(time(p))));
            menu.inventory.setItem(15,item(Material.RED_DYE,"§cWróć do menu"));
        }else{
            ItemStack accent=item(Material.LIGHT_BLUE_STAINED_GLASS_PANE," ");
            for(int i:new int[]{0,1,7,8,9,17,18,26,27,35,36,37,43,44})menu.inventory.setItem(i,accent);
            menu.inventory.setItem(28,item(Material.LIGHT_BLUE_DYE,"§b§lPAUZA","§7Przejdź do Survivalu.","§7Zachowaj kupiony czas."));
            menu.inventory.setItem(31,item(Material.LIME_DYE,"§a§lWZNÓW","§7Przejdź do Creative.","§7Kontynuuj odliczanie."));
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
                GameMode previous=p.getGameMode();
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
                // Changing game mode can close the chest on some clients; restore the same menu only
                // if the mode actually changed and no other GUI was opened.
                if(previous!=p.getGameMode()&&!menu.confirm){
                    Bukkit.getScheduler().runTask(plugin,()->{
                        if(p.isOnline()&&Set.of(InventoryType.CRAFTING,InventoryType.CREATIVE).contains(p.getOpenInventory().getTopInventory().getType())&&running()){
                            updateMenu(p,menu);p.openInventory(menu.inventory);
                        }
                    });
                }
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
        int option=WallPanel.own(e.getRightClicked())?WallPanel.option(e.getRightClicked(),WallPanel.BUTTON):0;
        if(WallPanel.own(e.getRightClicked())&&pl.gandus.snnc.ui.Terminal.compact(e.getRightClicked())){
            option=pl.gandus.snnc.ui.Terminal.key(e.getPlayer(),e.getRightClicked());
            if(option==0){e.setCancelled(true);return;}
        }
        boolean wall=option>0;
        if(!wall&&settings.legacy&&tags.contains("cr_panel"))for(int i=1;i<=9;i++)if(tags.contains("cr_b"+i)){option=i;break;}
        if(!own&&option==0)return;
        e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;
        Player p=e.getPlayer();
        if(!p.hasPermission("snnc.creative.use"))return;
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
            WallPanel.refresh(e,settings.prices);
            if(e instanceof TextDisplay text&&e.getScoreboardTags().contains(LABEL))
                text.text(Component.text("Creative",NamedTextColor.AQUA).append(Component.text("\nKliknij, aby otworzyć",NamedTextColor.WHITE)));
        }catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Nie odświeżono elementu Creative "+e.getUniqueId(),ex);}
    }
    private void refreshPanels(){
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(WallPanel.own(e)||e.getScoreboardTags().contains(LABEL))refreshPanel(e);
        for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu&&!menu.confirm)updateMenu(p,menu);
    }
    @EventHandler public void entitiesLoaded(EntitiesLoadEvent event){
        List<Entity> targets=event.getEntities().stream().filter(e->WallPanel.own(e)||e.getScoreboardTags().contains(LABEL)).toList();
        if(!targets.isEmpty())Bukkit.getScheduler().runTask(plugin,()->targets.forEach(this::refreshPanel));
    }
    private Player online(String name){Player p=Bukkit.getPlayerExact(name);if(p==null)throw new IllegalArgumentException("Gracz musi być online.");return p;}
    private Player asPlayer(CommandSender s){if(s instanceof Player p)return p;throw new IllegalArgumentException("Ta komenda wymaga gracza.");}
    private void kiosk(Player p){
        Location loc=p.getLocation().clone();loc.setPitch(0);loc.setYaw(0);
        if(p.getNearbyEntities(3,3,3).stream().anyMatch(e->e.getScoreboardTags().contains(PANEL)))
            throw new IllegalArgumentException("Panel jest już w pobliżu.");
        p.getWorld().spawn(loc,Interaction.class,e->{e.addScoreboardTag(PANEL);e.setInteractionWidth(1f);e.setInteractionHeight(1.5f);e.setResponsive(true);});
        p.getWorld().spawn(loc.clone().add(0,1.7,0),TextDisplay.class,e->{
            e.addScoreboardTag(LABEL);e.setBillboard(Display.Billboard.CENTER);e.setSeeThrough(false);e.setShadowed(true);
            e.text(Component.text("Creative",NamedTextColor.AQUA).append(Component.text("\nKliknij, aby otworzyć",NamedTextColor.WHITE)));
        });
        tell(p,"§aUtworzono panel w tym miejscu.");
    }
    public boolean command(CommandSender sender,String name,String[] args){
        try {
            if(name.equals("creative")){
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
                if(!sender.hasPermission("snnc.creative.admin"))throw new IllegalArgumentException("Brak uprawnień.");
                if(args.length==0)return false;
                switch(args[0].toLowerCase(Locale.ROOT)){
                    case "reload"->{if(args.length!=1)return false;plugin.reloadConfig();Settings next=load();verifyObjectives();if(!next.enabled)suspendManaged();settings=next;unhealthy=false;refreshPanels();tell(sender,"§aWczytano konfigurację Creative.");}
                    case "bypass"->{if(args.length!=3||!Set.of("on","off").contains(args[2]))return false;Player p=online(args[1]);if(args[2].equals("on"))p.addScoreboardTag(BYPASS);else p.removeScoreboardTag(BYPASS);if(running())applyMode(p);tell(sender,"§aBypass "+p.getName()+": "+args[2]);}
                    case "add"->{if(args.length!=3)return false;Player p=online(args[1]);int next=RentalMath.extend(time(p),MoneyMath.parse(args[2],false));set(p,"cr_time",next);tell(sender,"§aCzas "+p.getName()+": "+RentalMath.format(next)+" (tryb bez zmian)");}
                    case "panel"->{if(args.length!=1)return false;Player p=asPlayer(sender);WallPanel.create(p,settings.prices);tell(sender,"§aUtworzono fizyczny panel 1×1. PPM na wybranym polu.");}
                    case "kiosk"->{if(args.length!=1)return false;kiosk(asPlayer(sender));}
                    case "removepanel"->{if(args.length!=1)return false;Player p=asPlayer(sender);int count=WallPanel.removeNearest(p);if(count==0)for(Entity e:p.getNearbyEntities(3,4,3))if(e.getScoreboardTags().contains(PANEL)||e.getScoreboardTags().contains(LABEL)){e.remove();count++;}tell(sender,"§aUsunięto elementy panelu: "+count);}
                    default->{return false;}
                }
            }
        }catch(IllegalArgumentException e){tell(sender,"§c"+e.getMessage());}
         catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"Creative command failed",e);tell(sender,"§cOperacja nieudana. Sprawdź log.");}
        return true;
    }
    public List<String> complete(CommandSender sender,String name,String[] args){
        if(args.length==0)return List.of();
        List<String> opts=List.of();
        if(name.equals("creative")){
            if(args.length==1)opts=List.of("buy","status","pause","resume","end");
            else if(args.length==2&&args[0].equals("buy"))opts=List.of("1","5","10","30","60");
        }else if(sender.hasPermission("snnc.creative.admin")){
            if(args.length==1)opts=List.of("reload","bypass","add","panel","kiosk","removepanel");
            else if(args.length==2&&Set.of("bypass","add").contains(args[0]))opts=Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList();
            else if(args.length==3&&args[0].equals("bypass"))opts=List.of("on","off");
        }
        String prefix=args[args.length-1].toLowerCase(Locale.ROOT);
        return opts.stream().filter(x->x.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
    private void suspendPlayer(Player p){if(!exempt(p)&&!job(p)&&(p.getScoreboardTags().contains(MANAGED)||existing(p,"cr_on")==1))survival(p);}
    private void suspendManaged(){
        for(Player p:Bukkit.getOnlinePlayers()){
            try{suspendPlayer(p);}
            catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"Nie zawieszono Creative dla "+p.getName(),e);}
        }
    }
    public void disable(){
        if(task!=null)task.cancel();
        if(settings.enabled)suspendManaged();
        for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)p.closeInventory();
    }
}
