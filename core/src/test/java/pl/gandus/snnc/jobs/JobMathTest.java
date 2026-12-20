package pl.gandus.snnc.jobs;
import static pl.gandus.snnc.jobs.JobMath.*;
public class JobMathTest {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Check "+checks);}
    static void reject(Runnable r){boolean bad=false;try{r.run();}catch(IllegalArgumentException ex){bad=true;}check(bad);}
    public static void main(String[] args){
        for(Type t:Type.values()){
            Pay p=new Pay(t.seconds,t.base,t.bonus);
            check(pay(p,0,1)==t.base);
            check(pay(p,t.seconds,1)==t.base+t.seconds*t.bonus);
            check(pay(p,-10,1)==t.base);
            check(pay(p,10000,1)==pay(p,t.seconds,1));
            check(pay(p,0,100)==t.base+t.base/2);
            check(allowed(t,Role.PICKUP)==(t==Type.WAREHOUSE));
            for(Role role:new Role[]{Role.START,Role.TARGET,Role.RANKING})check(allowed(t,role));
        }
        reject(()->new Pay(4,1,1));reject(()->new Pay(601,1,1));reject(()->new Pay(20,0,1));reject(()->new Pay(20,10001,1));reject(()->new Pay(20,1,-1));reject(()->new Pay(20,1,101));
        check(pay(new Pay(600,10000,100),600,6)==75000);
        for(int i=0;i<100;i++)check(nextStreak(i)==Math.min(6,i+1));
        check(remaining(10_000_000_000L,10_000_000_000L)==0);
        check(remaining(10_000_000_000L,9_999_999_999L)==1);
        check(remaining(10_000_000_000L,8_000_000_000L)==2);
        check(remaining(10_000_000_000L,10_100_000_000L)==0);
        for(int i=0;i<=100;i++)check(waitSeconds(i)==(i+19)/20);
        for(int target:new int[]{1,10,100,1000,100000})for(int seconds:new int[]{20,60,120,600}){
            check(averagePay(target,seconds,seconds/2,3)==target);
            check(averagePay(target,seconds,seconds,5)>=averagePay(target,seconds,0,1));
            check(averagePay(target,seconds,0,1)>=1);
        }
        System.out.println("JobMathTest OK: "+checks+" checks");
    }
}
