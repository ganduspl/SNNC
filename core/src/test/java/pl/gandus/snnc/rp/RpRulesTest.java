package pl.gandus.snnc.rp;
import static pl.gandus.snnc.rp.RpRules.*;
public class RpRulesTest {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Check "+checks);}
    public static void main(String[] args){
        for(Job j:Job.values()){
            check(kit(machine(j)));check(contraband(product(j)));check(sale(product(j))>15);check(seconds(j)>=25);
        }
        check(machine(Job.LAB)!=machine(Job.GROW));check(product(Job.LAB)!=product(Job.GROW));
        int prev=0;
        for(int i=0;i<1000;i++){
            int chance=chance(i);check(chance>=prev&&chance<=42);prev=chance;
            int count=0;for(int roll=0;roll<100;roll++)if(raid(i,roll))count++;
            check(count==chance);check(!raid(i,-1));check(!raid(i,100));
            check(fine(i)==Math.min(i,80));
        }
        check(fine(-100)==0);check(fine(Integer.MAX_VALUE)==80);
        for(Kind k:Kind.values())if(kit(k)||k==Kind.VAPE||k==Kind.MIST||k==Kind.SPARK)check(cost(k)>0);
        System.out.println("RpRulesTest OK: "+checks+" checks");
    }
}
