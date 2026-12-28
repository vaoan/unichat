package app.unichat.support;

import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Secrets and names nobody can guess (a link's token, a sign-in's state, a password): one {@link SecureRandom} for all,
 * safe to share between threads, whose strength doesn't come from making a new one.
 */
public final class Randoms {
    private static final SecureRandom SHARED = new SecureRandom();

    private Randoms() {}

    /** The one shared generator, for what needs more than bytes (a pick among letters). */
    public static SecureRandom shared() { return SHARED; }

    /** {@code n} random bytes. */
    public static byte[] bytes(int n) {
        byte[] b = new byte[n];
        SHARED.nextBytes(b);
        return b;
    }

    /** {@code n} random bytes in lowercase hex: twice as many characters. */
    public static String hex(int n) {
        return HexFormat.of().formatHex(bytes(n));
    }
}
