package app.unichat.matrix;

import app.unichat.api.MemoryPreferences;
import app.unichat.service.DiscordArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archived Discord servers' rooms go through the bridge after their days, or at once when asked; a fake clock, bot and thread. */
class DiscordRemovalsTest {
    private static final String GAMES = "111111111111111111";
    private static final String WORK = "222222222222222222";
    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
    private static final String DONE = "Successfully unbridged guild";

    @TempDir
    Path dir;

    private final Map<String, DiscordRemovals.Server> servers = new ConcurrentHashMap<>();
    private final List<String> commands = new CopyOnWriteArrayList<>();
    private final List<String> removed = new CopyOnWriteArrayList<>();
    /** The bot's answers, in turn; the last from then on. */
    private final List<String> answers = new CopyOnWriteArrayList<>(List.of(DONE));
    /** Work the removals' thread was given, run by the test. */
    private final List<Runnable> queued = new CopyOnWriteArrayList<>();
    private volatile Instant now = T0;
    private volatile boolean connected = true;
    private volatile boolean ready = true;
    private volatile int days = 7;
    /** The removals' thread has ended (the session went). */
    private volatile boolean ended;
    @SuppressWarnings("NullAway.Init") // set before each test
    private MemoryPreferences store;

    @org.junit.jupiter.api.BeforeEach
    void emptyStore() { store = new MemoryPreferences(dir); }

    private DiscordRemovals removals() {
        return new DiscordRemovals(() -> List.copyOf(servers.values()), command -> {
            commands.add(command);
            String a = answers.size() > 1 ? answers.removeFirst() : answers.getFirst();
            if (a.startsWith("throw")) throw new java.io.IOException(a);
            return a;
        }, () -> connected, () -> ready, () -> days, store, () -> now, task -> {
            if (ended) throw new java.util.concurrent.RejectedExecutionException("ended");
            queued.add(task);
        }, removed::add);
    }

    private void server(String guild, boolean archived, int rooms) {
        servers.put(guild, new DiscordRemovals.Server(guild, archived, rooms));
    }

    /** Runs what was queued, and what that queued, until nothing is left. */
    private void runQueued() {
        while (!queued.isEmpty()) queued.removeFirst().run();
    }

    private void tick(DiscordRemovals r) {
        r.tick();
        runQueued();
    }

    private void after(Duration d) { now = T0.plus(d); }

    @Test
    void anArchivedServersRoomsGoOnceItsDaysHavePassedAndNotBefore() {
        server(GAMES, true, 40);
        server(WORK, false, 12);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(7).minusMinutes(1));
        tick(r);
        assertEquals(List.of(), commands, "not before its days: " + commands);

        after(Duration.ofDays(7));
        tick(r);
        assertEquals(List.of("guilds unbridge " + GAMES), commands, "a server in use is never removed");
        assertEquals(List.of(GAMES), removed);
        assertFalse(store.getString(ArchiveMoments.KEY, "").contains(GAMES), "its moment goes with it");

        tick(r);
        assertEquals(1, commands.size(), "removed is removed, while its rooms leave: " + commands);
        assertEquals(new DiscordArchive.Archived(0, 0), r.archived(), "nor counted as still here");
    }

    @Test
    void whenAServerWasArchivedSurvivesARestart() {
        server(GAMES, true, 40);
        tick(removals());
        after(Duration.ofDays(4));
        tick(removals()); // started again: its days aren't counted again from now
        after(Duration.ofDays(7));
        tick(removals());
        assertEquals(List.of("guilds unbridge " + GAMES), commands);
    }

    @Test
    void unarchivingBeforeItsDaysCancelsTheRemovalAndArchivingAgainCountsAfresh() {
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(3));
        server(GAMES, false, 40);
        tick(r);
        assertEquals("", store.getString(ArchiveMoments.KEY, ""), "its moment is forgotten");

        after(Duration.ofDays(5));
        server(GAMES, true, 40);
        tick(r);
        after(Duration.ofDays(11));
        tick(r);
        assertEquals(List.of(), commands, "five days after archiving again, not seven: " + commands);
        after(Duration.ofDays(12));
        tick(r);
        assertEquals(List.of("guilds unbridge " + GAMES), commands);
    }

    @Test
    void aServerUnarchivedWhileItsRemovalWaitsIsLeftAlone() {
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(7));
        r.tick();
        server(GAMES, false, 40); // unarchived before the removals' thread came to it
        runQueued();
        assertEquals(List.of(), commands);
    }

    @Test
    void achangeOfDaysAppliesToServersAlreadyArchivedFromWhenEachWas() {
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(2));
        server(WORK, true, 5);
        tick(r);
        after(Duration.ofDays(3));
        days = 3;
        tick(r);
        assertEquals(List.of("guilds unbridge " + GAMES), commands, "archived three days ago; the other one, one day: " + commands);
        days = 1;
        tick(r);
        assertEquals(List.of("guilds unbridge " + GAMES, "guilds unbridge " + WORK), commands);
    }

    @Test
    void nothingGoesBeforeTheFirstSyncNorWhileDiscordIsNotConnected() {
        server(GAMES, true, 40);
        ready = false;
        DiscordRemovals r = removals();
        tick(r);
        assertEquals("", store.getString(ArchiveMoments.KEY, ""), "the rooms aren't all here yet: nothing is noted");
        ready = true;
        connected = false;
        tick(r);
        after(Duration.ofDays(8));
        tick(r);
        assertEquals(List.of(), commands);
        connected = true;
        tick(r);
        assertEquals(List.of("guilds unbridge " + GAMES), commands, "connected, it goes");
    }

    @Test
    void aRefusedRemovalIsTriedAgainLaterButNotForever() {
        answers.clear();
        answers.add("Error unbridging guild: only bridge admins can unbridge guilds with other users");
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(7));
        tick(r);
        tick(r);
        assertEquals(1, commands.size(), "not again before its time: " + commands);
        for (int i = 1; i <= DiscordRemovals.MOST_TRIES + 2; i++) {
            after(Duration.ofDays(7).plus(Retry.LAST.multipliedBy(i)));
            tick(r);
        }
        assertEquals(DiscordRemovals.MOST_TRIES, commands.size(), "given up for the session: " + commands);
        assertTrue(store.getString(ArchiveMoments.KEY, "").contains(GAMES), "never lost: kept for the next start");
        tick(removals());
        assertEquals(DiscordRemovals.MOST_TRIES + 1, commands.size(), "started again, it's tried again");
    }

    @Test
    void aFailureIsRetriedAndThenGoes() {
        answers.clear();
        answers.addAll(List.of("throw: no answer", DONE));
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(7));
        tick(r);
        assertEquals(List.of(), removed);
        after(Duration.ofDays(7).plus(Retry.FIRST));
        tick(r);
        assertEquals(List.of(GAMES), removed);
        assertEquals(2, commands.size());
    }

    @Test
    void aServerTheBridgeNoLongerHasCountsAsRemoved() {
        answers.clear();
        answers.add("Error unbridging guild: that guild is not bridged");
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(7));
        tick(r);
        tick(r);
        assertEquals(List.of(GAMES), removed);
        assertEquals(1, commands.size(), "and never asked again");
    }

    @Test
    void aServerThatIsNoLongerHereIsForgotten() {
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        tick(r);
        servers.clear(); // left on Discord, its rooms gone
        tick(r);
        assertEquals("", store.getString(ArchiveMoments.KEY, ""));
    }

    @Test
    void anIdThatIsNotAServersIsNeverSent() {
        server("123456 --entire", true, 1);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(30));
        tick(r);
        assertEquals(List.of(), commands);
        assertEquals("", store.getString(ArchiveMoments.KEY, ""), "nor kept");
    }

    @Test
    void theArchivedServersHereAreCountedWithTheirRooms() {
        server(GAMES, true, 40);
        server(WORK, true, 7);
        server("333333333333333333", false, 99);
        assertEquals(new DiscordArchive.Archived(2, 47), removals().archived());
    }

    @Test
    void freeingSpaceRemovesEveryArchivedServerNowAndSaysHowMany() throws Exception {
        server(GAMES, true, 40);
        server(WORK, true, 7);
        server("333333333333333333", false, 99);
        DiscordRemovals r = removals();
        CompletableFuture<DiscordArchive.Freed> run = r.freeNow();
        assertTrue(r.freeing());
        runQueued();
        assertEquals(new DiscordArchive.Freed(2, 0), run.get());
        assertFalse(r.freeing());
        assertEquals(2, commands.size());
        assertTrue(commands.containsAll(List.of("guilds unbridge " + GAMES, "guilds unbridge " + WORK)), commands.toString());
    }

    @Test
    void aSecondPressWhileTheFirstRunsIsThatRunAndOnlyAfterItAnotherRuns() throws Exception {
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        CompletableFuture<DiscordArchive.Freed> first = r.freeNow();
        assertSame(first, r.freeNow(), "the same run");
        runQueued();
        assertEquals(1, commands.size(), "sent once: " + commands);
        assertTrue(first.isDone());
        server(WORK, true, 3);
        CompletableFuture<DiscordArchive.Freed> second = r.freeNow();
        assertNotSame(first, second, "once ended, a press runs again");
        runQueued();
        assertEquals(new DiscordArchive.Freed(1, 0), second.get(), "the server removed before isn't again");
        assertEquals(2, commands.size(), commands.toString());
    }

    @Test
    void freeingSpaceWithDiscordNotConnectedDoesNothingAndSaysSo() {
        server(GAMES, true, 40);
        connected = false;
        DiscordRemovals r = removals();
        ExecutionException e = assertThrows(ExecutionException.class, () -> r.freeNow().get());
        assertInstanceOf(DiscordArchive.NotConnected.class, e.getCause());
        assertEquals(List.of(), queued);
        assertEquals("", store.getString(ArchiveMoments.KEY, ""), "nothing marked either");
        assertFalse(r.freeing());
    }

    @Test
    void aServerThatFailedToGoWhenFreeingIsTriedAgainWhateverItsDays() throws Exception {
        answers.clear();
        answers.addAll(List.of("throw: no answer", DONE));
        server(GAMES, true, 40);
        DiscordRemovals r = removals();
        assertEquals(new DiscordArchive.Freed(0, 1), runAndGet(r));
        after(Retry.FIRST);
        tick(removals()); // after a restart too: archived a minute ago, due all the same
        assertEquals(2, commands.size(), commands.toString());
        assertEquals(List.of(GAMES), removed);
    }

    private DiscordArchive.Freed runAndGet(DiscordRemovals r) throws InterruptedException, ExecutionException {
        CompletableFuture<DiscordArchive.Freed> run = r.freeNow();
        runQueued();
        return run.get();
    }

    @Test
    void freeingSpaceAsTheSessionEndsIsRefusedAndLeavesNoRunBehind() {
        server(GAMES, true, 40);
        ended = true;
        DiscordRemovals r = removals();
        assertThrows(ExecutionException.class, () -> r.freeNow().get());
        assertFalse(r.freeing(), "a press after it isn't held by a run that never started");
        ended = false;
        tick(removals());
        assertEquals(List.of("guilds unbridge " + GAMES), commands, "what was marked goes at the next start");
    }

    @Test
    void aMomentThatCantBeReadIsDropped() {
        store.set(ArchiveMoments.KEY, GAMES + ":nope,x:1," + WORK + ":" + T0.getEpochSecond());
        assertEquals(Map.of(WORK, T0), new ArchiveMoments(store).read());
    }

    @Test
    void removalsGoOneAtATimeOnTheirThread() {
        server(GAMES, true, 40);
        server(WORK, true, 7);
        DiscordRemovals r = removals();
        tick(r);
        after(Duration.ofDays(7));
        r.tick();
        assertEquals(List.of(), commands, "nothing on the caller's thread");
        assertEquals(2, queued.size(), "one task each, on the removals' one thread");
        runQueued();
        assertEquals(2, commands.size());
    }
}
