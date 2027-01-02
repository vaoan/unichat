package app.unichat.autosave;

import app.unichat.support.I18n;
import instatray.core.Fetch;
import instatray.core.Site;
import instatray.core.Tools;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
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
        return fakeYtDlp("touch .ran", "say TITLE Un video", "say PROG 512 1024 2048 3", FakeYtDlp.SAVES);
    }

    /** A yt-dlp that runs {@code steps} ({@link FakeYtDlpMain}'s), with {@code $FAKE_OUT} the chat's folder. */
    private Tools fakeYtDlp(String... steps) throws IOException {
        return FakeYtDlp.running(dir, Files.createDirectories(dir.resolve("Ana")), steps);
    }

    @Test
    void aLinkIsSavedInTheChatsFolderWithTheMessagesIdAndSaysHowFarItGot() throws Exception {
        List<Double> progress = new ArrayList<>();
        Failure failed = LinkSaver.save("https://www.youtube.com/watch?v=dQw4w9WgXcQ", dir.resolve("Ana"), "abc", progress::add,
                fakeYtDlp(), downloadsOnly());
        assertNull(failed, "saved");
        assertTrue(Files.exists(dir.resolve("Ana/clip [abc].mp4")));
        assertEquals(List.of(0.5), progress, "the engine's progress, as Unichat shows it");
    }

    @Test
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
        assertEquals(I18n.t("autosave.error.noSpace"), LinkSaver.reason(Fetch.DISK_FULL), "as a file that finds no room");
        assertEquals(I18n.t("autosave.link.jsSolver"), LinkSaver.reason(Fetch.JS_SOLVER));
        assertEquals(I18n.t("autosave.link.missingTool", "gallery-dl"), LinkSaver.reason("gallery-dl" + Fetch.NOT_INSTALLED));
        assertEquals("Unsupported URL: https://x.org", LinkSaver.reason("Unsupported URL: https://x.org"), "a tool's own words as they are");
    }

    /**
     * yt-dlp finds deno (YouTube's challenges) only on the PATH it is given, and a Mac app opened from Finder has the
     * system's own: the deno found goes on it, after the engine's.
     */
    @Test
    void denoWhereverItIsGoesOnTheToolsPath() {
        Path ytDlp = dir.resolve("bin/yt-dlp");
        Path deno = dir.resolve("deno-home/bin/deno");
        String path = LinkSaver.tools(ytDlp, null, null, deno).environment().get("PATH");
        String engines = LinkSaver.tools(ytDlp, null, null, null).environment().get("PATH");
        assertEquals(engines + java.io.File.pathSeparator + deno.getParent(), path);
        assertEquals(ytDlp.toString(), LinkSaver.tools(ytDlp, null, null, deno).ytDlp());
        assertEquals("1", LinkSaver.tools(ytDlp, null, null, deno).environment().get("PYTHONUTF8"), "the engine's own kept");
    }

    /** The engine's texts that aren't a reason a run failed: what it prints or asks a tool for, and a run stopped. */
    private static final java.util.Set<String> NOT_REASONS = java.util.Set.of("GALLERY_DL_FILENAME", "GALLERY_DL_FILTER",
            "TITLE_PREFIX", "PUBLISHED_PREFIX", "AUTHOR_PREFIX", "AUTHOR_FIELDS", "FOUND_PREFIX", "CANCELLED");

    /** A reason a newer engine adds reaches the person in their words too, never in the engine's English. */
    @Test
    void everyReasonTheEngineGivesIsInThePersonsWords() throws IllegalAccessException {
        List<String> left = new ArrayList<>();
        for (java.lang.reflect.Field f : Fetch.class.getFields()) {
            if (f.getType() != String.class || !java.lang.reflect.Modifier.isStatic(f.getModifiers()) || NOT_REASONS.contains(f.getName())) continue;
            String engine = (String) f.get(null);
            if (engine.equals(LinkSaver.reason(engine))) left.add(f.getName());
        }
        assertEquals(List.of(), left, "each a key in LinkSaver.REASONS, or in NOT_REASONS when it isn't a reason");
    }

    /**
     * The engine calls a full disk (or one a failed run left under 512 MB free) for good; here it's as a file with no
     * room: tried again at the chat's next change, and exploring the past stops (PastExplorer reads that text).
     */
    @Test
    void aFullDiskIsTriedAgainOnceThereIsRoom() {
        Failure f = LinkSaver.failure(new Fetch.Result(Fetch.Outcome.FAILED_PERMANENT, Fetch.DISK_FULL, List.of(), null));
        assertFalse(f.permanent(), "room may be made before the chat's next change");
        assertEquals(I18n.t("autosave.error.noSpace"), f.why());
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
    void aPostOfPhotosOnlyIsntTriedAgain() throws Exception {
        Tools tools = fakeYtDlp("say [download] Downloading item 1 of 2", "say ERROR: [Instagram] DWE5R9ljl9R: No video formats found!",
                "say [download] Downloading item 2 of 2", "say ERROR: [Instagram] DWE5R9lDrj5: No video formats found!",
                "say [download] Finished downloading playlist: Post by superherodex", "exit 1");
        Failure why = LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, tools, downloadsOnly());
        assertEquals(Failure.forGood(I18n.t("autosave.link.noVideo")), why);
    }
    /** Cookies only from a Downloads of the test's own, no session, temp files in the test's folder. */
    private LinkCookies.Sources downloadsOnly() throws IOException {
        return withSessions(b -> java.util.Optional.empty());
    }

    private LinkCookies.Sources withSessions(java.util.function.Function<String, java.util.Optional<Map<String, String>>> sessions) throws IOException {
        return FakeYtDlp.sources(dir, sessions);
    }

    /** What yt-dlp is handed with {@code --cookies}, copied to {@code .jar} in the chat's folder; then {@code rest}. */
    private Tools keepingTheJar(String... rest) throws IOException {
        List<String> steps = new ArrayList<>(List.of(FakeYtDlp.KEEPS_THE_JAR));
        steps.addAll(List.of(rest));
        return fakeYtDlp(steps.toArray(String[]::new));
    }

    private static final String SAVES = FakeYtDlp.SAVES;

    private void noTempLeft() throws IOException {
        try (var left = Files.list(dir.resolve("tmp"))) {
            assertEquals(List.of(), left.toList(), "the session's file is gone");
        }
    }

    @Test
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
    void aFacebookReelIsSavedWithFacebooksSessionOnly() throws Exception {
        Failure why = LinkSaver.save("https://www.facebook.com/reel/123456789", dir.resolve("Ana"), "abc", p -> { },
                keepingTheJar(SAVES), withSessions(LinkCookiesTest::bothSignedIn));
        assertNull(why);
        String jar = Files.readString(dir.resolve("Ana/.jar"));
        assertTrue(jar.contains("\txs\t" + LinkCookiesTest.FB_SECRET));
        assertFalse(jar.contains(LinkCookiesTest.IG_SECRET));
        noTempLeft();
    }

    /**
     * The jar a failure below says back expires from the fake's fixed time, not the clock's: what the tests are told
     * never changes with the second they ran at (the clock's seconds held a "404" now and then, once read as a link gone).
     */
    @Test
    void theJarASaidFailureHoldsExpiresFromTheFakesTime() throws Exception {
        Failure why = LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { },
                keepingTheJar(SAVES), withSessions(LinkCookiesTest::bothSignedIn));
        assertNull(why);
        String jar = Files.readString(dir.resolve("Ana/.jar"));
        assertTrue(jar.contains("\t" + FakeYtDlp.NOW.plus(LinkCookies.KEPT).getEpochSecond() + "\t"), "expiring from the fake's time");
    }

    /**
     * A failure worth retrying stays one when what the tool printed holds "404" or "not found" elsewhere than in its
     * error's own status: a clip's title, its folder, the jar it says back (expiring at 1830168404). InstaTray's engine
     * read any "404" as a link gone (before core-1.0.10), and such a link was never tried again.
     */
    @Test
    void aFailureWhoseTitleFolderOrJarHolds404IsTriedAgain() throws Exception {
        Tools tools = keepingTheJar("say TITLE \"Error 404 meme\\nERROR: [Instagram] DWFGzEJjko4: HTTP Error 404: Not Found\"",
                "say [info] DWFGzEJjko4: Error 404 meme, not found", "say [download] Destination: 404 Not Found/clip.mp4",
                "say ERROR: [Instagram] DWFGzEJjko4: Unable to download webpage: timed out, with {jar}", "exit 1");
        Failure why = LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, tools,
                FakeYtDlp.sources(dir, LinkCookiesTest::bothSignedIn, Instant.ofEpochSecond(1_830_168_404L).minus(LinkCookies.KEPT)));
        assertTrue(Files.readString(dir.resolve("Ana/.jar")).contains("\t1830168404\t"), "the jar said back holds a 404");
        String told = why == null ? "" : why.why().replace(LinkCookiesTest.IG_SECRET, "<the secret>");
        assertTrue(why != null && !why.permanent(), () -> "tried again, told: " + told);
        assertTrue(saysOrFindsNoRoom(told, "timed out"), () -> "the tool's own words: " + told);
    }

    /**
     * What a fake run that fails told: the tool's {@code words}, or no room when the folder it saves into has under 512 MB free
     * (the engine reads any failure then as a full disk).
     */
    private static boolean saysOrFindsNoRoom(String told, String words) {
        return told.contains(words) || told.equals(I18n.t("autosave.error.noSpace"));
    }

    @Test
    void aFailedRunLeavesNoSessionFileAndNeverTellsItsValues() throws Exception {
        Tools tools = keepingTheJar("warn WARNING: {jar}", "say ERROR: [Instagram] DWFGzEJjko4: refused with {jar}", "exit 1");
        java.io.PrintStream err = System.err; // NOPMD: CloseResource, the JVM's own, put back after
        java.io.PrintStream out = System.out; // NOPMD: CloseResource, the JVM's own, put back after
        java.io.ByteArrayOutputStream printed = new java.io.ByteArrayOutputStream();
        @Nullable Failure why;
        try (java.io.PrintStream both = new java.io.PrintStream(printed, true, StandardCharsets.UTF_8)) {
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
        assertTrue(saysOrFindsNoRoom(told, "refused with"), () -> "told: " + told.replace(LinkCookiesTest.IG_SECRET, "<the secret>"));
        assertFalse(told.contains(LinkCookiesTest.IG_SECRET), "the notice never says a value");
        assertFalse(printed.toString(StandardCharsets.UTF_8).contains(LinkCookiesTest.IG_SECRET), "nor the log");
        noTempLeft();
    }

    /**
     * Stopped while yt-dlp runs with the session, its file is gone all the same. The fake says it's running over the
     * loopback (a pipe on every system), and a save that ends before it says so closes the wait with what it ended with.
     */
    @Test
    void aStoppedRunLeavesNoSessionFile() throws Exception {
        try (ServerSocketChannel listening = ServerSocketChannel.open().bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))) {
            Tools tools = keepingTheJar("started " + ((InetSocketAddress) listening.getLocalAddress()).getPort());
            var saving = new CompletableFuture<Boolean>();
            Thread t = Thread.ofPlatform().start(() -> {
                try (listening) { // a wait for the fake's call ends with the save
                    LinkSaver.save("https://www.instagram.com/p/DWFGzEJjko4/", dir.resolve("Ana"), "abc", p -> { }, tools,
                            withSessions(LinkCookiesTest::bothSignedIn));
                    saving.complete(false);
                } catch (InterruptedException stopped) {
                    saving.complete(true);
                } catch (IOException | RuntimeException e) {
                    saving.completeExceptionally(e);
                }
            });
            try (SocketChannel ytDlp = accepted(listening, saving);
                 BufferedReader said = new BufferedReader(Channels.newReader(ytDlp, StandardCharsets.UTF_8))) {
                assertEquals("go", said.readLine(), "yt-dlp is running");
                assertTrue(Files.readString(dir.resolve("Ana/.jar")).contains(LinkCookiesTest.IG_SECRET), "with the session");
                t.interrupt();
                assertTrue(saving.get(), "stopped");
            }
        }
        noTempLeft();
    }

    /** The fake yt-dlp's call, or the save's end when it came first. */
    private static SocketChannel accepted(ServerSocketChannel listening, CompletableFuture<Boolean> saving)
            throws IOException, InterruptedException, ExecutionException {
        try {
            return listening.accept();
        } catch (ClosedChannelException ended) { // closed by the save's end, before or while it waited
            throw new AssertionError("the save ended before yt-dlp said it was running: "
                    + saving.handle((stopped, failed) -> failed == null ? "stopped=" + stopped : failed.toString()).get(), ended);
        }
    }

    @Test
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
