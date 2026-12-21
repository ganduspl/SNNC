package pl.gandus.snnc.cars;

final class CarRules {
    enum Model {
        CITY("City Compact",5000,68,35,5.0,1.02,1.65,1.95,0),
        SEDAN("Executive Sedan",12000,95,50,5.7,1.10,2.0,2.03,1),
        SUV("Terrain SUV",25000,90,65,4.4,1.21,2.0,2.40,2),
        SPORT("Sport GT",60000,145,55,7.0,1.13,2.05,1.90,3),
        SUPER("Supercar",150000,180,65,8.0,1.17,2.12,1.82,4),
        VAN("Cargo Van",18000,76,75,3.8,1.19,2.15,2.65,5),
        HATCH("Urban Hatch",8500,78,42,5.3,1.06,1.76,2.05,6),
        PICKUP("Atlas Pickup",32000,99,80,4.7,1.25,2.28,2.30,7),
        MUSCLE("V8 Classic",45000,128,62,6.1,1.20,2.20,2.02,8),
        ROADSTER("Roadster",52000,140,48,7.1,1.08,1.98,1.88,9),
        LUXURY("Grand Touring",90000,152,70,6.2,1.20,2.27,2.18,10),
        TRUCK("Delivery Truck",42000,72,110,3.0,1.32,2.45,2.95,11),
        RALLY("Tatra RS",190000,210,65,10,1.19,1.92,2.1,12),
        VIP("Regent V12",245000,228,86,9,1.24,2.52,2.2,13),
        COBRA("Cobra Drift",310000,246,64,11,1.21,2.19,1.92,14),
        SPIDER("Solara Spyder",420000,265,68,12,1.14,2.08,1.84,15),
        GT("Vortex GT3",680000,292,78,13,1.27,2.27,1.86,16),
        NOVA("Nova XR",1250000,330,92,15,1.31,2.36,1.8,17),
        G2("KuKirin G2",20000,52,30,7,.38,.84,1.91,18),
        G4("KuKirin G4",28000,78,45,9,.43,.98,1.96,19),
        SKY("Skylark 2",100000,185,120,12,2.65,2.4,2.25,20),
        JET("Stratos Jet",550000,335,180,17,2.95,2.9,2.38,21);
        boolean air(){return this==SKY||this==JET;}
        boolean scooter(){return this==G2||this==G4;}
        final String title;final int price,speed,tank,style;final double acceleration,width,length,height;
        Model(String title,int price,int speed,int tank,double acceleration,double width,double length,double height,int style){this.title=title;this.price=price;this.speed=style>=12?speed:(int)Math.round(speed*1.10);this.tank=tank;this.acceleration=acceleration;this.width=width;this.length=length;this.height=height;this.style=style;}
        String key(){return name().toLowerCase(java.util.Locale.ROOT);}
    }
    static int capacity(Model m){return switch(m){case G2,G4->1;case RALLY,VIP,SUV,SEDAN,VAN,HATCH,LUXURY,PICKUP->4;default->2;};}
    static double clamp(double n,double lo,double hi){if(!Double.isFinite(n))throw new IllegalArgumentException("Invalid value");return Math.max(lo,Math.min(hi,n));}
    static double fuel(double liters,double distance,int consumption){return Math.max(0,liters-Math.max(0,distance)*consumption/1000d);}
    static int cost(double missing,int perUnit){return (int)Math.ceil(Math.max(0,missing)*perUnit-1e-8);}
    // Signed speed (km/h); rates in km/h per second, tick = 0.05s.
    static double accelerationFor(Model model,int percent){
        return model.acceleration*1.10*Math.max(50,Math.min(200,percent))/100.0;
    }
    static double drive(double v,double throttle,boolean brake,double limit,double acceleration,boolean powered){
        throttle=clamp(throttle,-1,1);limit=clamp(limit,0,420);
        double drag=.55+Math.abs(v)*.023;
        if(brake)return toward(v,0,24/20d);
        if(!powered||Math.abs(throttle)<.05)return toward(v,0,drag/20d);
        if(v*throttle<-.01)return toward(v,0,25/20d);
        double target=throttle>0?limit:-Math.min(24,limit*.28);
        double rate=acceleration*(.45+.55*(1-Math.min(1,Math.abs(v)/Math.max(1,limit))))*Math.abs(throttle)/20;
        return toward(v,target,rate);
    }
    static double flight(double previous,double speed,boolean powered,boolean rise,double pitch){
        if(!powered||speed<50)return toward(previous,-.48,.055);
        return toward(previous,rise?.63:clamp(-pitch/42,-.64,.52),.065);
    }
    static double toward(double current,double target,double amount){return current<target?Math.min(target,current+amount):Math.max(target,current-amount);}
    static double steering(double kmh,double input){double s=Math.abs(kmh);if(s<.6)return 0;return -clamp(input,-1,1)*Math.signum(kmh)*1.16*Math.min(3.2,s*.19)/(1+s/52);}
    static boolean rectanglesOverlap(double ax,double az,double ayaw,double aw,double al,double bx,double bz,double byaw,double bw,double bl){
        double a=Math.toRadians(ayaw),b=Math.toRadians(byaw),dx=bx-ax,dz=bz-az;
        for(double axis:new double[]{a,a+Math.PI/2,b,b+Math.PI/2}){
            double projection=Math.abs(dx*Math.cos(axis)+dz*Math.sin(axis));
            double r1=aw*Math.abs(Math.cos(axis-a))+al*Math.abs(Math.sin(axis-a));
            double r2=bw*Math.abs(Math.cos(axis-b))+bl*Math.abs(Math.sin(axis-b));
            if(projection>=r1+r2)return false;
        }
        return true;
    }
    static double slip(double old,double speed,double side,boolean handbrake,int grip){
        if(speed<8)return 0;
        double g=clamp(grip,-2,3);
        if(handbrake&&speed>=25&&Math.abs(side)>.1)
            return toward(old,clamp(side,-1,1)*(36-5*g)*Math.min(1,speed/45),2.6);
        return toward(old,0,1.10+.20*g+.20*Math.max(0,g));
    }
    static double damage(double lastKmh){return clamp(Math.abs(lastKmh)/6d,1,25);}
    static boolean canDrive(double fuel,double condition){return fuel>0.0001&&condition>0.0001;}
    // Existing tests / configuration compatibility.
    static double accelerate(double current,double target,double rate){return toward(current,target,current<target?rate:rate*2);}
    static double movementAttribute(int kmh,double condition){return Math.min(.60,kmh/3.6/43.17)*(.45+.55*clamp(condition,0,100)/100);}
}
