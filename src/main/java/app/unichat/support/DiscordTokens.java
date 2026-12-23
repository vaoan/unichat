package app.unichat.support;

import org.jspecify.annotations.Nullable;

import java.util.regex.Pattern;

/**
 * The shape of a Discord user token: what the sign-in window takes from discord.com ({@code login/DiscordToken}) and what
 * a shared session may hand the bridge ({@code bridge/SessionFields}). One line, no spaces: it goes into a bot command.
 * A bot's or an app's token ({@code Bot }/{@code Bearer } before it) isn't one.
 */
public final class DiscordTokens {
    private DiscordTokens() {}

    /** user-id.timestamp.hmac (base64url parts), or the older "mfa." form. */
    public static final String PATTERN = "[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{20,}|mfa\\.[A-Za-z0-9_-]{40,}";
    private static final Pattern USER_TOKEN = Pattern.compile(PATTERN);

    public static boolean isUserToken(@Nullable String s) {
        return s != null && USER_TOKEN.matcher(s).matches();
    }
}
