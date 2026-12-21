package pl.gandus.snnc.rp;

import java.util.List;

final class RpRules {
    enum Job { LAB, GROW, COKE }
    // Preserve original enum IDs for existing underworld.yml/token compatibility.
    enum Kind { POWER, REACTOR, PLANTER, CRYSTAL, HERB, VAPE, MIST, SPARK,
        ROLLER, FINISHER, SOIL, SEED, WATER, CELL, CATALYST, JOINT, VAPE_RED, VAPE_BLUE, BLINKER, CIGARETTE, BATCH, BLINKER_BOROWKA, SCAN, PRESS, SEAL, BEAM, CODE, SHEET, ARTWORK, RELICBOX, COKE, CUTTER, DRYER, TANK2, TANK3, PRISM, VAULT }
    static Kind machine(Job job){return route(job).get(0);}
    static Kind product(Job job){return switch(job){case LAB->Kind.CRYSTAL;case GROW->Kind.HERB;case COKE->Kind.COKE;};}
    static int cost(Kind kind){return switch(kind){
        case CUTTER,DRYER,TANK2,TANK3,PRISM,VAULT,SCAN,PRESS,SEAL,BEAM->180;case POWER->45;case REACTOR->110;case PLANTER->65;case ROLLER->100;case FINISHER->145;
        case SOIL->8;case SEED->12;case WATER->5;case CELL->25;case CATALYST->20;
        case CRYSTAL->1850;case JOINT->1750;case VAPE->45;case VAPE_RED,VAPE_BLUE->60;case BLINKER->85;case BLINKER_BOROWKA->150;
        case CIGARETTE->15;case MIST,SPARK->8;default->throw new IllegalArgumentException();};}
    static int sale(Kind kind){return switch(kind){case CRYSTAL->1600;case HERB->900;case JOINT->1556;case COKE->1400;case ARTWORK->1250;case RELICBOX->1450;case MIST,SPARK->8;default->0;};}
    static int dealerPrice(int inputs,int profit,boolean processed){return inputs+profit+(processed?Math.max(1,profit*3/4):0);}
    static int retailPrice(int base,int dealer){return Math.max(base,dealer+Math.max(10,dealer/10));}
    static int seconds(Job job){return route(job).stream().mapToInt(RpRules::duration).sum();}
    static int duration(Kind kind){return switch(kind){case PLANTER->45;case REACTOR->40;case FINISHER->35;case ROLLER->18;case CUTTER->18;case DRYER->32;case TANK2,TANK3->30;case PRISM->26;case VAULT->34;case SCAN->22;case PRESS->28;case SEAL->25;case BEAM->32;default->throw new IllegalArgumentException();};}
    static int chance(int completed){return Math.min(20,4+Math.max(0,Math.min(8,completed))*2);}
    static boolean raid(int completed,int roll){return roll>=0&&roll<100&&roll<chance(completed);}
    static int fine(int balance){return Math.min(80,Math.max(0,balance));}
    static boolean contraband(Kind k){return k==Kind.COKE||k==Kind.ARTWORK||k==Kind.RELICBOX||k==Kind.CRYSTAL||k==Kind.HERB||k==Kind.JOINT;}
    static boolean kit(Kind k){return switch(k){case CUTTER,DRYER,TANK2,TANK3,PRISM,VAULT,SCAN,PRESS,SEAL,BEAM,POWER,REACTOR,PLANTER,ROLLER,FINISHER->true;default->false;};}
    static int stationLimit(Kind k){return k==Kind.PLANTER?3:kit(k)?1:0;}
    static boolean supply(Kind k){return switch(k){case SOIL,SEED,WATER,CELL,CATALYST->true;default->false;};}
    static List<Kind> route(Job j){return switch(j){
        case GROW->List.of(Kind.PLANTER,Kind.CUTTER,Kind.DRYER,Kind.SEAL);
        case LAB->List.of(Kind.REACTOR,Kind.TANK2,Kind.TANK3,Kind.FINISHER);
        case COKE->List.of(Kind.PRISM,Kind.BEAM,Kind.PRESS,Kind.VAULT);
    };}
    static Kind stage(Job j,int i){return i==3?product(j):List.of(Kind.BATCH,Kind.CODE,Kind.SHEET).get(i);}
    static boolean partial(Kind k){return k==Kind.BATCH||k==Kind.CODE||k==Kind.SHEET;}
    static boolean belongs(Job j,Kind k){return route(j).contains(k)||(j==Job.GROW?
        List.of(Kind.ROLLER,Kind.SOIL,Kind.SEED,Kind.WATER).contains(k):k==Kind.CELL||j==Job.LAB&&k==Kind.CATALYST);}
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
