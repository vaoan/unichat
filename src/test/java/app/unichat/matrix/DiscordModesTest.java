package app.unichat.matrix;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** No Discord server brings everything: those the bridge has so go to create-on-message (or nothing, archived), once a session. */
class DiscordModesTest {
    private static final String STATUS = """
            List of guilds:
            * Games (`111111111111111111`) - bridge all messages and create portals proactively
            * Old (`222222222222222222`) - bridge all messages and create portals proactively
            * Work (`333333333333333333`) - bridge all messages and create portals on first message
            * Muted (`444444444444444444`) - never bridge messages
            """;

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final List<String> set = new CopyOnWriteArrayList<>();
    private final List<Runnable> queued = new CopyOnWriteArrayList<>();
    private volatile String answer = STATUS;
    private volatile boolean connected = true;
    private volatile Instant now = Instant.parse("2026-12-01T10:00:00Z");

    private DiscordModes modes() {
        return new DiscordModes(command -> {
            asked.add(command);
            if (answer.isEmpty()) throw new java.io.IOException("no answer");
            return answer;
        }, () -> connected, () -> List.of(new DiscordRemovals.Server("111111111111111111", "!a:x", false, 3),
                new DiscordRemovals.Server("222222222222222222", "!b:x", true, 9)),
                (g, paused) -> set.add(g + " " + (paused ? "nothing" : "create-on-message")), queued::add, () -> now);
    }

    private void run() {
        while (!queued.isEmpty()) queued.removeFirst().run();
    }

    @Test
    void serversBringingEverythingBringMessagesAsTheyComeOrNothingIfArchived() {
        DiscordModes m = modes();
        m.check();
        run();
        assertEquals(List.of("guilds status"), asked);
        assertEquals(List.of("111111111111111111 create-on-message", "222222222222222222 nothing"), set);
    }

    @Test
    void onceASession() {
        DiscordModes m = modes();
        m.check();
        m.check();
        run();
        m.check();
        run();
        assertEquals(1, asked.size(), asked.toString());
    }

    @Test
    void notWhileDiscordIsNotConnected() {
        connected = false;
        DiscordModes m = modes();
        m.check();
        run();
        assertEquals(List.of(), asked);
        connected = true;
        m.check();
        run();
        assertEquals(1, asked.size());
    }

    @Test
    void aStatusTheBotDidntGiveIsAskedAgainLaterNotAtEverySync() {
        answer = "";
        DiscordModes m = modes();
        m.check();
        run();
        assertEquals(List.of(), set);
        answer = STATUS;
        m.check();
        run();
        assertEquals(1, asked.size(), "not before its time: " + asked);
        now = now.plus(Retry.FIRST);
        m.check();
        run();
        assertEquals(new ArrayList<>(List.of("guilds status", "guilds status")), asked);
        assertEquals(2, set.size());
    }

    @Test
    void anAnswerThatIsntAStatusIsNoCheck() {
        answer = "You're not logged in";
        DiscordModes m = modes();
        m.check();
        run();
        answer = STATUS;
        now = now.plus(Retry.FIRST);
        m.check();
        run();
        assertEquals(2, asked.size(), "asked again: " + asked);
        assertEquals(2, set.size());
    }

    @Test
    void noServersIsAStatus() {
        answer = "No guilds found";
        DiscordModes m = modes();
        m.check();
        run();
        now = now.plus(Retry.LAST);
        m.check();
        run();
        assertEquals(1, asked.size(), "checked: " + asked);
    }
}
