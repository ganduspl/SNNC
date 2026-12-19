package pl.gandus.snnc.creative;

public final class RentalMath {
    private RentalMath() {}
    public static final int TICKS_PER_MINUTE = 1200;
    public static final int MAX_TICKS = 168 * 60 * TICKS_PER_MINUTE;
    private static final int[] WARN_SECONDS = {2700,1800,1200,900,600,300,180,120,60,30,10,5};
    public static int extend(int old, int minutes) {
        if (old < 0 || minutes <= 0) throw new IllegalArgumentException("Nieprawidłowy czas.");
        long next = (long)old + (long)minutes*TICKS_PER_MINUTE;
        if (next > MAX_TICKS) throw new IllegalArgumentException("Limit zakupionego czasu: 7 dni.");
        return (int)next;
    }
    public static int tick(int old, boolean online, boolean active, boolean exempt, boolean job, boolean creative) {
        if (old <= 0) return 0;
        return online && active && !exempt && !job && creative ? Math.max(0,old-20) : old;
    }
    public static int warning(int previous, int next) {
        if (next <= 0 || next >= previous) return 0;
        for (int seconds : WARN_SECONDS)
            if (previous > seconds * 20 && next <= seconds * 20) return seconds;
        return 0;
    }
    public static int seconds(int ticks) { return (int)((Math.max(0,(long)ticks)+19)/20); }
    public static String format(int ticks) {
        int seconds = seconds(ticks), mins = seconds/60;
        return mins >= 60 ? String.format(java.util.Locale.ROOT,"%d:%02d:%02d",mins/60,mins%60,seconds%60)
                          : String.format(java.util.Locale.ROOT,"%02d:%02d",mins,seconds%60);
    }
}
