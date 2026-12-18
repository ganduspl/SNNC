import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;

public class GenerateKeys {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Podaj nowy katalog poza repozytorium.");
        Path folder = Path.of(args[0]).toAbsolutePath().normalize();
        if (folder.startsWith(Path.of("").toAbsolutePath().normalize())) throw new IllegalArgumentException("Katalog musi byc poza repozytorium.");
        Files.createDirectory(folder);
        var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        String pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, new byte[]{10}).encodeToString(pair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
        Path privateFile = folder.resolve("private.pem");
        Files.writeString(privateFile, pem, StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW);
        if (Files.getFileStore(privateFile).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(privateFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        Files.writeString(folder.resolve("public.txt"), Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()) + "\n", StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW);
        System.out.println("Klucze zapisane poza repozytorium. NIE PUBLIKUJ private.pem.");
    }
}
