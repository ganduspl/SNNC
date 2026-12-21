package pl.gandus.snnc.bank;

import java.util.*;
import java.util.logging.Level;
import org.bukkit.*;
import pl.gandus.snnc.ui.Terminal;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.*;
import pl.gandus.snnc.economy.Economy;
import pl.gandus.snnc.economy.MoneyMath;

public final class BankModule implements Listener {
    private static final String ADMIN="snnc.atm.admin", USE="snnc.atm.use", OBJECTIVE="snnc_banknotes";
    private final JavaPlugin plugin;
    private final Economy economy;
    private final Scoreboard board;
    private final NamespacedKey serial, denomination, card;
    private final BankHistory history;
    private final Map<UUID,Long> panelClicks=new HashMap<>();
    private static final class Menu implements InventoryHolder {
        final UUID owner; Inventory inventory; boolean pending, history;
        Menu(UUID owner){this.owner=owner;}
        @Override public Inventory getInventory(){return inventory;}
    }
    private static final class Screen {
        UUID hit;int amount;TextDisplay display;long until;
        void clear(){if(display!=null)display.remove();display=null;}
    }
    private final Map<UUID,Screen> screens=new HashMap<>();
    private Screen screen(Player p,Interaction h){
        Screen s=screens.computeIfAbsent(p.getUniqueId(),k->new Screen());
        if(!h.getUniqueId().equals(s.hit)){s.clear();s.amount=0;s.hit=h.getUniqueId();}
        if(s.display==null||!s.display.isValid())s.display=Terminal.screen(p,h,plugin);
        s.until=System.currentTimeMillis()+2500;
        var text=net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize(
            "§fSaldo §a"+economy.balance(p)+" PLN\n§fWypłata §b"+s.amount+" PLN\n§7C wyczyść  •  OK wypłać");
        if(!text.equals(s.display.text()))Terminal.text(s.display,text,.225f);
        return s;
    }
    private void hover(){
        screens.entrySet().removeIf(x->{if(System.currentTimeMillis()<x.getValue().until)return false;x.getValue().clear();return true;});
        for(Player p:Bukkit.getOnlinePlayers()){
            if(p.getGameMode()==GameMode.SPECTATOR)continue;
            var ray=p.getWorld().rayTraceEntities(p.getEyeLocation(),p.getEyeLocation().getDirection(),4.8,
                e->e instanceof Interaction&&Terminal.compact(e));
            if(ray==null||!(ray.getHitEntity() instanceof Interaction hit))continue;
            int k=Terminal.key(p,hit);
            if(k!=0)Terminal.glow(p,hit,k,false);
            if(AtmPanel.own(hit)&&p.hasPermission(USE)&&plugin.getConfig().getBoolean("modules.bank",true))screen(p,hit);
        }
    }
    private void keypad(Player p,Interaction h){
        int k=Terminal.key(p,h);if(k==0)return;
        Terminal.glow(p,h,k,true);
        Screen s=screen(p,h);
        if(k<=9||k==11){
            int amount=s.amount*10+(k==11?0:k);
            if(amount>36000)throw new IllegalArgumentException("Maksymalna wypłata to 36 000 PLN. Wciśnij C.");
            s.amount=amount;
        }else if(k==10)s.amount=0;
        else if(k==12){

            withdraw(p,s.amount);s.amount=0;Terminal.dispense(p,h,plugin);
        }else if(k==13)deposit(p,false);
        else if(k==14)msg(p,"§fNominały: §b"+BankTransactions.DENOMINATIONS+" PLN");
        else open(p);
        screen(p,h);
    }
    public BankModule(JavaPlugin plugin, Economy economy) {
        this.plugin=plugin;this.economy=economy;
        board=Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard();
        if(board.getObjective(OBJECTIVE)==null) board.registerNewObjective(OBJECTIVE,"dummy","SNNC Banknotes");
        objective();
        serial=new NamespacedKey(plugin,"banknote_serial");denomination=new NamespacedKey(plugin,"banknote_value");
        card=new NamespacedKey(plugin,"bank_card");
        history=new BankHistory(plugin.getDataFolder().toPath().resolve("bank-history"),plugin.getLogger());
        Bukkit.getPluginManager().registerEvents(this,plugin);
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(AtmPanel.own(e))refreshPanel(e);
        for(Player p:Bukkit.getOnlinePlayers())rebrand(p);
        Bukkit.getScheduler().runTaskTimer(plugin,this::hover,5,5);
    }
    private Objective objective() {
        if(!Bukkit.isPrimaryThread()) throw new IllegalStateException("Bankomat wymaga głównego wątku.");
        Objective o=board.getObjective(OBJECTIVE);
        if(o==null||!"dummy".equals(o.getCriteria())||!o.isModifiable())
            throw new IllegalStateException("Rejestr banknotów niedostępny.");
        return o;
    }
    private BankTransactions.Store store(Player p) {
        return new BankTransactions.Store() {
            public int balance(){return economy.balance(p);}
            public void balance(int value){economy.set(p,value);}
            public Integer value(String id){
                if(!BankTransactions.validSerial(id))return null;
                Score s=objective().getScore("bn"+id);return s.isScoreSet()?s.getScore():null;
            }
            public void value(String id,int value){
                if(!BankTransactions.validSerial(id))throw new IllegalArgumentException("Invalid note serial");
                objective().getScore("bn"+id).setScore(value);
            }
        };
    }
    private static void msg(CommandSender p,String s){p.sendMessage("§b§lBank §8» §r"+s);}
    private static Player player(CommandSender s){if(s instanceof Player p)return p;throw new IllegalArgumentException("Ta komenda wymaga gracza.");}
    private void requireUse(Player p) {
        if(!plugin.getConfig().getBoolean("modules.bank",true))throw new IllegalArgumentException("Bankomaty są wyłączone.");
        if(!p.hasPermission(USE))throw new IllegalArgumentException("Nie masz uprawnień.");
    }
    private void requireNear(Player p) {
        requireUse(p);
        if(!AtmPanel.near(p))throw new IllegalArgumentException("Podejdź do bankomatu (maksymalnie 6 bloków).");
    }
    private ItemStack item(Material mat,String name,String... lore){
        ItemStack stack=new ItemStack(mat);ItemMeta meta=stack.getItemMeta();
        meta.setDisplayName(name);meta.setLore(Arrays.asList(lore));stack.setItemMeta(meta);return stack;
    }
    private ItemStack banknote(BankTransactions.Note n){
        ItemStack stack=item(Material.PAPER,"§b§l"+n.amount()+" PLN §7| Banknot",
          "§7Nominał: §f"+n.amount()+" PLN","§7Numer seryjny: §f"+n.serial().substring(0,16),
          "§7"+n.serial().substring(16),"§8Jednorazowa wpłata w bankomacie.");
        ItemMeta meta=stack.getItemMeta();
        meta.getPersistentDataContainer().set(serial,PersistentDataType.STRING,n.serial());
        meta.getPersistentDataContainer().set(denomination,PersistentDataType.INTEGER,n.amount());
        stack.setItemMeta(meta);return stack;
    }
    private BankTransactions.Note readNote(ItemStack stack){
        if(stack==null||stack.getType()!=Material.PAPER||!stack.hasItemMeta())return null;
        var pdc=stack.getItemMeta().getPersistentDataContainer();
        String id=pdc.get(serial,PersistentDataType.STRING);Integer amount=pdc.get(denomination,PersistentDataType.INTEGER);
        return id==null||amount==null?null:new BankTransactions.Note(id,amount);
    }
    private boolean isCard(ItemStack stack){
        return stack!=null&&stack.getType()==Material.PRISMARINE_SHARD&&stack.hasItemMeta()
            &&stack.getItemMeta().getPersistentDataContainer().has(card,PersistentDataType.BYTE);
    }
    private void rebrand(Player p){
        PlayerInventory inv=p.getInventory();
        for(int slot=0;slot<inv.getSize();slot++){
            ItemStack stack=inv.getItem(slot);
            if(stack==null||!stack.hasItemMeta())continue;
            ItemMeta meta=stack.getItemMeta();
            BankTransactions.Note note=readNote(stack);
            if(note!=null&&BankTransactions.validNote(note)&&meta.getDisplayName().equals("§a§l"+note.amount()+" PLN §7| Banknot SNNC"))
                meta.setDisplayName("§b§l"+note.amount()+" PLN §7| Banknot");
            else if(isCard(stack)&&meta.getDisplayName().equals("§b§lKarta SNNC BANK"))meta.setDisplayName("§b§lKarta bankowa");
            else continue;
            stack.setItemMeta(meta);inv.setItem(slot,stack);
        }
    }
    @EventHandler public void join(PlayerJoinEvent e){rebrand(e.getPlayer());}
    private void refreshPanel(Entity e){
        if(!e.isValid())return;
        try{AtmPanel.refresh(e);}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Nie odświeżono elementu bankomatu "+e.getUniqueId(),ex);}
    }
    @EventHandler public void entitiesLoaded(EntitiesLoadEvent event){
        List<Entity> targets=event.getEntities().stream().filter(AtmPanel::own).toList();
        if(!targets.isEmpty())Bukkit.getScheduler().runTask(plugin,()->targets.forEach(this::refreshPanel));
    }
    private void feedback(Player p,int amount,boolean deposit){
        p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.55f,deposit?1.5f:1.2f);
        p.spawnParticle(Particle.VILLAGER_HAPPY,p.getLocation().add(0,1.3,0),6,.25,.25,.25,0);
        p.sendActionBar(net.kyori.adventure.text.Component.text((deposit?"+":"−")+amount+" PLN  |  Saldo: "+economy.balance(p)+" PLN",
            deposit?net.kyori.adventure.text.format.NamedTextColor.GREEN:net.kyori.adventure.text.format.NamedTextColor.AQUA));
    }
    private void record(Player p,String delta) {
        int balance=economy.balance(p);
        history.add(p.getUniqueId(),delta,balance);
        plugin.getLogger().info("ATM "+p.getName()+" "+delta+" PLN; saldo="+balance);
    }
    private static final List<Integer> NOTE_SLOTS=List.of(10,11,12,13,14,15,16,20,21,23);
    private void withdraw(Player p,int amount){
        requireNear(p);
        var values=BankTransactions.split(amount);
        var inv=p.getInventory();
        List<Integer> free=new ArrayList<>();
        for(int slot=0;slot<36;slot++){
            ItemStack item=inv.getItem(slot);
            if(item==null||item.getType().isAir())free.add(slot);
        }
        if(values.size()>36)throw new IllegalArgumentException("Za dużo banknotów. Podziel wypłatę.");
        if(free.size()<values.size())throw new IllegalArgumentException("Potrzebujesz "+values.size()+" wolnych miejsc.");
        var ledger=store(p);
        List<BankTransactions.Note> notes=new ArrayList<>();
        for(int v:values)notes.add(new BankTransactions.Note(UUID.randomUUID().toString().replace("-",""),v));
        List<ItemStack> items=new ArrayList<>();
        for(var note:notes)items.add(banknote(note));
        BankTransactions.issueBatch(ledger,notes,()->{
            try{for(int j=0;j<items.size();j++)inv.setItem(free.get(j),items.get(j));}
            catch(RuntimeException e){
                for(int j=0;j<items.size();j++)if(items.get(j).equals(inv.getItem(free.get(j))))inv.clear(free.get(j));
                throw e;
            }
        });
        record(p,"-"+amount);
        msg(p,"§aWypłacono §f"+amount+" PLN §7("+notes.size()+" szt.) §aSaldo: §f"+ledger.balance()+" PLN");
        feedback(p,amount,false);
    }
    private void deposit(Player p,boolean all){
        requireNear(p);
        BankTransactions.Store s=store(p);
        PlayerInventory inv=p.getInventory();
        LinkedHashMap<Integer,BankTransactions.Note> selected=new LinkedHashMap<>();
        Set<String> seen=new HashSet<>();int total=0,invalid=0;
        int from=all?0:inv.getHeldItemSlot(),to=all?36:from+1;
        for(int i=from;i<to;i++){
            ItemStack stack=inv.getItem(i);
            BankTransactions.Note n=readNote(stack);
            if(n==null)continue;
            if(!BankTransactions.redeemable(s,n)||!seen.add(n.serial())){invalid+=stack.getAmount();continue;}
            selected.put(i,n);total+=n.amount();invalid+=Math.max(0,stack.getAmount()-1);
        }
        if(selected.isEmpty())throw new IllegalArgumentException(invalid>0?"Banknot nieważny lub już wpłacony.":"Brak banknotów"+(all?".":" w głównej ręce."));
        MoneyMath.deposit(s.balance(),total); // validate aggregate before changing any state
        int deposited=0;
        for(var e:selected.entrySet()){
            int slot=e.getKey();ItemStack original=inv.getItem(slot).clone();
            BankTransactions.Note n=e.getValue();
            int before=s.balance();
            BankTransactions.redeem(s,n);
            try {
                if(original.getAmount()==1)inv.setItem(slot,null);
                else {ItemStack rest=original.clone();rest.setAmount(rest.getAmount()-1);inv.setItem(slot,rest);}
            } catch(RuntimeException ex) {
                s.balance(before);s.value(n.serial(),n.amount());
                if(deposited>0)record(p,"+"+deposited);
                throw ex;
            }
            deposited+=n.amount();
        }
        record(p,"+"+deposited);
        msg(p,"§aWpłacono §f"+deposited+" PLN §a("+selected.size()+" banknotów). Saldo: §f"+s.balance()+" PLN");
        if(invalid>0)msg(p,"§ePominięto nieważne kopie: "+invalid+" (pozostawiono w ekwipunku).");
        feedback(p,deposited,true);
    }
    private void giveCard(Player p) {
        requireNear(p);
        for(ItemStack item:p.getInventory().getContents())if(isCard(item))throw new IllegalArgumentException("Masz już kartę bankową.");
        int slot=p.getInventory().firstEmpty();if(slot<0||slot>=36)throw new IllegalArgumentException("Brak miejsca w ekwipunku.");
        ItemStack stack=item(Material.PRISMARINE_SHARD,"§b§lKarta bankowa","§7PPM — pokaż własne saldo.","§8Karta nie przechowuje pieniędzy.");
        ItemMeta meta=stack.getItemMeta();meta.getPersistentDataContainer().set(card,PersistentDataType.BYTE,(byte)1);stack.setItemMeta(meta);
        p.getInventory().setItem(slot,stack);msg(p,"§aOdebrano kartę bankową.");
    }
    private void open(Player p){
        requireNear(p);
        rebrand(p);
        Menu menu=new Menu(p.getUniqueId());menu.inventory=Bukkit.createInventory(menu,54,"§b§lBank");
        render(p,menu);p.openInventory(menu.inventory);
    }
    private void render(Player p,Menu m){
        Inventory i=m.inventory;i.clear();
        ItemStack filler=item(Material.GRAY_STAINED_GLASS_PANE," ");
        for(int slot=0;slot<i.getSize();slot++)i.setItem(slot,filler);
        ItemStack accent=item(Material.LIGHT_BLUE_STAINED_GLASS_PANE," ");
        for(int slot:new int[]{0,1,7,8,9,17,18,26,27,35,36,44,45,46,52,53})i.setItem(slot,accent);
        i.setItem(4,item(Material.DIAMOND,"§b§lSaldo: §a"+economy.balance(p)+" PLN","§7Konto: §f"+p.getName()));
        if(m.history){
            List<String> entries=new ArrayList<>(history.read(p.getUniqueId()));Collections.reverse(entries);
            if(entries.isEmpty())i.setItem(22,item(Material.BARRIER,"§7Brak transakcji"));
            for(int j=0;j<entries.size();j++){
                int slot=10+(j/7)*9+j%7;
                String line=entries.get(j);boolean plus=line.contains("| +");
                i.setItem(slot,item(plus?Material.LIME_DYE:Material.RED_DYE,plus?"§aWpłata":"§cWypłata","§f"+line));
            }
            i.setItem(49,item(Material.ARROW,"§bWróć"));return;
        }
        int j=0;
        for(int amount:BankTransactions.DENOMINATIONS){
            boolean enough=economy.balance(p)>=amount;
            i.setItem(NOTE_SLOTS.get(j++),item(enough?Material.PAPER:Material.RED_STAINED_GLASS_PANE,"§b§l"+amount+" PLN",
                enough?"§7Kliknij, aby wypłacić":"§cZa małe saldo","§8Otrzymasz unikatowy banknot."));
        }
        i.setItem(22,item(Material.HOPPER,"§a§lWPŁATA","§7Banknot z głównej ręki"));
        i.setItem(28,item(Material.CHEST,"§a§lWPŁAĆ WSZYSTKO","§7Wszystkie ważne banknoty z ekwipunku","§8Kopie nie zostaną uznane."));
        i.setItem(31,item(Material.WRITABLE_BOOK,"§b§lHISTORIA","§7Ostatnie 20 operacji ATM"));
        i.setItem(34,item(Material.PRISMARINE_SHARD,"§b§lKARTA BANKOWA","§7Odbierz bezpłatną kartę"));
        i.setItem(49,item(Material.BARRIER,"§cZamknij"));
    }
    private void action(Player p,Runnable task){
        try{task.run();}catch(IllegalArgumentException ex){msg(p,"§c"+ex.getMessage());p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BASS,.4f,.8f);}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd ATM",ex);msg(p,"§cOperacja nie powiodła się. Sprawdź log serwera.");}
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;
        e.setCancelled(true);
        if(e instanceof InventoryCreativeEvent||!(e.getWhoClicked() instanceof Player p)||!m.owner.equals(p.getUniqueId())||m.pending)return;
        int slot=e.getRawSlot();
        if(slot<0||slot>=54||!(e.getClick()==ClickType.LEFT||e.getClick()==ClickType.RIGHT))return;
        m.pending=true;
        Bukkit.getScheduler().runTask(plugin,()->{
            m.pending=false;if(!p.isOnline()||p.getOpenInventory().getTopInventory().getHolder()!=m)return;
            if(slot==49&&!m.history){p.closeInventory();return;}
            action(p,()->{
                requireNear(p);
                if(m.history){if(slot==49)m.history=false;}
                else if(NOTE_SLOTS.contains(slot))withdraw(p,BankTransactions.DENOMINATIONS.get(NOTE_SLOTS.indexOf(slot)));
                else switch(slot){case 22->deposit(p,false);case 28->deposit(p,true);case 31->m.history=true;case 34->giveCard(p);default->{}}
            });
            if(p.getOpenInventory().getTopInventory().getHolder()==m){
                if(!AtmPanel.near(p))p.closeInventory();else action(p,()->render(p,m));
            }
        });
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void creativeClick(InventoryCreativeEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void drag(InventoryDragEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){
        if(!(e.getRightClicked() instanceof Interaction hit)||!AtmPanel.own(hit))return;
        e.setCancelled(true);
        if(e.getHand()!=EquipmentSlot.HAND)return;
        Player p=e.getPlayer();
        if(hit.getLocation().distanceSquared(p.getLocation())>36)return;
        long now=System.nanoTime();Long last=panelClicks.get(p.getUniqueId());
        if(last!=null&&now-last<(Terminal.compact(hit)?160_000_000L:350_000_000L))return;
        panelClicks.put(p.getUniqueId(),now);
        int slot=AtmPanel.option(hit,AtmPanel.BUTTON);
        action(p,()->{
            requireNear(p);
            if(Terminal.compact(hit)){keypad(p,hit);return;}
            if(slot>=1&&slot<=7)withdraw(p,BankTransactions.DENOMINATIONS.get(slot-1));
            else if(slot==8)deposit(p,false);else if(slot==9)open(p);
        });
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interactAt(PlayerInteractAtEntityEvent e){interact(e);}
    @EventHandler public void quit(PlayerQuitEvent e){panelClicks.remove(e.getPlayer().getUniqueId());Screen s=screens.remove(e.getPlayer().getUniqueId());if(s!=null)s.clear();}
    @EventHandler(priority=EventPriority.NORMAL) public void cardClick(PlayerInteractEvent e){
        if(e.getHand()!=EquipmentSlot.HAND||!e.getAction().isRightClick()||!isCard(e.getItem()))return;
        e.setCancelled(true);
        action(e.getPlayer(),()->{requireUse(e.getPlayer());msg(e.getPlayer(),"§7Saldo: §a"+economy.balance(e.getPlayer())+" PLN");});
    }
    public boolean command(CommandSender sender,String command,String[] args){
        actionSender(sender,()->{
            Player p=player(sender);
            if(command.equals("atm")){
                if(args.length!=0)throw new IllegalArgumentException("Użycie: /atm");
                open(p);return;
            }
            if(!p.hasPermission(ADMIN))throw new IllegalArgumentException("Nie masz uprawnień.");
            if(args.length==1)switch(args[0].toLowerCase(Locale.ROOT)){
                case "create"->{AtmPanel.create(p);msg(p,"§aPostawiono bankomat 1×2.");return;}
                case "remove"->{int n=AtmPanel.removeNearest(p);msg(p,n==0?"§cBrak bankomatu w pobliżu.":"§aUsunięto bankomat ("+n+" encji).");return;}
                case "inspect"->{
                    BankTransactions.Note n=readNote(p.getInventory().getItemInMainHand());
                    if(n==null)throw new IllegalArgumentException("Trzymaj banknot w ręce.");
                    msg(p,(BankTransactions.redeemable(store(p),n)?"§aWAŻNY":"§cNIEWAŻNY")+" §7| "+n.amount()+" PLN | "+n.serial());return;
                }
            }
            throw new IllegalArgumentException("Użycie: /atmadmin <create|remove|inspect>");
        });
        return true;
    }
    private void actionSender(CommandSender sender,Runnable task){
        if(sender instanceof Player p){action(p,task);return;}
        try{task.run();}catch(IllegalArgumentException ex){msg(sender,"§c"+ex.getMessage());}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd ATM",ex);msg(sender,"§cOperacja nie powiodła się.");}
    }
    public List<String> complete(CommandSender s,String name,String[] a){
        if(!name.equals("atmadmin")||!s.hasPermission(ADMIN)||a.length!=1)return List.of();
        String prefix=a[0].toLowerCase(Locale.ROOT);
        return List.of("create","remove","inspect").stream().filter(x->x.startsWith(prefix)).toList();
    }
    public void disable(){
        screens.values().forEach(Screen::clear);screens.clear();
        for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)p.closeInventory();
    }
}
