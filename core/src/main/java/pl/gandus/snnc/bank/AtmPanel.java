package pl.gandus.snnc.bank;

import org.bukkit.*;
import pl.gandus.snnc.ui.Terminal;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import java.util.*;
import pl.gandus.snnc.ui.PanelGeometry;
import pl.gandus.snnc.ui.PanelStyle;

final class AtmPanel {
    static final String WALL="snnc_atm_wall", BUTTON="snnc_atm_wall_btn_", TEXT="snnc_atm_wall_text_",
            GROUP="snnc_atm_wall_group_";
    private AtmPanel(){}
    static int option(Entity entity,String prefix){
        for(int i=1;i<=9;i++)if(entity.getScoreboardTags().contains(prefix+i))return i;
        return 0;
    }
    static boolean own(Entity e){return e.getScoreboardTags().contains(WALL);}
    private record Label(Component title,Component subtitle){}
    private static Label label(int slot){
        if(slot<=7)return lines(BankTransactions.DENOMINATIONS.get(slot-1)+" PLN",NamedTextColor.AQUA,"Wypłać",NamedTextColor.WHITE);
        return slot==8 ? lines("WPŁATA",NamedTextColor.GREEN,"Banknot w ręce",NamedTextColor.WHITE)
          : lines("BANK",NamedTextColor.AQUA,"Konto • Menu",NamedTextColor.WHITE);
    }
    static void refresh(Entity e){
        if(!own(e))return;
        if(Terminal.compact(e)){return;}
        if(e instanceof BlockDisplay tile && tile.getBlock().getMaterial()==Material.BLUE_TERRACOTTA)tile.setBlock(Material.CYAN_TERRACOTTA.createBlockData());
        if(e instanceof Interaction hit&&option(e,BUTTON)>0)PanelStyle.hitbox(hit);
        if(e instanceof TextDisplay text){
            int slot=option(e,TEXT);
            String group=e.getScoreboardTags().stream().filter(t->t.startsWith(GROUP)).findFirst().orElse(null);
            if(slot>0&&group!=null){Label l=label(slot);PanelStyle.label(text,l.title(),l.subtitle(),WALL,group);}
        }
    }
    private static Label lines(String title,NamedTextColor color,String subtitle,NamedTextColor sub){
        return new Label(Component.text(title,color),Component.text(subtitle,sub));
    }
    static void create(Player p){
        Terminal.create(p,WALL,GROUP+UUID.randomUUID(),TEXT,"BANK",true,slot->
            Component.text(switch(slot){case 10->"C";case 11->"0";case 12->"OK";case 13->"WPŁATA";case 14->"NOMINAŁY";case 15->"MENU";default->""+slot;},NamedTextColor.WHITE));
    }
    static boolean near(Player p) {
        return p.getNearbyEntities(6,6,6).stream().anyMatch(e -> e instanceof Interaction && own(e)
            && e.getLocation().distanceSquared(p.getLocation())<=36);
    }
    // Remove one complete wall panel, selected as the nearest owned wall element.
    static int removeNearest(Player p){
        Entity closest=p.getNearbyEntities(6,6,6).stream().filter(AtmPanel::own)
            .min(Comparator.comparingDouble(e->e.getLocation().distanceSquared(p.getLocation()))).orElse(null);
        if(closest==null)return 0;
        String group=closest.getScoreboardTags().stream().filter(t->t.startsWith(GROUP)).findFirst().orElse(null);
        if(group==null)return 0;
        int n=0;
        for(Entity e:p.getWorld().getNearbyEntities(closest.getLocation(),4,4,4))
            if(own(e)&&e.getScoreboardTags().contains(group)){e.remove();n++;}
        return n;
    }
}
