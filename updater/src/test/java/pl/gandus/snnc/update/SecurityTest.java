package pl.gandus.snnc.update;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

public final class SecurityTest {
    private static int passed;
    interface Action { void run() throws Exception; }
    static void ok(boolean b, String name) {
        if (!b) throw new AssertionError(name);
        passed++;
        System.out.println("PASS: " + name);
    }
    static void reject(Action r, String name) throws Exception {
        try { r.run(); } catch (Exception e) { ok(true, name); return; }
        throw new AssertionError("Should reject: " + name);
    }
    static byte[] sign(PrivateKey key, byte[] bytes) throws Exception {
        Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(key);
        sig.update(bytes);
        return sig.sign();
    }
    public static void main(String[] args) throws Exception {
        var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        byte[] old = "old jar".getBytes(StandardCharsets.UTF_8);
        byte[] next = "new jar".getBytes(StandardCharsets.UTF_8);
        String hash = Release.hash(next);
        byte[] manifest = ("SNNC-RELEASE-V1\nversion=1.2.0\nSNNC-Core.jar=" + hash +
                "\nSNNC-Updater.jar=" + hash + "\n").getBytes(StandardCharsets.US_ASCII);
        byte[] sig = sign(pair.getPrivate(), manifest);
        PublicKey key = Release.publicKey(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        ok(Release.verify(manifest, sig, key).version().equals("1.2.0"), "valid Ed25519");
        byte[] tampered = manifest.clone(); tampered[0] ^= 1;
        reject(() -> Release.verify(tampered, sig, key), "modified manifest");
        reject(() -> Release.verify(manifest, sig, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPublic()), "wrong key");
        byte[] brokenSig = sig.clone(); brokenSig[0] ^= 1;
        reject(() -> Release.verify(manifest, brokenSig, key), "modified signature");
        byte[] invalid = "malformed".getBytes(StandardCharsets.US_ASCII);
        reject(() -> Release.verify(invalid, sign(pair.getPrivate(), invalid), key), "signed malformed manifest");
        reject(() -> Release.requireHash(old, hash), "modified JAR");
        ok(Release.compare("1.10.0", "1.9.9") > 0, "numeric versions");
        ok(Release.compare("1.0.0", "1.1.0") < 0 && Release.compare("1.1.0","1.1.0") == 0, "no downgrade or repeat");
        reject(() -> Release.compare("v1.0.0", "1.0.0"), "invalid versions");
        Path temp = Files.createTempDirectory("snnc-test");
        try {
            Path current = temp.resolve("core.jar"), update = temp.resolve("update");
            Files.write(current, old);
            Stage stage = new Stage(current, update, temp.resolve("state"));
            reject(() -> stage.install(old, hash, "1.2.0"), "bad hash not staged");
            ok(!Files.exists(stage.staged), "no staged file after rejection");
            stage.install(next, hash, "1.2.0");
            ok(Arrays.equals(Files.readAllBytes(current), old), "running jar unchanged");
            ok(Arrays.equals(Files.readAllBytes(stage.backup), old), "backup exact bytes");
            ok(Arrays.equals(Files.readAllBytes(stage.staged), next), "new jar staged");
            reject(() -> stage.install(next, hash, "1.2.0"), "pending not overwritten");
            ok(stage.reconcile(true, "1.0.0").contains("restart"), "pending across restart");
            Files.move(stage.staged, current, StandardCopyOption.REPLACE_EXISTING);
            ok(stage.reconcile(true, "1.2.0").contains("zainstalowana"), "successful restart simulated");
            stage.rollback();
            ok(Arrays.equals(Files.readAllBytes(stage.staged), old), "rollback queued");
            ok(stage.cancel() && !Files.exists(stage.staged), "cancel owned update");
            Files.write(stage.staged, old);
            reject(() -> stage.install(next, hash, "1.2.0"), "foreign staged file protected");
            Files.delete(stage.staged);
            stage.install(old, Release.hash(old), "1.3.0");
            Files.move(stage.staged, current, StandardCopyOption.REPLACE_EXISTING);
            ok(stage.reconcile(false, "1.3.0").contains("AWARIA"), "automatic rollback queued upon simulated failure");
            ok(Arrays.equals(Files.readAllBytes(stage.staged), next), "automatic rollback exact bytes");
            stage.cancel();
            Files.write(stage.backup, invalid);
            reject(stage::rollback, "tampered backup rejected");
        } finally {
            try (var files = Files.walk(temp)) {
                for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
        System.out.println("SNNC security tests passed: " + passed);
    }
}
