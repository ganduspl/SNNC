package pl.gandus.snnc.casino;

final class CasinoEffectsMath {
    static final int WHEEL_TICKS=100;
    static double wheelPosition(int result,int elapsed){
        double f=Math.max(0,Math.min(1,elapsed/(double)WHEEL_TICKS));
        return (37*2+result)*(1-(1-f)*(1-f));
    }
    static int tier(int net){return net<=0?0:net<100?1:net<500?2:net<2000?3:net<10000?4:5;}
}
