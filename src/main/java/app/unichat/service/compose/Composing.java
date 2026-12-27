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
    private final Map<String, Box> boxes = BoundedMap.byUse(KEPT); // guarded by itself
    /** Each window's AI around its box, guarded by {@link #boxes}: one listener each, taken away as it goes. */
    private final Map<String, WindowWriting> writings = BoundedMap.byUse(KEPT);
    /** Each window's forwards, guarded by {@link #boxes}. */
    private final Map<String, WindowForwards> forwards = BoundedMap.byUse(KEPT);
    /** The session's forward going on, every window's bar. */
    private final ForwardJobs jobs;
    private volatile boolean stopped;
    /** What a text goes through before it's sent, made the first time a box sends. Guarded by this. */
    private @Nullable Sending sending;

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
    }

    /** {@code window}'s forwarding, deleting and capture sending: the same one each time while it's kept. */
    public app.unichat.api.Forwards forwards(String window) {
        if (stopped) return new WindowForwards(svc, window, toasts, jobs, work);
        synchronized (boxes) {
            return forwards.computeIfAbsent(window, w -> new WindowForwards(svc, w, toasts, jobs, work));
        }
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

    /** {@code window}'s message box: the same one each time while it's kept. */
    public MessageBox box(String window) {
        return of(window);
    }

    Box of(String window) {
        if (stopped) return made(window); // its session ended: kept nowhere
        synchronized (boxes) {
            return boxes.computeIfAbsent(window, this::made);
        }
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
        if (stopped) return new WindowWriting(svc, this::sending, of(window).ai());
        Box b = of(window);
        synchronized (boxes) {
            return writings.computeIfAbsent(window, w -> new WindowWriting(svc, this::sending, b.ai()));
        }
    }

    /** The session's sending rules, its queue and its corrections after sending. */
    synchronized Sending sending() {
        Sending s = sending;
        if (s == null) {
            s = new Sending(svc, toasts::tellAll);
            sending = s;
        }
        return s;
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
        Box b;
        synchronized (boxes) {
            b = boxes.get(window);
        }
        if (b != null) b.placed(place.chatId());
    }

    /** {@code window} went: what it typed stops, and its box goes. */
    public void gone(String window) {
        Box b;
        WindowWriting w;
        WindowForwards f;
        synchronized (boxes) {
            b = boxes.remove(window);
            w = writings.remove(window);
            f = forwards.remove(window);
        }
        if (b != null) b.gone();
        if (w != null) w.gone();
        if (f != null) f.gone();
        app.unichat.service.picks.Picking p = madePicking();
        if (p != null) p.gone(window);
    }

    /** The session ended: every box stops typing, and none is kept from now. */
    public void stop() {
        stopped = true;
        List<Box> all;
        List<WindowWriting> heard;
        List<WindowForwards> sheets;
        synchronized (boxes) {
            all = new ArrayList<>(boxes.values());
            heard = new ArrayList<>(writings.values());
            sheets = new ArrayList<>(forwards.values());
            boxes.clear();
            writings.clear();
            forwards.clear();
        }
        all.forEach(Box::gone);
        heard.forEach(WindowWriting::gone);
        sheets.forEach(WindowForwards::gone);
        jobs.end();
        app.unichat.service.picks.Picking p = madePicking();
        if (p != null) p.stop();
        Sending s;
        synchronized (this) {
            s = sending;
        }
        if (s != null) s.stop();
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

    /** Whether {@code window} has a box kept now (tests). */
    boolean keeps(@Nullable String window) {
        synchronized (boxes) {
            return boxes.containsKey(window);
        }
    }
}
