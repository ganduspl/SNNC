package pl.gandus.snnc.update;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;

final class Stage {
    final Path current, staged, root, backup, backupHash, pending;
    Stage(Path current, Path update, Path root) throws IOException {
        this.current = current;
        this.staged = update.resolve(current.getFileName());
        this.root = root;
        backup = root.resolve("backup.jar");
        backupHash = root.resolve("backup.sha256");
        pending = root.resolve("pending.properties");
        Files.createDirectories(root);
        Files.createDirectories(update);
    }
    static void atomic(Path destination, byte[] bytes) throws IOException {
        Path tmp = Files.createTempFile(destination.getParent(), ".snnc-", ".tmp");
        try {
            Files.write(tmp, bytes);
            Files.move(tmp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }
    static byte[] readJar(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            byte[] data = input.readNBytes(GitHub.MAX_JAR + 1);
            if (data.length > GitHub.MAX_JAR) throw new IOException("JAR za duzy");
            return data;
        }
    }
    Properties state() throws IOException {
        Properties p = new Properties();
        if (Files.exists(pending)) try (InputStream input = Files.newInputStream(pending)) { p.load(input); }
        return p;
    }
    void savePending(String hash, String version, boolean rollback) throws IOException {
        Properties p = new Properties();
        p.setProperty("hash", hash);
        p.setProperty("version", version);
        p.setProperty("rollback", Boolean.toString(rollback));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        p.store(bytes, "SNNC");
        atomic(pending, bytes.toByteArray());
    }
    void install(byte[] jar, String hash, String version) throws Exception {
        Release.requireHash(jar, hash);
        if (Files.exists(staged) || Files.exists(pending)) throw new IOException("Aktualizacja juz oczekuje lub folder update zajety");
        byte[] old = readJar(current);
        atomic(backup, old);
        atomic(backupHash, Release.hash(old).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        savePending(hash, version, false);
        try { atomic(staged, jar); }
        catch (IOException e) { Files.deleteIfExists(pending); throw e; }
    }
    void rollback() throws Exception {
        if (Files.exists(staged) || Files.exists(pending)) throw new IOException("Najpierw anuluj oczekujaca aktualizacje");
        byte[] old = readJar(backup);
        String hash = Files.readString(backupHash).strip();
        Release.requireHash(old, hash);
        savePending(hash, "rollback", true);
        try { atomic(staged, old); }
        catch (IOException e) { Files.deleteIfExists(pending); throw e; }
    }
    boolean cancel() throws Exception {
        Properties p = state();
        if (p.isEmpty()) return false;
        if (Files.exists(staged)) {
            Release.requireHash(readJar(staged), p.getProperty("hash", ""));
            Files.delete(staged);
        }
        Files.deleteIfExists(pending);
        return true;
    }
    // Called after restart. Never treat a still-staged file as successfully installed.
    String reconcile(boolean healthy, String runningVersion) throws Exception {
        Properties p = state();
        if (p.isEmpty()) return "";
        if (Files.exists(staged)) return "Oczekuje na restart.";
        Release.requireHash(readJar(current), p.getProperty("hash", ""));
        boolean rollback = Boolean.parseBoolean(p.getProperty("rollback"));
        if (!rollback && !p.getProperty("version").equals(runningVersion)) healthy = false;
        Files.deleteIfExists(pending);
        if (healthy) return rollback ? "Rollback zainstalowany." : "Aktualizacja zainstalowana.";
        if (rollback) return "Rollback nie uruchomil sie; potrzebna reczna naprawa.";
        rollback();
        return "AWARIA: rollback zapisany, wymagany kolejny restart.";
    }
}
