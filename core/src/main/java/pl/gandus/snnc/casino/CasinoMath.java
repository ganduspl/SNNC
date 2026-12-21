package pl.gandus.snnc.casino;
import java.util.*;

final class CasinoMath {
    enum Game {
        ROULETTE("Ruletka","cas_roul"), SLOTS("Automat","cas_slots"), DICE("Kości","cas_dice"),
        BLACKJACK("Blackjack","cas_bj"), MINES("Mines","cas_mines"), CRASH("Crash","cas_crash");
        final String title, objective;
        Game(String title,String objective){this.title=title;this.objective=objective;}
        static Game parse(String s){try{return valueOf(s.toUpperCase(Locale.ROOT));}catch(Exception e){throw new IllegalArgumentException("Nieznana maszyna.");}}
    }
    static final int[] WHEEL={0,32,15,19,4,21,2,25,17,34,6,27,13,36,11,30,8,23,10,5,24,16,33,1,20,14,31,9,22,18,29,7,28,12,35,3,26};
    private static final Set<Integer> RED=Set.of(1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36);
    static boolean red(int n){return RED.contains(n);}
    static String color(int n){return n==0?"Zielone":red(n)?"Czerwone":"Czarne";}
    static int roulette(int stake,int choice,int number,int result){
        if(choice>=4){
            if(result<1||result>36)return 0;
            boolean ok=switch(choice){
                case 4->result%2==1;case 5->result%2==0;
                case 6,7,8->(result-1)/12==choice-6;
                case 9,10,11->(result-1)%3==choice-9;
                case 12->result<=18;case 13->result>=19;
                case 14->(result-1)/3==number;
                default->false;
            };
            return ok?stake*(choice==14?12:choice>=6&&choice<=11?3:2):0;
        }
        boolean win=switch(choice){case 0->red(result);case 1->result!=0&&!red(result);case 2->result==0;case 3->result==number;default->false;};
        return win?stake*(choice>=2?36:2):0;
    }
    // Low 2..6 and high 8..12 each have probability 15/36; seven 6/36.
    static int dice(int stake,int choice,int sum){return (choice==0&&sum<7||choice==1&&sum>7)?stake*2:(choice==2&&sum==7)?stake*5:0;}
    static int slots(int stake,int a,int b,int c){
        if(a==b&&b==c)return stake*(a==0?20:8);
        return (a==b||b==c||a==c)?stake:0;
    }
    static int hand(List<Integer> cards){int total=0,aces=0;for(int card:cards){int rank=card%13+1;if(rank==1){total+=11;aces++;}else total+=Math.min(10,rank);}while(total>21&&aces-->0)total-=10;return total;}
    static int blackjack(int stake,List<Integer> player,List<Integer> dealer){
        int p=hand(player),d=hand(dealer);
        boolean pb=p==21&&player.size()==2, db=d==21&&dealer.size()==2;
        if(p>21||db&&!pb)return 0;
        if(pb&&!db)return stake*5/2;
        if(p==d)return stake;
        return d>21||p>d?stake*2:0;
    }
    static int minePayout(int stake,int safe){if(safe<=0)return 0;if(safe>7)throw new IllegalArgumentException();long numerator=95L*stake,denominator=100;for(int i=0;i<safe;i++){numerator*=9-i;denominator*=7-i;}return (int)(numerator/denominator);}
    static int crashTarget(double u){if(u<0||u>=1||!Double.isFinite(u))throw new IllegalArgumentException();return Math.max(100,Math.min(2000,(int)Math.floor(97/(1-u))));}
    static int crashPayout(int stake,int cents){return Math.toIntExact((long)stake*cents/100);}
    static final int MAX_TICKET=Integer.MAX_VALUE/36;
    static int stake(int current,int delta){return (int)Math.max(10,Math.min(MAX_TICKET,(long)current+delta));}
    static int fraction(int balance,boolean all){
        int amount=all?balance:balance/2;
        if(amount<10)throw new IllegalArgumentException("Minimum 10 PLN. Za małe saldo.");
        if(amount>MAX_TICKET)throw new IllegalArgumentException("Za duża stawka dla limitu wypłat.");
        return amount;
    }
    static int rankAdd(int current,int delta){return (int)Math.max(Integer.MIN_VALUE,Math.min(Integer.MAX_VALUE,(long)current+delta));}
}
