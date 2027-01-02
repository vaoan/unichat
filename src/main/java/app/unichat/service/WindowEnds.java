package app.unichat.service;

import app.unichat.api.WindowEnd;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Why each window went, said in the core's log as it goes: what the window told ({@link WindowEnd}), what the core
 * asked of it, the core ending, or that it said nothing, which for the Java window means its program crashed or was
 * killed (on Windows its program was gone once with nothing said anywhere). A line names only the kind of window and a
 * fixed reason, never an id a page chose nor anything of the person's.
 */
public final class WindowEnds {
    /** A window on this disk (the Java window, another program) gone without saying why. */
    static final String UNSAID_HERE = "without saying why: its program crashed, was killed or lost its link";
    /** A page gone, which never says why: closed, reloaded or cut off. */
    static final String UNSAID_PAGE = "without saying why: its page closed, reloaded or lost its link";

    /** The first reason each window told (or the core for it), until it goes; as many as the places kept. */
    private final Map<String, WindowEnd> told = app.unichat.support.BoundedMap.byAge(WindowStates.PLACES_KEPT);
    private final Consumer<String> log;
    /** The core is ending: a window that goes with nothing told goes because of it. */
    private volatile boolean coreEnding;

    /** {@code log}: where each line goes (the core's log: stderr, which {@code AppLog} keeps). */
    WindowEnds(Consumer<String> log) {
        this.log = log;
    }

    /** {@code window} is going because {@code why}; a reason told before stays the one said. */
    synchronized void told(String window, WindowEnd why) {
        told.putIfAbsent(window, why);
    }

    /** The core is ending from now on: every window still there goes because of it. */
    void coreEnds() {
        coreEnding = true;
    }

    /** {@code window} went ({@code here}: it is on this disk, a program, not a page): one line, and its reason forgotten. */
    void gone(String window, boolean here) {
        WindowEnd why;
        synchronized (this) {
            why = told.remove(window);
        }
        log.accept(line(why, who(window, here), here, coreEnding));
    }

    /** What the line calls {@code window}: its kind alone, never the id a page chose. */
    static String who(String window, boolean here) {
        if (JavaWindowOpener.ID.equals(window)) return "The Java window";
        return here ? "A window on this computer" : "A web window";
    }

    /** The line for {@code who} gone: told {@code why} (null: nothing), {@code here} or a page, while the core ends or not. */
    static String line(@Nullable WindowEnd why, String who, boolean here, boolean coreEnding) {
        WindowEnd said = why == null && coreEnding ? WindowEnd.CORE_GONE : why;
        if (said != null) return who + " went: " + said.why() + ".";
        return who + " went " + (here ? UNSAID_HERE : UNSAID_PAGE) + ".";
    }
}
