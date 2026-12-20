package pl.gandus.snnc.cars;

final class CarRules {
    enum Model {
        CITY("City Compact",5000,32,35),
        SEDAN("Executive Sedan",12000,48,50),
        SUV("Terrain SUV",25000,55,65),
        SPORT("Sport GT",60000,72,55),
        SUPER("Supercar",150000,85,65),
        VAN("Cargo Van",18000,45,75);
        final String title;final int price,speed,tank;
        Model(String title,int price,int speed,int tank){this.title=title;this.price=price;this.speed=speed;this.tank=tank;}
        String key(){return name().toLowerCase(java.util.Locale.ROOT);}
    }
    static double clamp(double n,double lo,double hi){if(!Double.isFinite(n))throw new IllegalArgumentException("Invalid value");return Math.max(lo,Math.min(hi,n));}
    static double fuel(double liters,double distance,int consumption){return Math.max(0,liters-Math.max(0,distance)*consumption/1000d);}
    static int cost(double missing,int perUnit){return (int)Math.ceil(Math.max(0,missing)*perUnit-1e-8);}
    static double accelerate(double current,double target,double rate){return current<target?Math.min(target,current+rate):Math.max(target,current-rate*2);}
    static double movementAttribute(int kmh,double condition){return Math.min(.60,kmh/3.6/43.17)*(.45+.55*clamp(condition,0,100)/100);}
    static boolean canDrive(double fuel,double condition){return fuel>0.0001&&condition>0.0001;}
    static double damage(double lastKmh){return clamp(lastKmh/6d,1,18);}
}
