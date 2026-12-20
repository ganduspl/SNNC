package pl.gandus.snnc.creative;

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

final class WorldEditWallPanel {
    static final String WALL="snnc_we_wall", BUTTON="snnc_we_wall_btn_", TEXT="snnc_we_wall_text_",
            GROUP="snnc_we_wall_group_";
    private static final int[] MINUTES={1,5,10,30,60};
    private WorldEditWallPanel(){}
    static int option(Entity entity,String prefix){
        for(int i=1;i<=9;i++)if(entity.getScoreboardTags().contains(prefix+i))return i;
        return 0;
    }
    static boolean own(Entity e){return e.getScoreboardTags().contains(WALL);}
    private record Label(Component title,Component subtitle){}
    private static Label label(int slot,Map<Integer,Integer> prices){
        if(slot<=5){int m=MINUTES[slot-1];return lines(m+" MIN",NamedTextColor.AQUA,prices.get(m)+" PLN",NamedTextColor.GREEN);}
        return switch(slot){
            case 6->lines("WE KONTO",NamedTextColor.AQUA,"Saldo i czas",NamedTextColor.WHITE);
            case 7->lines("PAUZA",NamedTextColor.AQUA,"Wyłącz dostęp",NamedTextColor.WHITE);
            case 8->lines("WZNÓW",NamedTextColor.GREEN,"WorldEdit",NamedTextColor.WHITE);
            case 9->lines("ZAKOŃCZ",NamedTextColor.RED,"Anuluj czas",NamedTextColor.WHITE);
            default->new Label(Component.empty(),Component.empty());
        };
    }
    static void refresh(Entity e,Map<Integer,Integer> prices){
        if(!own(e))return;
        if(Terminal.compact(e)){int i=option(e,TEXT);if(i>0&&e instanceof TextDisplay d)Terminal.text(d,compactLabel(i,prices),.166f);return;}
        if(e instanceof BlockDisplay tile && Set.of(Material.BROWN_TERRACOTTA,Material.GRAY_CONCRETE).contains(tile.getBlock().getMaterial()))tile.setBlock(Material.CYAN_TERRACOTTA.createBlockData());
        if(e instanceof Interaction hit&&option(e,BUTTON)>0)PanelStyle.hitbox(hit);
        if(e instanceof TextDisplay text){
            int slot=option(e,TEXT);
            String group=e.getScoreboardTags().stream().filter(t->t.startsWith(GROUP)).findFirst().orElse(null);
            if(slot>0&&group!=null){Label l=label(slot,prices);PanelStyle.label(text,l.title(),l.subtitle(),WALL,group);}
        }
    }
    private static Label lines(String title,NamedTextColor color,String subtitle,NamedTextColor sub){
        return new Label(Component.text(title,color),Component.text(subtitle,sub));
    }
    static void create(Player p,Map<Integer,Integer> prices){
        Terminal.create(p,WALL,GROUP+UUID.randomUUID(),TEXT,"WORLD EDIT",false,slot->compactLabel(slot,prices));
    }
    private static Component compactLabel(int slot,Map<Integer,Integer> prices){
        Label l=label(slot,prices);
        return l.title().append(Component.newline()).append(l.subtitle());
    }
    // Remove one complete wall panel, selected as the nearest owned wall element.
    static int removeNearest(Player p){
        Entity closest=p.getNearbyEntities(6,6,6).stream().filter(WorldEditWallPanel::own)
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
