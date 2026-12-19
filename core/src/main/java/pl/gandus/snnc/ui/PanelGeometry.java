package pl.gandus.snnc.ui;

/** Geometry of a vertical wall tile; independent of Bukkit for regression tests. */
public final class PanelGeometry {
    private PanelGeometry() {}
    public static final double OLD_DEPTH=.57, HIT_DEPTH=.17;
    public static final float HIT_WIDTH=.86f, HIT_HEIGHT=.84f;
    public static final float TITLE_SCALE=.56f, SUBTITLE_SCALE=.40f, TITLE_LIFT=.18f;
    public record Position(double x,double z) {}
    private static double frac(double d){return d-Math.floor(d);}
    private static boolean near(double a,double b){return Math.abs(a-b)<.002;}
    /** Convert the exact old layout once, including negative world coordinates. */
    public static Position migrate(double x,double z){
        double fx=frac(x),fz=frac(z),delta=OLD_DEPTH-HIT_DEPTH;
        if(near(fz,.5)){
            if(near(fx,.07))return new Position(x-delta,z);
            if(near(fx,.93))return new Position(x+delta,z);
        }
        if(near(fx,.5)){
            if(near(fz,.07))return new Position(x,z-delta);
            if(near(fz,.93))return new Position(x,z+delta);
        }
        return new Position(x,z);
    }
}
