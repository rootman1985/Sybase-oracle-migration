
import java.nio.charset.Charset;

public class TestMacEncoding {

    public static void main(String[] args) {

        // Valeur hexadécimale récupérée depuis Sybase
        String hex = "4D 53 43 49 20 55 53 20 28 63 6F 64 65 20 "
                   + "42 6C 6F 6F 6D 62 65 72 67 20 4D 31 55 53 "
                   + "20 49 6E 64 65 78 29 20 88 20 70 61 72 74 "
                   + "69 72 20 64 75 20 32 37 2F 30 33 2F 32 30 32 34";

        byte[] bytes = hexToBytes(hex);

        // Affichage des différents encodages
        testEncoding(bytes, "x-MacRoman");
        testEncoding(bytes, "Cp850");
        testEncoding(bytes, "windows-1252");

        // Affichage des octets
        System.out.println("\nOctets récupérés :");
        for (byte b : bytes) {
            System.out.printf("%02X ", b & 0xFF);
        }
    }

    private static byte[] hexToBytes(String hex) {

        hex = hex.replaceAll("[^0-9A-Fa-f]", "");

        if (hex.length() % 2 != 0) {
            throw new IllegalArgumentException(
                "La chaîne hexadécimale doit contenir un nombre pair de caractères"
            );
        }

        byte[] result = new byte[hex.length() / 2];

        for (int i = 0; i < result.length; i++) {
            int index = i * 2;
            result[i] = (byte) Integer.parseInt(
                hex.substring(index, index + 2), 16
            );
        }

        return result;
    }

    private static void testEncoding(byte[] bytes, String encoding) {

        try {
            Charset charset = Charset.forName(encoding);
            String result = new String(bytes, charset);

            System.out.println("\nEncodage : " + encoding);
            System.out.println("Résultat : " + result);

        } catch (Exception e) {
            System.out.println("Encodage non disponible : " + encoding);
        }
    }
}
