package pl.gandus.snnc.admin;

import java.util.function.IntSupplier;
import java.util.function.IntConsumer;

/** Validated server-side settings, with the same setter for GUI and exact commands. */
public record Option(String key, String label, int min, int max, IntSupplier read, IntConsumer write) {
    public Option {
        if(min>max)throw new IllegalArgumentException("Invalid range");
    }
    public int value(){return read.getAsInt();}
    public boolean toggle(){return min==0&&max==1;}
    public void set(int value){
        if(value<min||value>max)throw new IllegalArgumentException("Zakres: "+min+" – "+max);
        write.accept(value);
    }
    public int adjusted(int delta){return (int)Math.max(min,Math.min(max,(long)value()+delta));}
}
