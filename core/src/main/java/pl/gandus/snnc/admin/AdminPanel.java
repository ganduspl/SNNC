package pl.gandus.snnc.admin;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import pl.gandus.snnc.core.CorePlugin;
import java.util.*;

public final class AdminPanel implements Listener {
    public static final String PERMISSION="snnc.admin.settings";
    private static final String[] GROUPS={"Moduły","Prace legalne","Czarny rynek — zarobki i sklep","Czarny rynek — ustawienia","Kasyno","Wypożyczalnie","HUD i TAB","Particles","Salon i pojazdy","NPC sklepów","Stacje paliw"};
    private static final Material[] ICONS={Material.REDSTONE,Material.IRON_PICKAXE,Material.EMERALD,Material.CLOCK,Material.GOLD_INGOT,Material.DIAMOND_AXE,Material.MAP,Material.NETHER_STAR,Material.MINECART,Material.VILLAGER_SPAWN_EGG,Material.LAVA_BUCKET};
    private static final int[] GROUP_SLOTS={19,20,21,22,23,24,25,29,31,33,34};
    private static final int[] SLOTS={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
    private final CorePlugin core;
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        int group=-1,page; boolean pending;
        final Map<Integer,Option> rows=new HashMap<>();
        @Override public Inventory getInventory(){return inventory;}
    }
    public AdminPanel(CorePlugin core){this.core=core;Bukkit.getPluginManager().registerEvents(this,core);}
    private static ItemStack icon(Material m,String name,String... lines){
        ItemStack it=new ItemStack(m);ItemMeta meta=it.getItemMeta();
        meta.setDisplayName(name);meta.setLore(List.of(lines));it.setItemMeta(meta);return it;
    }
    private void message(CommandSender s,String msg){s.sendMessage("§b§lAdministracja §8» §r"+msg);}
    private void open(Player p){
        Menu m=new Menu();m.inventory=Bukkit.createInventory(m,54,"§8§lAdministracja §8| §bSNNC");
        draw(m);p.openInventory(m.inventory);
    }
    private List<Option> group(int g){return core.adminOptions(g);}
    private List<Option> all(){List<Option> result=new ArrayList<>();for(int i=0;i<GROUPS.length;i++)result.addAll(group(i));return result;}
    private void draw(Menu m){
        m.rows.clear();Inventory inv=m.inventory;inv.clear();
        ItemStack background=icon(Material.BLACK_STAINED_GLASS_PANE," ");
        for(int i=0;i<54;i++)inv.setItem(i,background);
        if(m.group<0){
            inv.setItem(4,icon(Material.NETHER_STAR,"§b§lPANEL ADMINISTRACYJNY","§7Zmiany zapisują się od razu."));
            for(int i=0;i<GROUPS.length;i++)inv.setItem(GROUP_SLOTS[i],icon(ICONS[i],"§b§l"+GROUPS[i],"§7Kliknij, aby otworzyć"));
            inv.setItem(49,icon(Material.BARRIER,"§cZamknij"));return;
        }
        List<Option> rows=group(m.group);int pages=Math.max(1,(rows.size()+SLOTS.length-1)/SLOTS.length);
        m.page=Math.max(0,Math.min(m.page,pages-1));
        inv.setItem(4,icon(ICONS[m.group],"§b§l"+GROUPS[m.group],"§7Strona "+(m.page+1)+"/"+pages,"§7LPM/PPM: +/−1, Shift: +/−10","§7Duże ceny: +/−100, Shift: +/−1000","§7Dokładnie: /snncadmin set <klucz> <wartość>"));
        for(int i=0;i<SLOTS.length;i++){
            int at=m.page*SLOTS.length+i;if(at>=rows.size())break;
            Option o=rows.get(at);m.rows.put(SLOTS[i],o);
            inv.setItem(SLOTS[i],icon(o.toggle()?(o.value()==1?Material.LIME_DYE:Material.RED_DYE):Material.PAPER,
                "§f§l"+o.label(),o.toggle()?(o.value()==1?"§aWŁĄCZONE":"§cWYŁĄCZONE"):"§7Wartość: §a"+o.value(),
                "§8"+o.key(),o.toggle()?"§7Kliknij, aby przełączyć":"§7Zakres: "+o.min()+"–"+o.max()));
        }
        if(m.group==8)inv.setItem(48,icon(Material.MINECART,"§bZarządzaj posiadanymi pojazdami","§7Lista, odstawienie do garażu, serwis"));
        if(m.page>0)inv.setItem(45,icon(Material.ARROW,"§bPoprzednia strona"));
        inv.setItem(49,icon(Material.OAK_DOOR,"§bPowrót do kategorii"));
        if(m.page+1<pages)inv.setItem(53,icon(Material.ARROW,"§bNastępna strona"));
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;
        e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player p)||e instanceof InventoryCreativeEvent||m.pending||!p.hasPermission(PERMISSION))return;
        int slot=e.getRawSlot();if(slot<0||slot>=54)return;
        ClickType c=e.getClick();if(!Set.of(ClickType.LEFT,ClickType.RIGHT,ClickType.SHIFT_LEFT,ClickType.SHIFT_RIGHT).contains(c))return;
        m.pending=true;
        Bukkit.getScheduler().runTask(core,()->{
            try{
                if(!p.isOnline()||!p.hasPermission(PERMISSION)||p.getOpenInventory().getTopInventory().getHolder()!=m)return;
                if(m.group<0){if(slot==49){p.closeInventory();return;}for(int j=0;j<GROUP_SLOTS.length;j++)if(slot==GROUP_SLOTS[j]){m.group=j;m.page=0;break;}}
                else if(m.group==8&&slot==48){core.openVehicleAdmin(p);return;}
                else if(slot==49){m.group=-1;m.page=0;}
                else if(slot==45)m.page--;else if(slot==53)m.page++;
                else if(m.rows.containsKey(slot)){
                    Option o=m.rows.get(slot);int delta=c.isShiftClick()?10:1;if(o.max()>=1000000&&o.key().contains("price"))delta*=100;if(c.isRightClick())delta=-delta;
                    o.set(o.toggle()?1-o.value():o.adjusted(delta));message(p,"§a"+o.label()+" §7= §f"+o.value());
                    core.getLogger().info("Ustawienie "+p.getName()+": "+o.key()+"="+o.value());
                }
                draw(m);p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,.25f,1.3f);
            }catch(RuntimeException ex){message(p,"§c"+ex.getMessage());draw(m);}finally{m.pending=false;}
        });
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    public boolean command(CommandSender s,String[] args){
        if(!s.hasPermission(PERMISSION)){message(s,"§cBrak uprawnień.");return true;}
        try{
            if(args.length==0){if(s instanceof Player p)open(p);else message(s,"§7Użyj list lub set <klucz> <wartość>.");return true;}
            if(args.length==1&&args[0].equals("list")){for(Option o:all())message(s,o.key()+" = "+o.value());return true;}
            if(args.length==3&&args[0].equals("set")){
                Option o=all().stream().filter(x->x.key().equalsIgnoreCase(args[1])).findFirst().orElseThrow(()->new IllegalArgumentException("Nieznany klucz. /snncadmin list"));
                int v=switch(args[2].toLowerCase(Locale.ROOT)){case "on","true"->1;case "off","false"->0;default->Integer.parseInt(args[2]);};
                o.set(v);message(s,"§a"+o.label()+" = "+o.value());core.getLogger().info("Ustawienie "+s.getName()+": "+o.key()+"="+o.value());return true;
            }
        }catch(RuntimeException ex){message(s,"§c"+ex.getMessage());return true;}
        return false;
    }
    public List<String> complete(CommandSender s,String[] args){
        if(!s.hasPermission(PERMISSION)||args.length==0)return List.of();
        List<String> values=args.length==1?List.of("list","set"):args.length==2&&args[0].equals("set")?all().stream().map(Option::key).toList():args.length==3?List.of("on","off"):List.of();
        return values.stream().filter(x->x.startsWith(args[args.length-1].toLowerCase(Locale.ROOT))).toList();
    }
}
