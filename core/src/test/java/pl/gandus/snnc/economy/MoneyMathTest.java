package pl.gandus.snnc.economy;
public final class MoneyMathTest {
    private static int count;
    static void ok(boolean b) { if (!b) throw new AssertionError("case " + count); count++; }
    static void reject(Runnable r) {
        try { r.run(); } catch (IllegalArgumentException e) { count++; return; }
        throw new AssertionError("accepted invalid case " + count);
    }
    public static void main(String[] args) {
        ok(MoneyMath.parse("10", false)==10);
        ok(MoneyMath.parse("0", true)==0);
        ok(MoneyMath.parse("2147483647", false)==Integer.MAX_VALUE);
        reject(() -> MoneyMath.parse("0", false));
        reject(() -> MoneyMath.parse("-10", false));
        reject(() -> MoneyMath.parse("2.5", false));
        reject(() -> MoneyMath.parse("2147483648", false));
        reject(() -> MoneyMath.parse("99999999999", false));
        reject(() -> MoneyMath.parse("1e3", false));
        ok(MoneyMath.deposit(100,50)==150);
        ok(MoneyMath.withdraw(100,100)==0);
        reject(() -> MoneyMath.deposit(Integer.MAX_VALUE,1));
        reject(() -> MoneyMath.withdraw(10,11));
        reject(() -> MoneyMath.deposit(-1,1));
        reject(() -> MoneyMath.withdraw(10,-1));
        reject(() -> MoneyMath.deposit(10,0));
        reject(() -> MoneyMath.balance(-1));
        var t = MoneyMath.transfer(100,20,30);
        ok(t.sender()==70 && t.receiver()==50);
        ok((long)t.sender()+t.receiver()==120);
        reject(() -> MoneyMath.transfer(10, Integer.MAX_VALUE, 1));
        reject(() -> MoneyMath.transfer(0,0,1));
        reject(() -> MoneyMath.transfer(10,0,0));
        System.out.println("SNNC economy tests passed: " + count);
    }
}
