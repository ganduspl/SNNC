package pl.gandus.snnc.ui;
public final class KeyGrid {
    private KeyGrid(){}
    public static double x(int slot){return ((slot-1)%3-1)*.30;}
    public static double y(int slot,boolean atm){return (atm?1.27:.66)-(slot-1)/3*(atm?.21:.256);}
    public static int key(double right,double up,boolean atm){
        for(int i=1;i<=(atm?15:9);i++)
            if(Math.abs(right-x(i))<=.139&&Math.abs(up-y(i,atm))<=(atm?.094:.115))return i;
        return 0;
    }
}
