package app.unichat.service.pages;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** One window's steps, a page's at a time: a step begun replaces the one before, and every step ended is wiped. */
public final class Steps {
    private final Map<String, Step> byPage = new HashMap<>();

    /** The step page {@code pageId} shows, or null for the page itself. */
    public synchronized @Nullable Step step(String pageId) { return byPage.get(pageId); }

    /** Page {@code pageId} shows {@code s} from now. */
    public synchronized void begin(String pageId, Step s) {
        Step before = byPage.put(pageId, s);
        if (before != null && before != s) before.wipe();
    }

    /** Page {@code pageId} shows itself again. */
    public synchronized void end(String pageId) {
        Step before = byPage.remove(pageId);
        if (before != null) before.wipe();
    }

    /** Every step ends (the window went to another page, or the session ended). */
    public synchronized void clear() {
        byPage.values().forEach(Step::wipe);
        byPage.clear();
    }
}
