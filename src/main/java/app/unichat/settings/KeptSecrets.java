package app.unichat.settings;

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What only the person knows that a bridge's account asked for and its network took, kept with the vault's secrets so
 * their other computers sign in with it: {@code <kind>.<bridge>.<account>} = "&lt;value&gt; &lt;when&gt;", or
 * "refused &lt;when&gt;" once its network refused it. The newer wins between computers, so one refused (or replaced) on one
 * is never brought back by another that still had the old one. Each {@link Kind} has its key and its value's shape.
 */
public final class KeptSecrets {
    /** The longest Telegram two-step password kept, in characters (Telegram's own limit is lower). */
    public static final int PASSWORD_MAX = 256;
    private static final Pattern KEY = Pattern.compile("(pin|password)\\.[a-z]+\\.[A-Za-z0-9_-]{1,64}");
    private static final Pattern VALUE = Pattern.compile("(\\S+) (\\S+)");
    private static final String REFUSED = "refused";
    /**
     * The setting that says this computer holds the vault (the cloud's own, named here so a password is kept only while
     * it does): a password exists for the vault alone, so without one it is never written, and it goes with it.
     */
    public static final String VAULT_HELD = "cloud.vault.id";

    /** What is kept. */
    public enum Kind {
        /** X Chat's PIN: four digits, kept as typed (as every computer already reads it). */
        PIN("pin"),
        /** Telegram's two-step password: any line of text up to {@link #PASSWORD_MAX}, kept encoded ("p" and base64url). */
        PASSWORD("password");

        /** Whether it's kept only while this computer holds the vault (a password, often used elsewhere too). */
        boolean onlyWithVault() {
            return this == PASSWORD;
        }

        private final String prefix;

        Kind(String prefix) {
            this.prefix = prefix;
        }

        /** {@code secret} as its value holds it; null when it isn't this kind's shape. */
        @Nullable String encode(String secret) {
            if (this == PIN) return secret.matches("[0-9]{4}") ? secret : null;
            if (secret.isEmpty() || secret.length() > PASSWORD_MAX || secret.chars().anyMatch(Character::isISOControl)) return null;
            return "p" + Base64.getUrlEncoder().withoutPadding().encodeToString(secret.getBytes(StandardCharsets.UTF_8));
        }

        /** What its value holds, as typed; null when it isn't this kind's shape. */
        @Nullable String decode(String held) {
            if (this == PIN) return held.matches("[0-9]{4}") ? held : null;
            if (!held.matches("p[A-Za-z0-9_-]{1," + (PASSWORD_MAX * 6) + "}")) return null;
            try {
                String s = new String(Base64.getUrlDecoder().decode(held.substring(1)), StandardCharsets.UTF_8);
                return held.equals(encode(s)) ? s : null;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        static @Nullable Kind of(String key) {
            for (Kind k : values()) if (key.startsWith(k.prefix + ".")) return k;
            return null;
        }
    }

    private KeptSecrets() {}

    static boolean isKey(String key) {
        return KEY.matcher(key).matches();
    }

    /**
     * Whether {@code key} is one of a kind kept here: machine-only, whatever comes after its prefix (one not a key's
     * shape is still never written where settings travel in the clear).
     */
    static boolean keptHere(String key) {
        for (Kind k : Kind.values()) if (key.startsWith(k.prefix + ".")) return true;
        return false;
    }

    /** The setting {@code bridge}'s {@code account}'s {@code kind} is kept under; null when the account's id can't name one. */
    public static @Nullable String key(Kind kind, String bridge, String account) {
        String k = kind.prefix + "." + bridge + "." + account;
        return isKey(k) ? k : null;
    }

    /** What is kept for the account, as typed; null when none or refused. */
    public static @Nullable String get(Kind kind, String bridge, String account) {
        String k = key(kind, bridge, account);
        Matcher m = k == null ? null : parse(kind, Settings.get().getString(k));
        return m == null || REFUSED.equals(m.group(1)) ? null : kind.decode(m.group(1));
    }

    /** {@code secret}, which its network took at {@code at}, kept; nothing when it isn't the kind's shape. */
    public static void keep(Kind kind, String bridge, String account, String secret, Instant at) {
        String k = key(kind, bridge, account);
        String held = kind.encode(secret);
        if (kind.onlyWithVault() && Settings.get().getString(VAULT_HELD) == null) return;
        if (k != null && held != null && !secret.equals(get(kind, bridge, account))) Settings.get().set(k, held + " " + at);
    }

    /** The kept one refused at {@code at}: never tried again, here or on another computer. */
    public static void refuse(Kind kind, String bridge, String account, Instant at) {
        String k = key(kind, bridge, account);
        if (k != null) Settings.get().set(k, REFUSED + " " + at);
    }

    /**
     * Every {@code kind} kept here deleted: this computer let go of the vault (turned off, deleted or forgotten here), and
     * what only the vault needed goes with it.
     */
    public static void forget(Kind kind) {
        Settings s = Settings.get();
        for (String k : s.vaultSecrets().keySet()) if (Kind.of(k) == kind) s.set(k, null);
    }

    /** Whether {@code value} is the shape of what {@code key} keeps. */
    static boolean fits(String key, String value) {
        Kind kind = Kind.of(key);
        return kind != null && parse(kind, value) != null;
    }

    /** Whether the vault's {@code theirs} is to replace {@code mine} under {@code key}: only a newer one does. */
    static boolean newer(String key, @Nullable String mine, String theirs) {
        Kind kind = Kind.of(key);
        if (kind == null) return false;
        Matcher m = parse(kind, mine);
        Matcher t = parse(kind, theirs);
        return t != null && (m == null || Instant.parse(t.group(2)).isAfter(Instant.parse(m.group(2))));
    }

    private static @Nullable Matcher parse(Kind kind, @Nullable String value) {
        if (value == null) return null;
        Matcher m = VALUE.matcher(value);
        if (!m.matches() || (!REFUSED.equals(m.group(1)) && kind.decode(m.group(1)) == null)) return null;
        try {
            Instant.parse(m.group(2));
            return m;
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
