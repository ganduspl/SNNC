package pl.gandus.snnc.cars;

/** One session per ride. Only active sliding ticks count, not the linking grace period. */
final class DriftRun {
    record Result(int ticks,long points){}
    private int gap;
    int ticks;
    long points;
    Result step(boolean driver,boolean powered,boolean grounded,boolean impact,boolean handbrake,
                double speed,double slip,double distance){
        if(!driver||!powered||impact||!grounded||speed<15||distance<.01){clear();return null;}
        if(Math.abs(slip)>=10&&(ticks>0||handbrake&&speed>=25)){
            ticks++;
            gap=0;
            points+=Math.round((1+Math.min(150,speed)/45+Math.min(46,Math.abs(slip))/14)*multiplier(ticks));
            return null;
        }
        if(ticks==0||++gap<=8)return null;
        Result result=ticks>=20?new Result(ticks,points):null;
        clear();return result;
    }
    void clear(){ticks=gap=0;points=0;}
    static double multiplier(int ticks){return 1+Math.min(4,ticks/40)*.25;}
    static int level(long points){return 1+(int)Math.sqrt(Math.max(0,points)/500.0);}
    static long next(long points){long l=level(points);return 500*l*l;}
    static double damp(double old,double target){
        double value=old+(target-old)*.24;
        return Math.abs(value-target)<.0006?target:value;
    }
    static int smoothing(double speed,boolean impact){return impact?0:Math.abs(speed)>65?1:2;}
}
