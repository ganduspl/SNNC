package pl.gandus.snnc.jobs;

import java.util.Arrays;

/** Pure task progress; visuals may be recreated without resetting work. */
final class WorkProgress {
    private final int[] hits;
    WorkProgress(int size,int perNode){
        if(size<1||size>12||perNode<1||perNode>10)throw new IllegalArgumentException();
        hits=new int[size];Arrays.fill(hits,perNode);
    }
    boolean hit(int index){if(index<0||index>=hits.length||hits[index]==0)return false;hits[index]--;return true;}
    int left(int index){return hits[index];}
    int remaining(){int n=0;for(int hit:hits)if(hit>0)n++;return n;}
}
