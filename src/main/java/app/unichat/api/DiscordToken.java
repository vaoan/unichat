package app.unichat.api;

import app.unichat.support.DiscordTokens;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Discord's account token, taken from discord.com after the user logs in inside Unichat's window (where they can
 * solve Discord's captcha, which the bridge's QR login can't show). Handed to the bridge with
 * {@code login-token user <token>}; the bridge deletes that message. Never logged.
 */
public final class DiscordToken {
    private DiscordToken() {}

    /**
     * Runs in the page. Discord removes {@code window.localStorage}, but a fresh iframe still reaches the same
     * storage; the token is stored as a JSON string. Null until the user is logged in.
     */
    public static final String EXTRACT_JS = """
            (function () {
              try {
                var f = document.createElement('iframe');
                f.style.display = 'none';
                document.body.appendChild(f);
                var raw = f.contentWindow.localStorage.getItem('token');
                f.remove();
                return raw ? JSON.parse(raw) : null;
              } catch (e) { return null; }
            })()""";

    public static boolean isToken(@Nullable String s) {
        return DiscordTokens.isUserToken(s);
    }

    public static final String LOGIN_URL = "https://discord.com/login";

    /** Where discord.com goes once signed in: its app, on discord.com itself. */
    static final String SIGNED_IN = "^https://discord\\.com/(channels|app)(/|$)";
    private static final java.util.regex.Pattern SIGNED_IN_PAGE = java.util.regex.Pattern.compile(SIGNED_IN);

    /** Whether {@code location} is discord.com's app once signed in: only there is a token the person's. */
    public static boolean signedIn(@Nullable String location) {
        return location != null && SIGNED_IN_PAGE.matcher(location).find();
    }

    /** Chrome signs in at discord.com, and the token is read from the page (its shape checked) once it's there. */
    public static BridgeSignIn.CookieParams chromeParams() {
        return new BridgeSignIn.CookieParams(LOGIN_URL, null, List.of(new BridgeSignIn.CookieField("token", true,
                List.of(new BridgeSignIn.Source("special", "token", null)), DiscordTokens.PATTERN)), EXTRACT_JS, SIGNED_IN);
    }
}
