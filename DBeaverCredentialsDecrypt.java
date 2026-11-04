import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * Decrypts a standard DBeaver credentials-config.json file.
 *
 * Format implemented from the public dbeaver-creds reference:
 * AES-128-CBC, fixed DBeaver key, zero IV; discard first 16 bytes
 * from the decrypted stream.
 *
 * Use only for credentials you own or are authorized to recover.
 */
public final class DBeaverCredentialsDecrypt {
    private static final byte[] KEY = HexFormat.of().parseHex(
        "babb4a9f774ab853c96c2d653dfe544a"
    );
    private static final byte[] IV = new byte[16];

    private DBeaverCredentialsDecrypt() {}

    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("""
                Usage:
                  java DBeaverCredentialsDecrypt <credentials-config.json> <output.json>

                Example:
                  java DBeaverCredentialsDecrypt "C:\\path\\CDX_DB\\.dbeaver\\credentials-config.json" "credentials-decrypted.json"
                """);
            System.exit(2);
        }

        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);

        try {
            byte[] encrypted = Files.readAllBytes(input);

            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(
                Cipher.DECRYPT_MODE,
                new SecretKeySpec(KEY, "AES"),
                new IvParameterSpec(IV)
            );

            byte[] decrypted = cipher.doFinal(encrypted);

            // The DBeaver reference implementation discards the first 16 bytes.
            if (decrypted.length <= 16) {
                throw new IllegalStateException("Le résultat déchiffré est trop court.");
            }

            byte[] jsonBytes = Arrays.copyOfRange(decrypted, 16, decrypted.length);
            String json = new String(jsonBytes, StandardCharsets.UTF_8).stripLeading();

            if (!json.startsWith("{")) {
                throw new IllegalStateException(
                    "Le résultat ne commence pas par '{'. " +
                    "Vérifie que le fichier est bien le credentials-config.json " +
                    "standard du projet et qu'il n'est pas protégé par un mécanisme spécifique."
                );
            }

            Files.write(output, json.getBytes(StandardCharsets.UTF_8));
            System.out.println("Déchiffrement terminé.");
            System.out.println("Fichier créé : " + output.toAbsolutePath());
            System.out.println("Le fichier contient des identifiants en clair. " +
                               "Conserve-le localement et protège-le.");
        } catch (Exception e) {
            System.err.println("Échec du déchiffrement : " + e.getMessage());
            System.err.println("Le fichier source n'a pas été modifié.");
            System.exit(1);
        }
    }
}
