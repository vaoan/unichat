package app.unichat.service;

import app.unichat.api.CookieSpec;
import app.unichat.api.CookieTxtResult;
import app.unichat.api.SessionCookies;
import app.unichat.api.SignIns;
import app.unichat.login.FakeBrowserSignIn;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.UploadFolder;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

import static app.unichat.service.CookieSourcesTest.COOKIES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A cookie network signed in through its bot: the session comes from the person's browsers, a file, Chrome or a site. */
class CookieBotRunTest {
    private static final Instant START = Instant.parse("2026-12-23T10:00:00Z");
    private final BotPlayer svc = new BotPlayer(Network.INSTAGRAM);
    private final FakeBrowserSignIn browser = new FakeBrowserSignIn();
    private final List<SignIns.View> shown = new CopyOnWriteArrayList<>();
    private final List<String> moves = new CopyOnWriteArrayList<>();

    private BotWaysRun run(boolean embeds, Executor work) {
        return run(embeds, work, shown::add);
    }

    private BotWaysRun run(boolean embeds, Executor work, java.util.function.Consumer<SignIns.View> show) {
        return new BotWaysRun(svc, Network.INSTAGRAM, () -> START, show, new BotChatRun.Moves() {
            @Override public void picker() { moves.add("picker"); }
            @Override public void accounts() { moves.add("accounts"); }
            @Override public void openChat(String chatId) { moves.add("chat:" + chatId); }
            @Override public void toast(String text) { moves.add("toast:" + text); }
        }, new CookieWays(new CookieSources(Network.INSTAGRAM, browser, embeds, work)), work, new LeftSignIns(new app.unichat.support.ManualLater()));
    }

    private SignIns.View last() { return shown.getLast(); }

    private List<String> ids() { return last().choices().stream().map(SignIns.Choice::id).toList(); }

    @Test
    void aSessionFoundGoesToTheBotAsTheCookiesJson() {
        browser.sessions = List.of(new app.unichat.api.BrowserSession("Firefox", "default", COOKIES));
        ManualWork work = new ManualWork();
        BotWaysRun run = run(false, work);
        run.begin();
        assertEquals(SignIns.Screen.COOKIES, last().screen());
        assertEquals(I18n.t("login.cookies.choose", "Instagram"), last().heading());
        assertEquals(I18n.t("login.cookies.searching", "Instagram"), last().status());
        work.runAll();
        assertEquals("", last().status());
        assertEquals(List.of("session:0", "file", "paste"), ids());
        svc.botSays(START.plusSeconds(1), "Please send your cookies");
        assertEquals(SignIns.Screen.COOKIES, last().screen(), "what the bot says waits behind the choices");
        run.choose("session:0");
        assertEquals(List.of(BotCommands.cookies(COOKIES)), svc.sent());
        assertEquals(SignIns.Screen.BOT_CHAT, last().screen());
        assertEquals(I18n.t("login.wizard.sessionSent"), last().heading());
        assertFalse(shown.toString().contains(CookieSourcesTest.SECRET), "no value in any screen");
        assertEquals(List.of(), moves, "nothing opened nor toasted: the bot chat goes on in the same screen");
    }

    @Test
    void chromesValuesGoToTheBotAsTheCookiesJson() {
        browser.installed = Path.of("chrome");
        Map<String, String> values = Map.of("sessionid", "from-chrome", "csrftoken", "c");
        browser.chromeAnswer = values;
        ManualWork work = new ManualWork();
        BotWaysRun run = run(false, work);
        run.begin();
        work.runAll();
        run.choose("chrome");
        assertEquals(I18n.t("login.pane.chromeWait"), last().status());
        assertEquals(List.of("cancel"), ids());
        browser.letChromeAnswer();
        work.runAll();
        assertEquals(List.of(BotCommands.cookies(new SessionCookies(Network.INSTAGRAM, values))), svc.sent());
    }

    @Test
    void aSendThatFailsComesBackToTheChoices() {
        browser.sessions = List.of(new app.unichat.api.BrowserSession("Firefox", "", COOKIES));
        svc.sendFails = true;
        BotWaysRun run = run(false, Runnable::run);
        run.begin();
        run.choose("session:0");
        assertEquals(SignIns.Screen.COOKIES, last().screen());
        assertTrue(last().status().startsWith(I18n.t("login.sendFailed", "").strip()), last().status());
        svc.sendFails = false;
        run.choose("session:0");
        assertEquals(1, svc.sent().size(), "chosen again, it goes");
    }

    @Test
    void aCookieFileGoesTooAndIsGone() throws Exception {
        browser.cookieTxt = CookieTxtResult.ok(COOKIES);
        BotWaysRun run = run(false, Runnable::run);
        run.begin();
        Path folder = Files.createDirectories(UploadFolder.path().resolve("t" + System.nanoTime()));
        Path file = Files.writeString(folder.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
        assertTrue(run.useCookieFile(file));
        assertEquals(List.of(BotCommands.cookies(COOKIES)), svc.sent());
        assertFalse(Files.exists(file));
        browser.cookieTxt = CookieTxtResult.missing(List.of("sessionid"));
        BotWaysRun again = run(false, Runnable::run);
        again.begin();
        Path other = Files.writeString(Files.createDirectories(folder).resolve("c.txt"), "x");
        assertTrue(again.useCookieFile(other));
        assertEquals(SignInTexts.missingMessage(Network.INSTAGRAM, List.of("sessionid")), last().status());
        assertEquals(1, svc.sent().size());
    }

    @Test
    void aScreenMadeBeforeTheLastMoveNeverShowsAfterIt() throws Exception {
        // The search ends on the core's work while the person chooses to paste: its choices, made first, must not land last.
        java.util.concurrent.CountDownLatch made = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        Thread[] worker = new Thread[1];
        BotWaysRun[] run = new BotWaysRun[1];
        run[0] = run(false, r -> {
            worker[0] = new Thread(r, "work");
            worker[0].start();
        }, v -> {
            if (Thread.currentThread().getName().equals("work") && v.screen() == SignIns.Screen.COOKIES && v.status().isEmpty()) {
                made.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            shown.add(v);
        });
        run[0].begin();
        made.await();
        Thread person = new Thread(() -> run[0].choose("paste"), "person");
        person.start();
        // Either it chose already, or it waits for the screen on its way: never both at once.
        while (person.getState() != Thread.State.TERMINATED && person.getState() != Thread.State.BLOCKED) Thread.onSpinWait();
        go.countDown();
        person.join(); // lesson-ok: test-future-join (a Thread's join)
        worker[0].join(); // lesson-ok: test-future-join (a Thread's join)
        assertEquals(List.of(BotChatRun.ANSWER), last().fields().stream().map(SignIns.Field::id).toList(), "the answer field, shown last");
    }

    @Test
    void pastingShowsTheAnswerField() {
        BotWaysRun run = run(false, Runnable::run);
        run.begin();
        run.choose("paste");
        assertEquals(SignIns.Screen.BOT_CHAT, last().screen());
        assertEquals(List.of(BotChatRun.ANSWER), last().fields().stream().map(SignIns.Field::id).toList());
        run.submit(Map.of(BotChatRun.ANSWER, "{\"sessionid\":\"x\"}"));
        assertEquals(List.of("{\"sessionid\":\"x\"}"), svc.sent());
    }

    @Test
    void theWindowsOwnSiteGivesTheCookiesOnlyOnceOpened() {
        BotWaysRun run = run(true, Runnable::run);
        run.begin();
        assertEquals(List.of("here", "file", "paste"), ids());
        run.captured(Map.of("sessionid", "made-up"));
        assertEquals(List.of(), svc.sent(), "nothing was opened");
        run.choose("here");
        SignIns.Embed embed = last().embed();
        assertNotNull(embed);
        assertEquals(SignIns.Embed.Mode.COOKIES, embed.mode());
        assertNull(embed.params());
        run.captured(Map.of("sessionid", CookieSourcesTest.SECRET, "csrftoken", "tok-9", "other", "x"));
        assertEquals(List.of(BotCommands.cookies(CookieSpec.forNetwork(Network.INSTAGRAM).select(
                Map.of("sessionid", CookieSourcesTest.SECRET, "csrftoken", "tok-9")))), svc.sent());
    }

    @Test
    void leavingClosesChromeAndCancelsTheLogin() {
        browser.installed = Path.of("chrome");
        ManualWork work = new ManualWork();
        BotWaysRun run = run(false, work);
        run.begin();
        work.runAll();
        run.choose("chrome");
        run.cancel();
        assertEquals(1, browser.chromeCancelled());
        assertEquals(1, svc.cancels.get());
        work.runAll();
        assertEquals(List.of(), svc.sent());
    }

    @Test
    void aBotReplyRepeatingWhatWasSentNeverShowsIt() {
        browser.sessions = List.of(new app.unichat.api.BrowserSession("Firefox", "default", COOKIES));
        BotWaysRun run = run(false, Runnable::run);
        run.begin();
        run.choose("session:0");
        svc.botSays(START.plusSeconds(2), "Got " + CookieSourcesTest.SECRET + ", checking");
        assertFalse(last().status().contains(CookieSourcesTest.SECRET), last().status());
        svc.botSays(START.plusSeconds(3), "Invalid value for sessionid: `" + CookieSourcesTest.SECRET + "` doesn't match regex `x`");
        assertEquals(SignIns.Screen.FAILED, last().screen());
        assertFalse(shown.toString().contains(CookieSourcesTest.SECRET), "the bridge's words never carry a value sent");
    }

    @Test
    void leavingWhileAFileIsReadSendsNothing() throws Exception {
        browser.cookieTxt = CookieTxtResult.ok(COOKIES);
        ManualWork work = new ManualWork();
        BotWaysRun run = run(false, work);
        run.begin();
        work.runAll();
        assertTrue(run.useCookieFile(Files.createTempFile("cookies", ".txt")));
        run.cancel();
        work.runAll();
        assertEquals(List.of(), svc.sent(), "the session never lands in a bot chat nobody signs in with");
    }

    /** A file left before it's read is deleted, never read: the bridge's run does the same. */
    @Test
    void aCookieFileLeftBeforeItIsReadIsDeleted() throws Exception {
        browser.cookieTxt = CookieTxtResult.ok(COOKIES);
        ManualWork work = new ManualWork();
        BotWaysRun run = run(false, work);
        run.begin();
        work.runAll();
        Path folder = Files.createDirectories(UploadFolder.path().resolve("t" + System.nanoTime()));
        Path file = Files.writeString(folder.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
        assertTrue(run.useCookieFile(file));
        run.cancel();
        work.runAll();
        assertFalse(Files.exists(file), "the upload is gone");
        assertEquals(List.of(), browser.readFiles(), "and was never read");
    }

    @Test
    void retryIsTakenOnlyWhenOffered() {
        BotWaysRun run = run(false, Runnable::run);
        run.begin();
        run.choose("paste");
        run.choose("retry");
        assertEquals(1, svc.added.get(), "pasting offers no retry");
        svc.botSays(START.plusSeconds(2), "Login failed: invalid cookies");
        assertEquals(SignIns.Screen.FAILED, last().screen());
        run.choose("retry");
        assertEquals(2, svc.added.get());
    }

    @Test
    void theOpenSiteOrChromeStaysWhenTheSearchEnds() {
        ManualWork work = new ManualWork();
        BotWaysRun inWindow = run(true, work);
        inWindow.begin();
        inWindow.choose("here");
        work.runAll(); // the browsers' search ends now
        assertNotNull(last().embed(), "the site stays open");
        inWindow.captured(COOKIES.values());
        assertEquals(List.of(BotCommands.cookies(COOKIES)), svc.sent());

        browser.installed = Path.of("chrome");
        ManualWork later = new ManualWork();
        BotWaysRun withChrome = run(false, later);
        withChrome.begin();
        withChrome.choose("chrome");
        later.runNext(); // the search, before Chrome's own work
        assertEquals(List.of("cancel"), ids(), "Chrome can still be closed from the sheet");
        withChrome.cancel();
    }

    @Test
    void aReplyBeforeTheSendIsDoneHidesTheValueToo() {
        browser.sessions = List.of(new app.unichat.api.BrowserSession("Firefox", "default", COOKIES));
        svc.onSend = text -> svc.botSays(START.plusSeconds(2), "Invalid value for sessionid: `" + CookieSourcesTest.SECRET + "`");
        BotWaysRun run = run(false, Runnable::run);
        run.begin();
        run.choose("session:0");
        assertEquals(SignIns.Screen.FAILED, last().screen());
        assertFalse(shown.toString().contains(CookieSourcesTest.SECRET), "hidden from the moment it is sent");
    }

    @Test
    void chromeClosesWhenTheLoginEnds() {
        browser.installed = Path.of("chrome");
        ManualWork work = new ManualWork();
        BotWaysRun run = run(false, work);
        run.begin();
        work.runNext(); // the search
        run.choose("chrome"); // Chrome waits for the person, on the work queued
        svc.botSays(START.plusSeconds(2), "Login failed: timed out");
        assertEquals(1, browser.chromeCancelled(), "the login is over: its Chrome closes, never left open with its debugging port");
    }
}
