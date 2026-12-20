package pl.gandus.snnc.casino;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;
import static pl.gandus.snnc.casino.CasinoMath.Game;
import static org.bukkit.Material.*;

/** Screen-space furniture: right, up the board, distance from face. */
final class CasinoModel {
    final CasinoVisual.Spec s;
    final CasinoFace face;
    private final CasinoVisual visual;
    private final List<Entity> parts=new ArrayList<>();
    private static final Material TRIM=ORANGE_CONCRETE, INK=BLACK_CONCRETE, BRASS=GOLD_BLOCK;
    CasinoModel(CasinoVisual visual,CasinoVisual.Spec s){
        this.s=s;this.visual=visual;face=new CasinoFace(s.game(),s.wall(),s.cabinet());
    }
    Location point(double x,double y,double z){
        return s.local(x/s.u(),y/s.v(),z/s.depth());
    }
    Vector offset(double x,double y,double z){return point(x,y,z).subtract(s.base()).toVector();}
    private double right(Vector v){return -s.dz()*v.getX()+s.dx()*v.getZ();}
    private double up(Vector v){return s.wall()?v.getY():s.dx()*v.getX()+s.dz()*v.getZ();}
    int aim(Player p){
        Location eye=p.getEyeLocation();if(eye.getWorld()!=s.world())return -1;
        Vector n=s.face().getDirection(),dir=eye.getDirection(),v=eye.toVector().subtract(point(0,0,.065).toVector());
        double[] a=CasinoFace.project(right(v),up(v),v.dot(n),right(dir),up(dir),dir.dot(n));
        if(a==null||s.world().rayTraceBlocks(eye,dir,Math.max(.001,a[2]-.01),FluidCollisionMode.NEVER,true)!=null)return -1;
        return face.hit(a[0],a[1]);
    }
    void mark(Entity e,String role){visual.mark(e,s.id(),role,visual.encode(s));}
    private void box(String role,Material mat,double x,double y,double z,double w,double h,double thickness){
        Vector size=offset(w,h,thickness);
        float a=(float)Math.abs(size.getX()),b=(float)Math.abs(size.getY()),c=(float)Math.abs(size.getZ());
        Location l=point(x,y,z).subtract(a/2,b/2,c/2);
        parts.add(s.world().spawn(l,BlockDisplay.class,d->{
            mark(d,role);d.setBlock(mat.createBlockData());d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.55f);
            d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f(a,b,c),new Quaternionf()));
        }));
    }
    private void shell(Material m,double x,double y,double z,double w,double h,double depth){box("shell"+parts.size(),m,x,y,z,w,h,depth);}
    private void text(String role,String value,double x,double y,double z,double scale,boolean heading){
        Location l=point(x,y-(heading?0:scale*.11),z);
        l.setDirection(new Vector(-s.dx(),0,-s.dz()));
        if(!s.wall()&&!heading)l.setPitch(-90);
        parts.add(s.world().spawn(l,TextDisplay.class,d->{
            mark(d,role);CasinoVisual.text(d,value);d.setBillboard(heading&&!s.wall()?Display.Billboard.VERTICAL:Display.Billboard.FIXED);
            d.setAlignment(TextDisplay.TextAlignment.CENTER);d.setDefaultBackground(false);d.setShadowed(heading);
            d.setBackgroundColor(Color.fromARGB(heading?205:0,15,12,10));d.setLineWidth(310);
            d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.55f);
            d.setTransformation(new Transformation(new Vector3f(),new Quaternionf(),new Vector3f((float)scale),new Quaternionf()));
        }));
    }
    private void frame(){
        double w=face.width,h=face.height;
        boolean felt=s.game()==Game.ROULETTE||s.game()==Game.BLACKJACK||s.game()==Game.DICE;
        if(!s.wall()){
            for(double sign:new double[]{-1,1}){
                shell(POLISHED_BLACKSTONE,sign*w*.32,0,-.52,w*.16,h*.63,.79);
                shell(BRASS,sign*w*.32,0,-.824,w*.165,h*.65,.042);
                shell(DARK_OAK_PLANKS,sign*w*.32,0,-.88,w*.2,h*.7,.08);
            }
            shell(DARK_OAK_PLANKS,0,0,-.105,w,h,.21);
            shell(TRIM,0,0,-.095,w+.012,h+.012,.026);
        }else if(s.cabinet()){
            shell(POLISHED_BLACKSTONE,0,0,-.325,.93,h,.66);
            shell(INK,0,-.89,-.29,.99,.19,.77);
            shell(TRIM,0,-.77,-.29,.97,.036,.75);
            shell(IRON_BLOCK,0,-.63,.02,.56,.14,.083);
            shell(INK,0,-.625,.066,.49,.068,.018);
            shell(TRIM,0,.907,-.28,.985,.068,.74);
        }
        shell(felt?GREEN_TERRACOTTA:INK,0,0,.013,w,h,.026);
        for(int i:new int[]{-1,1}){
            shell(felt?DARK_OAK_PLANKS:POLISHED_BLACKSTONE,i*(w/2-.022),0,.038,.044,h,.068);
            shell(felt?DARK_OAK_PLANKS:POLISHED_BLACKSTONE,0,i*(h/2-.022),.038,w-.086,.044,.068);
            shell(TRIM,i*(w/2-.022),0,.074,.014,h-.08,.008);
            shell(BRASS,0,i*(h/2-.022),.074,w-.085,.012,.008);
        }
        double y=s.wall()?(s.cabinet()?.61:h/2+.028):h*.40;
        text("status","§6§l"+s.game().title,0,y,s.wall()?.089:.56,s.cabinet()?.175:Math.min(.5,w*.195),true);
    }
    private void controls(){
        for(CasinoFace.Key k:face.keys){
            int id=k.id();if(id==32)continue;
            String value=switch(id){case 30->"§f+500";case 31->"§f+1000";default->id>=101?"§f"+(id-100):CasinoVisual.label(s.game(),id);};
            Material m=id>=101?(CasinoMath.red(id-100)?RED_TERRACOTTA:INK):id==30||id==31?BROWN_TERRACOTTA:CasinoVisual.material(s.game(),id);
            if(id==17&&s.game()==Game.DICE)m=BROWN_TERRACOTTA;
            if(id==17&&s.game()==Game.MINES){m=GREEN_CONCRETE;}
            if(id==17&&s.game()==Game.MINES)value="§a§lOK";
            if(id==17&&s.game()==Game.ROULETTE)value="§f§l0";
            if(id==15&&s.game()==Game.ROULETTE)value="§fCZERWONE";
            box("tile"+id,m,k.x(),k.y(),.045,k.w(),k.h(),.038);
            double scale=Math.min(k.h()*2.4,k.w()/(.17*Math.max(2,value.replaceAll("§.","").length())+.11));
            text("label"+id,value,k.x(),k.y(),.067,Math.min(.49,scale),false);
        }
        // Thin slabs, independently of the visible buttons. Exact selection uses the facing plane.
        float width=(float)(s.wall()?face.width:face.height);
        int slabs=s.wall()||face.width==face.height?1:2;
        for(int i=0;i<slabs;i++){
            double shift=slabs==1?0:(i-.5)*(face.width-width);
            Location l=point(shift,s.wall()?-face.height/2:0,s.wall()?.078-width/2:.027);
            parts.add(s.world().spawn(l,Interaction.class,h->{
                mark(h,"buttonFace");h.setInteractionWidth(width);
                h.setInteractionHeight(s.wall()?(float)face.height:.049f);h.setResponsive(true);
            }));
        }
    }
    Location pocket(double i,double z){double a=i*2*Math.PI/37;return point(-.90+.771*Math.cos(a),.28+.771*Math.sin(a),z);}
    private void wheel(){
        for(int i=0;i<37;i++){
            double a=2*Math.PI*i/37;int n=CasinoMath.WHEEL[i];
            box("pocket"+i,n==0?LIME_CONCRETE:CasinoMath.red(n)?RED_CONCRETE:INK,
                -.90+.771*Math.cos(a),.28+.771*Math.sin(a),.077,.124,.124,.085);
        }
        for(int i=0;i<16;i++){
            double a=i*Math.PI/8;
            shell(DARK_OAK_PLANKS,-.90+.47*Math.cos(a),.28+.47*Math.sin(a),.09,.255,.255,.115);
        }
        shell(POLISHED_BLACKSTONE,-.9,.28,.105,.67,.67,.15);
        shell(BRASS,-.9,.28,.185,.33,.33,.08);
        shell(DARK_OAK_PLANKS,-.9,.28,.27,.12,.12,.16);
        box("rotor",BRASS,-.9,.28,.354,.72,.055,.05);
        box("cross",BRASS,-.9,.28,.354,.055,.72,.05);
        box("ball",QUARTZ_BLOCK,-.129,.28,.167,.087,.087,.087);
        text("crest","§6§l◆  ROYALE  ◆",-.90,-.68,.041,.37,false);
    }
    private void cards(){
        for(int i=0;i<10;i++){
            double x=(i%5-2)*.392,y=i<5?.587:.007;
            box("tile"+i,GREEN_TERRACOTTA,x,y,.048,.322,.482,.034);
            text("label"+i,"§7·",x,y,.073,.385,false);
        }
        shell(QUARTZ_BLOCK,1.193,.54,.11,.256,.395,.15);
        shell(RED_TERRACOTTA,1.193,.54,.19,.24,.374,.018);
        for(int i=0;i<3;i++)for(int j=0;j<=2+i;j++)
            shell(j%2==0?BRASS:i==1?RED_CONCRETE:INK,-1.23,.58-i*.228,.054+.032*j,.159,.159,.031);
    }
    private void cabinet(){
        double a=s.cabinet()?1.5:1;
        for(int i=0;i<3;i++){
            double x=(i-1)*.243-.055;
            shell(BRASS,x,.205*a,.047,.236,.34*a,.034);
            box("reel"+i,SMOOTH_QUARTZ,x,.205*a,.072,.212,.301*a,.045);
            text("label"+(6+i),"§6◆",x,.205*a,.109,.63,false);
            box("lamp"+i,ORANGE_CONCRETE,x,.395*a,.052,.171,.025,.02);
        }
        shell(POLISHED_DEEPSLATE,.376,0,.04,.103,.58*a,.02);
        box("handle",TRIM,.376,.194*a,.081,.11,.113,.075);
    }
    private void dice(){
        shell(DARK_PRISMARINE,0,.35,.035,1.66,.86,.021);
        for(int i:new int[]{6,8}){
            double x=i==6?-.374:.374;
            box("die"+i,QUARTZ_BLOCK,x,.35,.17,.24,.24,.24);
            text("label"+i,"§8?",x,.35,.298,.69,false);
        }
    }
    private void chart(){
        double w=face.width;
        shell(BLACK_STAINED_GLASS,0,.214*w,.036,.88*w,.42*w,.014);
        for(int i=0;i<4;i++)shell(GRAY_CONCRETE,0,(.046+.108*i)*w,.046,.84*w,.004,.004);
        for(int i=0;i<12;i++)box("dot"+i,ORANGE_CONCRETE,(-.382+.066*i)*w,.055*w,.055,.046*w,.012,.009);
        box("ship",SEA_LANTERN,-.382*w,.069*w,.073,.048,.034,.027);
        text("label7","§6×1.00",-.198*w,.318*w,.087,.335*w,false);
    }
    List<Entity> create(){
        try{
            frame();controls();
            switch(s.game()){
                case ROULETTE->wheel();case BLACKJACK->cards();case DICE->dice();
                case SLOTS->cabinet();case CRASH->chart();
                case MINES->{for(int i=0;i<7;i++)box("lamp"+i,GRAY_CONCRETE,.237+.025*i,.402,.055,.018,.036,.02);}
            }
            return parts;
        }catch(RuntimeException ex){parts.forEach(Entity::remove);throw ex;}
    }
    private final Map<String,Display> art=new HashMap<>();
    private final Map<String,Integer> deals=new HashMap<>();
    void bind(String name,Entity e){if(e instanceof Display d)art.put(name,d);}
    void forget(Entity e){if(e instanceof Display)art.values().remove(e);}
    private void move(String name,double x,double y,double z,Quaternionf rot,int duration){
        Display d=art.get(name);if(d==null||!d.isValid())return;
        Vector v=offset(x,y,z);
        Vector3f shift=new Vector3f((float)v.getX(),(float)v.getY(),(float)v.getZ());
        Vector3f size=d.getTransformation().getScale();
        if(d instanceof BlockDisplay){
            Vector3f mid=new Vector3f(size).mul(.5f);
            shift.add(mid).sub(rot.transform(new Vector3f(mid)));
        }
        d.setInterpolationDuration(duration);d.setInterpolationDelay(0);
        d.setTransformation(new Transformation(shift,rot,size,new Quaternionf()));
    }
    private void slide(String name,double x,double y,double z){move(name,x,y,z,new Quaternionf(),2);}
    private void color(String name,Material m){
        if(art.get(name) instanceof BlockDisplay d&&d.isValid()&&d.getBlock().getMaterial()!=m)d.setBlock(m.createBlockData());
    }
    void spark(Location l,Particle type,int count){
        for(Player p:s.world().getPlayers())if(p.getLocation().distanceSquared(l)<=100&&!CasinoEffects.quiet(p))
            p.spawnParticle(type,l,count,.075,.075,.075,.017);
    }
    private int winning=-1;
    private void highlight(int number){
        if(winning>=0)color("tile"+(winning==0?17:100+winning),
            winning==0?GREEN_CONCRETE:CasinoMath.red(winning)?RED_TERRACOTTA:INK);
        winning=number;
        if(number>=0)color("tile"+(number==0?17:100+number),ORANGE_CONCRETE);
    }
    void reset(){
        deals.clear();
        switch(s.game()){
            case SLOTS->{
                slide("handle",0,0,0);
                for(int i=0;i<3;i++){slide("reel"+i,0,0,0);slide("label"+(6+i),0,0,0);color("lamp"+i,TRIM);}
            }
            case BLACKJACK->{for(int i=0;i<10;i++){slide("tile"+i,0,0,0);slide("label"+i,0,0,0);}}
            case MINES->{
                for(int i=0;i<7;i++)color("lamp"+i,GRAY_CONCRETE);
                for(var k:face.keys)if(k.id()<15){slide("tile"+k.id(),0,0,0);slide("label"+k.id(),0,0,0);}
            }
            case CRASH->{for(int i=0;i<12;i++){slide("dot"+i,0,0,0);color("dot"+i,TRIM);}slide("ship",0,0,0);color("ship",SEA_LANTERN);}
            case DICE->roll(50);
            case ROULETTE->{
                for(int n=1;n<=36;n++)color("tile"+(100+n),CasinoMath.red(n)?RED_TERRACOTTA:INK);
                winning=-1;slide("ball",0,0,0);slide("rotor",0,0,0);slide("cross",0,0,0);}
        }
    }
    void roll(int tick){
        double t=Math.min(1,tick/50d),rem=1-t;
        for(int i:new int[]{6,8}){
            double side=i==6?1:-1;
            double x=side*.19*Math.sin(t*9)*rem,y=.22*rem*Math.cos(8*t);
            double z=.27*rem*Math.abs(Math.sin(t*Math.PI*(i==6?4:5)));
            float f=(float)(rem*rem*12.56637);
            move("die"+i,x,y,z,new Quaternionf().rotateXYZ(f,(float)side*f*.5f,f*1.5f),2);
            slide("label"+i,x,y,z+(tick<50?.11:0));
        }
    }
    void spin(double pos,int tick){
        double a=pos*2*Math.PI/37,bounce=Math.abs(Math.sin(tick*.53))*Math.max(0,1-tick/100d);
        slide("ball",.771*(Math.cos(a)-1),.771*Math.sin(a),.068*bounce);
        for(String name:List.of("cross","rotor"))move(name,0,0,0,new Quaternionf().rotateY((float)(-a*.54)),2);
        if(tick%8==0)spark(pocket(pos,.226),Particle.END_ROD,1);
        if(tick>=100){
            highlight(CasinoMath.WHEEL[(int)Math.round(pos)%37]);
            spark(pocket(pos,.21),Particle.FIREWORKS_SPARK,8);
        }
    }
    void reels(int t){
        double f=Math.min(1,t/7d)*Math.max(0,Math.min(1,(20-t)/10d));
        if(t<=20)slide("handle",0,-.385*(s.cabinet()?1.5:1)*f,0);
        for(int i=0;i<3;i++){
            int stop=36+10*i;
            if(t>stop)continue;
            double dy=t==stop?0:Math.sin(t*.82+i)*.047;
            slide("label"+(6+i),0,dy,0);
            move("reel"+i,0,0,0,new Quaternionf().rotateAxis((float)(dy*3),-s.dz(),0,s.dx()),2);
            color("lamp"+i,t==stop?LIME_CONCRETE:(t/4+i)%2==0?TRIM:BRASS);
            if(t==stop)spark(point((i-1)*.243-.055,.22,.15),Particle.FIREWORKS_SPARK,4);
        }
    }
    void reveal(int slot,boolean mine,int safe){
        for(var k:face.keys)if(k.id()==slot){
            spark(point(k.x(),k.y(),.113),mine?Particle.SMOKE_NORMAL:Particle.VILLAGER_HAPPY,mine?12:5);
            slide("tile"+slot,0,0,mine?-.013:.028);
            slide("label"+slot,0,0,mine?-.013:.028);
        }
        if(!mine)for(int i=0;i<safe;i++)color("lamp"+i,LIME_CONCRETE);
    }
    void flight(int value,boolean lost){
        double f=CasinoFace.flight(value),w=face.width;
        for(int i=0;i<12;i++)if(i/11d<=f){
            color("dot"+i,lost?RED_CONCRETE:LIME_CONCRETE);
            slide("dot"+i,0,.306*w*i*i/121,0);
        }
        slide("ship",.726*w*f,.306*w*f*f,0);
        if(lost||value%40==0)spark(point((-.382+.726*f)*w,(.069+.306*f*f)*w,.12),lost?Particle.FLAME:Particle.END_ROD,lost?12:1);
        if(lost)color("ship",RED_CONCRETE);
    }
    void deal(int i){
        for(String name:List.of("tile"+i,"label"+i)){
            if(deals.containsKey(name))continue;
            deals.put(name,0);
            move(name,1.19-(i%5-2)*.392,i<5?-.05:.535,.175,new Quaternionf(),0);
        }
    }
    void settleCards(){
        for(var entry:deals.entrySet())if(entry.getValue()==0){
            String key=entry.getKey();
            move(key,0,0,0,new Quaternionf(),5);
            entry.setValue(1);
        }
    }
    void press(Player p,int id){
        if(CasinoEffects.quiet(p))return;
        for(var k:face.keys)if(k.id()==id){
            p.spawnParticle(Particle.REDSTONE,point(k.x(),k.y(),.104),4,.028,.021,.028,0,
                new Particle.DustOptions(Color.fromRGB(255,176,55),.55f));
            break;
        }
    }
    void result(boolean won){
        spark(point(0,0,.17),won?Particle.FIREWORKS_SPARK:Particle.SMOKE_NORMAL,won?14:3);
        CasinoEffects.click(s,won?Sound.BLOCK_AMETHYST_BLOCK_CHIME:Sound.BLOCK_NOTE_BLOCK_BASS,.34f,won?1.54f:.73f);
    }
}
