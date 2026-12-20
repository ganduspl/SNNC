package pl.gandus.snnc.cars;

import io.netty.channel.*;
import org.bukkit.entity.Player;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** 1.20.1 steer-vehicle packet bridge. Reads only, never cancels or rewrites packets. */
final class SteeringInput {
    record Keys(float side,float forward,boolean brake,boolean exit,long time){}
    private volatile Keys keys=new Keys(0,0,false,false,0);
    private Channel channel;
    private String name;
    private volatile boolean closed;
    Keys get(){Keys k=keys;return System.nanoTime()-k.time()>500_000_000L?new Keys(0,0,false,false,0):k;}
    private static Object field(Object owner,String... names)throws ReflectiveOperationException{
        for(Class<?> c=owner.getClass();c!=null;c=c.getSuperclass())
            for(Field f:c.getDeclaredFields())for(String n:names)
                if(f.getType().getSimpleName().equals(n)){f.setAccessible(true);Object v=f.get(owner);if(v!=null)return v;}
        throw new NoSuchFieldException(String.join("/",names));
    }
    private static Field[] packetFields(Class<?> type)throws ReflectiveOperationException{
        List<Field> floats=new ArrayList<>(),bools=new ArrayList<>();
        for(Field f:type.getDeclaredFields()){
            if(java.lang.reflect.Modifier.isStatic(f.getModifiers()))continue;
            if(f.getType()==float.class)floats.add(f);
            if(f.getType()==boolean.class)bools.add(f);
        }
        if(floats.size()!=2||bools.size()!=2)throw new NoSuchFieldException("SteerVehicle shape");
        Field[] result={floats.get(0),floats.get(1),bools.get(0),bools.get(1)};
        for(Field f:result)f.setAccessible(true);
        return result;
    }
    void install(Player p)throws ReflectiveOperationException {
        Object handle=p.getClass().getMethod("getHandle").invoke(p);
        Object listener=field(handle,"PlayerConnection","ServerGamePacketListenerImpl");
        Object connection=field(listener,"NetworkManager","Connection");
        channel=(Channel)field(connection,"Channel");
        name="snnc_vehicle_"+p.getUniqueId().toString().replace("-","");
        // Resolve packet shape synchronously; fail closed if server mappings differ.
        Class<?> packet=null;
        for(String n:new String[]{"net.minecraft.network.protocol.game.PacketPlayInSteerVehicle","net.minecraft.network.protocol.game.ServerboundPlayerInputPacket"}){
            try{packet=Class.forName(n);break;}catch(ClassNotFoundException ignored){}
        }
        if(packet==null)throw new ClassNotFoundException("SteerVehicle packet");
        final Class<?> packetType=packet;final Field[] fields=packetFields(packet);
        Channel c=channel;String key=name;
        if(c.pipeline().get("packet_handler")==null)throw new IllegalStateException("Brak packet_handler");
        c.eventLoop().execute(()->{
            if(closed||!c.isActive())return;
            if(c.pipeline().get(key)!=null)c.pipeline().remove(key);
            c.pipeline().addBefore("packet_handler",key,new ChannelInboundHandlerAdapter(){
                @Override public void channelRead(ChannelHandlerContext ctx,Object msg)throws Exception{
                    if(!closed&&packetType.isInstance(msg)){
                        float side=fields[0].getFloat(msg),forward=fields[1].getFloat(msg);
                        if(Float.isFinite(side)&&Float.isFinite(forward))keys=new Keys(Math.max(-1,Math.min(1,side)),Math.max(-1,Math.min(1,forward)),fields[2].getBoolean(msg),fields[3].getBoolean(msg),System.nanoTime());
                    }
                    super.channelRead(ctx,msg);
                }
            });
        });
    }
    void close(){
        closed=true;keys=new Keys(0,0,false,false,0);
        if(channel==null||name==null)return;
        Channel c=channel;String key=name;
        if(c.isOpen())c.eventLoop().execute(()->{if(c.pipeline().get(key)!=null)c.pipeline().remove(key);});
    }
}
