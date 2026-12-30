package app.unichat.settings;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The PIN the person typed for a bridge's account (X Chat's), kept with the vault's secrets so their other computers sign
 * in with it: {@code pin.<bridge>.<account>} = "&lt;4 digits&gt; &lt;when&gt;", or "refused &lt;when&gt;" once its network refused
 * it. The newer wins between computers, so a PIN refused (or replaced) on one is never brought back by another that still
 * had the old one.
 */
public final class KeptPins {
    private static final Pattern KEY = Pattern.compile("pin\\.[a-z]+\\.[A-Za-z0-9_-]{1,64}");
    private static final Pattern VALUE = Pattern.compile("([0-9]{4}|refused) (\\S+)");
    private static final String REFUSED = "refused";

    private KeptPins() {}

    static boolean isKey(String key) {
        return KEY.matcher(key).matches();
    }

    /** The setting {@code bridge}'s {@code account}'s PIN is kept under; null when the account's id can't name one. */
    public static @Nullable String key(String bridge, String account) {
        String k = "pin." + bridge + "." + account;
        return isKey(k) ? k : null;
    }

    /** The PIN kept for the account, null when none or refused. */
    public static @Nullable String pin(String bridge, String account) {
        String k = key(bridge, account);
        Matcher m = k == null ? null : parse(Settings.get().getString(k));
        return m == null || REFUSED.equals(m.group(1)) ? null : m.group(1);
    }

    /** {@code pin}, which its network took at {@code at}, kept. */
    public static void keep(String bridge, String account, String pin, Instant at) {
        String k = key(bridge, account);
        if (k != null && pin.matches("[0-9]{4}") && !pin.equals(pin(bridge, account))) Settings.get().set(k, pin + " " + at);
    }

    /** The kept PIN refused at {@code at}: never tried again, here or on another computer. */
    public static void refuse(String bridge, String account, Instant at) {
        String k = key(bridge, account);
        if (k != null) Settings.get().set(k, REFUSED + " " + at);
    }

    /** Whether {@code value} is a kept PIN's shape. */
    static boolean fits(String value) {
        return parse(value) != null;
    }

    /** Whether the vault's {@code theirs} is to replace {@code mine}: only a newer one does. */
    static boolean newer(@Nullable String mine, String theirs) {
        Matcher m = parse(mine);
        Matcher t = parse(theirs);
        return t != null && (m == null || Instant.parse(t.group(2)).isAfter(Instant.parse(m.group(2))));
    }

    private static @Nullable Matcher parse(@Nullable String value) {
        if (value == null) return null;
        Matcher m = VALUE.matcher(value);
        if (!m.matches()) return null;
        try {
            Instant.parse(m.group(2));
            return m;
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
