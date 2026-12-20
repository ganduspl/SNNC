package pl.gandus.snnc.rp;

import java.util.List;

final class RpRules {
    enum Job { LAB, GROW }
    // Preserve original enum IDs for existing underworld.yml/token compatibility.
    enum Kind { POWER, REACTOR, PLANTER, CRYSTAL, HERB, VAPE, MIST, SPARK,
        ROLLER, FINISHER, SOIL, SEED, WATER, CELL, CATALYST, JOINT, VAPE_RED, VAPE_BLUE, BLINKER, CIGARETTE, BATCH, BLINKER_BOROWKA }
    static Kind machine(Job job){return job==Job.LAB?Kind.REACTOR:Kind.PLANTER;}
    static Kind product(Job job){return job==Job.LAB?Kind.CRYSTAL:Kind.HERB;}
    static int cost(Kind kind){return switch(kind){
        case POWER->45;case REACTOR->110;case PLANTER->65;case ROLLER->100;case FINISHER->145;
        case SOIL->8;case SEED->12;case WATER->5;case CELL->25;case CATALYST->20;
        case CRYSTAL->380;case JOINT->210;case VAPE->45;case VAPE_RED,VAPE_BLUE->60;case BLINKER->85;case BLINKER_BOROWKA->150;
        case CIGARETTE->15;case MIST,SPARK->8;default->throw new IllegalArgumentException();};}
    static int sale(Kind kind){return switch(kind){case CRYSTAL->300;case HERB->110;case JOINT->175;case MIST,SPARK->8;default->0;};}
    static int dealerPrice(int inputs,int profit,boolean processed){return inputs+profit+(processed?Math.max(1,profit*3/4):0);}
    static int retailPrice(int base,int dealer){return Math.max(base,dealer+Math.max(10,dealer/10));}
    static int seconds(Job job){return job==Job.LAB?35:25;}
    static int duration(Kind kind){return switch(kind){case PLANTER->25;case REACTOR->15;case FINISHER->20;case ROLLER->8;default->throw new IllegalArgumentException();};}
    static int chance(int completed){return Math.min(20,4+Math.max(0,Math.min(8,completed))*2);}
    static boolean raid(int completed,int roll){return roll>=0&&roll<100&&roll<chance(completed);}
    static int fine(int balance){return Math.min(80,Math.max(0,balance));}
    static boolean contraband(Kind k){return k==Kind.CRYSTAL||k==Kind.HERB||k==Kind.JOINT;}
    static boolean kit(Kind k){return switch(k){case POWER,REACTOR,PLANTER,ROLLER,FINISHER->true;default->false;};}
    static int stationLimit(Kind k){return k==Kind.PLANTER?3:kit(k)?1:0;}
    static boolean supply(Kind k){return switch(k){case SOIL,SEED,WATER,CELL,CATALYST->true;default->false;};}
    static boolean belongs(Job j,Kind k){return k==Kind.POWER||(j==Job.GROW?List.of(Kind.PLANTER,Kind.ROLLER,Kind.SOIL,Kind.SEED,Kind.WATER).contains(k):List.of(Kind.REACTOR,Kind.FINISHER,Kind.CELL,Kind.CATALYST).contains(k));}
    static boolean shop(Kind k){return switch(k){case CRYSTAL,JOINT,VAPE,VAPE_RED,VAPE_BLUE,BLINKER,BLINKER_BOROWKA,CIGARETTE->true;default->false;};}
    static int maxUses(Kind k){return switch(k){case VAPE->12;case VAPE_RED,VAPE_BLUE->18;case BLINKER,BLINKER_BOROWKA->24;case JOINT->5;case CIGARETTE->4;default->1;};}
    static boolean device(Kind k){return maxUses(k)>1;}
    static int nextUses(Kind k,int remaining){if(!device(k)||remaining<1||remaining>maxUses(k))throw new IllegalArgumentException("Nieważna trwałość.");return remaining-1;}
    // Server game ticks, not a physical dose or timing model.
    static final int HOLD_GAP=8, HOLD_STEP=10, HOLD_CAP=4;
    static int holdUnits(long elapsedTicks,int remaining){
        if(elapsedTicks<0||remaining<1)throw new IllegalArgumentException("Nieważny czas lub przedmiot.");
        return Math.min(remaining,1+(int)Math.min(HOLD_CAP-1,elapsedTicks/HOLD_STEP));
    }
    static int effectTicks(Kind k,int units){
        if(!device(k)||units<1||units>HOLD_CAP)throw new IllegalArgumentException("Nieważny efekt gry.");
        if(k==Kind.BLINKER_BOROWKA)return 2400;
        int base=switch(k){case JOINT->240;case BLINKER->220;case CIGARETTE->90;default->120;};
        return base+units*30;
    }
    static int durabilityDamage(int maxDurability,int remaining,int total){
        if(maxDurability<=0||total<=0||remaining<1||remaining>total)throw new IllegalArgumentException("Nieważna trwałość.");
        return Math.min(maxDurability-1,(int)((long)maxDurability*(total-remaining)/total));
    }
}
