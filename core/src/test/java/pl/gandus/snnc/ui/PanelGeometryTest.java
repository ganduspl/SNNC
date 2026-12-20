package pl.gandus.snnc.ui;
public final class PanelGeometryTest {
    private static int tests;
    private static void eq(double a,double b){
        if(Math.abs(a-b)>1e-6)throw new AssertionError(a+" != "+b);tests++;
    }
    public static void main(String[] args){
        for(boolean bank:new boolean[]{false,true}){
            int count=bank?15:9;
            for(int i=1;i<=count;i++){
                double x=KeyGrid.x(i),y=KeyGrid.y(i,bank);
                eq(KeyGrid.key(x,y,bank),i);
                eq(KeyGrid.key(x+.12,y-.08,bank),i);
                eq(KeyGrid.key(x+.15,y,bank),0);
                eq(KeyGrid.key(x,y+(bank?.105:.128),bank),0);
            }
            eq(KeyGrid.key(0,-.01,bank),0);
            eq(KeyGrid.key(0,bank?1.5:.92,bank),0);
        }
        for(int base:new int[]{-100,0,100}){
            for(int sign:new int[]{-1,1}){
                double cell=base+.5,along=cell+sign*PanelGeometry.OLD_DEPTH;
                var x=PanelGeometry.migrate(along,cell);
                eq(cell+sign*PanelGeometry.HIT_DEPTH,x.x());eq(cell,x.z());
                var z=PanelGeometry.migrate(cell,along);
                eq(cell,z.x());eq(cell+sign*PanelGeometry.HIT_DEPTH,z.z());
                var repeat=PanelGeometry.migrate(x.x(),x.z());eq(x.x(),repeat.x());eq(x.z(),repeat.z());
                repeat=PanelGeometry.migrate(z.x(),z.z());eq(z.x(),repeat.x());eq(z.z(),repeat.z());
            }
        }
        eq(.10,PanelGeometry.HIT_DEPTH+PanelGeometry.HIT_WIDTH/2-.5);
        eq(.14,1-PanelGeometry.HIT_WIDTH);
        eq(.40,PanelGeometry.SUBTITLE_SCALE);
        var unknown=PanelGeometry.migrate(20.3,20.2);eq(20.3,unknown.x());eq(20.2,unknown.z());
        System.out.println("PanelGeometryTest: "+tests+" tests passed");
    }
}
