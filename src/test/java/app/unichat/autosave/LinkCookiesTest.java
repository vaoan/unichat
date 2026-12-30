package app.unichat.autosave;

import app.unichat.support.SharedSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The session a link's download is given: only Instagram's and Facebook's own hosts, each its own network's cookies. */
class LinkCookiesTest {
    /** Built from pieces: never a literal that reads as a real secret. */
    static final String IG_SECRET = "ig" + "Sess" + 4_242_4242L;
    static final String FB_SECRET = "fb" + "Xs" + 7_777_7777L;

    @TempDir
    Path dir;

    static final SharedSession INSTAGRAM = new SharedSession("instagram", "1", Instant.EPOCH, false,
            Map.of("sessionid", IG_SECRET, "csrftoken", "csrf1", "ds_user_id", "1"));
    static final SharedSession FACEBOOK = new SharedSession("facebook", "2", Instant.EPOCH, false,
            Map.of("xs", FB_SECRET, "c_user", "2", "datr", "d1"));

    static Map<String, List<SharedSession>> bothSignedIn() {
        return Map.of("instagram", List.of(INSTAGRAM), "facebook", List.of(FACEBOOK));
    }

    private LinkCookies.Sources sources(Supplier<Map<String, List<SharedSession>>> sessions) throws IOException {
        return new LinkCookies.Sources(Files.createDirectories(dir.resolve("Downloads")), sessions,
                Files.createDirectories(dir.resolve("tmp")));
    }

    @Test
    void onlyInstagramsAndFacebooksOwnHostsAreTheirNetworks() {
        for (String u : List.of("https://instagram.com/p/X/", "https://www.instagram.com/p/X/", "https://m.instagram.com/reel/X/",
                "https://WWW.Instagram.COM/p/X/", "http://www.instagram.com/p/X/")) {
            assertEquals("instagram", LinkCookies.networkOf(u), u);
        }
        for (String u : List.of("https://facebook.com/watch/?v=1", "https://www.facebook.com/reel/1", "https://m.facebook.com/x/videos/1",
                "https://fb.watch/abc/", "https://www.fb.watch/abc/", "https://m.fb.watch/abc/")) {
            assertEquals("facebook", LinkCookies.networkOf(u), u);
        }
        for (String u : List.of("https://evil-instagram.com/p/X/", "https://instagram.com.evil.com/p/X/", "https://evilinstagram.com/p/X/",
                "https://a.www.instagram.com/p/X/", "https://ddinstagram.com/p/X/", "https://instagram.com./p/X/",
                "https://instagram.com@evil.com/p/X/", "https://evil.com@instagram.com/p/X/", "https://evil.com/?u=https://www.instagram.com/p/X/",
                "https://instagram.com:8443/p/X/", "https://notfacebook.com/reel/1", "https://facebook.com.evil/reel/1", "https://fb.watch.evil.com/a",
                "ftp://instagram.com/p/X/", "https://www.youtube.com/watch?v=1", "not a link", "https://[::1]/")) {
            assertNull(LinkCookies.networkOf(u), u);
        }
    }

    @Test
    void eachNetworksLinkGetsItsOwnCookiesOnlyInNetscapeLines() {
        List<String> ig = LinkCookies.lines("instagram", INSTAGRAM.fields(), 100);
        assertTrue(ig.contains(".instagram.com\tTRUE\t/\tTRUE\t100\tsessionid\t" + IG_SECRET), String.valueOf(ig.size()));
        assertTrue(ig.stream().allMatch(l -> l.startsWith(".instagram.com\t")), "only Instagram's domain");
        assertFalse(String.join("\n", ig).contains(FB_SECRET));
        List<String> fb = LinkCookies.lines("facebook", FACEBOOK.fields(), 100);
        assertTrue(fb.contains(".facebook.com\tTRUE\t/\tTRUE\t100\txs\t" + FB_SECRET));
        assertTrue(fb.stream().allMatch(l -> l.startsWith(".facebook.com\t")));
    }

    @Test
    void aValueThatWouldBreakTheFileOrAFieldThatIsntACookieIsLeftOut() {
        List<String> lines = LinkCookies.lines("facebook", Map.of("xs", FB_SECRET, "c_user", "2\n.evil.com\tTRUE\t/\tFALSE\t0\ta\tb",
                "datr", "a\tb", "flow", "facebook", "other", "x"), 100);
        assertEquals(1, lines.size(), "only xs: a tab or a line break would write another cookie; flow isn't a cookie");
        assertTrue(lines.getFirst().endsWith("\txs\t" + FB_SECRET));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // owner-only is checked with POSIX modes
    void theSessionsFileIsOwnerOnlyAndGoneWhenTheRunEnds() throws Exception {
        Path file;
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.instagram.com/p/X/", sources(LinkCookiesTest::bothSignedIn))) {
            file = run.file();
            assertNotNull(file);
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), Files.getPosixFilePermissions(file));
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
                    Files.getPosixFilePermissions(java.util.Objects.requireNonNull(file.getParent())), "its folder too");
            String text = Files.readString(file);
            assertTrue(text.startsWith("# Netscape HTTP Cookie File\n"));
            assertTrue(text.contains(IG_SECRET));
            assertFalse(text.contains(FB_SECRET), "Instagram's link never gets Facebook's session");
        }
        assertFalse(Files.exists(file));
        try (Stream<Path> left = Files.list(dir.resolve("tmp"))) {
            assertEquals(0, left.count(), "nothing left in the temp folder");
        }
    }

    @Test
    void aFileThePersonPutInDownloadsWins() throws Exception {
        LinkCookies.Sources from = sources(LinkCookiesTest::bothSignedIn);
        Path own = Files.writeString(from.downloads().resolve("instagram_cookies.txt"),
                "# Netscape HTTP Cookie File\n.instagram.com\tTRUE\t/\tTRUE\t0\tsessionid\tmine\n");
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.instagram.com/p/X/", from)) {
            assertEquals(own, run.file());
        }
        assertTrue(Files.exists(own), "the person's file is never deleted");
        try (Stream<Path> left = Files.list(dir.resolve("tmp"))) {
            assertEquals(0, left.count(), "no session written");
        }
    }

    @Test
    void withoutASessionForThatNetworkThereAreNoCookies() throws Exception {
        Map<String, List<SharedSession>> fbOnly = Map.of("facebook", List.of(FACEBOOK));
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.instagram.com/p/X/", sources(() -> fbOnly))) {
            assertNull(run.file());
        }
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.instagram.com/p/X/", sources(Map::of))) {
            assertNull(run.file());
        }
        Map<String, List<SharedSession>> gone = Map.of("instagram", List.of(SharedSession.gone("instagram", "1", Instant.EPOCH)));
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.instagram.com/p/X/", sources(() -> gone))) {
            assertNull(run.file(), "a removed account has no values");
        }
        Supplier<Map<String, List<SharedSession>>> broken = () -> { throw new IllegalStateException("db " + IG_SECRET); };
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.instagram.com/p/X/", sources(broken))) {
            assertNull(run.file(), "sessions that can't be read: as without one");
        }
        try (Stream<Path> left = Files.list(dir.resolve("tmp"))) {
            assertEquals(0, left.count());
        }
    }

    @Test
    void aMessengerLoginsCookiesArentFacebooks() throws Exception {
        Map<String, List<SharedSession>> messenger = Map.of("facebook", List.of(new SharedSession("facebook", "2", Instant.EPOCH, false,
                Map.of("xs", FB_SECRET, "c_user", "2", "flow", "messenger"))));
        try (LinkCookies.Run run = LinkCookies.open("https://www.facebook.com/reel/1", "https://www.facebook.com/reel/1", sources(() -> messenger))) {
            assertNull(run.file(), "messenger.com's cookies would be written as facebook.com's");
        }
    }

    @Test
    void aLookAlikeHostOrALinkTheEngineMovedElsewhereGetsNoSession() throws Exception {
        LinkCookies.Sources from = sources(LinkCookiesTest::bothSignedIn);
        try (LinkCookies.Run run = LinkCookies.open("https://evil-instagram.com/p/X/", "https://evil-instagram.com/p/X/", from)) {
            assertNull(run.file());
        }
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://evil.com/p/X/", from)) {
            assertNull(run.file(), "both the link and what the tool is given must be the network's");
        }
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.facebook.com/reel/1", from)) {
            assertNull(run.file(), "never one network's session for the other");
        }
    }

    @Test
    void aSessionsValuesAreTakenOutOfWhatIsTold() throws Exception {
        try (LinkCookies.Run run = LinkCookies.open("https://www.instagram.com/p/X/", "https://www.instagram.com/p/X/", sources(LinkCookiesTest::bothSignedIn))) {
            String told = run.scrub("ERROR: refused sessionid=" + IG_SECRET + "; csrftoken=csrf1");
            assertFalse(told.contains(IG_SECRET), told);
            assertFalse(told.contains("csrf1"), told);
            assertTrue(told.startsWith("ERROR: refused sessionid="));
        }
    }
}
