package app.unichat.autosave;

import app.unichat.support.I18n;
import instatray.core.Fetch;
import instatray.core.Site;
import instatray.core.Tools;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chat's link saved through InstaTray's engine: Unichat's folder, name and progress, the engine's sites and reasons. */
class LinkSaverTest {
    @TempDir
    Path dir;

    /** A yt-dlp that prints what the real one does with the engine's options, and saves a file; it says it ran. */
    private Tools fakeYtDlp() throws IOException {
        return fakeYtDlp("""
                touch "$FAKE_OUT/.ran"
                f="$FAKE_OUT/clip [abc].mp4"
                echo "TITLE Un video"
                echo "[download] Destination: $f"
                echo "PROG 512 1024 2048 3"
                printf video > "$f"
                echo "$f"
                """);
    }

    /** A yt-dlp that runs {@code body}, with {@code $FAKE_OUT} the chat's folder. */
    private Tools fakeYtDlp(String body) throws IOException {
        Path tool = dir.resolve("yt-dlp");
        Files.writeString(tool, "#!/bin/sh\n" + body);
        Files.setPosixFilePermissions(tool, PosixFilePermissions.fromString("rwx------"));
        Path out = Files.createDirectories(dir.resolve("Ana"));
        return new Tools() {
            @Override public String ytDlp() { return tool.toString(); }
            @Override public @Nullable String galleryDl() { return null; }
            @Override public @Nullable String ffmpeg() { return null; }
            @Override public Map<String, String> environment() {
                Map<String, String> env = new HashMap<>(Tools.super.environment());
                env.put("FAKE_OUT", out.toString());
                return env;
            }
        };
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // the fake tool is a shell script
    void aLinkIsSavedInTheChatsFolderWithTheMessagesIdAndSaysHowFarItGot() throws Exception {
        List<Double> progress = new ArrayList<>();
        Failure failed = LinkSaver.save("https://www.youtube.com/watch?v=dQw4w9WgXcQ", dir.resolve("Ana"), "abc", progress::add,
                fakeYtDlp(), downloadsOnly());
        assertNull(failed, "saved");
        assertTrue(Files.exists(dir.resolve("Ana/clip [abc].mp4")));
        assertEquals(List.of(0.5), progress, "the engine's progress, as Unichat shows it");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void textThatIsntAWebAddressNeverReachesATool() throws Exception {
        Tools tools = fakeYtDlp();
        Failure why = LinkSaver.save("--exec=rm -rf ~", dir.resolve("Ana"), "abc", p -> { }, tools, downloadsOnly());
        assertEquals(Failure.forGood(I18n.t("autosave.link.notALink")), why, "and trying again won't change that");
        assertFalse(Files.exists(dir.resolve("Ana/.ran")), "yt-dlp never ran");
    }

    @Test
    void theEnginesSitesOrAnyOtherAddress() {
        assertEquals(Site.YOUTUBE, LinkSaver.linkOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ").site());
        assertEquals(Site.OTHER, LinkSaver.linkOf("https://example.org/un-video").site(), "anything else yt-dlp may know");
    }

    @Test
    void theEnginesReasonsInThePersonsWords() {
        assertEquals(I18n.t("autosave.link.login"), LinkSaver.reason(Fetch.LOGIN_NEEDED));
        assertEquals(I18n.t("autosave.error.tooLong"), LinkSaver.reason(Fetch.TIMED_OUT));
        assertEquals(I18n.t("autosave.link.missingTool", "gallery-dl"), LinkSaver.reason("gallery-dl" + Fetch.NOT_INSTALLED));
        assertEquals("Unsupported URL: https://x.org", LinkSaver.reason("Unsupported URL: https://x.org"), "a tool's own words as they are");
    }

    @Test
    void whatTheEngineCallsForGoodIsntTriedAgainNorIsWhatWouldHoldSavingForHours() {
        assertTrue(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED_PERMANENT, Fetch.NOT_FOUND, List.of(), null)).permanent(),
                "removed or private");
        assertFalse(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED, "Unable to download webpage: connection reset",
                List.of(), null)).permanent(), "the network: tried again at the chat's next change");
        // Tried again at every change of the chat, a video that took the 2 hours allowed would hold all saving for hours
        // each time; a missing tool won't be there at the next change either, and would hold the chat's later files.
        assertTrue(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED, Fetch.TIMED_OUT, List.of(), null)).permanent());
        assertTrue(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED, "gallery-dl" + Fetch.NOT_INSTALLED, List.of(), null))
                .permanent());
    }

    /**
     * A page no site knows (yt-dlp's [generic]) that refuses or isn't there has nothing to save: a Linktree profile
     * answered 403 every time, and taken as "for now" it held every later file of its chat (five tries in a day's log).
     * The network failing on a known site is still tried again.
     */
    @Test
    void aPageNoSiteKnowsThatRefusesHasNothingToSave() {
        String linktree = "[generic] katsudoggo: Unable to download webpage: HTTP Error 403: Forbidden (caused by <HTTPError 403: Forbidden>)";
        assertTrue(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED, linktree, List.of(), null)).permanent());
        assertTrue(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED,
                "[generic] x: Unable to download webpage: HTTP Error 404: Not Found", List.of(), null)).permanent());
        assertFalse(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED,
                "[generic] x: Unable to download webpage: HTTP Error 503: Service Unavailable", List.of(), null)).permanent(),
                "a server busy for now");
        assertFalse(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED,
                "[Instagram] abc: Unable to download webpage: HTTP Error 403: Forbidden", List.of(), null)).permanent(),
                "a known site refusing may be rate limiting");
    }

    /**
     * yt-dlp's "Unsupported URL" is said after its last resort, reading the page whatever it is, found nothing: a
     * share.google link (a page asking for JavaScript) was tried 53 times, and each time its words differed (a new
     * "sei=" in the address), so each try was told again.
     */
    @Test
    void aLinkYtDlpFindsNothingInIsntTriedAgain() {
        assertTrue(LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED,
                "Unsupported URL: https://www.google.com/httpservice/retry/enablejs?sei=6_j4aryZMpL5wbkPw4mRwAI", List.of(), null))
                .permanent());
    }

    /**
     * An Instagram carousel of photos: yt-dlp fails on each item and its last line is the playlist's end, which the
     * engine (before core-1.0.2) took for a failure worth retrying; Unichat tried one for days.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS) // the fake tool is a shell script
    void aPostOfPhotosOnlyIsntTriedAgain() throws Exception {
        Tools tools = fakeYtDlp("""
                echo "[download] Downloading item 1 of 2"
                echo "ERROR: [Instagram] DWE5R9ljl9R: No video formats found!"
                echo "[download] Downloading item 2 of 2"
                echo "ERROR: [Instagram] DWE5R9lDrj5: No video formats found!"
                echo "[download] Finished downloading playlist: Post by superherodex"
                exit 1
                """);
        Failure why = LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, tools, downloadsOnly());
        assertEquals(Failure.forGood(I18n.t("autosave.link.noVideo")), why);
    }
    /** Cookies only from a Downloads of the test's own, no session, temp files in the test's folder. */
    private LinkCookies.Sources downloadsOnly() throws IOException {
        return withSessions(Map::of);
    }

    private LinkCookies.Sources withSessions(java.util.function.Supplier<Map<String, List<app.unichat.support.SharedSession>>> sessions) throws IOException {
        return new LinkCookies.Sources(Files.createDirectories(dir.resolve("Downloads")), sessions, Files.createDirectories(dir.resolve("tmp")));
    }

    /** What yt-dlp is handed with {@code --cookies}, copied to {@code .jar} in the chat's folder; then {@code rest}. */
    private Tools keepingTheJar(String rest) throws IOException {
        return fakeYtDlp("""
                prev=""
                for a in "$@"; do
                  if [ "$prev" = "--cookies" ]; then cp "$a" "$FAKE_OUT/.jar"; fi
                  prev="$a"
                done
                """ + rest);
    }

    private static final String SAVES = """
            f="$FAKE_OUT/clip [abc].mp4"
            echo "[download] Destination: $f"
            printf video > "$f"
            echo "$f"
            """;

    private void noTempLeft() throws IOException {
        try (var left = Files.list(dir.resolve("tmp"))) {
            assertEquals(List.of(), left.toList(), "the session's file is gone");
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // the fake tool is a shell script
    void anInstagramPostIsSavedWithInstagramsSessionAndOnlyThat() throws Exception {
        Failure why = LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { },
                keepingTheJar(SAVES), withSessions(LinkCookiesTest::bothSignedIn));
        assertNull(why);
        String jar = Files.readString(dir.resolve("Ana/.jar"));
        assertTrue(jar.contains("\tsessionid\t" + LinkCookiesTest.IG_SECRET), "yt-dlp had Instagram's session");
        assertFalse(jar.contains(LinkCookiesTest.FB_SECRET), "never Facebook's");
        noTempLeft();
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aFacebookReelIsSavedWithFacebooksSessionOnly() throws Exception {
        Failure why = LinkSaver.save("https://www.facebook.com/reel/123456789", dir.resolve("Ana"), "abc", p -> { },
                keepingTheJar(SAVES), withSessions(LinkCookiesTest::bothSignedIn));
        assertNull(why);
        String jar = Files.readString(dir.resolve("Ana/.jar"));
        assertTrue(jar.contains("\txs\t" + LinkCookiesTest.FB_SECRET));
        assertFalse(jar.contains(LinkCookiesTest.IG_SECRET));
        noTempLeft();
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aFailedRunLeavesNoSessionFileAndNeverTellsItsValues() throws Exception {
        Tools tools = keepingTheJar("""
                echo "WARNING: $(cat "$FAKE_OUT/.jar" | tr '\\t\\n' '  ')" >&2
                echo "ERROR: [Instagram] DWFGzEJjko4: refused with $(cat "$FAKE_OUT/.jar" | tr '\\t\\n' '  ')"
                exit 1
                """);
        java.io.PrintStream err = System.err; // NOPMD: CloseResource, the JVM's own, put back after
        java.io.PrintStream out = System.out; // NOPMD: CloseResource, the JVM's own, put back after
        java.io.ByteArrayOutputStream printed = new java.io.ByteArrayOutputStream();
        @Nullable Failure why;
        try (java.io.PrintStream both = new java.io.PrintStream(printed, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setErr(both);
            System.setOut(both);
            why = LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, tools,
                    withSessions(LinkCookiesTest::bothSignedIn));
        } finally {
            System.setErr(err);
            System.setOut(out);
        }
        assertTrue(Files.readString(dir.resolve("Ana/.jar")).contains(LinkCookiesTest.IG_SECRET), "the tool had it");
        String told = why == null ? "" : why.why();
        assertTrue(told.contains("refused with"), told.length() + " chars");
        assertFalse(told.contains(LinkCookiesTest.IG_SECRET), "the notice never says a value");
        assertFalse(printed.toString(java.nio.charset.StandardCharsets.UTF_8).contains(LinkCookiesTest.IG_SECRET), "nor the log");
        noTempLeft();
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // the fake tool is a shell script, the pipe a FIFO
    void aStoppedRunLeavesNoSessionFile() throws Exception {
        Path started = app.unichat.Fifos.at(dir.resolve("started"));
        Tools tools = keepingTheJar("echo go > \"" + started + "\"\nexec sleep 60\n");
        var saving = new java.util.concurrent.CompletableFuture<Boolean>();
        Thread t = Thread.ofPlatform().start(() -> {
            try {
                LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, tools,
                        withSessions(LinkCookiesTest::bothSignedIn));
                saving.complete(false);
            } catch (InterruptedException stopped) {
                saving.complete(true);
            } catch (IOException | RuntimeException e) {
                saving.completeExceptionally(e);
            }
        });
        assertEquals("go", Files.readString(started).trim(), "yt-dlp is running with the session");
        t.interrupt();
        assertTrue(saving.get(), "stopped");
        noTempLeft();
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aCookiesFileInDownloadsWinsOverTheSession() throws Exception {
        LinkCookies.Sources from = withSessions(LinkCookiesTest::bothSignedIn);
        Files.writeString(from.downloads().resolve("instagram.com_cookies.txt"),
                "# Netscape HTTP Cookie File\n.instagram.com\tTRUE\t/\tTRUE\t0\tsessionid\tmine\n");
        assertNull(LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, keepingTheJar(SAVES), from));
        String jar = Files.readString(dir.resolve("Ana/.jar"));
        assertTrue(jar.contains("\tsessionid\tmine"));
        assertFalse(jar.contains(LinkCookiesTest.IG_SECRET));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aLookAlikeHostOrNoSessionGetsNoCookiesAtAll() throws Exception {
        for (String url : List.of("https://evil-instagram.com/p/DWFGzEJjko4/", "https://instagram.com.evil/p/DWFGzEJjko4/")) {
            assertNull(LinkSaver.save(url, dir.resolve("Ana"), "abc", p -> { }, keepingTheJar(SAVES), withSessions(LinkCookiesTest::bothSignedIn)), url);
            assertFalse(Files.exists(dir.resolve("Ana/.jar")), url);
        }
        assertNull(LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, keepingTheJar(SAVES), downloadsOnly()));
        assertFalse(Files.exists(dir.resolve("Ana/.jar")), "no session: as before, no cookies");
        noTempLeft();
    }
}
