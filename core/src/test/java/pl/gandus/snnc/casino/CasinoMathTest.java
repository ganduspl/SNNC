package pl.gandus.snnc.casino;
import java.util.*;
public final class CasinoMathTest {
    private static int checks;
    private static void eq(int a,int b){if(a!=b)throw new AssertionError(a+" != "+b);checks++;}
    private static void ok(boolean b){if(!b)throw new AssertionError();checks++;}
    private static void bad(Runnable r){try{r.run();}catch(IllegalArgumentException ex){checks++;return;}throw new AssertionError("Expected failure");}
    public static void main(String[] args){
        for(int field=4;field<=14;field++)for(int row=0;row<12;row++){
            int total=0;
            eq(0,CasinoMath.roulette(10,field,row,0));
            for(int n=0;n<37;n++)total+=CasinoMath.roulette(10,field,row,n);
            eq(360,total);
        }
        eq(360+20+120,CasinoMath.roulette(10,3,7,7)+CasinoMath.roulette(10,4,0,7)+CasinoMath.roulette(10,14,2,7));
        eq(10001,CasinoMath.fraction(20003,false));eq(20003,CasinoMath.fraction(20003,true));bad(()->CasinoMath.fraction(19,false));bad(()->CasinoMath.fraction(Integer.MAX_VALUE,true));eq(1000000000,CasinoMath.crashPayout(50000000,2000));eq(2147483628,CasinoMath.roulette(CasinoMath.MAX_TICKET,3,7,7));
        Set<Integer> values=new HashSet<>();for(int n:CasinoMath.WHEEL)values.add(n);eq(37,values.size());
        for(int n=0;n<37;n++)ok(values.contains(n));
        int red=0,black=0,green=0,number=0;
        for(int n=0;n<37;n++){
            red+=CasinoMath.roulette(10,0,0,n);black+=CasinoMath.roulette(10,1,0,n);
            green+=CasinoMath.roulette(10,2,0,n);number+=CasinoMath.roulette(10,3,17,n);
        }
        eq(360,red);eq(360,black);eq(360,green);eq(360,number);
        eq(0,CasinoMath.roulette(100,0,0,0));eq(3600,CasinoMath.roulette(100,3,22,22));eq(0,CasinoMath.roulette(100,3,21,22));
        int low=0,high=0,seven=0;
        for(int a=1;a<=6;a++)for(int b=1;b<=6;b++){low+=CasinoMath.dice(10,0,a+b);high+=CasinoMath.dice(10,1,a+b);seven+=CasinoMath.dice(10,2,a+b);}
        eq(300,low);eq(300,high);eq(300,seven);
        eq(200,CasinoMath.slots(10,0,0,0));eq(80,CasinoMath.slots(10,1,1,1));eq(10,CasinoMath.slots(10,1,1,0));eq(0,CasinoMath.slots(10,1,2,3));
        int sum=0;for(int a=0;a<5;a++)for(int b=0;b<5;b++)for(int c=0;c<5;c++)sum+=CasinoMath.slots(10,a,b,c);
        eq(1120,sum);
        eq(21,CasinoMath.hand(List.of(0,12)));eq(12,CasinoMath.hand(List.of(0,13)));eq(13,CasinoMath.hand(List.of(0,13,26)));
        eq(20,CasinoMath.hand(List.of(9,12)));eq(21,CasinoMath.hand(List.of(0,13,8)));eq(22,CasinoMath.hand(List.of(9,8,2)));
        eq(25,CasinoMath.blackjack(10,List.of(0,12),List.of(8,9)));
        eq(10,CasinoMath.blackjack(10,List.of(0,12),List.of(13,25)));
        eq(0,CasinoMath.blackjack(10,List.of(8,9),List.of(13,25)));
        eq(20,CasinoMath.blackjack(10,List.of(9,12),List.of(8,9)));
        eq(20,CasinoMath.blackjack(10,List.of(9,12),List.of(9,12,2)));
        eq(0,CasinoMath.blackjack(10,List.of(9,8,2),List.of(8,9)));
        eq(10,CasinoMath.blackjack(10,List.of(9,12),List.of(10,11)));
        eq(0,CasinoMath.minePayout(100,0));eq(122,CasinoMath.minePayout(100,1));eq(3420,CasinoMath.minePayout(100,7));
        for(int i=1;i<7;i++)ok(CasinoMath.minePayout(100,i)<CasinoMath.minePayout(100,i+1));
        bad(()->CasinoMath.minePayout(10,8));
        eq(100,CasinoMath.crashTarget(0));eq(194,CasinoMath.crashTarget(.5));eq(2000,CasinoMath.crashTarget(.9999));
        bad(()->CasinoMath.crashTarget(1));bad(()->CasinoMath.crashTarget(Double.NaN));eq(125,CasinoMath.crashPayout(100,125));
        eq(10,CasinoMath.stake(10,-10));eq(10050,CasinoMath.stake(9950,100));eq(110,CasinoMath.stake(10,100));
        eq(Integer.MAX_VALUE,CasinoMath.rankAdd(Integer.MAX_VALUE,100));eq(Integer.MIN_VALUE,CasinoMath.rankAdd(Integer.MIN_VALUE,-100));eq(-30,CasinoMath.rankAdd(10,-40));
        System.out.println("CasinoMathTest: "+checks+" tests passed");
    }
}
