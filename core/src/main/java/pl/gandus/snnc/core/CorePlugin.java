package pl.gandus.snnc.core;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

public final class CorePlugin extends JavaPlugin {
    @Override public void onEnable() {
        getLogger().info("SNNC-Core " + getDescription().getVersion() + " gotowy.");
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage("§6[SNNC] §aCore działa. §7Wersja: §f" + getDescription().getVersion());
        return true;
    }
}
