package pl.gandus.snnc.ui;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.UUID;

/** Shared wall panel appearance; doesn't touch an unowned/legacy entity. */
public final class PanelStyle {
    private PanelStyle(){}
    private static final String LINK="snnc_panel_sub_";
    private static final String CHILD="snnc_panel_subtitle";
    public static void hitbox(Interaction e){
        Location at=e.getLocation();
        PanelGeometry.Position next=PanelGeometry.migrate(at.getX(),at.getZ());
        if(next.x()!=at.getX()||next.z()!=at.getZ()){
            at.setX(next.x());at.setZ(next.z());e.teleport(at);
        }
        e.setInteractionWidth(PanelGeometry.HIT_WIDTH);e.setInteractionHeight(PanelGeometry.HIT_HEIGHT);
        e.setResponsive(true);
    }
    private static Transformation transform(float y,float scale){
        return new Transformation(new Vector3f(0,y,0),new Quaternionf(),new Vector3f(scale),new Quaternionf());
    }
    private static void configure(TextDisplay d,Component text,float y,float scale){
        d.text(text);d.setBillboard(Display.Billboard.FIXED);d.setAlignment(TextDisplay.TextAlignment.CENTER);
        d.setDefaultBackground(false);d.setBackgroundColor(Color.fromARGB(0,0,0,0));
        d.setSeeThrough(false);d.setShadowed(true);d.setLineWidth(160);
        d.setBrightness(new Display.Brightness(15,15));d.setViewRange(.65f);d.setPersistent(true);
        d.setTransformation(transform(y,scale));
    }
    /** Returns the existing or new subtitle, with the same group tags for removal. */
    public static TextDisplay label(TextDisplay main,Component title,Component subtitle,String owner,String group){
        configure(main,title.decorate(TextDecoration.BOLD),PanelGeometry.TITLE_LIFT,PanelGeometry.TITLE_SCALE);
        TextDisplay child=null;
        for(String tag:main.getScoreboardTags()){
            if(!tag.startsWith(LINK))continue;
            try{
                Entity match=Bukkit.getEntity(UUID.fromString(tag.substring(LINK.length())));
                if(match instanceof TextDisplay d && d.getScoreboardTags().contains(CHILD)
                    &&d.getScoreboardTags().contains(owner)&&d.getScoreboardTags().contains(group)
                    &&d.getWorld().equals(main.getWorld())&&d.getLocation().distanceSquared(main.getLocation())<.01){
                    child=d;break;
                }
            }catch(IllegalArgumentException ignored){}
        }
        if(child==null){
            // Recover an orphaned child from the same tile rather than duplicating it.
            for(Entity e:main.getNearbyEntities(.1,.1,.1)){
                if(e instanceof TextDisplay d&&d.getScoreboardTags().contains(CHILD)
                   &&d.getScoreboardTags().contains(owner)&&d.getScoreboardTags().contains(group)){
                    child=d;break;
                }
            }
        }
        if(child==null){
            child=main.getWorld().spawn(main.getLocation(),TextDisplay.class,d->{
                d.addScoreboardTag(owner);d.addScoreboardTag(group);d.addScoreboardTag(CHILD);
                configure(d,subtitle.decoration(TextDecoration.BOLD,false),0,PanelGeometry.SUBTITLE_SCALE);
            });
        }
        for(String tag:java.util.List.copyOf(main.getScoreboardTags()))if(tag.startsWith(LINK))main.removeScoreboardTag(tag);
        main.addScoreboardTag(LINK+child.getUniqueId());
        configure(child,subtitle.decoration(TextDecoration.BOLD,false),0,PanelGeometry.SUBTITLE_SCALE);
        return child;
    }
}
