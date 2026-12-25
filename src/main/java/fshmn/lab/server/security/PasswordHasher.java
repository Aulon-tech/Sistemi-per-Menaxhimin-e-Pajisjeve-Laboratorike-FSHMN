package fshmn.lab.server.security;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Hash-im i fjalëkalimeve me PBKDF2-HMAC-SHA256 + salt i rastësishëm 16 bajt.
 * Formati i ruajtur: {@code pbkdf2-sha256$<iteracione>$<salt base64>$<hash base64>}.
 *
 * <ul>
 *   <li>Fjalëkalimet NUK ruhen kurrë në tekst të qartë.</li>
 *   <li>Salt-i unik pengon sulmet me "rainbow tables".</li>
 *   <li>Shumë iteracione e bëjnë sulmin brute-force të shtrenjtë.</li>
 *   <li>Krahasimi bëhet në kohë konstante ({@link MessageDigest#isEqual}) kundër sulmeve me kohë.</li>
 * </ul>
 */
public final class PasswordHasher {
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String PREFIX = "pbkdf2-sha256";
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;

    private final int iterations;
    private final SecureRandom random = new SecureRandom();

    public PasswordHasher() {
        this(100_000);
    }

    /** Numër më i vogël iteracionesh lejohet vetëm për teste (shpejtësi). */
    public PasswordHasher(int iterations) {
        if (iterations < 1) {
            throw new IllegalArgumentException("iterations");
        }
        this.iterations = iterations;
    }

    public String hash(char[] password) {
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        byte[] hash = derive(password, salt, iterations, KEY_BITS);
        Base64.Encoder b64 = Base64.getEncoder();
        return PREFIX + "$" + iterations + "$" + b64.encodeToString(salt) + "$" + b64.encodeToString(hash);
    }

    public boolean verify(char[] password, String stored) {
        if (stored == null || password == null || password.length == 0) {
            return false;
        }
        String[] parts = stored.split("\\$");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            int it = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            byte[] actual = derive(password, salt, it, expected.length * 8);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] derive(char[] password, byte[] salt, int iterations, int bits) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, bits);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 nuk mbështetet nga JVM", e);
        } finally {
            spec.clearPassword();
        }
    }
}
