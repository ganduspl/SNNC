package pl.gandus.snnc.creative;

public final class WorldEditAccessTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(WorldEditAccess.NODES.contains("worldedit.region.set"));
        check(WorldEditAccess.NODES.contains("worldedit.selection.pos"));
        check(WorldEditAccess.NODES.contains("worldedit.history.undo.self"));
        for(String node:WorldEditAccess.NODES){
            check(node.startsWith("worldedit.")&&!node.contains("*"));
            check(!node.contains("unrestricted")&&!node.contains("override")&&!node.contains("scripting"));
            check(!node.equals("worldedit.history.undo")&&!node.equals("worldedit.history.redo"));
            check(!node.equals("worldedit.anyblock")&&!node.equals("worldedit.setnbt")&&!node.equals("worldedit.reload"));
        }
        int time=RentalMath.extend(0,1);
        check(RentalMath.tick(time,true,true,false,false,true)==time-20);
        check(RentalMath.tick(time,false,true,false,false,true)==time);
        check(RentalMath.tick(time,true,true,false,true,true)==time);
        check(RentalMath.tick(time,true,false,false,false,true)==time);
        check(RentalMath.tick(time,true,true,false,false,false)==time);
        check(RentalMath.tick(20,true,true,false,false,true)==0);
        System.out.println("WorldEditAccessTest OK: "+WorldEditAccess.NODES.size()+" limited nodes, rental checks");
    }
}
