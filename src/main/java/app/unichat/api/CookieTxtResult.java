package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** What a cookies.txt file gave: the session, the cookies it lacked, or why it couldn't be read. */
public record CookieTxtResult(Kind kind, @Nullable SessionCookies cookies, List<String> missing, @Nullable String message) {
    public enum Kind { OK, MISSING, ERROR }

    public CookieTxtResult {
        missing = List.copyOf(missing);
    }

    public static CookieTxtResult ok(SessionCookies cookies) {
        return new CookieTxtResult(Kind.OK, cookies, List.of(), null);
    }

    public static CookieTxtResult missing(List<String> names) {
        return new CookieTxtResult(Kind.MISSING, null, names, null);
    }

    public static CookieTxtResult error(String message) {
        return new CookieTxtResult(Kind.ERROR, null, List.of(), message);
    }
}
