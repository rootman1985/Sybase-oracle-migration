import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;

/**
 * Local diagnostic/decryption harness for an authorized DBeaver credentials file.
 *
 * IMPORTANT:
 * This class deliberately does NOT embed a guessed DBeaver key or assume that
 * every DBeaver 26.x credentials-config.json uses the same envelope.
 * Supply the DES key and IV only after confirming them against the exact
 * DBeaver storage format/version used by the exported project.
 *
 * Candidate format implemented here:
 *   [8-byte IV][DES-CBC ciphertext, PKCS5 padding]
 *
 * This is NOT asserted to be the actual format of the user's file.
 */
public final class DBeaverCredentialsDecrypt {
    private DBeaverCredentialsDecrypt() {}

    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("""
                Usage:
                  java DBeaverCredentialsDecrypt <credentials-config.json> <DES-key-hex>

                Candidate input format:
                  first 8 bytes = IV; remaining bytes = DES-CBC ciphertext.

                The key must be exactly 16 hex characters (8 bytes).
                Do not use a key found for a different DBeaver version/provider.
                """);
            System.exit(2);
        }

        Path input = Path.of(args[0]);
        try {
            byte[] all = Files.readAllBytes(input);
            if (all.length < 16 || (all.length - 8) % 8 != 0) {
                throw new IllegalArgumentException(
                    "Taille incompatible avec le format candidat DES-CBC (IV 8 octets + blocs DES)."
                );
            }

            byte[] key = HexFormat.of().parseHex(args[1]);
            if (key.length != 8) {
                throw new IllegalArgumentException("La clé DES doit faire exactement 8 octets (16 caractères hexadécimaux).");
            }

            byte[] iv = java.util.Arrays.copyOfRange(all, 0, 8);
            byte[] ciphertext = java.util.Arrays.copyOfRange(all, 8, all.length);

            Cipher cipher = Cipher.getInstance("DES/CBC/PKCS5Padding");
            cipher.init(
                Cipher.DECRYPT_MODE,
                new SecretKeySpec(key, "DES"),
                new IvParameterSpec(iv)
            );

            byte[] clear = cipher.doFinal(ciphertext);
            String text = new String(clear, java.nio.charset.StandardCharsets.UTF_8);

            // Avoid silently printing binary/garbage when the assumed format is wrong.
            String trimmed = text.stripLeading();
            if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) {
                throw new IllegalStateException(
                    "Déchiffrement exécuté, mais le résultat ne ressemble pas à du JSON. " +
                    "Le format, la clé ou le IV supposés ne correspondent probablement pas au fichier."
                );
            }

            // Credentials are secrets: print only locally, never redirect/share this output.
            System.out.println(text);
        } catch (Exception e) {
            System.err.println("Échec : " + e.getMessage());
            System.err.println("Aucun fichier source n'a été modifié.");
            System.exit(1);
        }
    }
}
