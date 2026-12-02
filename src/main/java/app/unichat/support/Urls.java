package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Building web addresses, and finding them in text. */
public final class Urls {
    private Urls() {}

    /** One path segment or query value: URLEncoder writes spaces as "+", which in a path is a literal plus. */
    public static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * A web address written out in text: http(s), or a bare "www." with a domain after it (not inside a word, an email or
     * a path), up to a space or quote, without the punctuation that ends a sentence, and ending where a Markdown link's
     * text does ("[https://a/](https://a/?x)" is two addresses, not one of both). {@link #href} is where it leads.
     */
    public static final String ADDRESS = "(?:https?://|(?<![\\w@./:-])(?i:www)\\.(?=[\\p{L}\\p{N}-]+\\.[\\p{L}\\p{N}]))"
        + "(?:(?!\\]\\()[^\\s<>\"])+[^\\s<>\".,;:!?)\\]']";
    private static final java.util.regex.Pattern BARE = java.util.regex.Pattern.compile("(?i)www\\..*");

    /** Where an address {@link #ADDRESS} found leads: a bare "www." one to its https:// page, any other as written. */
    public static String href(String found) {
        return BARE.matcher(found).matches() ? "https://" + found : found;
    }

    /** Whether {@code a} and {@code b} are the same page: host and path, whatever the query, fragment or a last slash. */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "both hosts come from java.net.URI, ASCII only; it only tells whether two links are one page")
    public static boolean samePage(String a, String b) {
        try {
            java.net.URI x = java.net.URI.create(a);
            java.net.URI y = java.net.URI.create(b);
            return x.getHost() != null && x.getHost().equalsIgnoreCase(y.getHost()) && path(x).equals(path(y));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String path(java.net.URI u) {
        String p = u.getPath() == null ? "" : u.getPath();
        return p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }
    private static final java.util.regex.Pattern ADDRESSES = java.util.regex.Pattern.compile(ADDRESS);

    /** The web addresses in {@code text}, in order; none for null. */
    public static java.util.List<String> in(@Nullable String text) {
        if (text == null) return java.util.List.of();
        return ADDRESSES.matcher(text).results().map(r -> href(r.group())).toList();
    }
}
