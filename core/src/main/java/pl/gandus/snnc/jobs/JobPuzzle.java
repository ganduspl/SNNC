package pl.gandus.snnc.jobs;

import java.util.*;
import static pl.gandus.snnc.jobs.JobMath.Type;

/** Server-owned board. A click changes at most one cell; closed menus retain progress. */
final class JobPuzzle {
    enum Result { IGNORED, WRONG, PROGRESS, COMPLETE }
    final Type type;
    private final int[] cells;
    private final BitSet cleared=new BitSet();
    private final int goal;
    private int progress;
    JobPuzzle(Type type,Random random){
        this.type=type;
        int n=switch(type){case MINE,CLEANER->18;case WAREHOUSE->9;case TRASH->6;default->throw new IllegalArgumentException("Brak minigry");};
        goal=switch(type){case MINE,WAREHOUSE->3;case TRASH->6;case CLEANER->8;default->throw new IllegalArgumentException();};
        List<Integer> values=new ArrayList<>();
        if(type==Type.TRASH){for(int i=0;i<n;i++)values.add(i%3);}
        else for(int i=0;i<n;i++)values.add(i<goal?1:0);
        Collections.shuffle(values,random);cells=values.stream().mapToInt(Integer::intValue).toArray();
    }
    int size(){return cells.length;}
    int value(int index){return cells[index];}
    boolean cleared(int index){return cleared.get(index);}
    int progress(){return progress;}
    int goal(){return goal;}
    boolean complete(){return progress>=goal;}
    Result click(int index){
        if(complete())return Result.IGNORED;
        if(type==Type.TRASH){
            if(index<0||index>=3)return Result.IGNORED;
            if(index!=cells[progress])return Result.WRONG;
            progress++;
        }else{
            if(index<0||index>=cells.length||cleared.get(index))return Result.IGNORED;
            if(cells[index]==0&&(type==Type.WAREHOUSE||type==Type.CLEANER))return Result.WRONG;
            cleared.set(index);
            if(cells[index]==1)progress++;
        }
        return complete()?Result.COMPLETE:Result.PROGRESS;
    }
}
