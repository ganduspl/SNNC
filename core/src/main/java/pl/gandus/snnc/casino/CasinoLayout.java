package pl.gandus.snnc.casino;
import java.util.*;
import static pl.gandus.snnc.casino.CasinoMath.Game;

/** Logical control IDs remain stable across old and compact layouts. */
enum CasinoLayout {
    LEGACY(5,5,range()),
    ROULETTE(5,5,range()),
    BLACKJACK(5,3,new int[]{0,1,2,3,15, 5,6,7,8,16, 20,21,22,23,24}),
    SLOTS(3,3,new int[]{6,7,8, 20,21,22, 23,25,24}),
    DICE(3,4,new int[]{6,25,8, 15,16,17, 20,21,22, 23,26,24}),
    MINES(3,5,new int[]{1,2,3, 6,7,8, 11,12,13, 20,21,22, 23,17,24}),
    CRASH(3,3,new int[]{25,7,26, 20,21,22, 23,17,24});
    final int width,rows;
    private final int[] slots;
    CasinoLayout(int width,int rows,int[] slots){
        if(slots.length!=width*rows||Arrays.stream(slots).distinct().count()!=slots.length)throw new IllegalArgumentException("Invalid layout");
        this.width=width;this.rows=rows;this.slots=slots;
    }
    private static int[] range(){return java.util.stream.IntStream.range(0,25).toArray();}
    static CasinoLayout modern(Game game){return valueOf(game.name());}
    static boolean supportsWall(Game game){return game==Game.SLOTS||game==Game.MINES||game==Game.CRASH;}
    float across(boolean wall){
        if(wall)return this==CRASH?.75f:this==SLOTS?.425f:.30f;
        return switch(this){case ROULETTE->.76f;case BLACKJACK->.58f;case DICE->.62f;default->.31f;};
    }
    float along(boolean wall){
        if(wall)return this==CRASH?.75f:this==SLOTS?.645f:.19f;
        return switch(this){case ROULETTE->.58f;case BLACKJACK->.63f;case DICE->.48f;default->.19f;};
    }
    int buttonAt(double right,double forward,double spacingX,double spacingY){
        for(int i=0;i<size();i++)
            if(Math.abs(right-right(i)*spacingX)<spacingX*.46&&Math.abs(forward-forward(i)*spacingY)<spacingY*.46)
                return at(i);
        return -1;
    }
    static float pitch(boolean model,boolean vertical){return model&&vertical?.62f:1f;}
    static Point compactAnchor(double x,double y,double z,int dx,int dz){
        return local(x,y,z,dx,dz,true,.5,.5,0);
    }
    int size(){return slots.length;}
    int at(int index){return slots[index];}
    int index(int logical){for(int i=0;i<slots.length;i++)if(slots[i]==logical)return i;return -1;}
    double right(int index){return index%width-width/2;}
    double forward(int index){return rows/2-index/width;}
    String dimensions(){return width+"×"+rows;}
    /** A face square/world basis. Positive depth always faces out from support. */
    record Point(double x,double y,double z){}
    static Point local(double x,double y,double z,int dx,int dz,boolean wall,double right,double forward,double depth){
        return wall?new Point(x-dz*right-dx*depth,y+forward,z+dx*right-dz*depth)
            :new Point(x-dz*right+dx*forward,y+depth,z+dx*right+dz*forward);
    }
}
