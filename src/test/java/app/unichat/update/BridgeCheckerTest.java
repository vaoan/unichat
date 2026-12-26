package app.unichat.update;

import app.unichat.api.BridgeReleases.Installed;
import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.settings.Settings;
import app.unichat.support.Seen;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bridges' daily look at their releases, with a fake clock, fake answers and fake installed bridges: no network. */
class BridgeCheckerTest {
    private static final long HOUR = Duration.ofHours(1).toMillis();
    private static final String WA_PAGE = "https://github.com/mautrix/whatsapp/releases/tag/v0.2701.0";

    private final AtomicLong clock = new AtomicLong(1_900_000_000_000L);
    private final List<String> asked = new CopyOnWriteArrayList<>();
    /** What GitHub answers for each repository: a body, or null for a failed call. */
    private final Map<String, String> answers = new ConcurrentHashMap<>();
    private final AtomicReference<List<Installed>> installed = new AtomicReference<>(List.of(
            new Installed("whatsapp", "mautrix/whatsapp", "v0.2612.0+natives-7"),
            new Installed("signal", "mautrix/signal", "v0.2612.0"),
            new Installed("instagram", "mautrix/meta", "v0.2612.0"),
            new Installed("facebook", "mautrix/meta", "v0.2612.0+natives-7")));
    /** Every repository a bridge can come from, as versions.env would give them: the same list for everyone. */
    private static final List<String> REPOS = List.of("mautrix/whatsapp", "mautrix/signal", "mautrix/meta", "mautrix/meta",
            "mautrix/telegram");
    private @Nullable Consumer<Boolean> seen;

    private static String release(String repo, String tag) {
        return "{\"tag_name\":\"" + tag + "\",\"html_url\":\"https://github.com/" + repo + "/releases/tag/" + tag + "\"}";
    }

    private BridgeChecker checker() {
        BridgeChecker c = new BridgeChecker(clock::get, repo -> {
            asked.add(repo);
            String body = answers.get(repo);
            if (body == null) throw new IOException("HTTP 403");
            return body;
        }, installed::get, REPOS);
        return c;
    }

    /** Every release heard and when, forgotten: each test starts afresh. */
    private static void forget() {
        Settings s = Settings.get();
        s.set(BridgeChecker.LAST_CHECK, null);
        for (String repo : List.of("mautrix/whatsapp", "mautrix/signal", "mautrix/meta", "mautrix/telegram", "../../x")) {
            s.set(BridgeChecker.KNOWN + repo, null);
        }
    }

    @BeforeEach
    void upToDate() {
        Settings.get().setCheckUpdates(true);
        answers.put("mautrix/whatsapp", release("mautrix/whatsapp", "v0.2612.0"));
        answers.put("mautrix/signal", release("mautrix/signal", "v0.2612.0"));
        answers.put("mautrix/meta", release("mautrix/meta", "v0.2612.0"));
        answers.put("mautrix/telegram", release("mautrix/telegram", "v0.2612.0"));
        forget();
    }

    @AfterEach
    void cleanUp() {
        if (seen != null) Seen.get().removeListener(seen);
        Seen.reset(true);
        forget();
        Settings.get().setCheckUpdates(true);
    }

    @Test
    void upToDateIsNoBadgeAndEveryRepositoryIsAskedOnce() throws Exception {
        BridgeChecker c = checker();
        c.tick().get();
        assertEquals(List.of(), c.outdated());
        assertEquals(List.of("mautrix/whatsapp", "mautrix/signal", "mautrix/meta", "mautrix/telegram"), asked,
                "every repository, Telegram's too though it isn't installed: GitHub never learns which networks are used here;"
                        + " mautrix/meta once for Instagram and Messenger");
    }

    @Test
    void aNewerReleaseIsOutdatedAndTold() throws Exception {
        answers.put("mautrix/whatsapp", release("mautrix/whatsapp", "v0.2701.0"));
        BridgeChecker c = checker();
        AtomicInteger told = new AtomicInteger();
        c.addListener(told::incrementAndGet);
        c.tick().get();
        assertEquals(List.of(new Outdated("whatsapp", "v0.2612.0", "v0.2701.0", WA_PAGE)), c.outdated());
        assertEquals(1, told.get());
        c.tick().get();
        assertEquals(1, told.get(), "nothing changed: nothing told");
    }

    @Test
    void itAsksAtMostOnceADay() throws Exception {
        BridgeChecker c = checker();
        c.tick().get();
        int once = asked.size();
        clock.addAndGet(23 * HOUR);
        c.tick().get();
        assertEquals(once, asked.size(), "23 hours later: not yet");
        clock.addAndGet(HOUR);
        c.tick().get();
        assertEquals(2 * once, asked.size(), "a day later: asked again");
    }

    @Test
    void aFailedCheckShowsNothingAndIsTriedAgainAtTheNextLook() throws Exception {
        answers.clear();
        BridgeChecker c = checker();
        c.tick().get();
        assertEquals(List.of(), c.outdated());
        int first = asked.size();
        assertTrue(first > 0);
        answers.put("mautrix/whatsapp", release("mautrix/whatsapp", "v0.2701.0"));
        clock.addAndGet(HOUR);
        c.tick().get();
        assertEquals(List.of(new Outdated("whatsapp", "v0.2612.0", "v0.2701.0", WA_PAGE)), c.outdated(), "the next hour's look asked");
    }

    @Test
    void aMalformedAnswerIsAFailureThatKeepsWhatWasKnown() throws Exception {
        answers.put("mautrix/whatsapp", release("mautrix/whatsapp", "v0.2701.0"));
        BridgeChecker c = checker();
        c.tick().get();
        answers.put("mautrix/whatsapp", "<html>rate limited</html>");
        clock.addAndGet(25 * HOUR);
        c.tick().get();
        assertEquals(List.of(new Outdated("whatsapp", "v0.2612.0", "v0.2701.0", WA_PAGE)), c.outdated());
    }

    @Test
    void whatWasHeardOutlivesARestartAndAnUpdatedBridgeIsNoLongerOutdated() throws Exception {
        answers.put("mautrix/whatsapp", release("mautrix/whatsapp", "v0.2701.0"));
        checker().tick().get();
        BridgeChecker again = checker();
        int before = asked.size();
        again.tick().get();
        assertEquals(before, asked.size(), "asked today already");
        assertEquals(1, again.outdated().size(), "known from the last check");
        installed.set(List.of(new Installed("whatsapp", "mautrix/whatsapp", "v0.2701.0+natives-8")));
        again.tick().get();
        assertEquals(List.of(), again.outdated(), "the hourly look reads what's installed again");
    }

    @Test
    void checksOffAskNothingAndShowNothing() throws Exception {
        answers.put("mautrix/whatsapp", release("mautrix/whatsapp", "v0.2701.0"));
        BridgeChecker c = checker();
        c.tick().get();
        assertEquals(1, c.outdated().size());
        int before = asked.size();
        Settings.get().setCheckUpdates(false);
        c.settingChanged();
        c.idle().get();
        assertEquals(List.of(), c.outdated(), "turned off: the badge goes");
        clock.addAndGet(25 * HOUR);
        c.tick().get();
        assertEquals(before, asked.size(), "and nothing is asked");
    }

    @Test
    void nothingInstalledAsksNothing() throws Exception {
        installed.set(List.of());
        BridgeChecker c = checker();
        c.tick().get();
        assertEquals(List.of(), asked);
        installed.set(List.of(new Installed("signal", "mautrix/signal", "v0.2612.0")));
        clock.addAndGet(HOUR);
        c.tick().get();
        assertEquals(4, asked.size(), "a bridge installed since: asked about at the next look");
    }

    @Test
    void aRepositoryThatIsntOwnerAndNameIsNeverAsked() throws Exception {
        BridgeChecker c = new BridgeChecker(clock::get, repo -> {
            asked.add(repo);
            return release(repo, "v9.0.0");
        }, installed::get, List.of("../../x", "mautrix/signal"));
        c.tick().get();
        assertEquals(List.of("mautrix/signal"), asked);
    }

    @Test
    void turnedOnItLooksAtOnce() throws Exception {
        Settings.get().setCheckUpdates(false);
        BridgeChecker c = checker();
        seen = c.begin();
        c.idle().get();
        assertEquals(List.of(), asked, "off: nothing asked");
        Settings.get().setCheckUpdates(true);
        c.settingChanged();
        c.idle().get();
        assertEquals(4, asked.size(), "turned on: asked at once, not at the next hourly look");
    }

    @Test
    void begunItWorksOutWhatsToldFromWhatWasHeard() throws Exception {
        Settings.get().set(BridgeChecker.KNOWN + "mautrix/whatsapp", "v0.2701.0");
        Settings.get().set(BridgeChecker.LAST_CHECK, Long.toString(clock.get()));
        BridgeChecker c = checker();
        seen = c.begin();
        c.idle().get();
        assertEquals(List.of(new Outdated("whatsapp", "v0.2612.0", "v0.2701.0", WA_PAGE)), c.outdated(), "known before any look");
        assertEquals(List.of(), asked);
    }

    @Test
    void unseenLooksDontAskAndSeenAgainOneDoes() throws Exception {
        BridgeChecker c = checker();
        seen = c.listenToSeen();
        Seen.reset(false);
        c.tick().get();
        assertEquals(List.of(), asked, "nobody sees Unichat: nothing asked");
        Seen.reset(true);
        c.idle().get();
        assertEquals(4, asked.size(), "seen again: asked once (every repository)");
    }
}
