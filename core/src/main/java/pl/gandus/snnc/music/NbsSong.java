package pl.gandus.snnc.music;

import java.io.*;
import java.util.*;

/** NBS legacy and versions 1–5. All timeline units in Frame are Minecraft server ticks. */
public record NbsSong(int durationTicks, List<Frame> frames, int noteCount, int customNotes, int foldedNotes) {
    public record Note(int instrument, float pitch, float volume, float pan){}
    public record Frame(int tick, List<Note> notes){}
    private record Raw(int tick,int layer,int instrument,int key,int velocity,int pan,int fine){}
    private static final int MAX_NOTES=400_000, MAX_TICKS=20*60*60, MAX_BYTES=12_000_000;
    private static final class Reader {
        final DataInputStream in;
        Reader(InputStream in){this.in=new DataInputStream(new BufferedInputStream(in));}
        int u8()throws IOException{return in.readUnsignedByte();}
        int u16()throws IOException{return u8()|(u8()<<8);}
        int i32()throws IOException{return u16()|(u16()<<16);}
        void skipString()throws IOException{int len=i32();if(len<0||len>1_000_000)throw new IOException("Nieprawidłowy napis NBS.");in.skipNBytes(len);}
    }
    public static NbsSong read(InputStream input)throws IOException{
        byte[] bytes=input.readNBytes(MAX_BYTES+1);
        if(bytes.length>MAX_BYTES)throw new IOException("Plik NBS przekracza 12 MB.");
        Reader r=new Reader(new ByteArrayInputStream(bytes));
        int length=r.u16(),version=0,vanilla=16;
        if(length==0){version=r.u8();vanilla=r.u8();if(version<1||version>5||vanilla>127)throw new IOException("Nieobsługiwany format NBS.");length=version>=3?r.u16():0;}
        int layers=r.u16();if(layers>8192)throw new IOException("Za dużo warstw NBS.");
        for(int i=0;i<4;i++)r.skipString();
        int tempo=r.u16();if(tempo<50||tempo>30000)throw new IOException("Nieprawidłowe tempo NBS.");
        r.in.skipNBytes(23);r.skipString();if(version>=4)r.in.skipNBytes(4);
        List<Raw> raw=new ArrayList<>();int tick=-1;
        while(true){
            int jump=r.u16();if(jump==0)break;
            tick+=jump;if(tick<0||toTick(tick,tempo)>MAX_TICKS)throw new IOException("Utwór przekracza godzinę.");
            int layer=-1;
            while(true){
                int up=r.u16();if(up==0)break;
                layer+=up;if(layer<0||layer>8192)throw new IOException("Nieprawidłowa warstwa.");
                int instrument=r.u8(),key=r.u8(),velocity=100,pan=100,fine=0;
                if(version>=4){velocity=r.u8();pan=r.u8();fine=(short)r.u16();}
                if(key>87||raw.size()>=MAX_NOTES)throw new IOException("Nieprawidłowa nuta lub limit nut.");
                raw.add(new Raw(tick,layer,instrument,key,Math.min(100,velocity),Math.min(200,pan),fine));
            }
        }
        if(raw.isEmpty())throw new IOException("Utwór nie zawiera nut.");
        int[] layerVolume=new int[layers],layerPan=new int[layers];Arrays.fill(layerVolume,100);Arrays.fill(layerPan,100);
        for(int i=0;i<layers;i++){
            // Some old exporters omit the optional layer metadata entirely.
            if(r.in.available()==0)break;
            r.skipString();if(version>=4)r.u8();layerVolume[i]=Math.min(100,r.u8());if(version>=2)layerPan[i]=Math.min(200,r.u8());
        }
        TreeMap<Integer,List<Note>> timeline=new TreeMap<>();int custom=0,folded=0;
        for(Raw n:raw){
            int instrument=n.instrument;
            if(instrument>=16||(version!=0&&instrument>=vanilla)){instrument=0;custom++;}
            double semitones=n.key-45+n.fine/100.0;
            if(semitones<-12||semitones>12){folded++;while(semitones<-12)semitones+=12;while(semitones>12)semitones-=12;}
            float pitch=(float)Math.pow(2,semitones/12);
            float volume=n.velocity/100f*(n.layer<layers?layerVolume[n.layer]/100f:1f);
            float pan=Math.max(-1f,Math.min(1f,(n.pan-100)/100f+(n.layer<layers?(layerPan[n.layer]-100)/100f:0)));
            if(volume>0)timeline.computeIfAbsent(toTick(n.tick,tempo),k->new ArrayList<>()).add(new Note(instrument,pitch,volume,pan));
        }
        List<Frame> frames=new ArrayList<>();
        timeline.forEach((t,notes)->frames.add(new Frame(t,List.copyOf(notes))));
        // The last real note is authoritative; legacy headers can have stale length/layer counts.
        int duration=Math.max(toTick(tick,tempo)+2,toTick(Math.max(length,tick+1),tempo));
        if(duration>MAX_TICKS)throw new IOException("Utwór przekracza godzinę.");
        return new NbsSong(duration,List.copyOf(frames),raw.size(),custom,folded);
    }
    static int toTick(int nbsTick,int tempo){return (int)Math.round(nbsTick*2000d/tempo);}
}
