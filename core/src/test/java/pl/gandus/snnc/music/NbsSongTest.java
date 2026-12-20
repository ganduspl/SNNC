package pl.gandus.snnc.music;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public final class NbsSongTest {
    public static void main(String[] args)throws Exception{
        ClassLoader cl=NbsSongTest.class.getClassLoader();int count=0,custom=0,notes=0;
        try(BufferedReader r=new BufferedReader(new InputStreamReader(Objects.requireNonNull(cl.getResourceAsStream("music/songs/index.txt")),StandardCharsets.UTF_8))){
            for(String line;(line=r.readLine())!=null;){
                String id=line.split("\t",2)[0];try(InputStream in=Objects.requireNonNull(cl.getResourceAsStream("music/songs/"+id+".nbs"))){
                    NbsSong song=NbsSong.read(in);if(song.noteCount()<=0||song.frames().isEmpty()||song.durationTicks()<=0)throw new AssertionError(id);
                    int previous=-1;for(var f:song.frames()){if(f.tick()<=previous||f.tick()>=song.durationTicks())throw new AssertionError(id);previous=f.tick();for(var n:f.notes())if(n.instrument()<0||n.instrument()>15||n.pitch()<.499f||n.pitch()>2.001f||n.volume()<=0||n.volume()>1)throw new AssertionError(id);}
                    count++;notes+=song.noteCount();if(song.customNotes()>0)custom++;
                    System.out.println(id+" | "+song.noteCount()+" notes | "+song.durationTicks()+" ticks | custom "+song.customNotes());
                }
            }
        }
        if(count!=45)throw new AssertionError("Expected 45 tracks, got "+count);
        try{NbsSong.read(new ByteArrayInputStream(new byte[5]));throw new AssertionError("Malformed header accepted");}catch(IOException expected){}
        if(NbsSong.toTick(10,1000)!=20||NbsSong.toTick(20,2000)!=20)throw new AssertionError("Timing");
        System.out.println("NBS verification OK: "+count+" tracks, "+notes+" notes, "+custom+" tracks with custom instruments");
    }
}
