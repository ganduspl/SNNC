package pl.gandus.snnc.rp;

final class RpRules {
    enum Job { LAB, GROW }
    enum Kind { POWER, REACTOR, PLANTER, CRYSTAL, HERB, VAPE, MIST, SPARK }
    static Kind machine(Job job){return job==Job.LAB?Kind.REACTOR:Kind.PLANTER;}
    static Kind product(Job job){return job==Job.LAB?Kind.CRYSTAL:Kind.HERB;}
    static int cost(Kind kind){return switch(kind){case POWER->45;case REACTOR->90;case PLANTER->65;case VAPE->35;case MIST,SPARK->8;default->throw new IllegalArgumentException();};}
    static int sale(Kind kind){return switch(kind){case CRYSTAL->90;case HERB->65;default->0;};}
    static int seconds(Job job){return job==Job.LAB?35:25;}
    static int chance(int completed){return Math.min(42,8+Math.max(0,Math.min(10,completed))*4);}
    static boolean raid(int completed,int roll){return roll>=0&&roll<100&&roll<chance(completed);}
    static int fine(int balance){return Math.min(80,Math.max(0,balance));}
    static boolean contraband(Kind k){return k==Kind.CRYSTAL||k==Kind.HERB;}
    static boolean kit(Kind k){return k==Kind.POWER||k==Kind.REACTOR||k==Kind.PLANTER;}
}
