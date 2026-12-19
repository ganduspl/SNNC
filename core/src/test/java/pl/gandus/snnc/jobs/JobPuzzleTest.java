package pl.gandus.snnc.jobs;
import java.util.Random;
import static pl.gandus.snnc.jobs.JobMath.Type;
public class JobPuzzleTest {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Check "+checks);}
    public static void main(String[] args){
        for(int seed=0;seed<100;seed++)for(Type t:new Type[]{Type.MINE,Type.WAREHOUSE,Type.TRASH,Type.CLEANER}){
            JobPuzzle q=new JobPuzzle(t,new Random(seed));
            check(q.click(-1)==JobPuzzle.Result.IGNORED);
            check(q.click(100)==JobPuzzle.Result.IGNORED);
            if(t==Type.TRASH){
                for(int i=0;i<6;i++){int target=q.value(i);check(q.click((target+1)%3)==JobPuzzle.Result.WRONG);check(q.progress()==i);check(q.click(target)==(i==5?JobPuzzle.Result.COMPLETE:JobPuzzle.Result.PROGRESS));}
            }else{
                for(int i=0;i<q.size();i++){
                    if(q.complete())break;
                    int before=q.progress();JobPuzzle.Result result=q.click(i);
                    if(q.value(i)==0){check(q.progress()==before);check(result==(t==Type.MINE?JobPuzzle.Result.PROGRESS:JobPuzzle.Result.WRONG));}
                    else check(q.progress()==before+1);
                    if(q.cleared(i))check(q.click(i)==JobPuzzle.Result.IGNORED);
                }
            }
            check(q.complete());check(q.progress()==q.goal());check(q.click(0)==JobPuzzle.Result.IGNORED);
        }
        System.out.println("JobPuzzleTest OK: "+checks+" checks");
    }
}
