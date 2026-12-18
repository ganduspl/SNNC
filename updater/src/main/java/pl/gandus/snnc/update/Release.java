package pl.gandus.snnc.update;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

record Release(String version, String coreHash, String updaterHash) {
    static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})");
    static final Pattern HASH = Pattern.compile("[a-f0-9]{64}");
    static PublicKey publicKey(String base64) throws GeneralSecurityException {
        return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64.strip())));
    }
    static Release verify(byte[] manifest, byte[] signature, PublicKey key) throws GeneralSecurityException {
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(key);
        verifier.update(manifest);
        if (!verifier.verify(signature)) throw new SignatureException("Niepoprawny podpis wydania");
        String[] parts = new String(manifest, StandardCharsets.US_ASCII).split("\n", -1);
        if (parts.length != 5 || !parts[0].equals("SNNC-RELEASE-V1") || !parts[1].startsWith("version=")
                || !parts[2].startsWith("SNNC-Core.jar=") || !parts[3].startsWith("SNNC-Updater.jar=") || !parts[4].isEmpty())
            throw new SignatureException("Nieprawidlowy format manifestu");
        String version = parts[1].substring(8);
        String core = parts[2].substring("SNNC-Core.jar=".length());
        String updater = parts[3].substring("SNNC-Updater.jar=".length());
        if (!VERSION.matcher(version).matches() || !HASH.matcher(core).matches() || !HASH.matcher(updater).matches())
            throw new SignatureException("Nieprawidlowe pola manifestu");
        return new Release(version, core, updater);
    }
    static int compare(String a, String b) {
        if (!VERSION.matcher(a).matches() || !VERSION.matcher(b).matches()) throw new IllegalArgumentException("Wymagana wersja X.Y.Z");
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int diff = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            if (diff != 0) return diff;
        }
        return 0;
    }
    static String hash(byte[] bytes) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    static void requireHash(byte[] bytes, String hash) throws GeneralSecurityException {
        if (!hash(bytes).equals(hash)) throw new SignatureException("Niezgodne SHA-256 pliku");
    }
}
