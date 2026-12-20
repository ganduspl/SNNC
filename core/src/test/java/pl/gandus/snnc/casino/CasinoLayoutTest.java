package pl.gandus.snnc.casino;
import static pl.gandus.snnc.casino.CasinoMath.Game;
public class CasinoLayoutTest {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Check "+checks);}
    public static void main(String[] args){
        for(int[] axis:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
            int dx=axis[0],dz=axis[1];
            var a=CasinoLayout.compactAnchor(-4.5,20.5,10.5,dx,dz);
            var supports=new java.util.HashSet<String>();
            double pitch=CasinoLayout.pitch(true,true);
            check(pitch*.86<pitch && pitch*3<2);
            check(CasinoLayout.pitch(false,true)==1&&CasinoLayout.pitch(true,false)==1);
            for(int i=0;i<9;i++){
                var pos=CasinoLayout.local(a.x(),a.y(),a.z(),dx,dz,true,
                    CasinoLayout.CRASH.right(i)*pitch,CasinoLayout.CRASH.forward(i)*pitch,0);
                supports.add(Math.floor(pos.x())+":"+Math.floor(pos.y())+":"+Math.floor(pos.z()));
            }
            check(supports.size()==4);
        }
        for(CasinoLayout layout:CasinoLayout.values()){
            if(layout==CasinoLayout.LEGACY)continue;
            for(boolean wall:new boolean[]{false,true}){
                double stepX=layout.across(wall),stepY=layout.along(wall);
                for(int i=0;i<layout.size();i++){
                    double x=layout.right(i)*stepX,y=layout.forward(i)*stepY;
                    check(layout.buttonAt(x,y,stepX,stepY)==layout.at(i));
                    check(layout.buttonAt(x+stepX*.5,y,stepX,stepY)==-1);
                }
            }
            double width=layout.across(false)*layout.width,depth=layout.along(false)*layout.rows;
            switch(layout){
                case BLACKJACK->check(width<=3&&depth<=2);
                case ROULETTE->check(width<=4&&depth<=3);
                case DICE->check(width<=2&&depth<=2);
                case MINES,CRASH->check(width<=1&&depth<=1);
                case SLOTS->check(layout.across(true)*2.22<1&&layout.along(true)*2.98<2);
                default->throw new AssertionError();
            }
        }
        int[] sizes={25,15,9,12,15,9};
        Game[] games={Game.ROULETTE,Game.BLACKJACK,Game.SLOTS,Game.DICE,Game.MINES,Game.CRASH};
        for(int j=0;j<games.length;j++){
            CasinoLayout l=CasinoLayout.modern(games[j]);
            check(l.size()==sizes[j]);
            for(int i=0;i<l.size();i++)check(l.index(l.at(i))==i);
            for(int id:new int[]{20,21,22,23,24})check(l.index(id)>=0);
            check(CasinoLayout.supportsWall(games[j])==(j==2||j==4||j==5));
        }
        for(int id:new int[]{15,16})check(CasinoLayout.BLACKJACK.index(id)>=0);
        for(int id:new int[]{15,16,17})check(CasinoLayout.DICE.index(id)>=0);
        for(int id:new int[]{1,2,3,6,7,8,11,12,13,17})check(CasinoLayout.MINES.index(id)>=0);
        check(CasinoLayout.CRASH.index(17)>=0);
        for(int i=0;i<25;i++)check(CasinoLayout.LEGACY.at(i)==i);
        for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
            for(boolean wall:new boolean[]{false,true}){
                var r=CasinoLayout.local(0,0,0,d[0],d[1],wall,1,0,0);
                check(r.x()==-d[1]&&r.z()==d[0]&&r.y()==0);
                var f=CasinoLayout.local(0,0,0,d[0],d[1],wall,0,1,0);
                check(wall?f.y()==1:f.x()==d[0]&&f.z()==d[1]);
                var n=CasinoLayout.local(0,0,0,d[0],d[1],wall,0,0,1);
                check(wall?n.x()==-d[0]&&n.z()==-d[1]:n.y()==1);
            }
        }
        for(int k=0;k<37;k++){
            double prev=CasinoEffectsMath.wheelPosition(k,0);
            check(prev==0);
            double previousStep=Double.POSITIVE_INFINITY;
            for(int tick=1;tick<=100;tick++){
                double next=CasinoEffectsMath.wheelPosition(k,tick);
                check(next>=prev&&next-prev<=previousStep+1e-8);
                previousStep=next-prev;prev=next;
            }
            check(prev%37==k);
        }
        int[] values={-10,0,1,99,100,499,500,1999,2000,9999,10000,Integer.MAX_VALUE};
        int[] tiers={0,0,1,1,2,2,3,3,4,4,5,5};
        for(int i=0;i<values.length;i++)check(CasinoEffectsMath.tier(values[i])==tiers[i]);
        check(CasinoEffectsMath.cooldownSeconds(100,5_000_000_000L)==5);
        check(CasinoEffectsMath.cooldownSeconds(0,1)==1);
        check(CasinoEffectsMath.cooldownSeconds(21,0)==2);
        check(CasinoEffectsMath.cooldownSeconds(0,0)==0);
        System.out.println("CasinoLayoutTest OK: "+checks+" checks");
    }
}
