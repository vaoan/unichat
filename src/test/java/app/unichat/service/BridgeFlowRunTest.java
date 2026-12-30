package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static app.unichat.service.ScriptedBridgeSignIn.complete;
import static app.unichat.service.ScriptedBridgeSignIn.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bridge's own sign-in, run by the core step by step; the window only draws each screen and says what was done. */
class BridgeFlowRunTest {
    static final BridgeSignIn.Flow QR = new BridgeSignIn.Flow("qr", "QR", "Scan a QR");
    static final BridgeSignIn.Flow PHONE = new BridgeSignIn.Flow("phone", "Phone", "Pair with a code");
    static final BridgeSignIn.Field PHONE_FIELD = new BridgeSignIn.Field("phone_number", "phone_number", "Phone", "", null, false, null, List.of());

    private final BridgeDemo svc = new BridgeDemo();
    private final ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
    private final List<SignIns.View> shown = new CopyOnWriteArrayList<>();
    private final AtomicInteger done = new AtomicInteger();
    private final AtomicInteger botChat = new AtomicInteger();

    BridgeFlowRunTest() {
        svc.signIn = bridge;
    }

    private BridgeFlowRun run(Network n, Executor work) {
        return new BridgeFlowRun(n, svc, work, shown::add, done::incrementAndGet, botChat::incrementAndGet,
                new CookieSources(n, BrowserSignIn.NONE, false, work));
    }

    private SignIns.View last() { return shown.getLast(); }

    private static BridgeSignIn.Step qrStep(String data) {
        return step("display_and_wait", "fi.mau.qr", List.of(), new BridgeSignIn.Display("qr", data, null, true), null);
    }

    @Test
    void twoFlowsAreOfferedAndOneGoesStraightIn() {
        bridge.flows = List.of(PHONE, QR);
        run(Network.WHATSAPP, Runnable::run).begin();
        assertEquals(SignIns.Screen.WORKING, shown.getFirst().screen(), "first it gets the bridge ready");
        assertEquals(SignIns.Screen.FLOWS, last().screen());
        assertEquals(I18n.t("login.pane.howToConnect", "WhatsApp"), last().heading());
        assertEquals(List.of("flow:qr", "flow:phone"), last().choices().stream().map(SignIns.Choice::id).toList());
        assertEquals(SignIns.Look.CARD, last().choices().getFirst().look());

        shown.clear();
        bridge.flows = List.of(new BridgeSignIn.Flow("bot", "Bot", "a bot"), QR);
        bridge.starts.put("qr", qrStep("2@abc"));
        ManualWork work = new ManualWork();
        run(Network.TELEGRAM, work).begin();
        work.runNext(); // ready
        work.runNext(); // the flows: one left once the hidden one goes, so straight in
        work.runNext(); // started
        assertEquals(List.of("qr"), bridge.started());
        assertEquals(SignIns.Screen.STEP, last().screen());
    }

    /** A sign-in opened to show its code (a phone-link notice's fix) starts the QR flow at once; one not offered, the choice. */
    @Test
    void aFlowAskedFirstGoesStraightInAndOneNotOfferedLeavesTheChoice() {
        bridge.flows = List.of(PHONE, QR);
        bridge.starts.put("qr", qrStep("2@abc"));
        ManualWork work = new ManualWork();
        run(Network.WHATSAPP, work).first("qr").begin();
        work.runNext(); // ready
        work.runNext(); // the flows
        work.runNext(); // started
        assertEquals(List.of("qr"), bridge.started(), "the QR, not the choice");
        assertEquals(SignIns.Screen.STEP, last().screen());

        bridge.flows = List.of(PHONE, new BridgeSignIn.Flow("other", "Other", "another way"));
        shown.clear();
        run(Network.WHATSAPP, Runnable::run).first("qr").begin();
        assertEquals(SignIns.Screen.FLOWS, last().screen(), "no QR offered: the ways there are");
    }

    @Test
    void aQrWaitsThenTheLoginEnds() {
        bridge.flows = List.of(QR);
        bridge.starts.put("qr", qrStep("2@abc"));
        ManualWork work = new ManualWork();
        BridgeFlowRun run = run(Network.WHATSAPP, work);
        run.begin();
        work.runNext();
        work.runNext();
        work.runNext();
        SignIns.View qr = last();
        assertEquals(SignIns.Screen.STEP, qr.screen());
        assertEquals(I18n.t("login.pane.step", 1), qr.step());
        SignIns.Shown s = qr.shown();
        assertNotNull(s);
        assertEquals(SignIns.Shown.Kind.QR, s.kind());
        assertEquals(QrCodes.modules("2@abc"), s.qr());
        assertEquals(I18n.t("login.wizard.qrA11y", "WhatsApp"), s.a11y());
        assertEquals(I18n.t("login.pane.waitingPhone"), qr.status());
        assertTrue(qr.busy());
        bridge.release(complete());
        work.runAll();
        assertEquals(SignIns.Screen.DONE, last().screen());
        assertEquals(List.of(Network.WHATSAPP), svc.finished(), "the logins are read again as it's done, Done pressed or not");
        assertEquals(List.of("done"), last().choices().stream().map(SignIns.Choice::id).toList());
        run.choose("done");
        assertEquals(List.of(Network.WHATSAPP), svc.finished(), "once");
        assertEquals(1, done.get());
    }

    /** Left as the phone signed in: the login the bridge made is read again all the same, shown nowhere. */
    @Test
    void aLoginCompletedAsThePersonLeftIsStillReadAgain() {
        bridge.flows = List.of(QR);
        bridge.starts.put("qr", qrStep("2@abc"));
        ManualWork work = new ManualWork();
        BridgeFlowRun run = run(Network.WHATSAPP, work);
        run.begin();
        work.runNext();
        work.runNext();
        work.runNext(); // the QR shown, its wait next on the work
        bridge.release(complete()); // the phone signs in…
        int[] screens = new int[1];
        bridge.onNextAwait(() -> { // …as the person leaves, the bridge's wait already asked
            run.cancel();
            screens[0] = shown.size();
        });
        work.runAll();
        assertEquals(List.of(Network.WHATSAPP), svc.finished(), "the logins are read again");
        assertEquals(screens[0], shown.size(), "and nothing is shown");
    }

    @Test
    void aRefreshedQrKeepsItsStepNumber() {
        bridge.flows = List.of(QR);
        bridge.starts.put("qr", qrStep("2@abc"));
        ManualWork work = new ManualWork();
        run(Network.WHATSAPP, work).begin();
        for (int i = 0; i < 3; i++) work.runNext();
        bridge.release(qrStep("2@def"));
        work.runNext();
        assertEquals(I18n.t("login.pane.step", 1), last().step());
        assertEquals(QrCodes.modules("2@def"), java.util.Objects.requireNonNull(last().shown()).qr());
        bridge.release(step("user_input", "fi.mau.password", List.of(PHONE_FIELD), null, null));
        work.runNext();
        assertEquals(I18n.t("login.pane.step", 2), last().step());
    }

    @Test
    void aPhoneIsCheckedThenSentCleaned() {
        bridge.flows = List.of(PHONE);
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(PHONE_FIELD), null, null));
        bridge.afterSubmit.add(step("display_and_wait", "fi.mau.code", List.of(), new BridgeSignIn.Display("code", "ABCD-1234", null, true), null));
        ManualWork work = new ManualWork();
        BridgeFlowRun run = run(Network.WHATSAPP, work);
        run.begin();
        work.runAll();
        SignIns.View form = last();
        assertEquals(List.of("phone_number"), form.fields().stream().map(SignIns.Field::id).toList());
        assertEquals(SignIns.Input.PHONE, form.fields().getFirst().input());
        assertEquals(I18n.t("common.continue"), form.submit());
        run.submit(Map.of("phone_number", "300"));
        assertEquals(I18n.t("login.pane.phoneFormat"), last().problem());
        assertEquals("phone_number", last().problemField());
        assertEquals(0, work.pending(), "nothing sent");
        run.submit(Map.of("phone_number", "+57 300 123-4567"));
        assertTrue(last().busy());
        work.runNext();
        assertEquals(List.of(Map.of("phone_number", "+573001234567")), bridge.submitted());
        SignIns.Shown code = java.util.Objects.requireNonNull(last().shown());
        assertEquals(SignIns.Shown.Kind.CODE, code.kind());
        assertEquals("ABCD-1234", code.text());
        assertEquals(I18n.t("common.copy"), code.copy());
        assertEquals(I18n.t("login.pane.codeA11y", "ABCD-1234"), code.a11y());
    }

    @Test
    void aSecondSubmitWhileTheFirstIsOnItsWayIsIgnored() {
        bridge.flows = List.of(PHONE);
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(PHONE_FIELD), null, null));
        bridge.afterSubmit.add(complete());
        ManualWork work = new ManualWork();
        BridgeFlowRun run = run(Network.WHATSAPP, work);
        run.begin();
        work.runAll();
        run.submit(Map.of("phone_number", "+573001234567"));
        run.submit(Map.of("phone_number", "+573001234567"));
        run.choose("flow:qr");
        work.runAll();
        assertEquals(1, bridge.submitted().size());
        assertEquals(SignIns.Screen.DONE, last().screen());
    }

    @Test
    void anUnknownStepOffersTheBotChat() {
        bridge.flows = List.of(QR);
        bridge.starts.put("qr", step("webauthn", "fi.mau.passkey", List.of(), null, null));
        BridgeFlowRun run = run(Network.WHATSAPP, Runnable::run);
        run.begin();
        assertEquals(I18n.t("login.pane.unsupported"), last().note());
        assertEquals(List.of("botChat"), last().choices().stream().map(SignIns.Choice::id).toList());
        assertEquals(I18n.t("login.pane.useBotChat"), last().choices().getFirst().title());
        run.choose("botChat");
        assertEquals(1, botChat.get());
    }

    @Test
    void flowsTheBridgeWontListSayWhyAndRetry() {
        bridge.flowsFail = new java.io.IOException("bridge down");
        BridgeFlowRun run = run(Network.WHATSAPP, Runnable::run);
        run.begin();
        assertEquals(SignIns.Screen.FAILED, last().screen());
        assertTrue(last().problem().contains("bridge down"), last().problem());
        bridge.flowsFail = null;
        bridge.flows = List.of(QR, PHONE);
        run.choose("retry");
        assertEquals(SignIns.Screen.FLOWS, last().screen());
    }

    @Test
    void aFailureSaysTheBridgesWordsAndRetries() {
        bridge.flows = List.of(QR);
        bridge.startFail = new BridgeSignIn.BridgeLoginException("M_FORBIDDEN", "nope");
        BridgeFlowRun run = run(Network.WHATSAPP, Runnable::run);
        run.begin();
        assertEquals(SignIns.Screen.FAILED, last().screen());
        assertEquals(I18n.t("login.pane.failed", "WhatsApp"), last().heading());
        assertTrue(last().problem().contains("nope"), last().problem());
        assertEquals(List.of("retry"), last().choices().stream().map(SignIns.Choice::id).toList());
        int asked = bridge.flowsAsked();
        bridge.startFail = null;
        bridge.starts.put("qr", step("user_input", "fi.mau.phone", List.of(PHONE_FIELD), null, null));
        run.choose("retry");
        assertEquals(asked + 1, bridge.flowsAsked());
        assertEquals(SignIns.Screen.STEP, last().screen());
    }

    @Test
    void aBridgeGoneOncePreparedOrNotPreparedSaysSo() {
        svc.signIn = null;
        BridgeFlowRun run = run(Network.WHATSAPP, Runnable::run);
        run.begin();
        assertEquals(SignIns.Screen.FAILED, last().screen());
        assertEquals(I18n.t("login.pane.failed", "WhatsApp"), last().heading());
        BridgeDemo failing = new BridgeDemo() {
            @Override public void prepareBridge(Network n) throws Exception { throw new java.io.IOException("no disk"); }
        };
        failing.signIn = bridge;
        new BridgeFlowRun(Network.WHATSAPP, failing, Runnable::run, shown::add, () -> { }, () -> { },
                new CookieSources(Network.WHATSAPP, BrowserSignIn.NONE, false, Runnable::run)).begin();
        assertEquals(I18n.t("accounts.prepareFailed", "WhatsApp", "no disk"), last().heading());
        svc.signIn = bridge;
        bridge.flows = List.of();
        run(Network.WHATSAPP, Runnable::run).begin();
        assertEquals(I18n.t("login.pane.noFlows"), last().heading());
    }

    @Test
    void leavingCancelsTheLoginAndALateAnswerChangesNothing() {
        bridge.flows = List.of(QR);
        bridge.starts.put("qr", qrStep("2@abc"));
        ManualWork work = new ManualWork();
        BridgeFlowRun run = run(Network.WHATSAPP, work);
        run.begin();
        for (int i = 0; i < 3; i++) work.runNext();
        int before = shown.size();
        run.cancel();
        bridge.release(complete());
        work.runAll();
        assertEquals(1, bridge.cancelled().size());
        assertEquals("fi.mau.qr", bridge.cancelled().getFirst().stepId());
        assertEquals(before, shown.size(), "nothing shown after leaving");
        run.choose("done");
        assertFalse(svc.finished().contains(Network.WHATSAPP));
    }

    private final app.unichat.login.FakeBrowserSignIn browser = new app.unichat.login.FakeBrowserSignIn();

    /** A run whose bridge asks for {@code params} first, with the fake's sessions; {@code embeds} as the window said. */
    private BridgeFlowRun cookieRun(Network n, BridgeSignIn.CookieParams params, boolean embeds, Executor work) {
        bridge.flows = List.of(new BridgeSignIn.Flow("cookies", "Cookies", ""));
        bridge.starts.put("cookies", step("cookies", "fi.mau.cookies", List.of(), null, params));
        browser.sessions = List.of(new app.unichat.api.BrowserSession("Firefox", "", CookieSourcesTest.COOKIES));
        return new BridgeFlowRun(n, svc, work, shown::add, done::incrementAndGet, botChat::incrementAndGet,
                new CookieSources(n, browser, embeds, work));
    }

    private static java.nio.file.Path uploaded() throws java.io.IOException {
        java.nio.file.Path folder = java.nio.file.Files.createDirectories(app.unichat.support.UploadFolder.path().resolve("t" + System.nanoTime()));
        return java.nio.file.Files.writeString(folder.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
    }

    /** A site signed in to inside the window gives its cookies by name: the bridge gets them by its own field ids. */
    @Test
    void aSiteSignedInInsideTheWindowGivesTheBridgeItsFields() {
        // The bridge's own names for them, unlike the cookies'.
        BridgeSignIn.CookieParams params = new BridgeSignIn.CookieParams("https://www.instagram.com/", null,
                List.of(CookieSourcesTest.cookie("session", "sessionid"), CookieSourcesTest.cookie("csrf", "csrftoken")), null, null);
        BridgeFlowRun run = cookieRun(Network.INSTAGRAM, params, true, Runnable::run);
        run.begin();
        run.choose("here");
        SignIns.Embed embed = last().embed();
        assertNotNull(embed);
        assertEquals(SignIns.Embed.Mode.COOKIES, embed.mode());
        run.captured(CookieSourcesTest.COOKIES.values());
        assertEquals(List.of(Map.of("session", CookieSourcesTest.SECRET, "csrf", "tok-9")), bridge.submitted());
    }

    /** What the window's site gave reaches the bridge only as the step's own fields, each in the shape the bridge asks. */
    @Test
    void aSiteGivesTheBridgeOnlyTheStepsFieldsInTheirShape() {
        BridgeSignIn.CookieParams params = new BridgeSignIn.CookieParams("https://www.linkedin.com/", null, List.of(
                new BridgeSignIn.CookieField("cookie", true, List.of(new BridgeSignIn.Source("cookie", "li_at", "linkedin.com")), "^li_at="),
                new BridgeSignIn.CookieField("x-li-track", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Track", null)), "^\\{")),
                null, null);
        BridgeFlowRun run = cookieRun(Network.LINKEDIN, params, true, Runnable::run);
        run.begin();
        run.choose("here");
        assertEquals(SignIns.Embed.Mode.CAPTURE, java.util.Objects.requireNonNull(last().embed()).mode());
        run.captured(Map.of("cookie", "li_at=abc", "x-li-track", "not json", "extra", "!command"));
        assertEquals(List.of(Map.of("cookie", "li_at=abc")), bridge.submitted(), "no field it didn't ask for, none out of shape");
    }

    /** A cookies.txt taken, then left before it was read, is deleted all the same: nobody reads it any more. */
    @Test
    void aCookieFileLeftBeforeItIsReadIsDeleted() throws java.io.IOException {
        ManualWork work = new ManualWork();
        BridgeFlowRun run = cookieRun(Network.INSTAGRAM, CookieSourcesTest.INSTAGRAM, false, work);
        run.begin();
        work.runAll();
        java.nio.file.Path file = uploaded();
        assertTrue(run.useCookieFile(file));
        run.cancel();
        work.runAll();
        assertFalse(java.nio.file.Files.exists(file), "the upload is gone");
        assertEquals(List.of(), browser.readFiles(), "and was never read");
    }

    @Test
    void onlyWhatWasOfferedIsTaken() throws java.io.IOException {
        BridgeFlowRun run = cookieRun(Network.INSTAGRAM, CookieSourcesTest.INSTAGRAM, false, Runnable::run);
        run.begin();
        assertEquals(List.of("session:0", "file"), last().choices().stream().map(SignIns.Choice::id).toList());
        run.choose("here");
        assertNull(last().embed(), "a window that can't embed was never offered one");
        run.captured(Map.of("sessionid", "made-up"));
        assertEquals(List.of(), bridge.submitted());

        BridgeFlowRun capture = cookieRun(Network.LINKEDIN, CookieSourcesTest.LINKEDIN, true, Runnable::run);
        capture.begin();
        assertEquals(List.of("here"), last().choices().stream().map(SignIns.Choice::id).toList());
        java.nio.file.Path file = uploaded();
        assertFalse(capture.useCookieFile(file), "no file was asked for");
        assertEquals(List.of(), browser.readFiles());
    }

    @Test
    void oneAnswerPerStepAndNoneAfterLeaving() {
        ManualWork work = new ManualWork();
        BridgeFlowRun run = cookieRun(Network.INSTAGRAM, CookieSourcesTest.INSTAGRAM, false, work);
        run.begin();
        work.runAll();
        assertEquals(SignIns.Screen.COOKIES, last().screen());
        run.choose("session:0");
        run.choose("session:0");
        run.submit(Map.of());
        work.runAll();
        assertEquals(1, bridge.submitted().size(), "one answer for the step");

        BridgeFlowRun left = cookieRun(Network.INSTAGRAM, CookieSourcesTest.INSTAGRAM, false, work);
        int before = bridge.submitted().size();
        left.begin();
        work.runAll();
        left.choose("session:0");
        left.cancel();
        work.runAll();
        assertEquals(before, bridge.submitted().size(), "nothing sent once the person left");
    }
}
