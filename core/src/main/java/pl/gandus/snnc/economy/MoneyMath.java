package pl.gandus.snnc.economy;

/** Whole PLN, exactly the signed 32-bit positive range of Minecraft scores. */
public final class MoneyMath {
    private MoneyMath() {}
    public record Transfer(int sender, int receiver) {}
    public static int parse(String value, boolean allowZero) {
        if (!value.matches("[0-9]{1,10}")) throw new IllegalArgumentException("Podaj całkowitą kwotę PLN.");
        long parsed = Long.parseLong(value);
        if (parsed > Integer.MAX_VALUE || (!allowZero && parsed == 0))
            throw new IllegalArgumentException("Niedozwolona kwota.");
        return (int) parsed;
    }
    public static int balance(int value) {
        if (value < 0) throw new IllegalArgumentException("Saldo jest ujemne. Skontaktuj się z administracją.");
        return value;
    }
    public static int deposit(int current, int amount) {
        balance(current);
        if (amount <= 0) throw new IllegalArgumentException("Kwota musi być dodatnia.");
        long result = (long) current + amount;
        if (result > Integer.MAX_VALUE) throw new IllegalArgumentException("Przekroczono limit salda.");
        return (int)result;
    }
    public static int withdraw(int current, int amount) {
        balance(current);
        if (amount <= 0) throw new IllegalArgumentException("Kwota musi być dodatnia.");
        if (current < amount) throw new IllegalArgumentException("Brak wystarczających środków.");
        return current - amount;
    }
    public static Transfer transfer(int sender, int receiver, int amount) {
        return new Transfer(withdraw(sender, amount), deposit(receiver, amount));
    }
}
