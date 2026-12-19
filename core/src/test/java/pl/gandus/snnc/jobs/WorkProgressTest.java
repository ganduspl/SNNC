package pl.gandus.snnc.jobs;
public class WorkProgressTest {
    public static void main(String[] args){
        int checks=0;
        for(int size=1;size<=12;size++)for(int hits=1;hits<=10;hits++){
            WorkProgress p=new WorkProgress(size,hits);
            if(p.remaining()!=size||p.hit(-1)||p.hit(size))throw new AssertionError();checks+=3;
            for(int i=0;i<size;i++){
                for(int h=hits;h>0;h--){if(p.left(i)!=h||!p.hit(i))throw new AssertionError();checks+=2;}
                if(p.hit(i)||p.remaining()!=size-i-1)throw new AssertionError();checks+=2;
            }
        }
        System.out.println("WorkProgressTest OK: "+checks+" checks");
    }
}
