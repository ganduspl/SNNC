package pl.gandus.snnc.creative;
public final class RentalMathTest {
    private static int n;
    private static void ok(boolean b){if(!b)throw new AssertionError("case "+n);n++;}
    private static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException e){n++;return;}throw new AssertionError("case "+n);}
    public static void main(String[] args){
        ok(RentalMath.extend(0,1)==1200);
        ok(RentalMath.extend(1200,5)==7200);
        ok(RentalMath.extend(0,60)==72000);
        ok(RentalMath.extend(0,10080)==RentalMath.MAX_TICKS);
        reject(()->RentalMath.extend(0,10081));
        reject(()->RentalMath.extend(-1,5));
        reject(()->RentalMath.extend(0,0));
        reject(()->RentalMath.extend(Integer.MAX_VALUE,1));
        reject(()->RentalMath.extend(0,Integer.MAX_VALUE));
        ok(RentalMath.tick(1200,true,true,false,false,true)==1180);
        ok(RentalMath.tick(1200,false,true,false,false,true)==1200);
        ok(RentalMath.tick(1200,true,false,false,false,true)==1200);
        ok(RentalMath.tick(1200,true,true,true,false,true)==1200);
        ok(RentalMath.tick(1200,true,true,false,true,true)==1200);
        ok(RentalMath.tick(1200,true,true,false,false,false)==1200);
        ok(RentalMath.tick(5,true,true,false,false,true)==0);
        ok(RentalMath.warning(1210,1190)==60);
        ok(RentalMath.warning(1200,1180)==0);
        ok(RentalMath.warning(100,80)==0);
        ok(RentalMath.warning(110,90)==5);
        ok(RentalMath.warning(20,0)==0);
        ok(RentalMath.seconds(21)==2);
        ok(RentalMath.format(72000).equals("1:00:00"));
        ok(RentalMath.format(1200).equals("01:00"));
        ok(RentalMath.format(0).equals("00:00"));
        System.out.println("SNNC Creative tests passed: "+n);
    }
}
