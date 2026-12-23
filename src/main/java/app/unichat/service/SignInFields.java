package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.SignIns;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.regex.Pattern;

/**
 * A bridge's field as every window shows it, and its answer as the core checks and sends it: what to draw it as, its
 * label and example, the answer cleaned and why one isn't taken. The bridge checks again; a pattern Java can't read is
 * left to it.
 */
public final class SignInFields {
    private SignInFields() {}

    /** The person's words for why {@code v} isn't taken, or null when it is. */
    public static @Nullable String invalid(BridgeSignIn.Field f, String v) {
        if (v.isEmpty()) return I18n.t("login.pane.fillField", SignInCopy.fieldLabel(f));
        if ("phone_number".equals(f.type()) && !v.matches("\\+\\d{6,15}")) return I18n.t("login.pane.phoneFormat");
        String pattern = f.pattern();
        if (pattern != null) {
            try {
                if (!Pattern.compile(pattern).matcher(v).find()) return I18n.t("login.pane.badFormat", SignInCopy.fieldLabel(f));
            } catch (RuntimeException unreadable) {
                return null; // a pattern Java can't read: the bridge checks it
            }
        }
        return null;
    }

    /** {@code typed} as it is sent: without spaces around it, and a phone number without its spaces, dashes and brackets. */
    public static String cleaned(BridgeSignIn.Field f, String typed) {
        String v = typed.strip();
        return "phone_number".equals(f.type()) ? v.replaceAll("[\\s()\\-]", "") : v;
    }

    /** The example shown in an empty box. */
    public static String placeholder(BridgeSignIn.Field f) {
        return switch (input(f)) {
            case PHONE -> "+57 300 123 4567";
            case CODE -> sampleDigits(f.pattern());
            case EMAIL -> I18n.t("login.field.emailExample");
            default -> "";
        };
    }

    /** What a window draws for {@code f}. */
    public static SignIns.Input input(BridgeSignIn.Field f) {
        return switch (f.type()) {
            case "select" -> f.options().isEmpty() ? SignIns.Input.TEXT : SignIns.Input.CHOICE;
            case "password" -> SignIns.Input.PASSWORD;
            case "phone_number" -> SignIns.Input.PHONE;
            case "2fa_code" -> SignIns.Input.CODE;
            case "email" -> SignIns.Input.EMAIL;
            default -> SignIns.Input.TEXT;
        };
    }

    /** The field's label, saying so when it may be left empty. */
    public static String label(BridgeSignIn.Field f) {
        String label = SignInCopy.fieldLabel(f);
        return f.optional() ? I18n.t("login.field.optional", label) : label;
    }

    /** "1234" for a pattern like ^[0-9]{4}$, else "123456" (the usual code length). */
    public static String sampleDigits(@Nullable String pattern) {
        int n = SignInCopy.digits(pattern) > 0 ? SignInCopy.digits(pattern) : 6;
        return "1234567890".repeat(2).substring(0, Math.max(1, Math.min(n, 12)));
    }
}
