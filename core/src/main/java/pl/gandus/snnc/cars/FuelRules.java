package pl.gandus.snnc.cars;

public final class FuelRules {
    private FuelRules(){}
    public enum Grade {
        PB95("Pb 95",8),PB98("Pb 98",10),DIESEL("Diesel",9);
        public final String label;public final int price;
        Grade(String label,int price){this.label=label;this.price=price;}
        public String key(){return name().toLowerCase(java.util.Locale.ROOT);}
    }
    static boolean diesel(CarRules.Model m){return switch(m){case SUV,VAN,PICKUP,TRUCK->true;default->false;};}
    static boolean compatible(CarRules.Model m,Grade f){return !m.scooter()&&diesel(m)==(f==Grade.DIESEL);}
    static double amount(double current,double capacity){
        if(!Double.isFinite(current)||!Double.isFinite(capacity)||current<0||capacity<current)throw new IllegalArgumentException("Invalid tank");
        return Math.min(1,capacity-current);
    }
    static int cost(double liters,int price){if(liters<0||liters>1||!Double.isFinite(liters)||price<0||price>10000)throw new IllegalArgumentException("Invalid price or liters");return (int)Math.ceil(liters*price-1e-8);}
    static boolean detected(int chance,int roll){if(chance<0||chance>100||roll<0||roll>=100)throw new IllegalArgumentException("Invalid chance");return roll<chance;}
    static int penalty(int debt,int fine){return Math.addExact(debt,fine);}
}
