package app.unichat.autosave;

import app.unichat.support.Folders;
import app.unichat.support.SafeFile;
import app.unichat.support.SharedSession;
import instatray.core.Cookies;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The cookies a link's download is given: a {@code *cookie*.txt} the person put in Downloads first (their own choice),
 * else, for a link to Instagram or Facebook itself, the session that network's bridge is signed in with here, written
 * for that one run to an owner-only file in a folder of its own and deleted when the run ends. Only the network's own
 * hosts, matched whole, and only its own cookies: a stranger's look-alike link never gets a session. Values are live
 * secrets: nothing here logs one, and {@link Run#scrub} takes them out of what a tool said.
 */
public final class LinkCookies {
    /** The bridge whose session each host's links may use: exact names, no suffix matching. */
    private static final Map<String, String> NETWORK_OF_HOST = Map.of(
            "instagram.com", "instagram", "www.instagram.com", "instagram", "m.instagram.com", "instagram",
            "facebook.com", "facebook", "www.facebook.com", "facebook", "m.facebook.com", "facebook",
            "fb.watch", "facebook", "www.fb.watch", "facebook", "m.fb.watch", "facebook");
    /** Where each network's cookies belong, written as the browser keeps them. */
    private static final Map<String, String> DOMAIN = Map.of("instagram", ".instagram.com", "facebook", ".facebook.com");
    /** The cookies each bridge keeps (`server/CLAUDE.md`, shared sessions); any other field (Facebook's flow) isn't one. */
    private static final Map<String, Set<String>> NAMES = Map.of(
            "instagram", Set.of("sessionid", "csrftoken", "ds_user_id", "mid", "ig_did"),
            "facebook", Set.of("xs", "c_user", "datr"));
    /** What says which login it is: without it the rest signs nobody in. */
    private static final Map<String, String> IDENTITY = Map.of("instagram", "sessionid", "facebook", "xs");
    /** A cookie's value as browsers send it: printable ASCII, no ";" (a tab or line break would write another cookie). */
    private static final Pattern VALUE = Pattern.compile("[\\x21-\\x7E&&[^;]]{1,4096}");
    /** Shorter values (a user id's digits) aren't secrets, and taking them out would mangle what's said. */
    private static final int SCRUBBED_FROM = 4;
    private static final Duration KEPT = Duration.ofDays(365);

    /**
     * Where cookies come from.
     *
     * @param downloads the folder the person's exported {@code *cookie*.txt} files are in
     * @param sessions  each cookie bridge's logins here ({@code server/BridgeSessions}), values only for working ones
     * @param temp      where a session's file is written for one run
     */
    public record Sources(Path downloads, Supplier<Map<String, List<SharedSession>>> sessions, Path temp) {}

    private static volatile Supplier<Map<String, List<SharedSession>>> wired = Map::of;

    private LinkCookies() {}

    /** The bridges' logins on this computer (the core wires its local server's in; none until then). */
    public static void use(Supplier<Map<String, List<SharedSession>>> bridgeSessions) {
        wired = bridgeSessions;
    }

    /** This computer's: Downloads, the bridges' sessions, the system's temp folder. */
    public static Sources here() {
        return new Sources(LinkSaver.COOKIES, wired, Path.of(System.getProperty("java.io.tmpdir")));
    }

    /** The bridge whose session {@code url} may use ({@code instagram}, {@code facebook}); null for any other host. */
    static @Nullable String networkOf(String url) {
        try {
            URI u = new URI(url);
            String scheme = u.getScheme();
            if (scheme == null || !Set.of("http", "https").contains(scheme.toLowerCase(Locale.ROOT))) return null;
            // A user part ("instagram.com@evil.com") or another port isn't Instagram's own address as a browser shows it.
            if (u.getRawUserInfo() != null || u.getPort() != -1 || u.getHost() == null) return null;
            return NETWORK_OF_HOST.get(u.getHost().toLowerCase(Locale.ROOT));
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** {@code bridge}'s cookies among {@code fields} as Netscape lines, each valid value only, expiring at {@code expires}. */
    static List<String> lines(String bridge, Map<String, String> fields, long expires) {
        String domain = DOMAIN.get(bridge);
        Set<String> names = NAMES.getOrDefault(bridge, Set.of());
        List<String> out = new ArrayList<>();
        fields.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            if (names.contains(e.getKey()) && VALUE.matcher(e.getValue()).matches()) {
                out.add(String.join("\t", domain, "TRUE", "/", "TRUE", Long.toString(expires), e.getKey(), e.getValue()));
            }
        });
        return out;
    }

    /**
     * The cookies for one run on {@code url} (what the chat said) whose tool is given {@code toolUrl} (the engine's form of
     * it): the person's file, a session written now (both addresses that network's own), or none. Close it when the run ends.
     */
    static Run open(String url, String toolUrl, Sources from) throws IOException {
        Path own = Cookies.forLink(from.downloads(), LinkSaver.linkOf(url));
        if (own != null) return new Run(own, null, List.of());
        String bridge = networkOf(url);
        if (bridge == null || !bridge.equals(networkOf(toolUrl))) return Run.NONE;
        Map<String, String> fields = session(bridge, from.sessions());
        if (fields == null) return Run.NONE;
        List<String> lines = lines(bridge, fields, Instant.now().plus(KEPT).getEpochSecond());
        Path folder = Files.createTempDirectory(from.temp(), "unichat-cookies-"); // only its owner can enter it (POSIX)
        try {
            Path file = folder.resolve("cookies.txt");
            List<String> all = new ArrayList<>(List.of("# Netscape HTTP Cookie File"));
            all.addAll(lines);
            SafeFile.replace(file, (String.join("\n", all) + "\n").getBytes(StandardCharsets.UTF_8), true);
            return new Run(file, folder, values(fields));
        } catch (IOException | RuntimeException e) {
            Folders.deleteQuietly(folder);
            throw e;
        }
    }

    /** The first working login's fields for {@code bridge}, null when there's none (or the sessions can't be read). */
    private static @Nullable Map<String, String> session(String bridge, Supplier<Map<String, List<SharedSession>>> sessions) {
        List<SharedSession> logins;
        try {
            logins = sessions.get().getOrDefault(bridge, List.of());
        } catch (RuntimeException e) {
            System.err.println("Link cookies: the sessions couldn't be read (" + e.getClass().getSimpleName() + ")"); // never its message: it may hold a value
            return null;
        }
        for (SharedSession s : logins) {
            Map<String, String> f = s.fields();
            // A Messenger login's cookies are messenger.com's: written as facebook.com's they'd sign nobody in.
            if (s.gone() || "messenger".equals(f.get("flow"))) continue;
            String id = f.get(IDENTITY.get(bridge));
            if (id != null && VALUE.matcher(id).matches()) return f;
        }
        return null;
    }

    private static List<String> values(Map<String, String> fields) {
        return fields.values().stream().filter(v -> v.length() >= SCRUBBED_FROM).toList();
    }

    /** The cookie file of one run (null: none), and the session's own folder, deleted on close (the person's never). */
    static final class Run implements AutoCloseable {
        static final Run NONE = new Run(null, null, List.of());
        private final @Nullable Path file;
        private final @Nullable Path written;
        private final List<String> secrets;

        private Run(@Nullable Path file, @Nullable Path written, List<String> secrets) {
            this.file = file;
            this.written = written;
            this.secrets = secrets;
        }

        @Nullable Path file() { return file; }

        /** {@code text} without any of the session's values. */
        String scrub(String text) {
            String out = text;
            for (String s : secrets) out = out.replace(s, "…");
            return out;
        }

        @Override
        public void close() {
            Folders.deleteQuietly(written);
        }
    }
}
