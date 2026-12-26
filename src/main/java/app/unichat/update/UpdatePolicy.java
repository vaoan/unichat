package app.unichat.update;

import app.unichat.api.Release;

import app.unichat.support.AppVersion;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/** The rules of the update check, with no network or settings: what GitHub said, when to ask again, what to show. */
public final class UpdatePolicy {
    /** At most one question a day. */
    static final Duration EVERY = Duration.ofHours(24);
    /** Where releases are listed, when GitHub's answer has no usable page. */
    static final String RELEASES = "https://github.com/vaoan/unichat/releases";
    private static final ObjectMapper JSON = new ObjectMapper();
    /** What could lead a page out of the releases it starts in: a way up, written plainly or encoded, a query, a fragment. */
    private static final java.util.regex.Pattern UNSAFE_PAGE = java.util.regex.Pattern.compile("\\.\\.|[%\\\\?#]");

    private UpdatePolicy() {}

    /** The newest release in GitHub's "latest release" answer, or null when it isn't one (no tag, not JSON). */
    public static @Nullable Release parse(String json) { return parse(json, RELEASES); }

    /**
     * The same for the repository whose releases are listed at {@code releases} ({@code https://github.com/<repo>/releases}):
     * its page is one of those releases', or {@code releases} itself.
     */
    static @Nullable Release parse(String json, String releases) {
        try {
            JsonNode root = JSON.readTree(json);
            if (root == null) return null;
            String tag = root.path("tag_name").asText("").strip();
            if (tag.isEmpty()) return null;
            String url = root.path("html_url").asText("");
            // The page opens in the browser: only ever GitHub's own, never whatever an answer could put there.
            if (!url.startsWith(releases + "/") || UNSAFE_PAGE.matcher(url).find()) url = releases; // never up and out of them
            return new Release(tag, url);
        } catch (Exception e) {
            return null;
        }
    }

    /** True when a day has passed since {@code lastMillis} (0: never asked), or the clock went back past it. */
    public static boolean due(long lastMillis, long nowMillis) {
        return lastMillis <= 0 || nowMillis < lastMillis || nowMillis - lastMillis >= EVERY.toMillis();
    }

    /** Whether to tell the person about {@code latest}: newer than what runs, and not the version they dismissed. */
    public static boolean shouldShow(@Nullable Release latest, String current, @Nullable String dismissed) {
        return latest != null && AppVersion.isNewer(latest.version(), current) && !AppVersion.same(latest.version(), dismissed);
    }
}
