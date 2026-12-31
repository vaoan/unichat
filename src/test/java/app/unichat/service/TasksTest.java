package app.unichat.service;

import app.unichat.api.Bars.TaskLine;
import app.unichat.api.ImageProtection;
import app.unichat.api.Protection;
import app.unichat.api.ProtectionLevel;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.ArchiveWaking.Step;
import app.unichat.service.ArchiveWaking.Waking;
import app.unichat.service.OlderChats.Answer;
import app.unichat.service.OlderChats.Loading;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The task bars as the core keeps them for every window: their order, their moments, their countdown, their buttons. */
class TasksTest {
    @TempDir Path dir;

    private final ManualLater later = new ManualLater();
    private final MovingClock clock = new MovingClock();
    private final AtomicInteger told = new AtomicInteger();
    private final Sender sender = new Sender();
    /** The queue's own waits (between files, before a retry), run when the test says. */
    private final List<Runnable> queueWaits = new CopyOnWriteArrayList<>();
    private final UploadQueue queue = new UploadQueue(sender.messaging(), (ms, r) -> queueWaits.add(r), null);
    private final FakeWaking waking = new FakeWaking();
    private final FakeSaving saving = new FakeSaving();
    private final FakeProtection protection = new FakeProtection();
    private final FakeOlder older = new FakeOlder();
    private final MockChatService chats = new MockChatService();
    @SuppressWarnings("NullAway.Init") // made before each test, from the fakes above
    private Tasks tasks;

    @org.junit.jupiter.api.BeforeEach
    void make() {
        tasks = new Tasks(new Tasks.Sources(() -> queue, saving::saving, waking, () -> protection, () -> older, chats),
                later, clock, told::incrementAndGet);
    }

    /** A clock the test moves along with its timers. */
    private static final class MovingClock extends Clock {
        private final java.util.concurrent.atomic.AtomicLong at = new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());

        long now() { return at.get(); }

        void pass(long ms) { at.addAndGet(ms); }

        @Override public ZoneId getZone() { return ZoneId.systemDefault(); }

        @Override public Clock withZone(ZoneId zone) { return this; }

        @Override public Instant instant() { return Instant.ofEpochMilli(at.get()); }
    }

    /** Sends that wait until the test ends them. */
    private static final class Sender {
        final List<CompletableFuture<Void>> sends = new CopyOnWriteArrayList<>();
        /** Held here: the queue only holds its service weakly, so a proxy nobody keeps goes at the next GC and nothing is sent. */
        private @Nullable ChatMessaging messaging;

        ChatMessaging messaging() {
            if (messaging == null) messaging = proxy();
            return messaging;
        }

        private ChatMessaging proxy() {
            return (ChatMessaging) java.lang.reflect.Proxy.newProxyInstance(ChatMessaging.class.getClassLoader(), // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                    new Class<?>[]{ChatMessaging.class}, (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return switch (method.getName()) {
                                case "hashCode" -> System.identityHashCode(proxy);
                                case "equals" -> proxy == args[0];
                                default -> "sender";
                            };
                        }
                        if (!method.getName().equals("sendQueuedFile")) throw new UnsupportedOperationException(method.getName());
                        CompletableFuture<Void> f = new CompletableFuture<>();
                        sends.add(f);
                        return f;
                    });
        }
    }

    private static final class FakeWaking implements ArchiveWaking {
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        volatile @Nullable Waking now;
        final AtomicInteger reads = new AtomicInteger();

        void set(@Nullable Waking w) {
            now = w;
            listeners.forEach(Runnable::run);
        }

        @Override public @Nullable Waking waking() {
            reads.incrementAndGet();
            return now;
        }

        @Override public void addWakingListener(Runnable l) { listeners.add(l); }

        @Override public void removeWakingListener(Runnable l) { listeners.remove(l); }
    }

    private static final class FakeOlder implements OlderChats {
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        volatile @Nullable Loading now;

        void set(@Nullable Loading l) {
            now = l;
            listeners.forEach(Runnable::run);
        }

        @Override public @Nullable Loading loading() { return now; }

        @Override public void addLoadingListener(Runnable l) { listeners.add(l); }

        @Override public void removeLoadingListener(Runnable l) { listeners.remove(l); }
    }

    private static final class FakeProtection implements ImageProtection {
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final List<String> done = new CopyOnWriteArrayList<>();
        volatile Protection now = Protection.IDLE;

        void set(Protection p) {
            now = p;
            listeners.forEach(Runnable::run);
        }

        @Override public Protection status() { return now; }

        @Override public void addListener(Runnable l) { listeners.add(l); }

        @Override public void removeListener(Runnable l) { listeners.remove(l); }

        @Override public CompletableFuture<@Nullable Path> start(Path in, Path out, ProtectionLevel level) { throw new UnsupportedOperationException(); }

        @Override public void cancel() { done.add("cancel"); }

        @Override public void dismiss() {
            done.add("dismiss");
            set(Protection.IDLE);
        }

        @Override public boolean canInstall() { return false; }

        @Override public boolean installed() { return false; }

        @Override public long downloadMb() { return 0; }
    }

    /** The exploring part of a {@link Saving}: the chats explored, each one's state, and the ones stopped. */
    private static final class FakeSaving {
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final Map<String, Saving.Exploring> states = new java.util.concurrent.ConcurrentHashMap<>();
        final List<String> stopped = new CopyOnWriteArrayList<>();

        void set(String chat, Saving.@Nullable Exploring e) {
            if (e == null) states.remove(chat);
            else states.put(chat, e);
            listeners.forEach(Runnable::run);
        }

        Saving saving() {
            return (Saving) java.lang.reflect.Proxy.newProxyInstance(Saving.class.getClassLoader(), // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                    new Class<?>[]{Saving.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "exploringChats" -> states.keySet().stream().sorted().toList();
                        case "exploring" -> states.get((String) args[0]);
                        case "addExploringListener" -> listeners.add((Runnable) args[0]);
                        case "removeExploringListener" -> listeners.remove((Runnable) args[0]);
                        case "stopExploring" -> stopped.add((String) args[0]);
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private UploadQueue.Upload file(String name) throws IOException {
        Path f = dir.resolve(name);
        if (!Files.exists(f)) Files.writeString(f, name);
        String chat = chats.chats().stream().filter(c -> !c.space()).map(Chat::id).findFirst().orElseThrow();
        return new UploadQueue.Upload(chat, f, null, SendAs.AS_IS);
    }

    private List<String> ids() {
        return tasks.lines().stream().map(TaskLine::id).toList();
    }

    private @Nullable TaskLine line(String id) {
        return tasks.lines().stream().filter(l -> l.id().equals(id)).findFirst().orElse(null);
    }

    private static Saving.Exploring exploring(boolean running) {
        return new Saving.Exploring(running, null, false, 0, 0, 3, null);
    }

    @Test
    void theLinesComeInTheBarsOrder() throws Exception {
        tasks.follow();
        assertEquals(List.of(), ids(), "nothing going on: no line");
        older.set(new Loading(Network.TELEGRAM, OlderChats.Stage.ASKING, 0, 0, 1, Map.of()));
        protection.set(new Protection(Protection.Phase.PROTECTING, "a.jpg", ProtectionLevel.LIGHT, null, 0.1, clock.now(), null));
        waking.set(new Waking(Step.CHATS, 1, 4));
        saving.set("!c", exploring(true));
        queue.addAll(List.of(file("a.txt")));
        assertEquals(List.of(TaskLines.UPLOADS, TaskLines.EXPLORING, TaskLines.WAKING, TaskLines.PROTECTION, TaskLines.OLDER_CHATS), ids());
    }

    @Test
    void theWindowsHearAtMostEveryTenthOfASecond() throws Exception {
        tasks.follow();
        later.runAll();
        int before = told.get();
        waking.set(new Waking(Step.CHATS, 1, 4));
        waking.set(new Waking(Step.CHATS, 2, 4));
        waking.set(new Waking(Step.CHATS, 3, 4));
        assertEquals(before, told.get(), "not yet");
        later.runDue(Tasks.COALESCE_MS);
        assertEquals(before + 1, told.get(), "once for the three");
    }

    @Test
    void anOlderChatsResultShowsSixSecondsThenGoes() {
        tasks.follow();
        older.set(new Loading(Network.TELEGRAM, OlderChats.Stage.ARRIVING, 3, 0, 1, Map.of()));
        Loading end = new Loading(Network.TELEGRAM, OlderChats.Stage.DONE, 0, 1, 1, Map.of(Network.TELEGRAM, new Answer.Loaded(3)));
        older.set(end);
        assertEquals(TaskLines.result(end.answers()), java.util.Objects.requireNonNull(line(TaskLines.OLDER_CHATS)).what());
        later.runDue(Tasks.RESULT_MS - 1);
        assertTrue(ids().contains(TaskLines.OLDER_CHATS), "still said");
        int before = told.get();
        later.runDue(1);
        later.runDue(Tasks.COALESCE_MS);
        assertFalse(ids().contains(TaskLines.OLDER_CHATS), "then it goes");
        assertTrue(told.get() > before, "and the windows hear it");
        older.set(end);
        assertFalse(ids().contains(TaskLines.OLDER_CHATS), "the same end isn't said twice");

        Loading straight = new Loading(Network.DISCORD, OlderChats.Stage.DONE, 0, 1, 1, Map.of(Network.DISCORD, new Answer.NotPossible("x")));
        older.set(straight); // a run never seen running (straight to its end) still says it
        assertTrue(ids().contains(TaskLines.OLDER_CHATS));
    }

    @Test
    void anEndFromBeforeTheWindowsListenedIsNotSaid() {
        older.set(new Loading(Network.TELEGRAM, OlderChats.Stage.DONE, 0, 1, 1, Map.of(Network.TELEGRAM, new Answer.Loaded(3))));
        waking.set(new Waking(Step.DONE, 4, 4));
        tasks.follow();
        assertEquals(List.of(), ids());
    }

    @Test
    void theArchiveSaysUpToDateForFourSeconds() {
        tasks.follow();
        waking.set(new Waking(Step.CHATS, 2, 4));
        assertEquals(List.of(TaskLines.WAKING), ids());
        waking.set(new Waking(Step.DONE, 4, 4));
        assertEquals("Al día", java.util.Objects.requireNonNull(line(TaskLines.WAKING)).what());
        later.runDue(Tasks.UP_TO_DATE_MS - 1);
        assertTrue(ids().contains(TaskLines.WAKING), "still said");
        later.runDue(1);
        assertEquals(List.of(), ids(), "then it goes");
    }

    @Test
    void aRetryCountsDownEachSecond() throws Exception {
        tasks.follow();
        queue.addAll(List.of(file("a.txt")));
        sender.sends.getFirst().completeExceptionally(new IOException("offline"));
        String first = java.util.Objects.requireNonNull(line(TaskLines.UPLOADS)).stage();
        assertTrue(first.contains("reintento en"), first);
        later.runDue(Tasks.COALESCE_MS); // what changing told (runAll would count down for good)
        int before = told.get();
        clock.pass(Tasks.TICK_MS);
        later.runDue(Tasks.TICK_MS);
        later.runDue(Tasks.COALESCE_MS);
        String next = java.util.Objects.requireNonNull(line(TaskLines.UPLOADS)).stage();
        assertTrue(next.contains("reintento en") && !next.equals(first), first + " → " + next);
        assertTrue(told.get() > before, "the windows hear each second");
        queue.cancel();
        later.runDue(Tasks.COALESCE_MS);
        assertEquals(0, later.pending(), "nothing counts down once it's over");
    }

    @Test
    void aBatchThatWentFineGoesAfterFiveSeconds() throws Exception {
        tasks.follow();
        queue.addAll(List.of(file("a.txt")));
        sender.sends.getFirst().complete(null);
        assertEquals(List.of("close"), java.util.Objects.requireNonNull(line(TaskLines.UPLOADS)).actions().stream().map(app.unichat.api.Bars.TaskAction::id).toList());
        later.runDue(Tasks.DONE_SHOWN_MS - 1);
        assertTrue(ids().contains(TaskLines.UPLOADS), "said for a moment");
        later.runDue(1);
        assertFalse(ids().contains(TaskLines.UPLOADS), "then it goes");
    }

    @Test
    void cancelAndCloseDoWhatTheySay() throws Exception {
        tasks.follow();
        queue.addAll(List.of(file("a.txt"), file("b.txt")));
        tasks.act(TaskLines.UPLOADS, "cancel").get();
        assertEquals(1, queue.status().total(), "the ones left are dropped");
        sender.sends.getFirst().completeExceptionally(new IOException("gone"));
        assertTrue(queue.status().finished());
        tasks.act(TaskLines.UPLOADS, "close").get();
        assertTrue(queue.status().idle(), "closed");

        protection.set(new Protection(Protection.Phase.PROTECTING, "a.jpg", ProtectionLevel.LIGHT, null, 0.1, clock.now(), null));
        tasks.act(TaskLines.PROTECTION, "cancel").get();
        protection.set(new Protection(Protection.Phase.FAILED, "a.jpg", ProtectionLevel.LIGHT, null, 0, clock.now(), "no"));
        tasks.act(TaskLines.PROTECTION, "close").get();
        assertEquals(List.of("cancel", "dismiss"), protection.done);
    }

    @Test
    void anActionNoLongerOfferedIsRefused() throws Exception {
        tasks.follow();
        queue.addAll(List.of(file("a.txt")));
        ExecutionException closed = assertThrows(ExecutionException.class, () -> tasks.act(TaskLines.UPLOADS, "close").get());
        assertEquals(app.unichat.support.I18n.t("tasks.gone"), app.unichat.Present.message(closed), "close isn't offered while it goes");
        assertThrows(ExecutionException.class, () -> tasks.act(TaskLines.WAKING, "cancel").get(), "no such line");
        saving.set("!c", new Saving.Exploring(true, null, false, 0, 0, 0, new Saving.Now(Saving.Doing.STOPPING, null, null)));
        assertThrows(ExecutionException.class, () -> tasks.act(TaskLines.EXPLORING, "stop:!c").get(), "already stopping: disabled");
        assertEquals(List.of(), saving.stopped);
    }

    @Test
    void exploringKeepsItsChatAndStopsIt() throws Exception {
        tasks.follow();
        saving.set("!b", exploring(true));
        assertEquals("!b", java.util.Objects.requireNonNull(line(TaskLines.EXPLORING)).chatId());
        saving.set("!a", exploring(true));
        assertEquals("!b", java.util.Objects.requireNonNull(line(TaskLines.EXPLORING)).chatId(), "the chat shown stays while it runs");
        tasks.act(TaskLines.EXPLORING, "stop:!b").get();
        assertEquals(List.of("!b"), saving.stopped);
        saving.set("!b", null);
        assertEquals("!a", java.util.Objects.requireNonNull(line(TaskLines.EXPLORING)).chatId());
    }

    @Test
    void aProtectionDoneOrCancelledIsTakenOff() {
        tasks.follow();
        protection.set(new Protection(Protection.Phase.DONE, "a.jpg", ProtectionLevel.LIGHT, null, 1, clock.now(), null));
        assertEquals(List.of("dismiss"), protection.done, "the upload bar shows it going on");
        protection.set(new Protection(Protection.Phase.CANCELLED, "a.jpg", ProtectionLevel.LIGHT, null, 0, clock.now(), null));
        assertEquals(List.of("dismiss", "dismiss"), protection.done);
    }

    @Test
    void nothingIsHeardWhileNoWindowListens() throws Exception {
        tasks.follow();
        tasks.unfollow();
        assertEquals(List.of(), waking.listeners);
        assertEquals(List.of(), saving.listeners);
        assertEquals(List.of(), protection.listeners);
        assertEquals(List.of(), older.listeners);
        queue.addAll(List.of(file("a.txt")));
        later.runAll();
        assertEquals(0, later.pending());
        int before = told.get();
        waking.set(new Waking(Step.CHATS, 1, 2));
        later.runAll();
        assertEquals(before, told.get());
        List<String> lines = new ArrayList<>(ids());
        assertEquals(List.of(TaskLines.UPLOADS, TaskLines.WAKING), lines, "asked, the lines are still there");
    }

    @Test
    void stopNamesItsChatSoALineMovedOnStopsNoOtherChat() throws Exception {
        tasks.follow();
        saving.set("!b", exploring(true));
        assertEquals("!b", java.util.Objects.requireNonNull(line(TaskLines.EXPLORING)).chatId(), "drawn with !b");
        saving.set("!a", exploring(true));
        String stop = java.util.Objects.requireNonNull(line(TaskLines.EXPLORING)).actions().getFirst().id();
        assertEquals("stop:!b", stop, "the button says whose past it stops");
        saving.set("!b", null); // done as the person clicks: the line now shows !a
        assertThrows(ExecutionException.class, () -> tasks.act(TaskLines.EXPLORING, stop).get(), "!b's stop isn't !a's");
        assertEquals(List.of(), saving.stopped, "the other chat's past goes on being explored");
    }

    @Test
    void theCountdownRestsWhileNobodySeesAWindow() throws Exception {
        try {
            tasks.follow();
            queue.addAll(List.of(file("a.txt")));
            sender.sends.getFirst().completeExceptionally(new IOException("offline"));
            later.runDue(Tasks.COALESCE_MS);
            app.unichat.support.Seen.reset(false); // every window minimised, or the screen locked
            later.runDue(Tasks.TICK_MS); // the second due looks, and nobody sees it
            later.runDue(Tasks.COALESCE_MS);
            assertEquals(0, later.pending(), "nobody sees a window: no second ticks");
            app.unichat.support.Seen.reset(true);
            assertTrue(later.pending() > 0, "seen again: it counts down again");
            String stage = java.util.Objects.requireNonNull(line(TaskLines.UPLOADS)).stage();
            assertTrue(stage.contains("reintento en"), stage);
        } finally {
            app.unichat.support.Seen.reset(true);
            queue.cancel();
        }
    }

    @Test
    void unfollowingLeavesNoTimerBehind() {
        tasks.follow();
        waking.set(new Waking(Step.CHATS, 2, 4));
        waking.set(new Waking(Step.DONE, 4, 4)); // "up to date" for a while
        older.set(new Loading(Network.TELEGRAM, OlderChats.Stage.ARRIVING, 3, 0, 1, Map.of()));
        older.set(new Loading(Network.TELEGRAM, OlderChats.Stage.DONE, 0, 1, 1, Map.of(Network.TELEGRAM, new Answer.Loaded(3))));
        tasks.unfollow();
        assertEquals(0, later.pending(), "no window listens: none of their moments is still waited");
    }

    @Test
    void aFilesKindIsAskedOfTheSystemOnceNotAtEveryRedraw() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        tasks = new Tasks(new Tasks.Sources(() -> queue, saving::saving, waking, () -> protection, () -> older, chats, f -> {
            asked.incrementAndGet();
            return TaskLines.kind(f);
        }), later, clock, told::incrementAndGet);
        tasks.follow();
        queue.addAll(List.of(file("a.txt"), file("b.txt")));
        for (int i = 0; i < 3; i++) tasks.lines(); // three redraws of the same file going up
        assertEquals(1, asked.get(), "the system is asked once for the file going up");
        sender.sends.getFirst().complete(null);
        queueWaits.forEach(Runnable::run); // the breath between files
        assertEquals("b.txt", String.valueOf(java.util.Objects.requireNonNull(queue.status().current()).file().getFileName()));
        tasks.lines();
        tasks.lines();
        assertEquals(2, asked.get(), "and once for the next");
        queue.cancel();
    }

    /** Seen again is told under Seen's lock, maybe on a window's UI thread: the bars look on the core's own thread. */
    @Test
    void seenAgainIsLookedAtOnTheCoresThreadNotTheTellers() {
        tasks.follow();
        later.runAll();
        int reads = waking.reads.get();
        try {
            app.unichat.support.Seen.reset(false);
            app.unichat.support.Seen.reset(true);
            assertEquals(reads, waking.reads.get(), "nothing is read on the thread that told it");
        } finally {
            app.unichat.support.Seen.reset(true);
        }
        later.runAll();
        assertTrue(waking.reads.get() > reads, "the core's thread looks");
    }
}
