package pl.gandus.snnc.bank;
import java.util.*;
import java.nio.file.*;
import java.util.logging.Logger;

public final class BankTransactionsTest {
    private static int count;
    private static final String A="a".repeat(32), B="b".repeat(32), C="c".repeat(32);
    static final class State implements BankTransactions.Store {
        int money;boolean failValue,failBalance; final Map<String,Integer> notes;
        State(int money,Map<String,Integer> notes){this.money=money;this.notes=notes;}
        public int balance(){return money;}
        public void balance(int x){if(failBalance)throw new IllegalStateException();money=x;}
        public Integer value(String id){return notes.get(id);}
        public void value(String id,int x){if(failValue)throw new IllegalStateException();notes.put(id,x);}
    }
    private static void eq(Object expected,Object real){
        if(!Objects.equals(expected,real))throw new AssertionError(expected+" != "+real);count++;
    }
    private static void reject(Runnable r){
        try{r.run();}catch(IllegalArgumentException|IllegalStateException ex){count++;return;}
        throw new AssertionError("Expected exception");
    }
    public static void main(String[] args)throws Exception{
        eq(List.of(1000,50),BankTransactions.split(1050));
        eq(List.of(5,2,1),BankTransactions.split(8));
        reject(()->BankTransactions.split(0));
        for(int i=1;i<=36000;i++)if(BankTransactions.split(i).stream().mapToInt(Integer::intValue).sum()!=i)throw new AssertionError(i);
        var batch=List.of(new BankTransactions.Note(A,1000),new BankTransactions.Note(B,50));
        var atm=new State(1050,new HashMap<>());
        reject(()->BankTransactions.issueBatch(atm,List.of(batch.get(1),batch.get(1)),()->{}));
        reject(()->BankTransactions.issueBatch(atm,batch,()->{throw new IllegalStateException();}));
        eq(1050,atm.money);
        for(var note:batch)eq(false,BankTransactions.redeemable(atm,note));
        var ok=new State(1050,new HashMap<>());
        BankTransactions.issueBatch(ok,batch,()->{});
        eq(0,ok.money);
        for(var note:batch)BankTransactions.redeem(ok,note);
        eq(1050,ok.money);
        var ledger=new HashMap<String,Integer>();
        var p=new State(1000,ledger);var other=new State(0,ledger);
        var a=new BankTransactions.Note(A,100);var b=new BankTransactions.Note(B,500);
        eq(true,BankTransactions.validNote(a));
        eq(false,BankTransactions.validNote(new BankTransactions.Note("bad",100)));
        eq(false,BankTransactions.validNote(new BankTransactions.Note(A,999)));
        eq(false,BankTransactions.redeemable(p,a));
        reject(()->BankTransactions.redeem(p,a));
        BankTransactions.issue(p,a);
        eq(900,p.money);eq(100,ledger.get(A));
        reject(()->BankTransactions.issue(p,a));
        eq(900,p.money);
        eq(false,BankTransactions.redeemable(p,new BankTransactions.Note(A,1000)));
        reject(()->BankTransactions.redeem(p,new BankTransactions.Note(A,1000)));
        BankTransactions.redeem(other,a);
        eq(100,other.money);eq(0,ledger.get(A));
        reject(()->BankTransactions.redeem(p,a));
        reject(()->BankTransactions.redeem(other,a));
        eq(100,other.money);eq(900,p.money);
        var restarted=new State(900,new HashMap<>(ledger));
        reject(()->BankTransactions.redeem(restarted,a));
        reject(()->BankTransactions.issue(restarted,a));
        reject(()->BankTransactions.issue(other,b));
        eq(null,ledger.get(B));eq(100,other.money);
        BankTransactions.issue(p,b);eq(400,p.money);
        var rich=new State(Integer.MAX_VALUE,ledger);
        reject(()->BankTransactions.redeem(rich,b));eq(500,ledger.get(B));
        eq(Integer.MAX_VALUE,rich.money);
        other.failBalance=true;reject(()->BankTransactions.redeem(other,b));eq(500,ledger.get(B));
        other.failBalance=false;
        BankTransactions.redeem(other,b);eq(600,other.money);eq(0,ledger.get(B));
        var c=new BankTransactions.Note(C,200);
        p.failValue=true;reject(()->BankTransactions.issue(p,c));eq(400,p.money);eq(null,ledger.get(C));
        p.failValue=false;BankTransactions.issue(p,c);eq(200,p.money);
        BankTransactions.cancelIssue(p,c,400);eq(400,p.money);eq(0,ledger.get(C));
        reject(()->BankTransactions.redeem(other,c));
        Path dir=Files.createTempDirectory("snnc-bank-history");
        try{
            var history=new BankHistory(dir,Logger.getLogger("bank-test"));
            UUID id=UUID.randomUUID();eq(List.of(),history.read(id));
            for(int i=1;i<=25;i++)history.add(id,"+"+i,i);
            var reloaded=new BankHistory(dir,Logger.getLogger("bank-test")).read(id);
            eq(20,reloaded.size());eq(true,reloaded.get(0).contains("+6 PLN"));
            eq(true,reloaded.get(19).contains("+25 PLN"));eq(List.of(),history.read(UUID.randomUUID()));
        }finally{try(var files=Files.list(dir)){for(Path file:files.toList())Files.delete(file);}Files.delete(dir);}
        System.out.println("SNNC Bank tests passed: "+count);
    }
}
