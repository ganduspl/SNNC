package pl.gandus.snnc.casino;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import java.util.*;
import static pl.gandus.snnc.casino.CasinoMath.Game;

final class CasinoVisual {
    static final String STATUS="status", BALL="ball", RANK="rank";
    static final LegacyComponentSerializer COLORS=LegacyComponentSerializer.legacySection();
    record Spec(UUID id,Game game,World world,double x,double y,double z,int dx,int dz){
        Location base(){return new Location(world,x,y,z);}
        Location local(double right,double forward,double height){
            return new Location(world,x-dz*right+dx*forward,y+height,z+dx*right+dz*forward);
        }
        Location tile(int i){return local(i%5-2,2-i/5,0);}
    }
    record Data(UUID id,String role,String info){}
    private final NamespacedKey id,role,info;
    CasinoVisual(JavaPlugin p){id=new NamespacedKey(p,"casino_id");role=new NamespacedKey(p,"casino_role");info=new NamespacedKey(p,"casino_info");}
    Data data(Entity e){
        var c=e.getPersistentDataContainer();
        if(!c.has(id,PersistentDataType.STRING)||!c.has(role,PersistentDataType.STRING)||!c.has(info,PersistentDataType.STRING))return null;
        try{return new Data(UUID.fromString(c.get(id,PersistentDataType.STRING)),c.get(role,PersistentDataType.STRING),c.get(info,PersistentDataType.STRING));}
        catch(IllegalArgumentException ex){return null;}
    }
    private void mark(Entity e,UUID group,String r,String description){
        var c=e.getPersistentDataContainer();
        c.set(id,PersistentDataType.STRING,group.toString());c.set(role,PersistentDataType.STRING,r);c.set(info,PersistentDataType.STRING,description);
        e.addScoreboardTag("snnc_casino");e.setPersistent(true);
    }
    private String encode(Spec s){return s.game.name()+","+s.x+","+s.y+","+s.z+","+s.dx+","+s.dz;}
    Spec decode(Entity e,Data d){
        try{
            String[] a=d.info.split(",");if(a.length!=6)return null;
            double x=Double.parseDouble(a[1]),y=Double.parseDouble(a[2]),z=Double.parseDouble(a[3]);
            int dx=Integer.parseInt(a[4]),dz=Integer.parseInt(a[5]);
            if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||Math.abs(dx)+Math.abs(dz)!=1)return null;
            return new Spec(d.id,Game.parse(a[0]),e.getWorld(),x,y,z,dx,dz);
        }catch(RuntimeException ex){return null;}
    }
    private void transform(Display d,float x,float y,float z){d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(x,y,z),new Quaternionf()));}
    private BlockDisplay block(Spec spec,Location at,Material material,float x,float y,float z,String r){
        return spec.world.spawn(at.clone().subtract(x/2,0,z/2),BlockDisplay.class,d->{
            mark(d,spec.id,r,encode(spec));d.setBlock(material.createBlockData());transform(d,x,y,z);
            d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.7f);
        });
    }
    static void text(TextDisplay d,String value){d.text(COLORS.deserialize(value));}
    private void format(TextDisplay d,String value,float scale,Display.Billboard billboard){
        text(d,value);d.setBillboard(billboard);d.setAlignment(TextDisplay.TextAlignment.CENTER);d.setDefaultBackground(false);
        d.setBackgroundColor(Color.fromARGB(0,0,0,0));d.setSeeThrough(false);d.setShadowed(true);d.setBrightness(new Display.Brightness(15,15));
        d.setLineWidth(240);d.setViewRange(.8f);transform(d,scale,scale,scale);
    }
    private TextDisplay label(Spec spec,Location at,String value,float scale,String r){
        return spec.world.spawn(at,TextDisplay.class,d->{mark(d,spec.id,r,encode(spec));format(d,value,scale,Display.Billboard.CENTER);});
    }
    static String label(Game g,int slot){
        if(slot>=20)return switch(slot){case 20->"§b−10";case 21->"§b+10";case 22->"§b+100";case 23->"§7RESET";case 24->"§a§lPOSTAW";default->"";};
        if(g==Game.MINES&&slot<15&&slot%5>=1&&slot%5<=3)return "§b?";
        if(g==Game.SLOTS&&slot>=6&&slot<=8)return "§b◆";
        if(g==Game.DICE&&(slot==6||slot==8))return "§b?";
        if(g==Game.BLACKJACK&&slot>=0&&slot<10)return slot<5?"§7·":"§b·";
        if(g==Game.CRASH&&slot==7)return "§b×1.00";
        if(slot<15)return "";
        return switch(g){
            case ROULETTE->switch(slot){case 15->"§cCZERWONE";case 16->"§fCZARNE";case 17->"§aZERO";case 18->"§bNUM −";case 19->"§bNUM +";default->"";};
            case DICE->switch(slot){case 15->"§b2–6";case 16->"§b8–12";case 17->"§e7";default->"";};
            case BLACKJACK->switch(slot){case 15->"§bDOBIERZ";case 16->"§aPASUJ";default->"";};
            case MINES,CRASH->slot==17?"§a§lODBIERZ":"";
            default->"";
        };
    }
    static boolean button(Game g,int slot){
        if(slot>=20)return true;
        if(g==Game.MINES&&slot<15&&slot%5>=1&&slot%5<=3)return true;
        return switch(g){case ROULETTE->slot>=15;case DICE->slot>=15&&slot<=17;case BLACKJACK->slot==15||slot==16;case MINES,CRASH->slot==17;default->false;};
    }
    static Material material(Game g,int slot){
        if(slot>=20)return slot==24?Material.GREEN_CONCRETE:slot==23?Material.GRAY_CONCRETE:Material.CYAN_TERRACOTTA;
        if(g==Game.ROULETTE&&slot>=15)return switch(slot){case 15->Material.RED_CONCRETE;case 16->Material.BLACK_CONCRETE;case 17->Material.GREEN_CONCRETE;default->Material.CYAN_TERRACOTTA;};
        if(g==Game.BLACKJACK&&slot<10)return Material.GREEN_TERRACOTTA;
        if(g==Game.CRASH&&slot==7)return Material.CYAN_TERRACOTTA;
        if(button(g,slot))return g==Game.MINES&&slot<15?Material.BLUE_TERRACOTTA:slot==17?Material.GREEN_TERRACOTTA:Material.CYAN_TERRACOTTA;
        return Material.GRAY_CONCRETE;
    }
    static Block target(Player p,boolean floor){
        RayTraceResult ray=p.rayTraceBlocks(8,FluidCollisionMode.NEVER);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null)throw new IllegalArgumentException("Spójrz na blok z odległości do 8 kratek.");
        if(floor&&ray.getHitBlockFace()!=BlockFace.UP)throw new IllegalArgumentException("Spójrz na górną powierzchnię środkowego bloku.");
        return ray.getHitBlock();
    }
    Spec spec(Player p,Game game){
        Block b=target(p,true);BlockFace facing=p.getFacing();
        if(!Set.of(BlockFace.NORTH,BlockFace.SOUTH,BlockFace.EAST,BlockFace.WEST).contains(facing))facing=BlockFace.SOUTH;
        Spec s=new Spec(UUID.randomUUID(),game,b.getWorld(),b.getX()+.5,b.getY()+1.015,b.getZ()+.5,facing.getModX(),facing.getModZ());
        for(int i=0;i<25;i++){
            Location loc=s.tile(i);Block surface=loc.clone().subtract(0,.1,0).getBlock();
            if(!surface.getType().isSolid()||!surface.getRelative(BlockFace.UP).isPassable()||!surface.getRelative(0,2,0).isPassable())
                throw new IllegalArgumentException("Potrzebna pełna, wolna podłoga 5×5 i 2 bloki wolnego miejsca nad nią.");
            if(!s.world.isChunkLoaded(loc.getBlockX()>>4,loc.getBlockZ()>>4))throw new IllegalArgumentException("Podejdź bliżej, aby wczytać cały obszar.");
        }
        for(Entity e:s.world.getNearbyEntities(s.base(),2.9,2,2.9))if(data(e)!=null)throw new IllegalArgumentException("W tym miejscu jest już element kasyna.");
        return s;
    }
    List<Entity> create(Spec s){
        List<Entity> result=new ArrayList<>();
        try{
            for(int i=0;i<25;i++){
                Location at=s.tile(i);result.add(block(s,at,material(s.game,i),.94f,.065f,.94f,"tile"+i));
                String value=label(s.game,i);
                if(!value.isEmpty())result.add(label(s,at.clone().add(0,.13,0),value,.43f,"label"+i));
                if(button(s.game,i)){
                    final int slot=i;
                    result.add(s.world.spawn(at.clone().add(0,-.02,0),Interaction.class,d->{
                        mark(d,s.id,"button"+slot,encode(s));d.setInteractionWidth(.90f);d.setInteractionHeight(.20f);d.setResponsive(true);
                    }));
                }
            }
            result.add(label(s,s.local(0,1.8,1.12),"§b§l"+s.game.title+"\n§7Wybierz stawkę i kliknij POSTAW",.75f,STATUS));
            if(s.game==Game.ROULETTE){
                for(int i=0;i<37;i++){
                    int n=CasinoMath.WHEEL[i];double a=2*Math.PI*i/37;
                    result.add(block(s,s.local(Math.cos(a)*1.23,1+Math.sin(a)*1.23,.075),n==0?Material.LIME_CONCRETE:CasinoMath.red(n)?Material.RED_CONCRETE:Material.BLACK_CONCRETE,.17f,.07f,.17f,"ring"+i));
                }
                result.add(block(s,s.local(1.23,1,.20),Material.QUARTZ_BLOCK,.15f,.15f,.15f,BALL));
            }
            return result;
        }catch(RuntimeException ex){result.forEach(Entity::remove);throw ex;}
    }
    void ball(BlockDisplay ball,Spec s,double index){
        if(ball==null||!ball.isValid())return;
        double a=index*2*Math.PI/37;
        Location l=s.local(Math.cos(a)*1.23,1+Math.sin(a)*1.23,.20).subtract(.075,0,.075);
        Location origin=ball.getLocation();
        ball.setInterpolationDuration(2);ball.setInterpolationDelay(0);
        ball.setTransformation(new Transformation(new Vector3f((float)(l.getX()-origin.getX()),(float)(l.getY()-origin.getY()),(float)(l.getZ()-origin.getZ())),new Quaternionf(),new Vector3f(.15f,.15f,.15f),new Quaternionf()));
    }
    TextDisplay createRank(Player p,Game game){
        RayTraceResult r=p.rayTraceBlocks(8,FluidCollisionMode.NEVER);
        if(r==null||r.getHitBlock()==null||r.getHitBlockFace()==null||r.getHitBlockFace().getModY()!=0)
            throw new IllegalArgumentException("Spójrz na środek pionowej ściany.");
        Location pos=r.getHitBlock().getLocation().add(.5,-.4,.5).add(r.getHitBlockFace().getDirection().multiply(.57));
        pos.setDirection(r.getHitBlockFace().getDirection());
        for(Entity e:pos.getWorld().getNearbyEntities(pos,1,1,1))if(data(e)!=null)throw new IllegalArgumentException("W tym miejscu jest już element kasyna.");
        UUID group=UUID.randomUUID();
        return pos.getWorld().spawn(pos,TextDisplay.class,d->{
            mark(d,group,RANK,game==null?"all":game.name());format(d,"§bRanking",.92f,Display.Billboard.FIXED);
        });
    }
}
