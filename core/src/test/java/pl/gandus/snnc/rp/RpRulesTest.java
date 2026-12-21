package pl.gandus.snnc.rp;
import static pl.gandus.snnc.rp.RpRules.*;
public class RpRulesTest {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Check "+checks);}
    public static void main(String[] args){
        check(Job.values().length==3);check(sale(product(Job.COKE))==1400);check(java.util.Arrays.stream(Job.values()).flatMap(j->route(j).stream()).distinct().count()==12);
        for(Job j:Job.values()){
            check(kit(machine(j)));check(contraband(product(j)));check(sale(product(j))>15);check(seconds(j)>=25);
        }
        check(machine(Job.LAB)!=machine(Job.GROW));check(product(Job.LAB)!=product(Job.GROW));
        int prev=0;
        for(int i=0;i<1000;i++){
            int chance=chance(i);check(chance>=prev&&chance<=20);prev=chance;
            int count=0;for(int roll=0;roll<100;roll++)if(raid(i,roll))count++;
            check(count==chance);check(!raid(i,-1));check(!raid(i,100));check(fine(i)==Math.min(i,80));
        }
        check(fine(-100)==0);check(fine(Integer.MAX_VALUE)==80);
        check(stationLimit(Kind.PLANTER)==3);check(stationLimit(Kind.ROLLER)==1);check(stationLimit(Kind.REACTOR)==1);check(stationLimit(Kind.FINISHER)==1);
        check(!belongs(Job.LAB,Kind.PLANTER));check(!belongs(Job.GROW,Kind.FINISHER));check(!belongs(Job.GROW,Kind.CATALYST));check(!belongs(Job.LAB,Kind.WATER));
        check(Job.values().length==3);check(sale(product(Job.COKE))==1400);check(java.util.Arrays.stream(Job.values()).flatMap(j->route(j).stream()).distinct().count()==12);
        for(Job j:Job.values()){
            check(new java.util.HashSet<>(route(j)).size()==4);check(seconds(j)>=100);
            for(int i=0;i<4;i++){Kind k=route(j).get(i);check(kit(k)&&belongs(j,k));check(partial(stage(j,i))==(i<3));}
            check(stage(j,3)==product(j));
        }
        check(sale(Kind.CRYSTAL)==1600);
        check(sale(Kind.HERB)>cost(Kind.SEED)+cost(Kind.SOIL)+cost(Kind.WATER));check(sale(Kind.JOINT)>sale(Kind.HERB));check(sale(Kind.CRYSTAL)>cost(Kind.CELL)+cost(Kind.CATALYST));
        for(Kind k:Kind.values()){
            if(kit(k)||supply(k)||shop(k))check(cost(k)>0);
            if(shop(k))check(cost(k)>sale(k));
            if(device(k)){
                int uses=maxUses(k),prior=-1;
                for(int left=uses;left>0;left--){
                    check(nextUses(k,left)==left-1);int damage=durabilityDamage(25,left,uses);
                    check(damage>=prior&&damage<25);prior=damage;
                }
                check(durabilityDamage(25,uses,uses)==0);
                try{nextUses(k,0);throw new AssertionError("accepted spent token");}catch(IllegalArgumentException expected){checks++;}
            }
        }
        check(!shop(Kind.HERB));check(!shop(Kind.MIST));check(!shop(Kind.SPARK));check(!contraband(Kind.BATCH));check(!kit(Kind.BATCH));check(contraband(Kind.JOINT));
        for(Kind k:Kind.values())if(device(k)){
            int remaining=maxUses(k);
            for(int t=0;t<120;t++){
                int n=holdUnits(t,remaining);
                check(n>=1&&n<=HOLD_CAP&&n<=remaining);
                if(t>0)check(n>=holdUnits(t-1,remaining));
                check(effectTicks(k,n)>0);
            }
            check(holdUnits(0,remaining)==1);
            check(holdUnits(100,1)==1);
        }
        check(maxUses(Kind.JOINT)>1&&maxUses(Kind.CIGARETTE)>1);
        check(effectTicks(Kind.JOINT,1)>effectTicks(Kind.VAPE,1));
        check(effectTicks(Kind.BLINKER,1)>effectTicks(Kind.VAPE,1));
        check(shop(Kind.BLINKER_BOROWKA));check(effectTicks(Kind.BLINKER_BOROWKA,1)==2400);check(effectTicks(Kind.BLINKER_BOROWKA,4)==2400);
        for(int profit:new int[]{1,85,255,100000})for(int cost:new int[]{25,45,3000000}){
            int raw=dealerPrice(cost,profit,false),processed=dealerPrice(cost,profit,true);
            check(raw-cost==profit);check(processed>raw);check(retailPrice(210,processed)>processed);
            check(retailPrice(380,raw)>raw);
        }
        System.out.println("RpRulesTest OK: "+checks+" checks");
    }
}
