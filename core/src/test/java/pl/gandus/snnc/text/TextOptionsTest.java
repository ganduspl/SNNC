package pl.gandus.snnc.text;
public final class TextOptionsTest {
    private static int count;
    private static void eq(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
        count++;
    }
    private static void rejects(Runnable r) {
        try { r.run(); } catch (IllegalArgumentException ex) { count++; return; }
        throw new AssertionError("Expected rejection");
    }
    public static void main(String[] args) {
        eq(true, TextOptions.background("TLO"));
        eq(false, TextOptions.background("bez"));
        rejects(() -> TextOptions.background("none"));
        eq("FIXED", TextOptions.billboard("fixed"));
        eq("VERTICAL", TextOptions.billboard("vertical"));
        eq("CENTER", TextOptions.billboard("gracz"));
        rejects(() -> TextOptions.billboard("horizontal"));
        eq(.35f, TextOptions.scale("0,35"));
        eq(.1f, TextOptions.scale("0.1"));
        eq(5f, TextOptions.scale("5"));
        rejects(() -> TextOptions.scale("NaN"));
        rejects(() -> TextOptions.scale("Infinity"));
        rejects(() -> TextOptions.scale("0"));
        rejects(() -> TextOptions.scale("5.1"));
        rejects(() -> TextOptions.scale("abc"));
        eq("&c&lTest\n&7Druga linia", TextOptions.content("&c&lTest\\n&7Druga linia"));
        eq("&#FFAA00Test", TextOptions.content("&#FFAA00Test"));
        rejects(() -> TextOptions.content(" "));
        rejects(() -> TextOptions.content("x".repeat(513)));
        rejects(() -> TextOptions.content("x\n".repeat(9)));
        System.out.println("TextOptionsTest: " + count + " testów OK");
    }
}
