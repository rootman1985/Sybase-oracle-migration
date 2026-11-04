import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Decodes WebSphere passwords stored with the {xor} encoding.
 *
 * Compatible with Java 8, 17 and 21. No external dependencies.
 *
 * Usage:
 *   javac PasswordDecoder.java
 *   java PasswordDecoder "{xor}BASE64_VALUE"
 *
 * Only use this on credentials you are authorized to access.
 */
public final class PasswordDecoder {

    private static final String PREFIX = "{xor}";
    private static final byte XOR_KEY = 0x5F;

    private PasswordDecoder() {
        // Utility class
    }

    public static String decode(String encodedPassword) {
        if (encodedPassword == null || !encodedPassword.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Expected a password beginning with {xor}");
        }

        String base64 = encodedPassword.substring(PREFIX.length());

        final byte[] encrypted;
        try {
            encrypted = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid Base64 value in {xor} password", e);
        }

        byte[] decrypted = new byte[encrypted.length];
        for (int i = 0; i < encrypted.length; i++) {
            decrypted[i] = (byte) (encrypted[i] ^ XOR_KEY);
        }

        return new String(decrypted, StandardCharsets.UTF_8);
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("Usage: java PasswordDecoder \"{xor}BASE64_VALUE\"");
            System.exit(2);
        }

        try {
            System.out.println(decode(args[0]));
        } catch (IllegalArgumentException e) {
            System.err.println("Decode failed: " + e.getMessage());
            System.exit(1);
        }
    }
}
