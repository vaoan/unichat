package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.login.FakeBrowserSignIn;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Discord signed in through its bot: the token comes from discord.com, in the window or in Chrome, and goes as a command. */
class DiscordSignInTest {
    private static final Instant START = Instant.parse("2026-12-23T10:00:00Z");
    static final String TOKEN = "MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB";
    private final BotPlayer svc = new BotPlayer(Network.DISCORD);
    private final FakeBrowserSignIn browser = new FakeBrowserSignIn();
    private final List<SignIns.View> shown = new CopyOnWriteArrayList<>();
    private final app.unichat.support.ManualLater later = new app.unichat.support.ManualLater();
    private final LeftSignIns lefts = new LeftSignIns(later);

    private BotWaysRun run(boolean embeds) {
        return new BotWaysRun(svc, Network.DISCORD, () -> START, shown::add, new BotChatRun.Moves() {
            @Override public void picker() { /* where the window goes isn't this test's */ }
            @Override public void accounts() { /* idem */ }
            @Override public void openChat(String chatId) { /* idem */ }
            @Override public void toast(String text) { /* idem */ }
        }, new DiscordWays(new CookieSources(Network.DISCORD, browser, embeds, Runnable::run)), Runnable::run, lefts);
    }

    private SignIns.View last() { return shown.getLast(); }

    private List<String> ids() { return last().choices().stream().map(SignIns.Choice::id).toList(); }

    @Test
    void theTokenGoesAsTheBotsCommandOnly() {
        browser.installed = Path.of("chrome");
        browser.chromeAnswer = Map.of("token", TOKEN);
        browser.letChromeAnswer();
        BotWaysRun run = run(false);
        run.begin();
        assertEquals(SignIns.Screen.DISCORD, last().screen());
        assertEquals(I18n.t("login.discord.connect"), last().heading());
        assertEquals(I18n.t("login.discord.help"), last().note());
        run.choose("chrome");
        assertEquals(List.of(BotCommands.discordToken(Network.DISCORD, TOKEN)), svc.sent());
        assertEquals(SignIns.Screen.BOT_CHAT, last().screen());
        assertFalse(shown.toString().contains(TOKEN), "the token is on no screen");
    }

    @Test
    void aCapturedValueThatIsntATokenIsRefused() {
        BotWaysRun run = run(true);
        run.begin();
        run.captured(Map.of("token", TOKEN));
        assertEquals(List.of(), svc.sent(), "nothing was opened to give it");
        run.choose("here");
        SignIns.Embed asked = java.util.Objects.requireNonNull(last().embed());
        assertEquals(new SignIns.Embed(SignIns.Embed.Mode.TOKEN, Network.DISCORD, null), asked.asked(0), "Discord's site");
        assertTrue(asked.asked() > 0, "as the person asked for it");
        run.captured(Map.of("token", TOKEN + "\n!discord logout"));
        assertEquals(List.of(), svc.sent(), "a second command never reaches the bot");
        assertEquals(I18n.t("login.discord.badToken"), last().status());
        assertFalse(shown.toString().contains("logout"), "what the page gave isn't repeated");
        run.choose("here");
        run.captured(Map.of("token", TOKEN));
        assertEquals(List.of(BotCommands.discordToken(Network.DISCORD, TOKEN)), svc.sent());
    }

    @Test
    void aSendThatFailsComesBackToDiscordsScreen() {
        svc.sendFails = true;
        BotWaysRun run = run(true);
        run.begin();
        run.choose("here");
        run.captured(Map.of("token", TOKEN));
        assertEquals(SignIns.Screen.DISCORD, last().screen());
        assertTrue(last().status().startsWith(I18n.t("login.sendFailed", "").strip()), last().status());
        assertEquals(List.of("here"), ids());
    }

    @Test
    void aWindowThatEmbedsGetsHereAndOneThatCantGetsChrome() {
        BotWaysRun inWindow = run(true);
        inWindow.begin();
        assertEquals(List.of("here"), ids());
        browser.installed = Path.of("chrome");
        BotWaysRun withChrome = run(false);
        withChrome.begin();
        assertEquals(List.of("chrome"), ids());
        browser.installed = null;
        BotWaysRun neither = run(false);
        neither.begin();
        assertEquals(SignIns.Screen.BOT_CHAT, last().screen(), "the bot's own way, as before");
    }

    @Test
    void aSignInThePersonLeftIsUndoneWhenTheBridgeConfirmsIt() {
        Account older = new Account("discord:1", Network.DISCORD, "an older login", AccountStatus.CONNECTED, null);
        svc.logins.add(older);
        java.util.concurrent.CompletableFuture<Void> held = new java.util.concurrent.CompletableFuture<>();
        svc.sendHeld = held;
        BotWaysRun run = run(true);
        run.begin();
        run.choose("here");
        run.captured(Map.of("token", TOKEN)); // on its way
        int screens = shown.size();
        run.cancel();
        held.complete(null);
        svc.botSays(START.plusSeconds(2), "Successfully logged in as someone");
        Account came = new Account("discord:2", Network.DISCORD, "someone", AccountStatus.CONNECTED, null);
        svc.signsIn(came);
        assertEquals(List.of(came), svc.disconnected, "the login the person left is undone, the older one kept");
        assertEquals(screens, shown.size(), "and no window is told");
    }

    @Test
    void aSignInThePersonLeftThatTheBridgeRefusedLeavesNothingToUndo() {
        java.util.concurrent.CompletableFuture<Void> held = new java.util.concurrent.CompletableFuture<>();
        svc.sendHeld = held;
        BotWaysRun run = run(true);
        run.begin();
        run.choose("here");
        run.captured(Map.of("token", TOKEN));
        run.cancel();
        held.complete(null);
        svc.botSays(START.plusSeconds(2), "Login failed: invalid token");
        svc.botSays(START.plusSeconds(3), "Successfully logged in as someone else"); // a later login of the person's own
        svc.signsIn(new Account("discord:3", Network.DISCORD, "someone else", AccountStatus.CONNECTED, null));
        assertEquals(List.of(), svc.disconnected, "the bridge's first answer said it: nothing came of it");
    }

    /** A token sent, then left: the run that left it watching, with its logins as they were. */
    private BotWaysRun leftWithItsTokenSent() {
        java.util.concurrent.CompletableFuture<Void> held = new java.util.concurrent.CompletableFuture<>();
        svc.sendHeld = held;
        BotWaysRun run = run(true);
        run.begin();
        run.choose("here");
        run.captured(Map.of("token", TOKEN));
        run.cancel();
        held.complete(null);
        svc.sendHeld = null;
        return run;
    }

    /** The person signs in again: the bot's "logged in" then is the new sign-in's, never undone as the one left. */
    @Test
    void aNewSignInEndsTheWatchOfTheOneLeft() {
        leftWithItsTokenSent();
        run(true).begin();
        svc.botSays(START.plusSeconds(2), "Successfully logged in as someone");
        svc.signsIn(new Account("discord:2", Network.DISCORD, "someone", AccountStatus.CONNECTED, null));
        assertEquals(List.of(), svc.disconnected, "the new sign-in stays");
    }

    /** A bridge that never answers ends the watch at its deadline: nothing keeps listening for the whole session. */
    @Test
    void theWatchEndsAtItsDeadline() {
        leftWithItsTokenSent();
        assertEquals(1, later.pending(), "the watch's deadline");
        later.runAll();
        svc.botSays(START.plusSeconds(2), "Successfully logged in as someone");
        svc.signsIn(new Account("discord:2", Network.DISCORD, "someone", AccountStatus.CONNECTED, null));
        assertEquals(List.of(), svc.disconnected, "the watch had ended");
    }

    /** A watch ended as it was being made (another window began Discord) leaves no listener behind. */
    @Test
    void aWatchEndedAsItStartsLeavesNoListener() {
        java.util.concurrent.CompletableFuture<Void> held = new java.util.concurrent.CompletableFuture<>();
        svc.sendHeld = held;
        BotWaysRun run = run(true);
        run.begin();
        run.choose("here");
        run.captured(Map.of("token", TOKEN));
        svc.beforeNextListener = () -> lefts.endFor(Network.DISCORD); // the watch's own listener, about to be added
        run.cancel();
        held.complete(null);
        assertEquals(java.util.Set.of(), svc.listening, "nothing listens for a watch that ended");
    }

    /** The session ending ends every watch with its deadline: nothing listens to a service gone, no timer waits. */
    @Test
    void stoppingEndsEveryWatchAndItsDeadline() {
        leftWithItsTokenSent();
        lefts.stop();
        assertEquals(0, later.pending(), "no deadline left waiting");
        assertEquals(java.util.Set.of(), svc.listening, "and no listener");
    }
}
