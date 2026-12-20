package pl.gandus.snnc.shops;

import java.util.Map;
import java.util.UUID;

/** Server-owned identity: item lore and client NBT never determine remaining uses. */
final class DiscLedger {
    static final int USES=10;
    record Disc(UUID owner,String track,int uses){}
    static boolean accepts(Disc disc,UUID owner){return disc!=null&&disc.owner().equals(owner)&&disc.uses()>0&&disc.uses()<=USES;}
    static Disc consume(Map<UUID,Disc> ledger,UUID id,UUID owner){
        Disc old=ledger.get(id);
        if(!accepts(old,owner))throw new IllegalArgumentException("Nieważna płyta lub inny właściciel.");
        Disc next=new Disc(old.owner(),old.track(),old.uses()-1);
        if(next.uses()==0)ledger.remove(id);else ledger.put(id,next);
        return next;
    }
    static int price(int configured){return Math.max(2000,Math.min(1000000,configured));}
}
