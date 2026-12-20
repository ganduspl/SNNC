package pl.gandus.snnc.casino;

import java.util.*;
import static pl.gandus.snnc.casino.CasinoMath.Game;

/** Coordinates on the actual playing surface in blocks, from the player's side. */
final class CasinoFace {
    record Key(int id,double x,double y,double w,double h){
        boolean contains(double a,double b){return Math.abs(a-x)<w/2&&Math.abs(b-y)<h/2;}
    }
    final Game game;
    final double width,height;
    final List<Key> keys=new ArrayList<>();
    private void row(double x,double y,double span,double height,int... ids){
        double step=span/ids.length;
        for(int i=0;i<ids.length;i++)keys.add(new Key(ids[i],x+step*(i-(ids.length-1)*.5),y,step*.925,height));
    }
    CasinoFace(Game game,boolean wall,boolean cabinet){
        this.game=game;
        width=switch(game){case ROULETTE->3.90;case BLACKJACK->2.90;case DICE->1.90;case CRASH->wall?1.46:.96;default->.96;};
        height=switch(game){case ROULETTE->2.90;case BLACKJACK,DICE->1.90;case CRASH->width;case SLOTS->cabinet?1.88:.96;default->.96;};
        switch(game){
            case ROULETTE->{
                for(int r=0;r<6;r++)for(int col=0;col<6;col++)
                    keys.add(new Key(101+r*6+col,.26+col*.287,1.14-r*.243,.265,.22));
                row(.97,-.39,1.74,.22,15,17,16);
                row(.97,-.685,1.74,.215,18,19);
                row(0,-1.12,3.54,.34,20,21,22,30,31,23,24);
            }
            case BLACKJACK->{
                row(0,-.385,1.25,.205,15,16);
                row(0,-.715,2.62,.26,20,21,22,30,31,23,24);
            }
            case DICE->{
                row(0,-.27,1.68,.28,15,17,16);
                row(0,-.656,1.70,.30,20,21,22,23,24);
            }
            case SLOTS->{
                double a=cabinet?1.5:1;
                row(-.055,-.075*a,.738,.124*a,20,21,22);
                row(-.055,-.254*a,.738,.152*a,23,24);
                keys.add(new Key(32,.376,.01,.115,.59*a));
            }
            case MINES->{
                for(int r=0;r<3;r++)row(-.115,.312-r*.195,.61,.173,1+r*5,2+r*5,3+r*5);
                keys.add(new Key(17,.31,.11,.203,.55));
                row(0,-.248,.87,.124,20,21,22);
                row(0,-.386,.87,.117,23,24);
            }
            case CRASH->{
                row(0,-.092*width,.89*width,.14*width,17);
                row(0,-.252*width,.89*width,.132*width,20,21,22);
                row(0,-.398*width,.89*width,.12*width,23,24);
            }
        }
    }
    int hit(double x,double y){
        for(Key k:keys)if(k.contains(x,y))return k.id;
        return -1;
    }
    static double[] project(double right,double forward,double normal,double dx,double dy,double dz){
        if(dz>=-1e-6||normal<=0)return null;
        double t=-normal/dz;
        if(t>5.5)return null;
        return new double[]{right+t*dx,forward+t*dy,t};
    }
    static double flight(int multiplier){return Math.min(1,Math.log(Math.max(100,multiplier)/100.0)/Math.log(20));}
}
