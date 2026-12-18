package pl.gandus.snnc.update;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.PublicKey;
import java.util.logging.Level;

public final class UpdaterPlugin extends JavaPlugin {
    private record Target(String id, String asset, String version, boolean healthy, Stage stage) {}
    private record Settings(boolean enabled, String key, long interval, boolean selfUpdate) {}
    private final Map<String, Target> targets = new LinkedHashMap<>();
    private ScheduledExecutorService worker;
    private ScheduledFuture<?> timer;
    private volatile Settings settings;
    private volatile String last = "Jeszcze nie sprawdzano.";
    private Path pauseFile;

    @Override public void onEnable() {
        saveDefaultConfig();
        pauseFile = getDataFolder().toPath().resolve("paused");
        loadSettings();
        try {
            Path update = Bukkit.getUpdateFolderFile().toPath().toAbsolutePath().normalize();
            addTarget("core", "SNNC-Core.jar", Bukkit.getPluginManager().getPlugin("SNNC-Core"), update);
            addTarget("updater", "SNNC-Updater.jar", this, update);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Nie mozna skonfigurowac aktualizatora", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SNNC-Updater"); t.setDaemon(true); return t;
        });
        worker.execute(this::recover);
        schedule();
        getLogger().info("SNNC-Updater gotowy. /snncupdate status");
    }

    private void addTarget(String id, String asset, Plugin plugin, Path update) throws Exception {
        if (plugin == null) {
            Path standard = getDataFolder().toPath().toAbsolutePath().getParent().resolve(asset);
            Path state = getDataFolder().toPath().resolve("state").resolve(id);
            if (Files.isRegularFile(standard) && Files.exists(state.resolve("pending.properties"))) {
                targets.put(id, new Target(id, asset, "0.0.0", false, new Stage(standard, update, state)));
                getLogger().warning(asset + " nie jest zaladowany; sprawdze oczekujacy restart.");
            } else {
                getLogger().warning(asset + " nie jest zaladowany; w razie awarii przywroc backup recznie.");
            }
            return;
        }
        Path current = Path.of(plugin.getClass().getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
        Path expectedParent = getDataFolder().toPath().toAbsolutePath().getParent().toRealPath();
        if (!current.getParent().equals(expectedParent) || !current.getFileName().toString().endsWith(".jar"))
            throw new IllegalStateException("JAR nie znajduje sie bezposrednio w plugins: " + current);
        targets.put(id, new Target(id, asset, plugin.getDescription().getVersion(), plugin.isEnabled(),
                new Stage(current, update, getDataFolder().toPath().resolve("state").resolve(id))));
    }
    private void loadSettings() {
        settings = new Settings(getConfig().getBoolean("enabled"), getConfig().getString("public-key", ""),
            Math.max(60, Math.min(86400, getConfig().getLong("check-interval-seconds", 60))),
            getConfig().getBoolean("update-updater"));
    }
    private void schedule() {
        if (timer != null) timer.cancel(false);
        timer = worker.scheduleWithFixedDelay(() -> check(false), 5, settings.interval(), TimeUnit.SECONDS);
    }
    private void pause() throws Exception {
        Stage.atomic(pauseFile, new byte[]{1});
    }
    private void recover() {
        for (Target t : targets.values()) {
            try {
                String result = t.stage.reconcile(t.healthy, t.version);
                if (!result.isEmpty()) getLogger().info(t.asset + ": " + result);
                if (result.contains("AWARIA") || result.contains("Rollback")) pause();
            } catch (Exception e) {
                try { pause(); } catch (Exception suppressed) { e.addSuppressed(suppressed); }
                getLogger().log(Level.SEVERE, "Sprawdz recznie stan " + t.asset, e);
            }
        }
    }
    private String check(boolean manual) {
        Settings s = settings;
        if (!s.enabled) return last = "Aktualizacje sa wylaczone w config.yml.";
        if (Files.exists(pauseFile)) return last = "Aktualizacje wstrzymane.";
        try {
            PublicKey key = Release.publicKey(s.key);
            byte[] manifest = GitHub.download("latest/download/manifest.txt", 4096);
            byte[] sig = GitHub.download("latest/download/manifest.sig", 128);
            Release release = Release.verify(manifest, sig, key);
            List<String> queued = new ArrayList<>();
            for (Target t : targets.values()) {
                if (t.id.equals("updater") && !s.selfUpdate) continue;
                if (!t.healthy || Release.compare(release.version(), t.version) <= 0 ||
                    Files.exists(t.stage.pending) || Files.exists(t.stage.staged)) continue;
                byte[] jar = GitHub.download("download/v" + release.version() + "/" + t.asset, GitHub.MAX_JAR);
                String hash = t.id.equals("core") ? release.coreHash() : release.updaterHash();
                Release.requireHash(jar, hash);
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                Settings now = settings;
                if (!now.enabled || !Objects.equals(now.key, s.key) || Files.exists(pauseFile)
                        || (t.id.equals("updater") && !now.selfUpdate))
                    return last = "Ustawienia zmienione; przerwano instalacje.";
                t.stage.install(jar, hash, release.version());
                queued.add(t.asset);
                getLogger().info(t.asset + " " + release.version() + " zweryfikowany; instalacja przy restarcie.");
            }
            return last = "Wydanie " + release.version() + (queued.isEmpty() ? ": brak nowych plikow do zapisania." : ": oczekuje " + String.join(", ", queued));
        } catch (Exception e) {
            last = "Sprawdzenie nieudane: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            if (manual) getLogger().log(Level.WARNING, last, e);
            else getLogger().warning(last);
            return last;
        }
    }
    private String status() {
        StringBuilder text = new StringBuilder("enabled=" + settings.enabled + ", paused=" + Files.exists(pauseFile)
            + ", self-update=" + settings.selfUpdate + ", interwal=" + settings.interval + " s"
            + "\n" + last);
        for (Target t : targets.values()) text.append("\n").append(t.asset).append(" ").append(t.version)
            .append(" | oczekuje=").append(Files.exists(t.stage.staged))
            .append(" | backup=").append(Files.exists(t.stage.backup));
        return text.toString();
    }
    private String operate(String action, String target) throws Exception {
        return switch (action) {
            case "status" -> status();
            case "check" -> check(true);
            case "pause" -> { pause(); yield "Wstrzymano aktualizacje. Oczekujace pliki nie zostaly usuniete."; }
            case "resume" -> { Files.deleteIfExists(pauseFile); yield "Wznowiono sprawdzanie (jesli enabled=true)."; }
            case "rollback", "cancel" -> {
                Target t = targets.get(target);
                if (t == null) yield "Nieznany lub niedostepny cel: core/updater.";
                pause();
                if (action.equals("cancel")) yield t.stage.cancel() ? "Anulowano. Aktualizacje wstrzymane." : "Brak oczekujacej aktualizacji.";
                t.stage.rollback();
                yield "Rollback oczekuje na restart. Aktualizacje wstrzymane.";
            }
            default -> "Uzycie: /snncupdate <status|check|pause|resume|rollback|cancel|reload> [core|updater]";
        };
    }
    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!sender.hasPermission("snnc.update.admin")) return true;
        String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        String target = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "core";
        if (action.equals("reload")) {
            reloadConfig();
            loadSettings();
            schedule();
            sender.sendMessage("§6[SNNC] §aWczytano config.yml.");
            return true;
        }
        if (worker == null || worker.isShutdown()) return true;
        sender.sendMessage("§6[SNNC] §7Przetwarzanie: " + action);
        worker.execute(() -> {
            String result;
            try { result = operate(action, target); }
            catch (Exception e) { result = "Blad: " + e.getMessage(); getLogger().log(Level.WARNING, result, e); }
            final String message = result;
            if (isEnabled()) Bukkit.getScheduler().runTask(this, () -> {
                for (String line : message.split("\n")) sender.sendMessage("§6[SNNC] §f" + line);
            });
        });
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (!sender.hasPermission("snnc.update.admin")) return List.of();
        List<String> choices = args.length == 1 ? List.of("status", "check", "pause", "resume", "rollback", "cancel", "reload")
            : args.length == 2 && Set.of("rollback", "cancel").contains(args[0]) ? List.of("core", "updater") : List.of();
        return choices.stream().filter(x -> x.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
    }
    @Override public void onDisable() {
        if (worker != null) worker.shutdownNow();
    }
}
