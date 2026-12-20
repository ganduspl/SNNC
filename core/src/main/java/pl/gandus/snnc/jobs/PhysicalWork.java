package pl.gandus.snnc.jobs;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;

/** Private, temporary scenery: no world blocks are replaced and no drops can be picked up. */
final class PhysicalWork {
    enum Kind { LITTER, ORE, CRATE }
    static final class Node {
        final Location location; final Material material; final int index;
        final List<Entity> visuals=new ArrayList<>(); Interaction hit;
        Node(Location location,Material material,int index){this.location=location;this.material=material;this.index=index;}
        void clear(){visuals.forEach(Entity::remove);visuals.clear();hit=null;}
    }
    private final Kind kind;
    private final List<Node> nodes=new ArrayList<>();
    private boolean initialized;private WorkProgress progress;
    PhysicalWork(Kind kind){this.kind=kind;}
    int total(){return nodes.size();}
    int remaining(){return progress==null?0:progress.remaining();}
    boolean ready(){return initialized;}
    static Material ore(Material m){return switch(m){
        case COAL->Material.COAL_ORE;case DIAMOND->Material.DIAMOND_ORE;case RAW_IRON,IRON_INGOT->Material.IRON_ORE;
        case RAW_COPPER,COPPER_INGOT->Material.COPPER_ORE;case RAW_GOLD,GOLD_INGOT->Material.GOLD_ORE;
        case EMERALD->Material.EMERALD_ORE;case REDSTONE->Material.REDSTONE_ORE;case LAPIS_LAZULI->Material.LAPIS_ORE;
        default->m.isBlock()?m:Material.STONE;};}
    private boolean loaded(Location l){return l.getWorld().isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4);}
    void update(JavaPlugin plugin,Player owner,Location center,Material product){
        if(!center.getWorld().equals(owner.getWorld())||center.distanceSquared(owner.getLocation())>18*18){clear();return;}
        if(!initialized){
            List<Location> spots=new ArrayList<>();
            for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
                if(dx==0&&dz==0)continue;
                int x=center.getBlockX()+dx,z=center.getBlockZ()+dz;World w=center.getWorld();
                if(!w.isChunkLoaded(x>>4,z>>4))continue;
                for(int dy:new int[]{0,-1,1,-2,2,-3}){
                    int y=center.getBlockY()+dy;
                    if(y<=w.getMinHeight()||y+1>=w.getMaxHeight())continue;
                    if(w.getBlockAt(x,y-1,z).getType().isSolid()&&w.getBlockAt(x,y,z).isPassable()&&w.getBlockAt(x,y+1,z).isPassable()&&!w.getBlockAt(x,y,z).isLiquid()&&!w.getBlockAt(x,y+1,z).isLiquid()){
                        spots.add(new Location(w,x+.5,y+.025,z+.5));break;
                    }
                }
            }
            spots.sort(Comparator.comparingDouble(l->l.distanceSquared(center)));
            int count=kind==Kind.LITTER?6:kind==Kind.ORE?3:3;
            if(spots.size()<count)return;
            Collections.shuffle(spots.subList(0,Math.min(spots.size(),count*3)));
            Material[] trash={Material.PAPER,Material.GLASS_BOTTLE,Material.ROTTEN_FLESH,Material.BOWL,Material.BONE,Material.STRING};
            for(int i=0;i<count;i++)nodes.add(new Node(spots.get(i),kind==Kind.LITTER?trash[i]:kind==Kind.ORE?ore(product):Material.CHEST,i));
            progress=new WorkProgress(count,kind==Kind.ORE?3:1);initialized=true;
        }
        for(Node n:nodes){
            if(progress.left(n.index)<=0||!loaded(n.location))continue;
            if(n.hit!=null&&n.hit.isValid()&&n.visuals.stream().allMatch(Entity::isValid))continue;
            n.clear();spawn(plugin,owner,n);
        }
    }
    private static void privateEntity(JavaPlugin plugin,Player p,Entity e){e.setVisibleByDefault(false);e.setPersistent(false);}
    private void spawn(JavaPlugin plugin,Player p,Node n){
        Location at=n.location;World w=at.getWorld();
        try{
            if(kind==Kind.ORE){
                n.visuals.add(w.spawn(at.clone().add(-.43,0,-.43),BlockDisplay.class,d->{
                    privateEntity(plugin,p,d);d.setBlock(n.material.createBlockData());d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(.86f),new Quaternionf()));d.setBrightness(new Display.Brightness(10,10));
                }));
            }else{
                boolean litter=kind==Kind.LITTER;
                n.visuals.add(w.spawn(at.clone().add(0,litter?.12:.42,0),ItemDisplay.class,d->{
                    privateEntity(plugin,p,d);d.setItemStack(new ItemStack(n.material));d.setBillboard(Display.Billboard.FIXED);
                    d.setItemDisplayTransform(litter?ItemDisplay.ItemDisplayTransform.GROUND:ItemDisplay.ItemDisplayTransform.FIXED);
                    d.setTransformation(new Transformation(new Vector3f(),new Quaternionf().rotateX(litter?1.57f:0).rotateY((float)(at.getX()%3)),new Vector3f(litter?.85f:1.45f),new Quaternionf()));
                    d.setBrightness(new Display.Brightness(12,12));
                }));
            }
            n.hit=w.spawn(at,Interaction.class,d->{privateEntity(plugin,p,d);d.setInteractionWidth(kind==Kind.LITTER?.65f:.9f);d.setInteractionHeight(kind==Kind.LITTER?.28f:.85f);d.setResponsive(true);});
            n.visuals.add(n.hit);for(Entity e:n.visuals)p.showEntity(plugin,e);
        }catch(RuntimeException e){n.clear();throw e;}
    }
    boolean owns(Entity e){return nodes.stream().anyMatch(n->n.hit!=null&&n.hit.equals(e));}
    boolean hit(Player p,Entity entity){
        for(Node n:nodes)if(progress.left(n.index)>0&&n.hit!=null&&n.hit.equals(entity)&&n.location.getWorld().equals(p.getWorld())&&n.location.distanceSquared(p.getLocation())<=25){
            if(!progress.hit(n.index))return false;Location effect=n.location.clone().add(0,.35,0);
            p.playSound(effect,kind==Kind.ORE?Sound.BLOCK_STONE_BREAK:kind==Kind.LITTER?Sound.ITEM_BRUSH_BRUSHING_GENERIC:Sound.BLOCK_CHEST_OPEN,.5f,1f);
            if(kind==Kind.ORE)p.spawnParticle(Particle.BLOCK_CRACK,effect,12,.3,.3,.3,.02,n.material.createBlockData());
            else p.spawnParticle(Particle.CLOUD,effect,5,.25,.12,.25,.02);
            if(progress.left(n.index)==0){
                n.clear();
                p.spawnParticle(Particle.VILLAGER_HAPPY,effect,5,.2,.13,.2,0);
                p.playSound(effect,Sound.BLOCK_NOTE_BLOCK_PLING,.28f,1.1f+.12f*(total()-remaining()));
            }
            else if(kind==Kind.ORE)for(Entity visual:n.visuals)if(visual instanceof BlockDisplay d){
                float scale=.56f+.10f*progress.left(n.index);
                float inset=(.86f-scale)/2;
                d.setInterpolationDelay(0);d.setInterpolationDuration(3);
                d.setTransformation(new Transformation(new Vector3f(inset,0,inset),new Quaternionf(),new Vector3f(scale),new Quaternionf()));
            }
            return true;
        }
        return false;
    }
    void clear(){nodes.forEach(Node::clear);}
}
