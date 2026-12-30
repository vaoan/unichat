package app.unichat.service.compose;

import app.unichat.api.MessageBox;
import app.unichat.api.WindowState.Place;
import app.unichat.service.ChatService;
import app.unichat.service.Toasts;
import app.unichat.support.BoundedMap;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A session's message boxes, one per window: made the first time a window asks, told where each window moves and when it
 * goes, all of them stopped with the session. As many as the places kept: the one used longest ago goes.
 */
public final class Composing {
    /** As many boxes as windows' places are kept. */
    static final int KEPT = 100;

    private final ChatService svc;
    private final Later later;
    private final Toasts toasts;
    /**
     * Each window's parts, together (a box rebuilt never pairs with an AI around an older one); one let go for room is
     * ended as a window gone is, out of the lock. Guarded by itself.
     */
    private final Map<String, Parts> windows = BoundedMap.byUse(KEPT, this::forgot);
    /** The windows served in-process ({@link #hold}): their roles hold the parts, so never let go for room. Guarded by {@link #windows}. */
    private final Map<String, Parts> held = new java.util.HashMap<>();
    /** The parts let go for room, ended once out of the lock. Guarded by {@link #windows}. */
    private final List<Parts> forgotten = new ArrayList<>();
    /** The session's forward going on, every window's bar. */
    private final ForwardJobs jobs;
    private volatile boolean stopped;
    /** What a text goes through before it's sent: the session's, from its start (it hears what's corrected after). */
    private final Sending sending;

    private final java.util.concurrent.Executor work;
    private final java.time.Clock clock;
    /** The session's emoji, stickers and GIFs, made the first time a window asks (it reads the media library). Guarded by this. */
    private app.unichat.service.picks.@Nullable Picking picking;
    /** Each window's place, where a draft for a chat left goes. */
    private final java.util.function.Function<String, app.unichat.api.WindowState> places;
    /** What writes drafts and corrections from the box: the core's program, but in tests. */
    private volatile java.util.function.Supplier<AiWriter> replyWriters = () -> AiWriter.real(true);
    private volatile java.util.function.Supplier<AiWriter> fixWriters = () -> AiWriter.real(false);

    /**
     * {@code work}: where what blocks runs (the microphone, cleaning a note up, the AI); tests run it at once.
     * {@code places}: each window's place.
     */
    public Composing(ChatService svc, Later later, java.time.Clock clock, Toasts toasts, java.util.concurrent.Executor work,
                     java.util.function.Function<String, app.unichat.api.WindowState> places) {
        this.svc = svc;
        this.clock = clock;
        this.later = later;
        this.toasts = toasts;
        this.work = work;
        this.places = places;
        this.jobs = new ForwardJobs(svc, later);
        this.sending = new Sending(svc, toasts::tellAll);
    }

    /** One window's box, and the AI around it and its forwards once asked. Guarded by {@link #windows}. */
    private static final class Parts {
        final Box box;
        @Nullable WindowWriting writing;
        @Nullable WindowForwards forwards;

        Parts(Box box) {
            this.box = box;
        }

        /** The window went (or was let go for room): what it typed stops, what it recorded goes, nothing hears more. */
        void end(@Nullable WindowWriting w, @Nullable WindowForwards f) {
            box.gone();
            if (w != null) w.gone();
            if (f != null) f.gone();
        }
    }

    private void forgot(Parts p) {
        forgotten.add(p); // under the lock: ended by endForgotten
    }

    /** The parts let go for room, ended (called out of the lock). */
    private void endForgotten() {
        List<Parts> now;
        List<WindowWriting> ws = new ArrayList<>();
        List<WindowForwards> fs = new ArrayList<>();
        synchronized (windows) {
            if (forgotten.isEmpty()) return;
            now = new ArrayList<>(forgotten);
            forgotten.clear();
            for (Parts p : now) {
                ws.add(p.writing);
                fs.add(p.forwards);
            }
        }
        for (int i = 0; i < now.size(); i++) now.get(i).end(ws.get(i), fs.get(i));
    }

    /** {@code window}'s parts, made the first time it asks (null once the session ended: kept nowhere). Holds the lock. */
    private @Nullable Parts parts(String window) {
        if (stopped) return null;
        Parts h = held.get(window);
        return h != null ? h : windows.computeIfAbsent(window, w -> new Parts(made(w)));
    }

    /**
     * {@code window} is served in-process: it keeps its roles (its box, its AI, its picks) and calls them, never through
     * this map, so they're never let go for room while it's there; until it goes.
     */
    public void hold(String window) {
        synchronized (windows) {
            if (stopped || held.containsKey(window)) return;
            Parts p = windows.remove(window);
            held.put(window, p != null ? p : new Parts(made(window)));
        }
        picking().hold(window);
    }

    /** {@code window}'s forwarding, deleting and capture sending: the same one each time while it's kept. */
    public app.unichat.api.Forwards forwards(String window) {
        WindowForwards f;
        synchronized (windows) {
            Parts p = parts(window);
            if (p == null) return new WindowForwards(svc, window, toasts, jobs, work);
            if (p.forwards == null) p.forwards = new WindowForwards(svc, window, toasts, jobs, work);
            f = p.forwards;
        }
        endForgotten();
        return f;
    }

    /** {@code window}'s emoji, stickers and GIFs: what a sticker or GIF sent answers is its box's. */
    public app.unichat.api.Picks picks(String window) {
        return picking().picks(window);
    }

    /** The session's picks (the favourites' rebuild by itself). */
    public synchronized app.unichat.service.picks.Picking picking() {
        app.unichat.service.picks.Picking p = picking;
        if (p == null) {
            p = new app.unichat.service.picks.Picking(svc, later, clock, toasts, work, this::takeReply, this::editing);
            if (stopped) p.stop(); // a session ended: picks that follow nothing
            picking = p;
        }
        return p;
    }

    private synchronized app.unichat.service.picks.@Nullable Picking madePicking() {
        return picking;
    }

    /** A chat's draft came from another computer ({@code was}: before): each window showing it puts it in its box. */
    public void draftCame(String chatId, String was, String now) {
        List<Box> boxes = new ArrayList<>();
        synchronized (windows) {
            windows.values().forEach(p -> boxes.add(p.box));
            held.values().forEach(p -> boxes.add(p.box));
        }
        for (Box b : boxes) b.ai().cameElsewhere(chatId, was, now);
    }

    /** {@code window}'s message box: the same one each time while it's kept. */
    public MessageBox box(String window) {
        return of(window);
    }

    Box of(String window) {
        Box b;
        synchronized (windows) {
            Parts p = parts(window);
            if (p == null) return made(window); // its session ended: kept nowhere
            b = p.box;
        }
        endForgotten();
        return b;
    }

    /** {@code window}'s box and the AI around it. */
    private Box made(String window) {
        Box b = new Box(svc, window, later, toasts, this::sending, work);
        b.useAi(new AiWriting(svc, window, b, places.apply(window), toasts, work, () -> replyWriters, () -> fixWriters));
        return b;
    }

    /** Tests and snapshots: what writes a draft from now. */
    public void useReplyWriter(java.util.function.Supplier<AiWriter> writers) {
        replyWriters = writers;
    }

    /** Tests and snapshots: what corrects the box (⌘O) from now. */
    public void useFixWriter(java.util.function.Supplier<AiWriter> writers) {
        fixWriters = writers;
    }

    /** {@code window}'s AI around its box: the same one each time while it's kept. */
    public app.unichat.api.Writing writing(String window) {
        WindowWriting w;
        synchronized (windows) {
            Parts p = parts(window);
            if (p == null) return new WindowWriting(svc, this::sending, made(window).ai());
            if (p.writing == null) p.writing = new WindowWriting(svc, this::sending, p.box.ai()); // its own box's
            w = p.writing;
        }
        endForgotten();
        return w;
    }

    /** The session's sending rules, its queue and its corrections after sending. */
    Sending sending() {
        return sending;
    }

    /** What {@code window}'s box answers in {@code chatId}, taken (a sticker or GIF sent now answers it). */
    public @Nullable String takeReply(String window, String chatId) {
        return of(window).takeReply(chatId);
    }

    /** Whether {@code window}'s box edits a message of {@code chatId}. */
    public boolean editing(String window, String chatId) {
        return of(window).editing(chatId);
    }

    /** {@code window} moved to {@code place}: its box follows the chat it shows. */
    public void moved(String window, Place place) {
        Parts p;
        synchronized (windows) {
            p = held.get(window);
            if (p == null) p = windows.get(window);
        }
        if (p != null) p.box.placed(place.chatId());
    }

    /** {@code window} went: what it typed stops, and its box goes. */
    public void gone(String window) {
        Parts p;
        WindowWriting w = null;
        WindowForwards f = null;
        synchronized (windows) {
            p = held.remove(window);
            if (p == null) p = windows.remove(window);
            if (p != null) {
                w = p.writing;
                f = p.forwards;
            }
        }
        if (p != null) p.end(w, f);
        app.unichat.service.picks.Picking picks = madePicking();
        if (picks != null) picks.gone(window);
    }

    /** The session ended: every box stops typing, and none is kept from now. */
    public void stop() {
        stopped = true;
        List<Parts> all;
        List<WindowWriting> ws = new ArrayList<>();
        List<WindowForwards> fs = new ArrayList<>();
        synchronized (windows) {
            all = new ArrayList<>(windows.values());
            all.addAll(held.values());
            windows.clear();
            held.clear();
            for (Parts p : all) {
                ws.add(p.writing);
                fs.add(p.forwards);
            }
        }
        for (int i = 0; i < all.size(); i++) all.get(i).end(ws.get(i), fs.get(i));
        endForgotten();
        jobs.end();
        app.unichat.service.picks.Picking p = madePicking();
        if (p != null) p.stop();
        sending.stop();
    }

    /** Tests and snapshots: what corrects texts (before and after they go) is {@code program} from now. */
    public void useCorrector(java.util.function.Supplier<app.unichat.api.AiProgram> program) {
        Sending s = sending();
        s.queue().useWriter(program);
        s.fixes().useWriter(program);
    }

    /** Snapshots: corrections that never answer, until they're stopped (what waits stays waiting). */
    public void correctNever() {
        useCorrector(() -> new app.unichat.api.AiProgram() {
            private final java.util.concurrent.CountDownLatch stopped = new java.util.concurrent.CountDownLatch(1);

            @Override public @Nullable String write(String prompt) {
                try {
                    stopped.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }

            @Override public void cancel() { stopped.countDown(); }
        });
    }

    /** Snapshots and tests: {@code text} waits in {@code chatId}'s queue to be corrected, as if sent with fixing before on. */
    public void queue(String chatId, String text) {
        sending().queue().submit(chatId, text, null);
    }

    /** Tests: whether {@code text} sent in {@code chatId} waits to be corrected after it went. */
    public boolean expectsFix(String chatId, String text) {
        return sending().fixes().expecting(chatId, text);
    }

    /** Tests: {@code chatId}'s messages changed, as the service would tell (what's expected corrected is looked for). */
    public void heardMessages(String chatId) {
        sending().fixes().messagesChanged(chatId);
    }

    /** Whether {@code window} has its parts kept now (tests). */
    boolean keeps(@Nullable String window) {
        synchronized (windows) {
            return held.containsKey(window) || windows.containsKey(window);
        }
    }
}
