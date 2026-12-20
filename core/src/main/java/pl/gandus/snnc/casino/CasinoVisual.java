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
    record Spec(UUID id,Game game,World world,double x,double y,double z,int dx,int dz,CasinoLayout layout,boolean wall,boolean model,boolean compact){
        float u(){return compact?(wall&&!model&&game==Game.SLOTS?.31f:layout.across(wall)):1;}
        float v(){return compact?(wall&&!model&&game==Game.SLOTS?.31f:layout.along(wall)):1;}
        float depth(){return compact&&wall?.78f:1;}
        float font(){return Math.min(u(),v());}
        float sx(){return dx==0?u():wall?depth():v();}
        float sz(){return dz==0?u():wall?depth():v();}
        float sy(){return wall?v():1;}
        
        boolean cabinet(){return model&&game==Game.SLOTS&&wall;}
        float pitch(){return CasinoLayout.pitch(model,wall);}
        String description(){
            if(compact)return switch(game){
                case SLOTS->cabinet()?"automat 1×1":"panel 1×1";
                case ROULETTE->"stół 4×3";case BLACKJACK->"stół 3×2";case DICE->"stół 2×2";
                case CRASH->wall?"monitor 1,5×1,5":"terminal 1×1";case MINES->"terminal 1×1";
            };
            return cabinet()?"automat 3×1":wall&&model?"panel 2×2":layout.dimensions()+(wall?" (ściana)":" (stół)");}
        Location base(){return new Location(world,x,y,z);}
        Location local(double right,double forward,double height){
            CasinoLayout.Point pos=CasinoLayout.local(x,y,z,dx,dz,wall,right*u(),forward*v(),height*depth());
            return new Location(world,pos.x(),pos.y(),pos.z());
        }
        Location cell(int i){return local(layout.right(i)*pitch(),layout.forward(i)*pitch(),0);}
        boolean singlePanel(){return compact&&((wall&&game!=Game.CRASH)||(!wall&&(game==Game.MINES||game==Game.CRASH)));}
        int aimed(Player player){
            Location eye=player.getEyeLocation();
            var dir=eye.getDirection();
            var normal=face().getDirection();
            double dot=dir.dot(normal);
            if(dot>=-.01)return -1;
            var diff=outward(base(),wall?.071*depth():.088).toVector().subtract(eye.toVector());
            double distance=diff.dot(normal)/dot;
            if(distance<=0||distance>5.5||world.rayTraceBlocks(eye,dir,Math.max(.001,distance-.02),FluidCollisionMode.NEVER,true)!=null)return -1;
            var d=dir.multiply(distance).subtract(diff);
            return layout.buttonAt(-dz*d.getX()+dx*d.getZ(),wall?d.getY():dx*d.getX()+dz*d.getZ(),pitch()*u(),pitch()*v());
        }
        Location tile(int logical){int index=layout.index(logical);return index<0?null:cell(index);}
        Location outward(Location at,double depth){return wall?at.clone().add(-dx*depth,0,-dz*depth):at.clone().add(0,depth,0);}
        BlockFace face(){return !wall?BlockFace.UP:dx==1?BlockFace.WEST:dx==-1?BlockFace.EAST:dz==1?BlockFace.NORTH:BlockFace.SOUTH;}
        Block support(int index){
            if(compact&&cabinet())return base().subtract(0,1.08,0).getBlock();
            if(cabinet())return local(layout.right(index),-1.6,-.40).getBlock();
            return outward(cell(index),model&&!wall?-1.03:-.1).getBlock();
        }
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
    private String encode(Spec s){return s.game.name()+","+s.x+","+s.y+","+s.z+","+s.dx+","+s.dz+","+s.layout.name()+","+s.wall+","+s.model+","+s.compact;}
    Spec decode(Entity e,Data d){
        try{
            String[] a=d.info.split(",");if(a.length!=6&&a.length!=8&&a.length!=9&&a.length!=10)return null;
            double x=Double.parseDouble(a[1]),y=Double.parseDouble(a[2]),z=Double.parseDouble(a[3]);
            int dx=Integer.parseInt(a[4]),dz=Integer.parseInt(a[5]);
            if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||Math.abs(dx)+Math.abs(dz)!=1)return null;
            Game g=Game.parse(a[0]);CasinoLayout layout=a.length==6?CasinoLayout.LEGACY:CasinoLayout.valueOf(a[6]);
            boolean wall=a.length>=8&&Boolean.parseBoolean(a[7]);
            if(layout!=CasinoLayout.LEGACY&&layout!=CasinoLayout.modern(g)||wall&&(layout==CasinoLayout.LEGACY||!CasinoLayout.supportsWall(g)))return null;
            return new Spec(d.id,g,e.getWorld(),x,y,z,dx,dz,layout,wall,a.length>=9&&Boolean.parseBoolean(a[8]),a.length==10&&Boolean.parseBoolean(a[9]));
        }catch(RuntimeException ex){return null;}
    }
    private void transform(Display d,float x,float y,float z){d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(x,y,z),new Quaternionf()));}
    private BlockDisplay block(Spec spec,Location at,Material material,float x,float y,float z,String r){
        float w=x*spec.sx(),h=y*spec.sy(),l=z*spec.sz();
        return spec.world.spawn(at.clone().subtract(w/2,0,l/2),BlockDisplay.class,d->{
            mark(d,spec.id,r,encode(spec));d.setBlock(material.createBlockData());transform(d,w,h,l);
            d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.7f);
        });
    }
    static void text(TextDisplay d,String value){d.text(COLORS.deserialize(value));}
    private void format(TextDisplay d,String value,float scale,Display.Billboard billboard){
        text(d,value);d.setBillboard(billboard);d.setAlignment(TextDisplay.TextAlignment.CENTER);d.setDefaultBackground(false);
        d.setBackgroundColor(Color.fromARGB(185,18,16,14));d.setSeeThrough(false);d.setShadowed(true);d.setBrightness(new Display.Brightness(15,15));
        d.setLineWidth(240);d.setViewRange(.8f);transform(d,scale,scale,scale);
    }
    private TextDisplay label(Spec spec,Location at,String value,float scale,String r){
        return spec.world.spawn(at,TextDisplay.class,d->{mark(d,spec.id,r,encode(spec));format(d,value,scale,Display.Billboard.CENTER);});
    }
    static String label(Game g,int slot){
        if(slot>=20)return switch(slot){case 20->"§f−10";case 21->"§6+10";case 22->"§6+100";case 23->"§7RESET";case 24->"§a§lPOSTAW";default->"";};
        if(g==Game.MINES&&slot<15&&slot%5>=1&&slot%5<=3)return "§f?";
        if(g==Game.SLOTS&&slot>=6&&slot<=8)return "§6◆";
        if(g==Game.DICE&&(slot==6||slot==8))return "§f?";
        if(g==Game.BLACKJACK&&slot>=0&&slot<10)return slot<5?"§7·":"§6·";
        if(g==Game.CRASH&&slot==7)return "§6×1.00";
        if(slot<15)return "";
        return switch(g){
            case ROULETTE->switch(slot){case 15->"§cCZERWONE";case 16->"§fCZARNE";case 17->"§aZERO";case 18->"§fNUM −";case 19->"§fNUM +";default->"";};
            case DICE->switch(slot){case 15->"§f2–6";case 16->"§f8–12";case 17->"§e7";default->"";};
            case BLACKJACK->switch(slot){case 15->"§fDOBIERZ";case 16->"§aPASUJ";default->"";};
            case MINES,CRASH->slot==17?"§a§lODBIERZ":"";
            default->"";
        };
    }
    static boolean button(Game g,int slot){
        if(slot>=20&&slot<=24)return true;
        if(slot>=25||slot<0)return false;
        if(g==Game.MINES&&slot<15&&slot%5>=1&&slot%5<=3)return true;
        return switch(g){case ROULETTE->slot>=15;case DICE->slot>=15&&slot<=17;case BLACKJACK->slot==15||slot==16;case MINES,CRASH->slot==17;default->false;};
    }
    static Material material(Game g,int slot){
        if(slot>=25)return Material.BLACK_CONCRETE;
        if(slot>=20)return slot==24?Material.GREEN_CONCRETE:slot==23?Material.GRAY_CONCRETE:Material.ORANGE_TERRACOTTA;
        if(g==Game.ROULETTE&&slot>=15)return switch(slot){case 15->Material.RED_CONCRETE;case 16->Material.BLACK_CONCRETE;case 17->Material.GREEN_CONCRETE;default->Material.ORANGE_TERRACOTTA;};
        if(g==Game.BLACKJACK&&slot<10)return Material.GREEN_TERRACOTTA;
        if(g==Game.CRASH&&slot==7)return Material.ORANGE_TERRACOTTA;
        if(button(g,slot))return g==Game.MINES&&slot<15?Material.POLISHED_DEEPSLATE:slot==17?Material.GREEN_TERRACOTTA:Material.ORANGE_TERRACOTTA;
        if(g==Game.ROULETTE)return Material.GREEN_TERRACOTTA;
        if(g==Game.SLOTS)return Material.SMOOTH_QUARTZ;
        if(g==Game.DICE)return Material.POLISHED_DEEPSLATE;
        return Material.GRAY_CONCRETE;
    }
    static Block target(Player p,boolean floor){
        RayTraceResult ray=p.rayTraceBlocks(8,FluidCollisionMode.NEVER);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null)throw new IllegalArgumentException("Spójrz na blok z odległości do 8 kratek.");
        if(floor&&ray.getHitBlockFace()!=BlockFace.UP)throw new IllegalArgumentException("Spójrz na górną powierzchnię środkowego bloku.");
        return ray.getHitBlock();
    }
    Spec spec(Player p,Game game,String orientation){
        RayTraceResult ray=p.rayTraceBlocks(8,FluidCollisionMode.NEVER);
        if(ray==null||ray.getHitBlock()==null||ray.getHitBlockFace()==null)throw new IllegalArgumentException("Spójrz na blok z odległości do 8 kratek.");
        Block b=ray.getHitBlock();BlockFace side=ray.getHitBlockFace();
        boolean wall=side.getModY()==0;
        if(!Set.of("auto","floor","wall").contains(orientation))throw new IllegalArgumentException("Tryby: floor lub wall.");
        if(side==BlockFace.DOWN||orientation.equals("floor")&&side!=BlockFace.UP||orientation.equals("wall")&&!wall)
            throw new IllegalArgumentException("Wskaż górę podłogi (floor) lub pionową ścianę (wall).");
        if(wall&&!CasinoLayout.supportsWall(game))throw new IllegalArgumentException("Ta maszyna wymaga poziomego stołu.");
        BlockFace facing=wall?side.getOppositeFace():p.getFacing();
        if(!Set.of(BlockFace.NORTH,BlockFace.SOUTH,BlockFace.EAST,BlockFace.WEST).contains(facing))facing=BlockFace.SOUTH;
        Location base=b.getLocation().add(.5,.5,.5);
        if(wall)base.add(side.getDirection().multiply(.515));else base.add(0,.515,0);
        boolean standing=!wall&&game==Game.SLOTS;
        boolean model=!wall||game==Game.CRASH;
        if(wall&&game==Game.CRASH){
            CasinoLayout.Point anchor=CasinoLayout.compactAnchor(base.getX(),base.getY(),base.getZ(),facing.getModX(),facing.getModZ());
            base=new Location(b.getWorld(),anchor.x(),anchor.y(),anchor.z());
        }
        if(!wall&&(game==Game.ROULETTE||game==Game.DICE))base.add(-.5*facing.getModZ(),0,.5*facing.getModX());
        if(!wall&&game==Game.DICE)base.add(.26*facing.getModX(),0,.26*facing.getModZ());
        if(!wall&&game==Game.BLACKJACK)base.add(.5*facing.getModX(),0,.5*facing.getModZ());
        if(standing)base.add(-.31*facing.getModX(),1.53*.645,-.31*facing.getModZ());
        else if(!wall)base.add(0,.92,0);
        Spec s=new Spec(UUID.randomUUID(),game,b.getWorld(),base.getX(),base.getY(),base.getZ(),
            facing.getModX(),facing.getModZ(),CasinoLayout.modern(game),wall||standing,model,true);
        Set<Block> occupied=new HashSet<>();
        for(int i=0;i<s.layout.size();i++){
            Location loc=s.cell(i);
            if(!s.world.isChunkLoaded(loc.getBlockX()>>4,loc.getBlockZ()>>4))throw new IllegalArgumentException("Podejdź bliżej, aby wczytać cały obszar.");
            Block surface=s.support(i);
            if(!s.world.isChunkLoaded(surface.getX()>>4,surface.getZ()>>4))throw new IllegalArgumentException("Wczytaj cały obszar.");
            if(!surface.getType().isSolid()||!surface.getRelative(standing?BlockFace.UP:s.face()).isPassable()
                    ||(!wall&&(!surface.getRelative(0,2,0).isPassable())))
                throw new IllegalArgumentException("Potrzebna pełna, wolna powierzchnia "+s.description()+".");
            occupied.add(surface);
        }
        Set<UUID> checked=new HashSet<>();
        for(Entity e:s.world.getNearbyEntities(s.base(),4,4,4)){
            Data d=data(e);if(d==null||!checked.add(d.id))continue;
            Spec other=decode(e,d);
            if(other!=null){
                for(int i=0;i<other.layout.size();i++)if(occupied.contains(other.support(i)))
                    throw new IllegalArgumentException("Ta powierzchnia zachodzi na istniejącą maszynę.");
            }else if(d.role.equals(RANK)){
                for(int i=0;i<s.layout.size();i++)if(e.getLocation().distanceSquared(s.cell(i))<1)
                    throw new IllegalArgumentException("W tym miejscu jest już ranking.");
            }
        }
        return s;
    }
    private BlockDisplay tileBlock(Spec s,Location at,Material material,String role){
        if(!s.wall)return block(s,at,material,.94f,.065f,.94f,role);
        float side=.94f*s.pitch();
        float sx=s.dx!=0?.065f:side,sz=s.dz!=0?.065f:side;
        Location bottom=s.outward(at,.0325*s.depth()).add(0,-side*s.sy()/2,0);
        return block(s,bottom,material,sx,side,sz,role);
    }
    private TextDisplay panelLabel(Spec s,Location at,String value,float scale,String role){
        if(!s.wall){
            if(s.compact&&!role.equals(STATUS)&&s.game!=Game.DICE){
                at.setDirection(new org.bukkit.util.Vector(-s.dx,0,-s.dz));at.setPitch(-90);
                at.add(s.dx*(-.04*s.font()),0,s.dz*(-.04*s.font()));
                return s.world.spawn(at,TextDisplay.class,d->{
                    mark(d,s.id,role,encode(s));format(d,value,scale*s.font(),Display.Billboard.FIXED);
                });
            }
            return label(s,at,value,scale*s.font(),role);
        }
        at.setDirection(s.face().getDirection());
        return s.world.spawn(at,TextDisplay.class,d->{
            mark(d,s.id,role,encode(s));format(d,value,scale*s.font(),Display.Billboard.FIXED);
        });
    }
    // Dimensions use player-relative axes. y is the lower edge, depth points towards the player.
    private void part(Spec s,List<Entity> out,Material mat,double right,double y,double depth,float w,float h,float len){
        Location at=s.wall?s.local(right,y,depth):s.local(right,-depth,y);
        out.add(block(s,at,mat,s.dx==0?w:len,h,s.dx==0?len:w,"frame"+out.size()));
    }
    private void furniture(Spec s,List<Entity> out){
        Material dark=Material.BLACK_CONCRETE, trim=Material.ORANGE_CONCRETE;
        Material brass=Material.GOLD_BLOCK, wood=Material.DARK_OAK_PLANKS;
        if(s.wall){
            if(s.cabinet()){
                part(s,out,dark,0,-1.53,-.42,2.06f,2.52f,.83f);
                part(s,out,Material.POLISHED_BLACKSTONE,0,-1.53,-.4,2.21f,.14f,.95f);
                part(s,out,trim,0,-1.05,-.36,2.12f,.085f,.91f);
                part(s,out,dark,0,.98,-.38,2.2f,.43f,.94f);
                part(s,out,trim,0,1.39,-.37,2.22f,.055f,.95f);
                part(s,out,Material.IRON_BLOCK,0,-1.36,.018,.72f,.16f,.06f);
                part(s,out,dark,0,-1.32,.055,.61f,.07f,.03f);
                part(s,out,Material.IRON_BLOCK,1.00,-.38,.05,.28f,.22f,.22f);
                part(s,out,brass,1.00,-.23,.11,.065f,.83f,.065f);
                part(s,out,trim,1.00,.55,.11,.21f,.21f,.21f);
            }
            for(int sign:new int[]{-1,1}){
                part(s,out,trim,sign*.969,-.94,.04,.055f,1.88f,.075f);
                part(s,out,brass,0,sign*.93-.022,.04,1.98f,.044f,.07f);
            }
            return;
        }
        float w=s.layout.width,len=s.layout.rows;
        double center=s.layout.rows%2==0?-.5:0;
        part(s,out,wood,0,-.22,center,w,.21f,len);
        part(s,out,trim,0,-.105,center,w+.01f,.045f,len+.01f);
        part(s,out,Material.GREEN_TERRACOTTA,0,-.016,center,w,.016f,len);
        for(int sign:new int[]{-1,1}){
            part(s,out,wood,sign*(w/2-.04),0,center,.08f,.105f,len);
            part(s,out,wood,0,0,center+sign*(len/2-.04),w-.16f,.105f,.08f);
            for(int back:new int[]{-1,1}){
                double x=sign*(w/2-.38),z=center+back*(len/2-.38);
                part(s,out,Material.POLISHED_BLACKSTONE,x,-.92,z,.33f,.71f,.33f);
                part(s,out,brass,x,-.88,z,.35f,.07f,.35f);
            }
        }
        if(s.game==Game.ROULETTE){
            part(s,out,wood,0,.15,-1,.86f,.095f,.86f);
            part(s,out,brass,0,.245,-1,.19f,.32f,.19f);
            part(s,out,brass,0,.49,-1,.78f,.07f,.07f);
            part(s,out,brass,0,.49,-1,.07f,.07f,.78f);
        }else if(s.game==Game.BLACKJACK){
            for(int stack=0;stack<3;stack++){
                for(int i=0;i<stack+2;i++)part(s,out,i%2==0?Material.SMOOTH_QUARTZ:trim,
                    -2.32+stack*.21,.07+i*.04,-1.27,.18f,.04f,.18f);
            }
            part(s,out,Material.QUARTZ_BLOCK,1.28,.07,-1.27,.31f,.12f,.40f);
            part(s,out,dark,1.28,.19,-1.27,.29f,.015f,.38f);
        }
    }
    List<Entity> create(Spec s){
        List<Entity> result=new ArrayList<>();
        try{
            if(s.model)furniture(s,result);
            if(s.singlePanel()){
                float width=s.layout.width*s.pitch()*s.u();
                float height=s.layout.rows*s.pitch()*s.v();
                Location panel=s.wall?s.outward(s.base(),.075-width/2).subtract(0,height/2,0):s.base();
                result.add(s.world.spawn(panel,Interaction.class,h->{
                    mark(h,s.id,"buttonGrid",encode(s));h.setInteractionWidth(width);
                    h.setInteractionHeight(s.wall?height:.10f);h.setResponsive(true);
                }));
            }
            if(s.cabinet()){
                Location lever=s.local(1.00,.39,.11);
                result.add(s.world.spawn(lever,Interaction.class,h->{
                    mark(h,s.id,"button24lever",encode(s));h.setInteractionWidth(.09f);h.setInteractionHeight(.32f);h.setResponsive(true);
                }));
            }
            for(int i=0;i<s.layout.size();i++){
                final int slot=s.layout.at(i);Location at=s.cell(i);
                result.add(tileBlock(s,at,material(s.game,slot),"tile"+slot));
                String value=label(s.game,slot);
                if(!value.isEmpty()){
                    Location labelAt=s.outward(at,s.wall?.071*s.depth():.088);
                    if(s.wall)labelAt.add(0,-.09*s.pitch()*s.sy(),0);
                    if(s.game==Game.DICE&&(slot==6||slot==8))labelAt.add(0,.40,0);
                    result.add(panelLabel(s,labelAt,value,.43f*s.pitch(),"label"+slot));
                }
                if(!s.singlePanel()&&button(s.game,slot)){
                    Location hit=s.wall?s.outward(at,.09*s.depth()-.43*s.pitch()*s.u()).add(0,-.42*s.pitch()*s.sy(),0):at.clone().add(0,-.02,0);
                    result.add(s.world.spawn(hit,Interaction.class,d->{
                        mark(d,s.id,"button"+slot,encode(s));d.setInteractionWidth(s.wall?.86f*s.pitch()*s.u():.89f*s.font());d.setInteractionHeight(s.wall?.84f*s.pitch()*s.sy():.13f);d.setResponsive(true);
                    }));
                }
            }
            Location title=s.local(0,s.layout.rows/2.0*s.pitch()+(s.wall?.24:-.7),s.cabinet()?.14:s.wall?.10:.71);
            result.add(panelLabel(s,title,"§6§l"+s.game.title+"\n§7Wybierz stawkę i kliknij POSTAW",.71f*s.pitch(),STATUS));
            if(s.game==Game.ROULETTE){
                result.add(block(s,s.local(0,1,.075),Material.DARK_PRISMARINE,1.42f,.075f,1.42f,"wheelcenter"));
                for(int i=0;i<37;i++){
                    int n=CasinoMath.WHEEL[i];double a=2*Math.PI*i/37;
                    result.add(block(s,s.local(Math.cos(a)*1.23,1+Math.sin(a)*1.23,.075),n==0?Material.LIME_CONCRETE:CasinoMath.red(n)?Material.RED_CONCRETE:Material.BLACK_CONCRETE,.18f,.09f,.18f,"ring"+i));
                }
                result.add(block(s,s.local(1.23,1,.22),Material.QUARTZ_BLOCK,.15f,.15f,.15f,BALL));
            }
            if(s.game==Game.DICE){
                for(int slot:new int[]{6,8})result.add(block(s,s.tile(slot).add(0,.12,0),Material.QUARTZ_BLOCK,.38f,.38f,.38f,"die"+slot));
            }
            return result;
        }catch(RuntimeException ex){result.forEach(Entity::remove);throw ex;}
    }
    void die(BlockDisplay die,int elapsed,int phase,boolean finalState){
        if(die==null||!die.isValid())return;
        Data info=data(die);Spec spec=info==null?null:decode(die,info);
        float size=spec!=null&&spec.compact?.24f:.38f;
        float f=finalState?0:elapsed*.21f+phase;
        Quaternionf rotation=new Quaternionf().rotateXYZ(f,f*.87f,f*.63f);
        Vector3f center=new Vector3f(size/2),shift=new Vector3f(center).sub(rotation.transform(new Vector3f(center)));
        if(!finalState)shift.y+=(float)Math.abs(Math.sin(elapsed*.27+phase))*.18f;
        die.setInterpolationDuration(3);die.setInterpolationDelay(0);
        die.setTransformation(new Transformation(shift,rotation,new Vector3f(size),new Quaternionf()));
    }
    void ball(BlockDisplay ball,Spec s,double index){
        if(ball==null||!ball.isValid())return;
        double a=index*2*Math.PI/37;
        Location l=s.local(Math.cos(a)*1.23,1+Math.sin(a)*1.23,s.layout==CasinoLayout.LEGACY?.20:.22).subtract(.075*s.sx(),0,.075*s.sz());
        Location origin=ball.getLocation();
        ball.setInterpolationDuration(2);ball.setInterpolationDelay(0);
        ball.setTransformation(new Transformation(new Vector3f((float)(l.getX()-origin.getX()),(float)(l.getY()-origin.getY()),(float)(l.getZ()-origin.getZ())),new Quaternionf(),new Vector3f(.15f*s.sx(),.15f,.15f*s.sz()),new Quaternionf()));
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
            mark(d,group,RANK,game==null?"all":game.name());format(d,"§6Ranking",.92f,Display.Billboard.FIXED);
        });
    }
}
