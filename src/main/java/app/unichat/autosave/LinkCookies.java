package app.unichat.autosave;

import app.unichat.support.Folders;
import app.unichat.support.SafeFile;
import instatray.core.Cookies;
import instatray.core.Link;
import instatray.core.Site;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The cookies a link's download is given: a {@code *cookie*.txt} the person put in Downloads first (their own choice),
 * else, for a post or reel of Instagram or Facebook itself, the session that network's bridge is signed in with here,
 * written for that one run to an owner-only file in a folder of its own and deleted when the run ends. Only the
 * network's own hosts, matched whole, and only its own cookies: a stranger's look-alike link never gets a session.
 * Values are live secrets: nothing here logs one, and {@link Run#scrub} takes them out of what a tool said.
 */
public final class LinkCookies {
    /** The bridge whose session each host's links may use: exact names, no suffix matching. */
    private static final Map<String, String> NETWORK_OF_HOST = Map.of(
            "instagram.com", "instagram", "www.instagram.com", "instagram", "m.instagram.com", "instagram",
            "facebook.com", "facebook", "www.facebook.com", "facebook", "m.facebook.com", "facebook",
            "fb.watch", "facebook", "www.fb.watch", "facebook", "m.fb.watch", "facebook");
    /** Where each network's cookies belong, written as the browser keeps them. */
    private static final Map<String, String> DOMAIN = Map.of("instagram", ".instagram.com", "facebook", ".facebook.com");
    /**
     * The engine's own sites for these networks: a post, reel or video it recognised and wrote in a fixed form. Any other
     * address on those hosts (a profile, a story list, a redirect page) would have the person's account fetch what a
     * stranger chose.
     */
    private static final Set<Site> SITES = Set.of(Site.INSTAGRAM, Site.FACEBOOK);
    /**
     * An Instagram share link's key in the engine ({@code /share/<id>}, kept as it is): a redirect whose target is known
     * only once followed, so it goes without the session, as any page would.
     */
    private static final String SHARE = "ig:s:";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,64}");
    /** A cookie's value as browsers send it: printable ASCII, no ";" (a tab or line break would write another cookie). */
    private static final Pattern VALUE = Pattern.compile("[\\x21-\\x7E&&[^;]]{1,4096}");
    /** Shorter values (a flag, a digit) would mangle what's said if taken out, and say nothing of the session. */
    private static final int SCRUBBED_FROM = 4;
    static final Duration KEPT = Duration.ofDays(365);
    /** A session's file older than any run can last was left by one cut short (the app quit, the computer stopped). */
    static final Duration LEFT_BEHIND = LinkSaver.LIMIT.plusMinutes(10);
    private static final String PREFIX = "unichat-cookies-";

    /**
     * Where cookies come from.
     *
     * @param downloads the folder the person's exported {@code *cookie*.txt} files are in
     * @param sessionOf a bridge's web cookies by name from its working login here, if any ({@code bridge/SessionFields.webCookies})
     * @param temp      where a session's file is written for one run
     * @param clock     what's left behind there is judged by
     */
    public record Sources(Path downloads, Function<String, Optional<Map<String, String>>> sessionOf, Path temp, Clock clock) {}

    private static volatile Function<String, Optional<Map<String, String>>> wired = bridge -> Optional.empty();

    private LinkCookies() {}

    /** The bridges' web cookies on this computer (the core wires its local server's in; none until then). */
    public static void use(Function<String, Optional<Map<String, String>>> sessionOf) {
        wired = sessionOf;
    }

    /** This computer's: Downloads, the bridges' sessions, the system's temp folder. */
    public static Sources here() {
        return new Sources(LinkSaver.COOKIES, wired, Path.of(System.getProperty("java.io.tmpdir")), Clock.systemUTC());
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

    /** {@code bridge}'s cookies as Netscape lines, each well-formed one only, expiring at {@code expires}. */
    static List<String> lines(String bridge, Map<String, String> cookies, long expires) {
        String domain = DOMAIN.get(bridge);
        if (domain == null) return List.of();
        List<String> out = new ArrayList<>();
        cookies.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            if (NAME.matcher(e.getKey()).matches() && VALUE.matcher(e.getValue()).matches()) {
                out.add(String.join("\t", domain, "TRUE", "/", "TRUE", Long.toString(expires), e.getKey(), e.getValue()));
            }
        });
        return out;
    }

    /**
     * The cookies for one run on {@code url} (what the chat said) whose tool is given {@code link} (the engine's form of
     * it): the person's file, a session written now (both addresses that network's own, a post the engine knows), or
     * none, also when the session can't be written (the link is still tried, as before). Close it when the run ends.
     */
    static Run open(String url, Link link, Sources from) {
        Path own = Cookies.forLink(from.downloads(), link);
        if (own != null) return new Run(own, null, List.of());
        String bridge = networkOf(url);
        if (bridge == null || !SITES.contains(link.site()) || link.key().startsWith(SHARE) || !bridge.equals(networkOf(link.url()))) {
            return Run.NONE;
        }
        Map<String, String> cookies = session(bridge, from);
        if (cookies == null) return Run.NONE;
        List<String> lines = lines(bridge, cookies, from.clock().instant().plus(KEPT).getEpochSecond());
        if (lines.isEmpty()) return Run.NONE;
        Folders.deleteOlderThan(from.temp(), LEFT_BEHIND, from.clock(), LinkCookies::leftover);
        return written(lines, from.temp());
    }

    /** {@code lines} in a file of their own, owner-only; none when it can't be written (nothing of it stays then). */
    private static Run written(List<String> lines, Path temp) {
        Path folder = null;
        boolean whole = false;
        try {
            folder = Folders.ownerOnly(Files.createTempDirectory(temp, PREFIX)); // only its owner can enter it
            Path file = folder.resolve("cookies.txt");
            List<String> all = new ArrayList<>(List.of("# Netscape HTTP Cookie File"));
            all.addAll(lines);
            SafeFile.replace(file, (String.join("\n", all) + "\n").getBytes(StandardCharsets.UTF_8), true);
            whole = true;
            return new Run(file, folder, secrets(lines));
        } catch (IOException e) { // no room or no folder for it
            System.err.println("Link cookies: no file for the session (" + e.getClass().getSimpleName() + ")");
            return Run.NONE;
        } finally {
            if (!whole) Folders.deleteQuietly(folder); // whatever stopped it
        }
    }

    /** Ours, and the engine's own copy of it ({@code instatray.core.Fetch}, in the same temp folder). */
    private static boolean leftover(Path p) {
        String n = String.valueOf(p.getFileName());
        return n.startsWith(PREFIX) || (n.startsWith("instatray-cookies-") && n.endsWith(".txt"));
    }

    /** {@code bridge}'s web cookies here, null when there's no session (or it can't be read). */
    private static @Nullable Map<String, String> session(String bridge, Sources from) {
        try {
            return from.sessionOf().apply(bridge).orElse(null);
        } catch (RuntimeException e) {
            System.err.println("Link cookies: the sessions couldn't be read (" + e.getClass().getSimpleName() + ")"); // never its message: it may hold a value
            return null;
        }
    }

    /** The values written, longest first: one that holds another (a sessionid starts with the user's id) goes whole. */
    private static List<String> secrets(List<String> lines) {
        return lines.stream().map(l -> l.substring(l.lastIndexOf('\t') + 1)).filter(v -> v.length() >= SCRUBBED_FROM)
                .sorted(Comparator.comparingInt(String::length).reversed()).toList();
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
