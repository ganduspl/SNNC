package pl.gandus.snnc.ui;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.kyori.adventure.text.Component;

import java.util.*;

public final class Terminal {
    static final String TAG="snnc_compact";
    public static boolean compact(Entity e){return e.getScoreboardTags().contains(TAG);}
    public static boolean atm(Entity e){return e.getScoreboardTags().contains("snnc_atm_wall");}
    static Vector normal(Entity e){
        for(BlockFace f:List.of(BlockFace.NORTH,BlockFace.SOUTH,BlockFace.EAST,BlockFace.WEST))
            if(e.getScoreboardTags().contains("face_"+f))return f.getDirection();
        throw new IllegalStateException("Brak kierunku terminala");
    }
    static Location at(Entity hit,double x,double y,double z){
        Vector n=normal(hit);
        Location a=hit.getLocation().add(n.getZ()*x,y,-n.getX()*x).add(n.clone().multiply(.47+z));
        return a.setDirection(n);
    }
    public static int key(Player p,Entity hit){
        Vector n=normal(hit),dir=p.getEyeLocation().getDirection();
        Location origin=at(hit,0,0,0),eye=p.getEyeLocation();
        double dot=dir.dot(n);
        if(dot>=-.01)return 0;
        Vector delta=origin.toVector().subtract(eye.toVector());
        double t=delta.dot(n)/dot;
        if(t<=0||t>5)return 0;
        if(p.getWorld().rayTraceBlocks(eye,dir,Math.max(.001,t-.02),FluidCollisionMode.NEVER,true)!=null)return 0;
        Vector v=dir.multiply(t).subtract(delta);
        return KeyGrid.key(v.getX()*n.getZ()-v.getZ()*n.getX(),v.getY(),atm(hit));
    }
    public static void glow(Player p,Entity hit,int slot,boolean pressed){
        Location a=at(hit,KeyGrid.x(slot),KeyGrid.y(slot,atm(hit))-.072,.02);
        p.spawnParticle(Particle.REDSTONE,a,pressed?7:2,.025,.003,.025,0,
            new Particle.DustOptions(pressed?Color.LIME:Color.AQUA,.34f));
        if(pressed){
            p.playSound(a,Sound.UI_BUTTON_CLICK,.23f,1.6f);
            Location center=at(hit,KeyGrid.x(slot),KeyGrid.y(slot,atm(hit)),.006);
            for(Entity e:center.getWorld().getNearbyEntities(center,.03,.075,.03)){
                if(!(e instanceof TextDisplay label)||!compact(e))continue;
                Transformation original=label.getTransformation();
                label.setInterpolationDelay(0);label.setInterpolationDuration(1);
                label.setTransformation(new Transformation(new Vector3f(0,-.013f,0),new Quaternionf(),
                    new Vector3f(original.getScale()).mul(.89f),new Quaternionf()));
                Bukkit.getScheduler().runTaskLater(org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(Terminal.class),()->{
                    if(label.isValid()){label.setInterpolationDelay(0);label.setTransformation(original);}
                },2);
            }
        }
    }
    static Transformation size(float x,float y,float z){return new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(x,y,z),new Quaternionf());}
    static void mark(Entity e,String wall,String group){
        e.addScoreboardTag(TAG);e.addScoreboardTag(wall);e.addScoreboardTag(group);e.setPersistent(true);
        if(e instanceof Display d){d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.46f);}
    }
    public static void text(TextDisplay d,Component c,float scale){
        d.text(c);d.setBillboard(Display.Billboard.FIXED);d.setDefaultBackground(false);
        d.setBackgroundColor(Color.fromARGB(0,0,0,0));d.setShadowed(false);d.setLineWidth(220);
        d.setTransformation(size(scale,scale,scale));
    }
    static void box(List<Entity> list,Interaction hit,String wall,String group,Material mat,double x,double y,double z,float w,float h,float depth){
        boolean along=normal(hit).getZ()!=0;
        float sx=along?w:depth,sz=along?depth:w;
        Location l=at(hit,x,y,z).subtract(sx/2,h/2,sz/2);l.setYaw(0);l.setPitch(0);
        list.add(l.getWorld().spawn(l,BlockDisplay.class,d->{mark(d,wall,group);d.setBlock(mat.createBlockData());d.setTransformation(size(sx,h,sz));}));
    }
    public static void create(Player p,String wall,String group,String prefix,String title,boolean atm,java.util.function.IntFunction<Component> captions){
        var ray=p.rayTraceBlocks(7,FluidCollisionMode.NEVER);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null||ray.getHitBlockFace().getModY()!=0)
            throw new IllegalArgumentException("Wskaż pionową ścianę.");
        var block=ray.getHitBlock();BlockFace f=ray.getHitBlockFace();Vector n=f.getDirection();
        int height=atm?2:1;
        for(int j=0;j<height;j++)if(!block.getRelative(0,j,0).getType().isSolid()||!block.getRelative(0,j,0).getRelative(f).isPassable())
            throw new IllegalArgumentException("Potrzebna odsłonięta ściana 1×"+height+". Wskaż dolny blok.");
        World world=p.getWorld();
        Location base=block.getLocation().add(.5,0,.5).add(n.clone().multiply(.19));
        for(Entity e:world.getNearbyEntities(base.clone().add(0,height*.5,0),1,1.95,1)){
            if(!(e instanceof Interaction)||e.getScoreboardTags().stream().noneMatch(t->t.endsWith("_wall")||t.equals("cr_panel")))continue;
            Vector offset=e.getLocation().toVector().subtract(base.toVector());
            if(Math.abs(offset.dot(n))<.55&&Math.abs(offset.getX()*n.getZ()-offset.getZ()*n.getX())<.94&&offset.getY()<height-.01&&offset.getY()+((Interaction)e).getInteractionHeight()>.01)
                throw new IllegalArgumentException("W tym miejscu jest już terminal.");
        }
        List<Entity> list=new ArrayList<>();
        try{
            Interaction hit=world.spawn(base,Interaction.class,e->{mark(e,wall,group);e.addScoreboardTag("face_"+f);e.setInteractionWidth(.96f);e.setInteractionHeight(height);e.setResponsive(true);});
            list.add(hit);
            box(list,hit,wall,group,Material.GRAY_CONCRETE,0,height*.5,-.10,.99f,height-.01f,.14f);
            box(list,hit,wall,group,Material.BLACK_CONCRETE,0,height*.5,-.035,.95f,height-.045f,.03f);
            box(list,hit,wall,group,Material.CYAN_CONCRETE,0,height-.035,-.01,.92f,.022f,.02f);
            list.add(world.spawn(at(hit,0,height-.137,.002),TextDisplay.class,d->{mark(d,wall,group);text(d,Component.text(title,net.kyori.adventure.text.format.NamedTextColor.AQUA),.33f);}));
            if(atm){
                box(list,hit,wall,group,Material.CYAN_TERRACOTTA,0,1.62,-.01,.87f,.36f,.02f);
                box(list,hit,wall,group,Material.IRON_BLOCK,0,.105,-.01,.73f,.11f,.02f);
                box(list,hit,wall,group,Material.BLACK_CONCRETE,0,.105,.006,.61f,.045f,.014f);
            }
            for(int i=1;i<=(atm?15:9);i++){
                final int k=i;double x=KeyGrid.x(i),y=KeyGrid.y(i,atm);
                Material m=i==(atm?12:8)?Material.GREEN_TERRACOTTA:i==(atm?10:9)?Material.RED_TERRACOTTA:Material.POLISHED_DEEPSLATE;
                box(list,hit,wall,group,m,x,y,-.01,.278f,atm?.185f:.23f,.025f);
                list.add(world.spawn(at(hit,x,y-(atm?.031:.053),.007),TextDisplay.class,d->{
                    mark(d,wall,group);d.addScoreboardTag(prefix+k);text(d,captions.apply(k),atm?(k>=13?.18f:.25f):.166f);
                }));
            }
        }catch(RuntimeException ex){list.forEach(Entity::remove);throw ex;}
    }
    public static TextDisplay screen(Player p,Entity hit,org.bukkit.plugin.Plugin plugin){
        TextDisplay d=hit.getWorld().spawn(at(hit,0,1.525,.012),TextDisplay.class,e->{
            e.setPersistent(false);e.setVisibleByDefault(false);e.setBrightness(new Display.Brightness(15,15));});
        p.showEntity(plugin,d);return d;
    }
    public static void dispense(Player p,Entity hit,org.bukkit.plugin.Plugin plugin){
        ItemDisplay d=hit.getWorld().spawn(at(hit,0,.105,.04),ItemDisplay.class,e->{
            e.setVisibleByDefault(false);e.setPersistent(false);e.setItemStack(new org.bukkit.inventory.ItemStack(Material.PAPER));
            e.setTransformation(size(.27f,.04f,.16f));});
        p.showEntity(plugin,d);
        Bukkit.getScheduler().runTaskLater(plugin,()->{if(d.isValid()){
            d.setInterpolationDelay(0);d.setInterpolationDuration(6);
            d.setTransformation(new Transformation(new Vector3f(0,-.045f,.13f),new Quaternionf(),new Vector3f(.32f,.16f,.14f),new Quaternionf()));
        }},2);
        Bukkit.getScheduler().runTaskLater(plugin,d::remove,15);
    }
}
