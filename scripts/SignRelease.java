import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

public class SignRelease {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Usage: java scripts/SignRelease.java PRIVATE.PEM DIST");
        Path dist = Path.of(args[1]);
        String version = Files.readString(Path.of("VERSION")).strip();
        if (!version.matches("(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})"))
            throw new IllegalArgumentException("Invalid VERSION");
        StringBuilder manifest = new StringBuilder("SNNC-RELEASE-V1\nversion=").append(version).append('\n');
        for (String file : List.of("SNNC-Core.jar", "SNNC-Updater.jar")) {
            Path jar = dist.resolve(file);
            try (JarFile jf = new JarFile(jar.toFile())) {
                var entry = jf.getJarEntry("plugin.yml");
                if (entry == null) throw new SecurityException("Missing plugin.yml: " + file);
                String yaml;
                try (var in = jf.getInputStream(entry)) {
                    yaml = new String(in.readNBytes(65536), StandardCharsets.UTF_8);
                }
                String name = file.substring(0, file.length()-4);
                if (!Pattern.compile("(?m)^name: " + Pattern.quote(name) + "\\s*$").matcher(yaml).find()
                    || !Pattern.compile("(?m)^version: '" + Pattern.quote(version) + "'\\s*$").matcher(yaml).find())
                    throw new SecurityException("Wrong plugin name or version: " + file);
            }
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
            manifest.append(file).append('=').append(hash).append('\n');
        }
        byte[] manifestBytes = manifest.toString().getBytes(StandardCharsets.US_ASCII);
        String pem = Files.readString(Path.of(args[0])).strip();
        if (!pem.startsWith("-----BEGIN PRIVATE KEY-----") || !pem.endsWith("-----END PRIVATE KEY-----"))
            throw new SecurityException("Expected PKCS8 PEM");
        byte[] keyBytes = Base64.getDecoder().decode(pem.replace("-----BEGIN PRIVATE KEY-----","")
            .replace("-----END PRIVATE KEY-----","").replaceAll("\\s+", ""));
        try {
            PrivateKey privateKey = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
            Signature sig = Signature.getInstance("Ed25519");
            sig.initSign(privateKey);
            sig.update(manifestBytes);
            byte[] signature = sig.sign();
            Files.write(dist.resolve("manifest.txt"), manifestBytes);
            Files.write(dist.resolve("manifest.sig"), signature);
        } finally { Arrays.fill(keyBytes, (byte)0); }
        System.out.println("Signed " + version + " with Ed25519.");
    }
}
