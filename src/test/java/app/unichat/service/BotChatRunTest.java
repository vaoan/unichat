package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A sign-in through the bridge's bot chat, run by the core: what the bot says becomes the screens, and answers go to it. */
class BotChatRunTest {
    private static final Instant START = Instant.parse("2026-12-23T10:00:00Z");
    private final BotPlayer svc = new BotPlayer(Network.SIGNAL);
    private final List<SignIns.View> shown = new CopyOnWriteArrayList<>();
    private final List<String> moves = new CopyOnWriteArrayList<>();
    private Clock clock = Clock.fixed(START, ZoneOffset.UTC);

    private BotChatRun run() {
        return new BotChatRun(svc, Network.SIGNAL, () -> clock.instant(), shown::add, new BotChatRun.Moves() { // NOPMD: LambdaCanBeMethodReference, the test moves the clock: read each time
            @Override public void picker() { moves.add("picker"); }
            @Override public void accounts() { moves.add("accounts"); }
            @Override public void openChat(String chatId) { moves.add("chat:" + chatId); }
            @Override public void toast(String text) { moves.add("toast:" + text); }
        }, new LeftSignIns(new ManualLater()));
    }

    private SignIns.View last() { return shown.getLast(); }

    /** An answer goes once: a second Enter while it's on its way sends nothing, and the field goes until the bot asks again. */
    @Test
    void anAnswerGoesOnceAndItsFieldGoesUntilTheBotAsksAgain() {
        BotChatRun run = run();
        run.begin();
        svc.botSays(START.plusSeconds(1), "Send the code");
        CompletableFuture<Void> held = new CompletableFuture<>();
        svc.sendHeld = held;
        clock = Clock.fixed(START.plusSeconds(2), ZoneOffset.UTC); // answered after the bot asked
        run.submit(java.util.Map.of("answer", "1234"));
        run.submit(java.util.Map.of("answer", "1234"));
        assertEquals(List.of("1234"), svc.sent(), "sent once");
        held.complete(null);
        svc.sendHeld = null;
        assertEquals(List.of(), last().fields(), "no field to send it again from");
        run.submit(java.util.Map.of("answer", "1234"));
        assertEquals(List.of("1234"), svc.sent(), "nothing taken with no field shown");
        clock = Clock.fixed(START.plusSeconds(5), ZoneOffset.UTC);
        svc.botSays(START.plusSeconds(5), "Send the code again");
        assertEquals(List.of("answer"), last().fields().stream().map(SignIns.Field::id).toList(), "asked again");
        run.submit(java.util.Map.of("answer", "5678"));
        assertEquals(List.of("1234", "5678"), svc.sent());
    }

    /** Left just as the bot's chat started, before its listener was added: nothing keeps listening. */
    @Test
    void leavingAsTheBotStartsLeavesNoListener() {
        BotChatRun run = run();
        svc.beforeNextListener = run::cancel;
        run.begin();
        assertEquals(java.util.Set.of(), svc.listening, "no listener left on a run that was left");
    }

    /** What the bot said, read before what it said next, never shows after it: the latest words stay. */
    @Test
    void anOlderReadNeverLandsAfterANewerOne() {
        BotChatRun run = run();
        run.begin();
        svc.afterNextRead = () -> svc.botSays(START.plusSeconds(3), "Send the code"); // read, then the bot speaks again
        svc.botSays(START.plusSeconds(2), "Scan the QR code");
        assertEquals(List.of("answer"), last().fields().stream().map(SignIns.Field::id).toList(), "the newer words ask");
    }

    /** An answer still on its way when the person starts again belongs to the old try: the new one asks as usual. */
    @Test
    void anAnswerOfAnEarlierTryDoesntSilenceTheNextOne() {
        BotChatRun run = run();
        run.begin();
        svc.botSays(START.plusSeconds(1), "Send the code");
        CompletableFuture<Void> held = new CompletableFuture<>();
        svc.sendHeld = held;
        clock = Clock.fixed(START.plusSeconds(2), ZoneOffset.UTC);
        run.submit(java.util.Map.of("answer", "1234"));
        svc.botSays(START.plusSeconds(3), "Login failed: timed out");
        assertEquals(SignIns.Screen.FAILED, last().screen());
        clock = Clock.fixed(START.plusSeconds(10), ZoneOffset.UTC);
        run.choose("retry");
        svc.botSays(START.plusSeconds(11), "Send the code");
        assertEquals(List.of("answer"), last().fields().stream().map(SignIns.Field::id).toList(), "the new try asks");
        clock = Clock.fixed(START.plusSeconds(20), ZoneOffset.UTC);
        held.complete(null); // the old answer's send ends now
        svc.botSays(START.plusSeconds(12), "Still waiting for the code");
        assertEquals(List.of("answer"), last().fields().stream().map(SignIns.Field::id).toList(), "and still does");
    }

    /** A screen made from what the bot said before it signed in never lands after the signed-in one. */
    @Test
    void aScreenMadeBeforeTheEndNeverLandsAfterIt() {
        BotChatRun run = run();
        run.begin();
        svc.afterNextRead = () -> svc.botSays(START.plusSeconds(3), "Successfully logged in as someone");
        svc.botSays(START.plusSeconds(2), "Send your password"); // read, then the bot signs in before it shows
        assertEquals(SignIns.Screen.DONE, last().screen(), shown.stream().map(SignIns.View::screen).toList().toString());
    }

    @Test
    void theBotsQrAndWordsShowAndAnAnswerGoes(@TempDir Path dir) throws Exception {
        BotChatRun run = run();
        run.begin();
        assertEquals(SignIns.Screen.WORKING, shown.getFirst().screen());
        assertEquals(I18n.t("accounts.preparingLogin", "Signal"), shown.getFirst().status());
        assertEquals(SignIns.Screen.BOT_CHAT, last().screen());
        assertEquals(SignInTexts.instructions(Network.SIGNAL), last().heading());
        Path qr = Files.write(dir.resolve("qr.png"), new byte[] {1});
        svc.botSends(START.plusSeconds(1), m -> {
            m.setType(MessageType.IMAGE);
            m.setMediaUrl(qr.toUri().toString());
        });
        SignIns.Shown picture = last().shown();
        assertNotNull(picture);
        assertEquals(qr, picture.picture());
        assertEquals(I18n.t("login.wizard.qrA11y", "Signal"), picture.a11y());
        svc.botSays(START.plusSeconds(2), "Send your password");
        assertEquals(I18n.t("login.wizard.bridgeSays", "Send your password"), last().status());
        assertEquals(List.of("answer"), last().fields().stream().map(SignIns.Field::id).toList());
        assertEquals(SignIns.Input.LONG_TEXT, last().fields().getFirst().input());
        assertEquals(SignInTexts.promptFor(Network.SIGNAL), last().fields().getFirst().placeholder());
        SignIns.Choice technical = last().choices().stream().filter(c -> c.id().equals("technicalChat")).findFirst().orElseThrow();
        assertEquals(svc.bot(), technical.chat());
        run.submit(java.util.Map.of("answer", " pw "));
        assertEquals(List.of("pw"), svc.sent());
        run.submit(java.util.Map.of("answer", "   "));
        assertEquals(List.of("pw"), svc.sent(), "a blank answer isn't sent");
    }

    @Test
    void onlyMessagesSinceTheStartCount() {
        svc.botSays(START.minusSeconds(10), "Successfully logged in as Old");
        run().begin();
        assertEquals(SignIns.Screen.BOT_CHAT, last().screen());
        svc.botSays(START.minusSeconds(1), "Scan the code");
        assertEquals(I18n.t("login.wizard.bridgeSays", "Scan the code"), last().status(), "within the two seconds before the start");
    }

    @Test
    void successRewritesTheBotsWords() {
        BotChatRun run = run();
        run.begin();
        svc.botSays(START.plusSeconds(1), "Successfully logged in as Ana");
        assertEquals(SignIns.Screen.DONE, last().screen());
        assertEquals(I18n.t("login.wizard.connected", "Signal"), last().heading());
        assertEquals(List.of(I18n.t("login.wizard.loggedInAs") + " Ana", I18n.t("login.wizard.chatsComing")), last().lines());
        assertEquals(List.of("another", "done"), last().choices().stream().map(SignIns.Choice::id).toList());
        run.choose("another");
        run.choose("done");
        assertEquals(List.of("picker", "accounts"), moves);
        int seen = shown.size();
        svc.botSays(START.plusSeconds(3), "Send your password");
        assertEquals(seen, shown.size(), "nothing the bot says after the end changes it");
    }

    @Test
    void failureOffersRetry() {
        BotChatRun run = run();
        run.begin();
        svc.botSays(START.plusSeconds(1), "Login failed: x");
        assertEquals(SignIns.Screen.FAILED, last().screen());
        assertEquals(I18n.t("login.wizard.failed", "Signal"), last().heading());
        assertEquals(I18n.t("login.wizard.bridgeAnswered", "Login failed: x"), last().problem());
        assertEquals(List.of("retry"), last().choices().stream().map(SignIns.Choice::id).toList());
        clock = Clock.fixed(START.plusSeconds(60), ZoneOffset.UTC);
        run.choose("retry");
        assertEquals(2, svc.added.get());
        assertEquals(SignIns.Screen.BOT_CHAT, last().screen(), "the old failure is before the new start");
    }

    @Test
    void afterASessionIsSentOnlyANewerPromptAsksAgain() {
        BotChatRun run = run();
        run.begin();
        svc.botSays(START.plusSeconds(1), "Send the code");
        assertEquals(1, last().fields().size());
        clock = Clock.fixed(START.plusSeconds(5), ZoneOffset.UTC);
        run.sent();
        assertEquals(I18n.t("login.wizard.sessionSent"), last().heading());
        assertEquals(List.of(), last().fields());
        svc.botSays(START.plusSeconds(4), "Send the code again");
        assertEquals(List.of(), last().fields(), "a prompt from before the send");
        svc.botSays(START.plusSeconds(6), "Send the code again");
        assertEquals(1, last().fields().size(), "a prompt after it");
        run.sendFailed("no network");
        assertEquals("no network", last().problem());
        assertEquals(SignInTexts.instructions(Network.SIGNAL), last().heading());
    }

    @Test
    void aPasteTooLongIsRefused() {
        BotChatRun run = run();
        run.begin();
        svc.botSays(START.plusSeconds(1), "Send the code");
        run.submit(java.util.Map.of("answer", "x".repeat(64 * 1024 + 1)));
        assertEquals(I18n.t("login.wizard.tooLong"), last().problem());
        assertEquals("answer", last().problemField());
        assertEquals(List.of(), svc.sent());
        run.submit(java.util.Map.of("answer", "é".repeat(32 * 1024 + 1)));
        assertEquals(List.of(), svc.sent(), "counted in bytes");
    }

    @Test
    void aFailedSendIsSaid() {
        BotChatRun run = run();
        run.begin();
        svc.botSays(START.plusSeconds(1), "Send the code");
        svc.sendFails = true;
        run.submit(java.util.Map.of("answer", "1234"));
        assertTrue(moves.stream().anyMatch(m -> m.startsWith("toast:") && m.contains("offline")), moves.toString());
    }

    @Test
    void aBotThatCannotStartSaysWhy() {
        svc.addFails = true;
        run().begin();
        assertEquals(SignIns.Screen.FAILED, last().screen());
        assertTrue(last().heading().startsWith(I18n.t("accounts.startFailed", "").strip()), last().heading());
    }

    @Test
    void leavingCancelsTheLoginOnce() {
        BotChatRun run = run();
        run.begin();
        run.cancel();
        run.cancel();
        assertEquals(1, svc.cancels.get());
        int seen = shown.size();
        svc.botSays(START.plusSeconds(1), "Send your password");
        assertEquals(seen, shown.size(), "nothing after leaving");

        BotChatRun ended = run();
        ended.begin();
        svc.botSays(START.plusSeconds(2), "Successfully logged in as Ana");
        ended.cancel();
        assertEquals(1, svc.cancels.get(), "a login that ended isn't cancelled");
    }

    @Test
    void leavingBeforeTheBotAnswersCancelsOnceItDoes() {
        svc.held = new CompletableFuture<>();
        BotChatRun run = run();
        run.begin();
        run.cancel();
        assertEquals(0, svc.cancels.get());
        svc.held.complete(svc.bot());
        assertEquals(1, svc.cancels.get());
    }

    @Test
    void theTechnicalChatOpensWithoutCancelling() {
        WindowStates states = WindowStates.inMemory();
        WindowViews views = WindowViews.start(svc, states, new ManualLater(), clock, Runnable::run);
        try {
            SignIns a = views.signIns("a");
            a.start(Network.SIGNAL);
            assertEquals(SignIns.Screen.BOT_CHAT, a.view().screen());
            a.choose("technicalChat");
            WindowState.Place place = states.of("a").place();
            assertEquals(svc.bot(), place.chatId());
            assertEquals(WindowState.Sheet.NONE, place.sheet());
            assertEquals(0, svc.cancels.get());
            assertEquals(SignIns.Screen.NONE, a.view().screen());
        } finally {
            WindowViews.forget(svc);
        }
    }

    @Test
    void leavingWhileASendIsOnItsWayCancelsAfterIt() {
        BotPlayer bot = new BotPlayer(Network.SIGNAL);
        CompletableFuture<Void> held = new CompletableFuture<>();
        bot.sendHeld = held;
        BotChatRun run = new BotChatRun(bot, Network.SIGNAL, () -> Instant.parse("2026-12-23T10:00:00Z"), v -> { }, new BotChatRun.Moves() {
            @Override public void picker() { /* not this test's */ }
            @Override public void accounts() { /* idem */ }
            @Override public void openChat(String chatId) { /* idem */ }
            @Override public void toast(String text) { /* idem */ }
        }, new LeftSignIns(new ManualLater()));
        run.begin();
        var _ = run.sendToBot("{\"sessionid\":\"abc\"}", List.of());
        run.cancel();
        assertEquals(List.of(), bot.reached, "the cancel waits for the send on its way");
        held.complete(null);
        assertEquals(List.of("send", "cancel"), bot.reached, "the bridge never gets a secret after its login was cancelled");
    }
}
