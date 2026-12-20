package pl.gandus.snnc.admin;
import java.util.concurrent.atomic.AtomicInteger;
public final class OptionTest {
    private static void must(boolean yes){if(!yes)throw new AssertionError();}
    public static void main(String[] args){
        AtomicInteger n=new AtomicInteger(15);
        Option x=new Option("price","Cena",1,1000000,n::get,n::set);
        must(x.value()==15&&!x.toggle());must(x.adjusted(-100)==1);must(x.adjusted(Integer.MAX_VALUE)==1000000);
        x.set(20);must(n.get()==20);try{x.set(0);throw new AssertionError();}catch(IllegalArgumentException expected){}
        must(n.get()==20);try{x.set(1000001);throw new AssertionError();}catch(IllegalArgumentException expected){}
        Option t=new Option("enabled","Moduł",0,1,()->0,n::set);must(t.toggle());t.set(1);must(n.get()==1);
        System.out.println("Admin OptionTest OK");
    }
}
