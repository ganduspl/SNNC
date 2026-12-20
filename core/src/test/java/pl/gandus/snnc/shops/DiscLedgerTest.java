package pl.gandus.snnc.shops;
import java.util.*;
import static pl.gandus.snnc.shops.DiscLedger.*;
public class DiscLedgerTest{
    public static void main(String[] args){
        Map<UUID,Disc> ledger=new HashMap<>();
        UUID id=UUID.randomUUID(),owner=UUID.randomUUID(),other=UUID.randomUUID();
        ledger.put(id,new Disc(owner,"test-song",USES));
        if(accepts(ledger.get(id),other))throw new AssertionError("Wrong owner");
        try{consume(ledger,id,other);throw new AssertionError("Unauthorized use");}catch(IllegalArgumentException expected){}
        if(ledger.get(id).uses()!=10)throw new AssertionError("Changed");
        // Even many copied physical references to the same id share the ten uses.
        for(int i=9;i>=0;i--)if(consume(ledger,id,owner).uses()!=i)throw new AssertionError("Uses");
        if(ledger.containsKey(id))throw new AssertionError("Spent token");
        try{consume(ledger,id,owner);throw new AssertionError("Replay");}catch(IllegalArgumentException expected){}
        if(price(100)!=2000||price(3500)!=3500||price(Integer.MAX_VALUE)!=1000000)throw new AssertionError("Price");
        System.out.println("DiscLedgerTest OK: 10 uses, owner check, replay rejected, price floor");
    }
}
