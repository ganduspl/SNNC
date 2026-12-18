import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.nio.charset.StandardCharsets;

public class VerifyRelease {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Uzycie: java scripts/VerifyRelease.java PUBLIC.TXT KATALOG_WYDANIA");
        Path dist = Path.of(args[1]);
        PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(
            Base64.getDecoder().decode(Files.readString(Path.of(args[0])).strip())));
        byte[] manifest = Files.readAllBytes(dist.resolve("manifest.txt"));
        Signature sig = Signature.getInstance("Ed25519");
        sig.initVerify(key);
        sig.update(manifest);
        if (!sig.verify(Files.readAllBytes(dist.resolve("manifest.sig")))) throw new SecurityException("Niepoprawny podpis!");
        String[] parts = new String(manifest, StandardCharsets.US_ASCII).split("\n", -1);
        if (parts.length != 5 || !parts[0].equals("SNNC-RELEASE-V1") ||
            !parts[1].matches("version=(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})") || !parts[4].isEmpty())
            throw new SecurityException("Nieprawidlowy manifest");
        String[] names = {"SNNC-Core.jar", "SNNC-Updater.jar"};
        for (int i = 0; i < names.length; i++) {
            byte[] data = Files.readAllBytes(dist.resolve(names[i]));
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            if (!parts[i+2].equals(names[i] + "=" + hash)) throw new SecurityException("Blad SHA-256: " + names[i]);
            System.out.println("OK: " + names[i]);
        }
        System.out.println("Podpis i obydwa pliki zweryfikowane. " + parts[1]);
    }
}
