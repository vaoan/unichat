package app.unichat.ui;

import app.unichat.api.WindowState;
import app.unichat.service.WindowStates;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * This window's place as the core keeps it ({@link WindowState}): what the window tells it as the person moves (the
 * list, its search, network, folder and server, the chat open, a chat's draft, where a chat was read, the focus), and what a view built again reads
 * back. The window keeps none of it itself. What it tells goes in order on a thread of its own, never on the FX thread:
 * a window alone speaks to its core over the wire. Until a draft has gone it's read from here, so the box never shows an
 * older one.
 */
public final class KeptPlace {
    /** One queue for the whole window, so what it told comes in the order told, whichever view told it. */
    private static final ExecutorService OUT = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "window-place");
        t.setDaemon(true);
        return t;
    });

    /** Where the core keeps this window; a place made alone takes its own window's once its roles are made. */
    private volatile WindowState state;
    /** Made by {@link #alone}: its place becomes its roles' window's, so the core and the window keep the same drafts. */
    private boolean alone; // guarded by this
    /** The window's focus as followed, until the view goes (the stage outlives it). */
    private javafx.beans.value.@Nullable ObservableValue<Boolean> focus;
    private final javafx.beans.value.ChangeListener<Boolean> onFocus = (o, was, focused) -> tell(s -> s.focus(focused));
    /** What hears each move the core took. */
    private volatile Runnable moved = () -> { };
    /** Drafts told and not yet taken by the core, by chat. */
    private final Map<String, String> unsent = new HashMap<>();

    /** The window's other roles in the core (its message box…); for a place made alone, made the first time a part asks. */
    private app.unichat.api.@Nullable WindowRoles roles; // guarded by this

    public KeptPlace(WindowState state) {
        this.state = state;
    }

    /** The place of the window whose roles are {@code roles}, which its views reach through {@link #roles(ChatService)}. */
    public KeptPlace(app.unichat.api.WindowRoles roles) {
        this.state = roles.place();
        this.roles = roles;
    }

    /**
     * The window's roles in the core; for a place made alone (a test's part), {@code svc}'s for a window of its own, the
     * same for every part that asks, so its message box and its AI are one window's.
     */
    public synchronized app.unichat.api.WindowRoles roles(app.unichat.service.ChatService svc) {
        app.unichat.api.WindowRoles r = roles;
        if (r == null) {
            r = app.unichat.service.WindowViews.ofItsOwn(svc).roles("alone-" + java.util.UUID.randomUUID());
            roles = r;
            if (alone) state = r.place(); // what the core writes there (an AI draft for a chat left) is what the box reads
        }
        return r;
    }

    /** A place kept nowhere but in memory, for a part built alone (a test's message box). */
    public static KeptPlace alone() {
        KeptPlace p = new KeptPlace(WindowStates.inMemory().of("alone"));
        synchronized (p) {
            p.alone = true;
        }
        return p;
    }

    /** Tells the core, after everything told before. A core that can't hear it (gone) is said on stderr. */
    void tell(Consumer<WindowState> told) {
        Redraws.ask(); // a test's FxWait.settled waits for the core to have heard it too
        OUT.execute(() -> { // the queue is never shut down: every task runs
            try {
                told.accept(state);
            } catch (RuntimeException e) {
                System.err.println("The window's place not told: " + e);
            } finally {
                Redraws.done();
            }
        });
    }

    /**
     * Returns once the core has heard everything any view told so far: a view going lets the next one read what it left,
     * and quitting waits for it (the queue's thread doesn't outlive the program).
     */
    public static void flush() {
        try {
            OUT.submit(() -> { }).get();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Where the core keeps this window now: what a view built again reads to put itself back. */
    public WindowState.Place place() {
        return state.place();
    }

    /**
     * The person moved the window ({@code m}: a list, a network, a folder or server, a sheet): told to the core after
     * everything told before, then the view hears it ({@link #onMoved}) and draws the core's place.
     */
    public void move(Consumer<WindowState> m) {
        tell(s -> {
            m.accept(s);
            moved.run();
        });
    }

    /** The same for a call to another of the window's roles ({@code call}: the chat list's choices). */
    public void ask(Runnable call) {
        move(s -> call.run());
    }

    /** The same for a call that doesn't move the window ({@code call}: new chat's search), so nothing is drawn again for it. */
    public void call(Runnable call) {
        tell(s -> call.run());
    }

    /** What hears each move once the core has it (the view draws it again); counted for tests by the queue. */
    public void onMoved(Runnable heard) {
        moved = heard;
    }

    /** What was written in {@code chatId} and not sent; "" for nothing. */
    public String draft(String chatId) {
        synchronized (unsent) {
            String told = unsent.get(chatId);
            if (told != null) return told;
        }
        return state.draft(chatId);
    }

    /**
     * {@code text} is {@code chatId}'s draft now; "" lets it go. One write per chat waits in the queue at a time and takes
     * the latest when it goes, so typing faster than the core answers sends the last text, never each one in turn.
     */
    public void setDraft(String chatId, String text) {
        boolean waiting;
        synchronized (unsent) {
            waiting = unsent.containsKey(chatId);
            unsent.put(chatId, text);
        }
        if (!waiting) tell(s -> sendDraft(s, chatId));
    }

    /** Sends {@code chatId}'s latest draft until what the core has is the latest (more may be typed while it goes). */
    private void sendDraft(WindowState s, String chatId) {
        while (true) {
            String latest;
            synchronized (unsent) {
                latest = unsent.get(chatId);
            }
            if (latest == null) return;
            try {
                s.setDraft(chatId, latest);
            } catch (RuntimeException failed) {
                // Nothing goes on sending it: the chat waits for no one, and the next text told queues again.
                synchronized (unsent) {
                    unsent.remove(chatId);
                }
                System.err.println("The window's place not told: " + failed);
                return;
            }
            synchronized (unsent) {
                if (latest.equals(unsent.get(chatId))) unsent.remove(chatId); // the core has the latest
            }
        }
    }

    /** Whether the window is on screen (shown and not minimised): the core knows by it whether anyone sees Unichat. */
    public void shown(boolean shown) {
        tell(s -> s.shown(shown));
    }

    /** Where opening {@code chatId} starts ({@link WindowState#openedAt}): a message's id, or "" for its newest. */
    public String openedAt(String chatId) {
        return state.openedAt(chatId);
    }

    /** {@code chatId} was left reading {@code messageId} at the top ("" at its newest). */
    public void scrolledTo(String chatId, String messageId) {
        tell(s -> s.scrolledTo(chatId, messageId));
    }

    /**
     * Puts {@code view} where the core kept this window (its list put itself back when it was built): the chat open if
     * this session has it (a demo's chat in the real session, or one gone meanwhile, opens nothing and says nothing),
     * its draft in the box and the message it was read at; then tells the core each move. The Java window shows no notices itself: the
     * computer does.
     */
    void restore(MainView view, javafx.beans.value.ObservableValue<Boolean> focused) {
        String chat = state.place().chatId();
        if (chat != null) {
            view.showChat(chat); // the place has it already: the window draws it (its first list drawn may have)
            String at = state.scrolled(chat);
            if (!at.isEmpty() && chat.equals(view.currentChatId())) view.thread().showFromTop(at);
        }
        followFocus(focused);
    }

    /** Tells the core the window's focus now and as it changes; the Java window shows no notices itself. */
    void followFocus(javafx.beans.value.ObservableValue<Boolean> focused) {
        boolean now = focused.getValue();
        tell(s -> {
            s.canNotify(false);
            s.focus(now);
        });
        focused.addListener(onFocus);
        focus = focused;
    }

    /** The view goes: it no longer has the focus (the window outlives it), and the next one reads what this one told. */
    void leave() {
        javafx.beans.value.ObservableValue<Boolean> f = focus;
        if (f != null) f.removeListener(onFocus);
        focus = null;
        tell(s -> s.focus(false));
        flush();
    }
}
