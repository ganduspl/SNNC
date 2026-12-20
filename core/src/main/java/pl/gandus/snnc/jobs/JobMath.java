package pl.gandus.snnc.jobs;

final class JobMath {
    enum Type {
        DINO("Sklep",20,10,1,"job_dino"),
        WAREHOUSE("Magazyn",45,20,1,"job_magazyn"),
        COURIER("Kurier",120,35,1,"job_kurier"),
        MINE("Kopalnia",30,15,1,"job_kopalnia"),
        TRASH("Śmieciarz",45,20,1,"job_smieciarz"),
        CLEANER("Sprzątacz",40,18,1,"job_sprzatanie");
        final String title, objective;
        final int seconds, base, bonus;
        Type(String title,int seconds,int base,int bonus,String objective){
            this.title=title;this.seconds=seconds;this.base=base;this.bonus=bonus;this.objective=objective;
        }
    }
    enum Role { START, PICKUP, TARGET, RANKING }
    record Pay(int seconds,int base,int bonus) {
        Pay {
            if(seconds<5||seconds>600||base<1||base>10000||bonus<0||bonus>100)
                throw new IllegalArgumentException("Czas 5–600 s, podstawa 1–10000 PLN, premia za sekundę 0–100 PLN.");
        }
    }
    static boolean allowed(Type type,Role role){return role!=Role.PICKUP||type==Type.WAREHOUSE;}
    static int remaining(long deadline,long now){return (int)Math.max(0,Math.min(600,(deadline-now+999_999_999L)/1_000_000_000L));}
    static int pay(Pay settings,int remaining,int streak){
        return settings.base+Math.max(0,Math.min(settings.seconds,remaining))*settings.bonus
            +Math.min(5,Math.max(0,streak-1))*settings.base/10;
    }
    /** Nominal PLN per completed task, at half time and a streak of three. */
    static int averagePay(int average,int seconds,int remaining,int streak){
        double speed=Math.max(0,Math.min(seconds,remaining))/(double)Math.max(1,seconds);
        double factor=0.8+0.4*speed+0.025*(Math.max(1,Math.min(5,streak))-3);
        return (int)Math.max(1,Math.round(average*factor));
    }
    static int nextStreak(int streak){return Math.min(6,Math.max(0,streak)+1);}
    static int waitSeconds(int ticks){return Math.max(0,(ticks+19)/20);}
}
