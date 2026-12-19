package pl.gandus.snnc.bank;

import org.bukkit.*;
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
        RayTraceResult ray=p.rayTraceBlocks(8,FluidCollisionMode.NEVER);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null)
            throw new IllegalArgumentException("Spójrz na środkowy blok ściany 3×3 z odległości do 8 bloków.");
        Block center=ray.getHitBlock();BlockFace face=ray.getHitBlockFace();
        if(!Set.of(BlockFace.NORTH,BlockFace.SOUTH,BlockFace.EAST,BlockFace.WEST).contains(face))
            throw new IllegalArgumentException("Panel musi być na pionowej ścianie (nie na podłodze/suficie).");
        Vector normal=face.getDirection();
        int rightX=face.getModZ(),rightZ=-face.getModX();
        World w=center.getWorld();
        Location origin=center.getLocation().add(.5,.5,.5);
        // Validate every tile before spawning anything. No real blocks are changed.
        for(int row=0;row<3;row++)for(int col=0;col<3;col++){
            Block b=center.getRelative((col-1)*rightX,1-row,(col-1)*rightZ);
            if(!b.getType().isSolid()||!b.getRelative(face).isPassable())
                throw new IllegalArgumentException("Potrzebna pełna, odsłonięta ściana 3×3. Brak miejsca przy "+b.getX()+" "+b.getY()+" "+b.getZ()+".");
        }
        // Avoid overlapping panels, but never delete an old command-block panel automatically.
        for(Entity e:w.getNearbyEntities(origin,2.4,2.4,2.4)){
            if(!own(e)&&!e.getScoreboardTags().contains("snnc_rental_wall")&&!e.getScoreboardTags().contains("cr_panel")&&!e.getScoreboardTags().contains("snnc_rental_kiosk"))continue;
            Vector diff=e.getLocation().toVector().subtract(origin.toVector());
            double vertical=Math.abs(diff.getY()), horizontal=Math.abs(diff.getX()*rightX+diff.getZ()*rightZ), depth=diff.dot(normal);
            if(vertical<1.6&&horizontal<1.6&&depth>=.35&&depth<=1.2)
                throw new IllegalArgumentException("Na tej ścianie jest już panel. Usuń go przed ponownym utworzeniem.");
        }
        String group=GROUP+UUID.randomUUID();
        List<Entity> created=new ArrayList<>();
        try{
            for(int row=0;row<3;row++)for(int col=0;col<3;col++){
                int slot=row*3+col+1;
                Location cell=origin.clone().add((col-1)*rightX,1-row,(col-1)*rightZ);
                boolean alongX=face.getModZ()!=0;
                float sx=alongX?.90f:.04f,sz=alongX?.04f:.90f;
                Location corner=cell.clone().add(normal.clone().multiply(.54)).subtract(sx/2,.45,sz/2);
                Material material=slot==8?Material.GREEN_TERRACOTTA:slot==9?Material.CYAN_TERRACOTTA:Material.BLACK_CONCRETE;
                created.add(w.spawn(corner,BlockDisplay.class,d->{
                    d.addScoreboardTag(WALL);d.addScoreboardTag(group);d.setPersistent(true);
                    d.setBlock(material.createBlockData());d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(sx,.90f,sz),new Quaternionf()));
                    d.setBrightness(new Display.Brightness(15,15));d.setViewRange(0.65f);
                }));
                Location textAt=cell.clone().add(normal.clone().multiply(.585)).add(0,-.17,0);
                textAt.setDirection(normal);
                TextDisplay main=w.spawn(textAt,TextDisplay.class,d->{
                    d.addScoreboardTag(WALL);d.addScoreboardTag(group);d.addScoreboardTag(TEXT+slot);d.setPersistent(true);
                });
                created.add(main);
                Label l=label(slot);
                created.add(PanelStyle.label(main,l.title(),l.subtitle(),WALL,group));
                Location hit=cell.clone().add(normal.clone().multiply(PanelGeometry.HIT_DEPTH)).add(0,-.42,0);
                created.add(w.spawn(hit,Interaction.class,e->{
                    e.addScoreboardTag(WALL);e.addScoreboardTag(group);e.addScoreboardTag(BUTTON+slot);e.setPersistent(true);
                    e.setInteractionWidth(PanelGeometry.HIT_WIDTH);e.setInteractionHeight(PanelGeometry.HIT_HEIGHT);e.setResponsive(true);
                }));
            }
        }catch(RuntimeException e){for(Entity entity:created)entity.remove();throw e;}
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
