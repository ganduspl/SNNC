package pl.gandus.snnc.economy;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.*;
import java.util.Objects;

/** Main scoreboard is the single source of truth. Use only on the server thread. */
public final class Economy {
    public static final String OBJECTIVE = "pieniadze";
    private final Scoreboard board;
    public Economy() {
        board = Objects.requireNonNull(Bukkit.getScoreboardManager()).getMainScoreboard();
        objective();
    }
    private Objective objective() {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Economy wymaga głównego wątku.");
        Objective obj = board.getObjective(OBJECTIVE);
        if (obj == null) obj = board.registerNewObjective(OBJECTIVE, "dummy", "PLN");
        if (!"dummy".equals(obj.getCriteria()) || !obj.isModifiable())
            throw new IllegalStateException("Objective pieniadze musi być modyfikowalnym dummy. Nie zmieniono istniejącego objective.");
        return obj;
    }
    public void initialize(Player player) {
        Score score = objective().getScore(player.getName());
        if (!score.isScoreSet()) score.setScore(0);
    }
    public int balance(Player player) { return objective().getScore(player.getName()).getScore(); }
    public int set(Player player, int value) {
        MoneyMath.balance(value);
        objective().getScore(player.getName()).setScore(value);
        return value;
    }
    public int add(Player player, int amount) { return set(player, MoneyMath.deposit(balance(player), amount)); }
    public int remove(Player player, int amount) { return set(player, MoneyMath.withdraw(balance(player), amount)); }
    public MoneyMath.Transfer transfer(Player from, Player to, int amount) {
        if (from.getUniqueId().equals(to.getUniqueId())) throw new IllegalArgumentException("Nie możesz przelewać pieniędzy sobie.");
        Objective obj = objective();
        Score first = obj.getScore(from.getName()), second = obj.getScore(to.getName());
        int before = first.getScore(), recipientBefore = second.getScore();
        MoneyMath.Transfer result = MoneyMath.transfer(before, recipientBefore, amount);
        first.setScore(result.sender());
        try { second.setScore(result.receiver()); }
        catch (RuntimeException e) {
            first.setScore(before);
            throw e;
        }
        return result;
    }
}
