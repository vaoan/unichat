package app.unichat.autosave;

import instatray.core.Link;
import instatray.core.Site;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The session a link's download is given: only Instagram's and Facebook's own posts, each its own network's cookies. */
class LinkCookiesTest {
    /** Built from pieces: never a literal that reads as a real secret. */
    static final String IG_SECRET = "ig" + "Sess" + 4_242_4242L;
    static final String FB_SECRET = "fb" + "Xs" + 7_777_7777L;
    static final Map<String, String> INSTAGRAM = Map.of("sessionid", IG_SECRET, "csrftoken", "csrf1", "ds_user_id", "1");
    static final Map<String, String> FACEBOOK = Map.of("xs", FB_SECRET, "c_user", "2", "datr", "d1");
    private static final String POST = "https://www.instagram.com/p/X/";
    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

    @TempDir
    Path dir;

    /** Both networks signed in, as {@code SessionCore.webCookies} gives them. */
    static Optional<Map<String, String>> bothSignedIn(String bridge) {
        return Optional.ofNullable(Map.of("instagram", INSTAGRAM, "facebook", FACEBOOK).get(bridge));
    }

    private LinkCookies.Sources sources(Function<String, Optional<Map<String, String>>> sessions) throws IOException {
        return new LinkCookies.Sources(Files.createDirectories(dir.resolve("Downloads")), sessions,
                Files.createDirectories(dir.resolve("tmp")), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static LinkCookies.Run open(String url, LinkCookies.Sources from) {
        return LinkCookies.open(url, LinkSaver.linkOf(url), from);
    }

    private void nothingInTemp() throws IOException {
        try (Stream<Path> left = Files.list(dir.resolve("tmp"))) {
            assertEquals(List.of(), left.toList(), "nothing left in the temp folder");
        }
    }

    @Test
    void onlyInstagramsAndFacebooksOwnHostsAreTheirNetworks() {
        for (String u : List.of("https://instagram.com/p/X/", POST, "https://m.instagram.com/reel/X/",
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
                "https://www.instagram.com\\@evil.com/p/X/", "https://www.instagr%61m.com/p/X/", "https://\uFF57\uFF57\uFF57.instagram.com/p/X/",
                "ftp://instagram.com/p/X/", "https://www.youtube.com/watch?v=1", "not a link", "https://[::1]/")) {
            assertNull(LinkCookies.networkOf(u), u);
        }
    }

    @Test
    void eachNetworksCookiesAreNetscapeLinesOfItsOwnDomain() {
        List<String> ig = LinkCookies.lines("instagram", INSTAGRAM, 100);
        assertTrue(ig.contains(".instagram.com\tTRUE\t/\tTRUE\t100\tsessionid\t" + IG_SECRET), String.valueOf(ig.size()));
        assertTrue(ig.stream().allMatch(l -> l.startsWith(".instagram.com\t")), "only Instagram's domain");
        List<String> fb = LinkCookies.lines("facebook", FACEBOOK, 100);
        assertTrue(fb.contains(".facebook.com\tTRUE\t/\tTRUE\t100\txs\t" + FB_SECRET));
        assertTrue(fb.stream().allMatch(l -> l.startsWith(".facebook.com\t")));
        assertEquals(List.of(), LinkCookies.lines("twitter", Map.of("ct0", "x"), 100), "no other network's");
    }

    @Test
    void aValueOrNameThatWouldBreakTheFileIsLeftOut() {
        List<String> lines = LinkCookies.lines("facebook", Map.of("xs", FB_SECRET, "c_user", "2\n.evil.com\tTRUE\t/\tFALSE\t0\ta\tb",
                "datr", "a\tb", "a\tb", "c", "x;y", "z"), 100);
        assertEquals(1, lines.size(), "only xs: a tab, a line break or a ';' would write another cookie");
        assertTrue(lines.getFirst().endsWith("\txs\t" + FB_SECRET));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // owner-only is checked with POSIX modes
    void theSessionsFileIsOwnerOnlyAndGoneWhenTheRunEnds() throws Exception {
        Path file;
        try (LinkCookies.Run run = open(POST, sources(LinkCookiesTest::bothSignedIn))) {
            file = run.file();
            assertNotNull(file);
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), Files.getPosixFilePermissions(file));
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
                    Files.getPosixFilePermissions(Objects.requireNonNull(file.getParent())), "its folder too");
            String text = Files.readString(file);
            assertTrue(text.startsWith("# Netscape HTTP Cookie File\n"));
            assertTrue(text.contains(IG_SECRET));
            assertFalse(text.contains(FB_SECRET), "Instagram's link never gets Facebook's session");
        }
        assertFalse(Files.exists(file));
        nothingInTemp();
    }

    @Test
    void aFileThePersonPutInDownloadsWins() throws Exception {
        LinkCookies.Sources from = sources(LinkCookiesTest::bothSignedIn);
        Path own = Files.writeString(from.downloads().resolve("instagram_cookies.txt"),
                "# Netscape HTTP Cookie File\n.instagram.com\tTRUE\t/\tTRUE\t0\tsessionid\tmine\n");
        try (LinkCookies.Run run = open(POST, from)) {
            assertEquals(own, run.file());
        }
        assertTrue(Files.exists(own), "the person's file is never deleted");
        nothingInTemp();
    }

    @Test
    void withoutASessionForThatNetworkThereAreNoCookies() throws Exception {
        try (LinkCookies.Run run = open(POST, sources(b -> b.equals("facebook") ? Optional.of(FACEBOOK) : Optional.empty()))) {
            assertNull(run.file(), "Facebook's session is no Instagram one");
        }
        try (LinkCookies.Run run = open(POST, sources(b -> Optional.empty()))) {
            assertNull(run.file());
        }
        try (LinkCookies.Run run = open(POST, sources(b -> { throw new IllegalStateException("db " + IG_SECRET); }))) {
            assertNull(run.file(), "sessions that can't be read: as without one");
        }
        nothingInTemp();
    }

    @Test
    void aLookAlikeHostOrALinkTheEngineMovedElsewhereGetsNoSession() throws Exception {
        LinkCookies.Sources from = sources(LinkCookiesTest::bothSignedIn);
        try (LinkCookies.Run run = open("https://evil-instagram.com/p/X/", from)) {
            assertNull(run.file());
        }
        try (LinkCookies.Run run = LinkCookies.open(POST, new Link(Site.OTHER, "other:x", "https://evil.com/p/X/"), from)) {
            assertNull(run.file(), "both the link and what the tool is given must be the network's");
        }
        try (LinkCookies.Run run = LinkCookies.open(POST, LinkSaver.linkOf("https://www.facebook.com/reel/1"), from)) {
            assertNull(run.file(), "never one network's session for the other");
        }
        nothingInTemp();
    }

    @Test
    void onlyAPostTheEngineKnowsGetsTheSessionNeverAnyPageOfTheSite() throws Exception {
        LinkCookies.Sources from = sources(LinkCookiesTest::bothSignedIn);
        for (String page : List.of("https://www.instagram.com/stories/someone/", "https://www.instagram.com/someone/",
                "https://www.facebook.com/somepage", "https://www.facebook.com/l.php?u=https%3A%2F%2Fevil.com")) {
            try (LinkCookies.Run run = open(page, from)) {
                assertNull(run.file(), page);
            }
        }
        for (String post : List.of("https://www.instagram.com/reel/X/", "https://www.facebook.com/reel/123", "https://fb.watch/abc/")) {
            try (LinkCookies.Run run = open(post, from)) {
                assertNotNull(run.file(), post);
            }
        }
        nothingInTemp();
    }

    @Test
    void aSessionThatCantBeWrittenSavesAsWithoutOne() throws Exception {
        Path notAFolder = Files.writeString(dir.resolve("temp-is-a-file"), "");
        LinkCookies.Sources from = new LinkCookies.Sources(Files.createDirectories(dir.resolve("Downloads")), LinkCookiesTest::bothSignedIn,
                notAFolder, Clock.systemUTC());
        try (LinkCookies.Run run = open(POST, from)) {
            assertNull(run.file(), "the link is still tried, as before sessions were used");
        }
    }

    @Test
    void aSessionsValuesAreTakenOutOfWhatIsToldEvenWhenOneHoldsAnother() throws Exception {
        String user = "1234567890";
        String sessionid = user + "%3A" + "abc" + "SECRET" + "%3A12%3AAYsig";
        LinkCookies.Sources from = sources(b -> Optional.of(Map.of("sessionid", sessionid, "ds_user_id", user, "csrftoken", "csrf1")));
        try (LinkCookies.Run run = open(POST, from)) {
            String told = run.scrub("ERROR: refused sessionid=" + sessionid + "; ds_user_id=" + user + "; csrftoken=csrf1");
            assertFalse(told.contains("SECRET"), told);
            assertFalse(told.contains(user), told);
            assertFalse(told.contains("csrf1"), told);
            assertTrue(told.startsWith("ERROR: refused sessionid="));
        }
    }

    @Test
    void whatARunCutShortLeftIsSweptOnceNoRunCanStillUseIt() throws Exception {
        LinkCookies.Sources from = sources(LinkCookiesTest::bothSignedIn);
        Path oldOurs = Files.createDirectories(from.temp().resolve("unichat-cookies-1"));
        Files.writeString(oldOurs.resolve("cookies.txt"), "old");
        Path oldEngines = Files.writeString(from.temp().resolve("instatray-cookies-2.txt"), "old");
        Path young = Files.createDirectories(from.temp().resolve("unichat-cookies-3"));
        Path someoneElses = Files.writeString(from.temp().resolve("other.txt"), "old");
        FileTime longAgo = FileTime.from(NOW.minus(LinkCookies.LEFT_BEHIND).minusSeconds(1));
        FileTime lately = FileTime.from(NOW.minus(LinkCookies.LEFT_BEHIND).plusSeconds(60));
        for (Path p : List.of(oldOurs, oldEngines, someoneElses)) Files.setLastModifiedTime(p, longAgo);
        Files.setLastModifiedTime(young, lately);
        try (LinkCookies.Run run = open(POST, from)) {
            assertNotNull(run.file());
        }
        assertFalse(Files.exists(oldOurs));
        assertFalse(Files.exists(oldEngines));
        assertTrue(Files.exists(young), "a run may still be using it");
        assertTrue(Files.exists(someoneElses), "only ours");
    }
}
