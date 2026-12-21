package pl.gandus.snnc.bank;

import pl.gandus.snnc.economy.MoneyMath;
import java.util.*;

/** Main-thread operations on a single authoritative scoreboard. */
final class BankTransactions {
    static final List<Integer> DENOMINATIONS = List.of(10,20,50,100,200,500,1000,1,2,5);
    static List<Integer> split(int amount){
        if(amount<1||amount>36000)throw new IllegalArgumentException("Podaj kwotę 1–36 000 PLN.");
        List<Integer> result=new ArrayList<>();
        for(int d:new int[]{1000,500,200,100,50,20,10,5,2,1})
            while(amount>=d){result.add(d);amount-=d;}
        return result;
    }
    static void issueBatch(Store store,List<Note> notes,Runnable delivery){
        if(notes.isEmpty()||notes.size()>36)throw new IllegalArgumentException("Wypłata wymaga 1–36 banknotów.");
        Set<String> ids=new HashSet<>();
        int total=0;
        for(Note note:notes){
            if(!validNote(note)||!ids.add(note.serial())||store.value(note.serial())!=null)
                throw new IllegalArgumentException("Nieprawidłowy numer banknotu.");
            total+=note.amount();
        }
        int before=store.balance();
        store.balance(MoneyMath.withdraw(before,total));
        try{
            for(Note n:notes)store.value(n.serial(),n.amount());
            delivery.run();
        }catch(RuntimeException failure){
            for(String id:ids)try{store.value(id,0);}catch(RuntimeException err){failure.addSuppressed(err);}
            store.balance(before);
            throw failure;
        }
    }
    record Note(String serial, int amount) {}
    interface Store {
        int balance();
        void balance(int value);
        // null = never issued; zero = redeemed; positive = currently redeemable
        Integer value(String serial);
        void value(String serial, int amount);
    }
    static boolean validSerial(String s) { return s != null && s.matches("[a-f0-9]{32}"); }
    static boolean validNote(Note n) { return n != null && validSerial(n.serial()) && DENOMINATIONS.contains(n.amount()); }
    static boolean redeemable(Store store, Note note) {
        return validNote(note) && Objects.equals(store.value(note.serial()), note.amount());
    }
    static void issue(Store store, Note note) {
        if (!validNote(note)) throw new IllegalArgumentException("Niedozwolony banknot.");
        if (store.value(note.serial()) != null) throw new IllegalArgumentException("Numer seryjny już istnieje.");
        int before = store.balance();
        int after = MoneyMath.withdraw(before, note.amount());
        store.balance(after);
        try { store.value(note.serial(), note.amount()); }
        catch (RuntimeException e) { store.balance(before); throw e; }
    }
    static void redeem(Store store, Note note) {
        if (!redeemable(store,note)) throw new IllegalArgumentException("Banknot nieważny lub już wpłacony.");
        int before = store.balance();
        int after = MoneyMath.deposit(before, note.amount());
        store.value(note.serial(), 0);
        try { store.balance(after); }
        catch (RuntimeException e) { store.value(note.serial(), note.amount()); throw e; }
    }
    // Called only if delivery failed in the same synchronous transaction.
    static void cancelIssue(Store store, Note note, int before) {
        if (!redeemable(store,note)) throw new IllegalStateException("Banknot zmienił status.");
        store.value(note.serial(), 0);
        store.balance(before);
    }
}
