package app.unichat.web;

import app.unichat.support.DevTools;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;

/**
 * A test's view of one tab of {@link HeadlessChrome}: it opens pages, runs script, and acts as a person would (the
 * mouse, the keyboard, files dropped or chosen) through the browser's own input, not the page's script.
 */
public final class WebPage implements AutoCloseable {
    /** Keys by name, with what the browser needs to act on them. */
    private static final Map<String, Integer> KEY_CODES = Map.of("Enter", 13, "Escape", 27, "Tab", 9, "Backspace", 8,
            "ArrowUp", 38, "ArrowDown", 40, "ArrowLeft", 37, "ArrowRight", 39, "ContextMenu", 93);

    private final DevTools tab;
    private final DevTools browser;
    private final AtomicInteger ids = new AtomicInteger();

    WebPage(HttpClient http, String tabSocket, String browserSocket) throws IOException, InterruptedException {
        tab = DevTools.connect(http, tabSocket);
        browser = DevTools.connect(http, browserSocket);
        var _ = call(tab, "Runtime.enable", obj()); // its events arrive between the answers, and are passed over
        // What a page throws and nobody catches (or reports) ends any wait with it, instead of a wait to JUnit's limit.
        var _ = call(tab, "Page.enable", obj()); // a script for each new document needs the domain on
        var _ = call(tab, "Page.addScriptToEvaluateOnNewDocument", obj().put("source", """
                window.__failures = [];
                // What a script threw (an ErrorEvent); a picture or file that failed to load is the page's to handle (onError).
                addEventListener('error', e => { if (e instanceof ErrorEvent) __failures.push(String(e.error?.stack ?? e.message)); }, true);
                addEventListener('unhandledrejection', e => __failures.push(String(e.reason?.stack ?? e.reason)));"""));
    }

    private static ObjectNode obj() { return HeadlessChrome.JSON.createObjectNode(); }

    private JsonNode call(DevTools to, String method, ObjectNode params) throws IOException, InterruptedException {
        ObjectNode m = obj().put("id", ids.incrementAndGet()).put("method", method);
        m.set("params", params);
        JsonNode answer = HeadlessChrome.JSON.readTree(to.call(m.toString()));
        if (answer.has("error")) throw new IOException(method + ": " + answer.path("error"));
        return answer.path("result");
    }

    /** Runs {@code js} in each page this tab opens from now on, before the page's own scripts (to watch what it asks). */
    public void beforeEachLoad(String js) throws IOException, InterruptedException {
        var _ = call(tab, "Page.addScriptToEvaluateOnNewDocument", obj().put("source", js));
    }

    /** Opens {@code address} and gives back once it has loaded. */
    public void open(URI address) throws IOException, InterruptedException {
        var _ = call(tab, "Page.navigate", obj().put("url", address.toString()));
        String page = address.toString().split("#", 2)[0]; // a page may take its fragment out of the address bar
        waitFor("document.readyState === 'complete' && location.href.split('#')[0] === " + quote(page));
    }

    /** What {@code js} comes to (awaited if a promise), as text; null for null or undefined. */
    public @Nullable String eval(String js) throws IOException, InterruptedException {
        JsonNode r = call(tab, "Runtime.evaluate", obj().put("expression", js).put("returnByValue", true).put("awaitPromise", true));
        if (r.has("exceptionDetails")) throw new IOException("The page threw: " + r.path("exceptionDetails").path("exception").path("description").asText(r.path("exceptionDetails").toString()));
        JsonNode v = r.path("result").path("value");
        return v.isMissingNode() || v.isNull() ? null : v.isTextual() ? v.asText() : v.toString();
    }

    /** The text of the first element {@code selector} finds; null when none does. */
    public @Nullable String text(String selector) throws IOException, InterruptedException {
        return eval("document.querySelector(" + quote(selector) + ")?.textContent ?? null");
    }

    /** How long a condition may take before the wait says it never held: well under JUnit's limit for a whole test. */
    static final long NEVER_MS = 60_000;

    /**
     * Waits, in the page, until {@code condition} holds; a condition that throws ends the wait with what it threw. One
     * that never holds ends it after {@link #NEVER_MS} saying so and where the keyboard is: a wait that ran to JUnit's
     * limit said only "timed out" (WebMenusUiTest on CI, waiting for a menu's item to have the keyboard).
     */
    public void waitFor(String condition) throws IOException, InterruptedException {
        waitFor(condition, NEVER_MS);
    }

    void waitFor(String condition, long neverMs) throws IOException, InterruptedException {
        var _ = untilAnswered("", "((" + condition + ") ? true : null)", "'never held: ' + " + quote(condition)
                + " + '; the keyboard on ' + (document.activeElement ? document.activeElement.outerHTML.slice(0, 300) : 'nothing')", neverMs);
    }

    /**
     * What {@code answer} (a script expression, after {@code state}'s declarations) comes to, looked at once a frame
     * until it isn't null; what the page threw meanwhile ({@code __failures}) ends the wait with it, and {@code never}'s
     * text ends it after {@code neverMs}. Each look waits for a frame and then a moment, so two looks never read one frame;
     * a page in a tab behind another draws no frames (a duplicated tab's first one waited for good), so it looks again
     * after a while without one. Whichever comes first looks, once: a frame later than the while started a second round
     * of looks, doubling at each.
     */
    private String untilAnswered(String state, String answer, String never, long neverMs) throws IOException, InterruptedException {
        return Answered.text(eval("new Promise((done, failed) => { const until = Date.now() + " + neverMs + "; " + state
                + " const look = () => { try { if (window.__failures?.length) { failed(new Error(__failures.join('; '))); return; } "
                + "const got = " + answer + "; if (got !== null && got !== undefined) done(got); "
                + "else if (Date.now() > until) failed(new Error(" + never + ")); "
                + "else { let gone = false; const next = () => { if (!gone) { gone = true; look(); } }; "
                + "setTimeout(next, 100); requestAnimationFrame(() => setTimeout(next, 16)); } "
                + "} catch (e) { failed(e); } }; look(); })"));
    }

    /** What the tab shows now, as a PNG in {@code file} (to look at a change: never on the person's screen). */
    public void screenshot(Path file) throws IOException, InterruptedException {
        JsonNode r = call(tab, "Page.captureScreenshot", obj().put("format", "png"));
        java.nio.file.Files.write(file, java.util.Base64.getDecoder().decode(r.path("data").asText()));
    }

    /** Clicks the middle of the first element {@code selector} finds, with the mouse. */
    public void click(String selector) throws IOException, InterruptedException {
        pressOn(selector, "left", NEVER_MS);
    }

    /** Clicks the middle of the first element {@code selector} finds with the mouse's other button (its menu). */
    public void rightClick(String selector) throws IOException, InterruptedException {
        pressOn(selector, "right", NEVER_MS);
    }

    /**
     * Presses {@code selector}'s middle until the press lands on it. Its place is read in the page, and the browser
     * presses a moment later: what moved in between (the core's news redrawing a list) got the press instead, on CI's
     * Linux another row opened. A press landing elsewhere is swallowed before the page sees it ({@link #GUARD}) and
     * tried again where the element is now, until {@code neverMs} in all. A press that took the page elsewhere (a
     * reload: its answer is the new page's, or the evaluation cut by the navigation) was pressed: never pressed again.
     */
    private void pressOn(String selector, String button, long neverMs) throws IOException, InterruptedException {
        long until = System.nanoTime() + neverMs * 1_000_000;
        while (true) {
            double[] at = middle(selector, Math.max(0, (until - System.nanoTime()) / 1_000_000));
            var _ = eval(GUARD + "(" + quote(selector) + ")");
            press(at[0], at[1], button);
            if (!"false".equals(pressed())) return;
            if (System.nanoTime() > until) {
                var _ = eval("window.__unguard?.(); 0");
                throw new IOException("every press landed beside " + selector);
            }
        }
    }

    /** What the guard said of the last press: "true", "false", or null on a page it never was in. */
    private @Nullable String pressed() throws IOException, InterruptedException {
        try {
            return eval("window.__pressed ?? null");
        } catch (IOException cut) {
            if (String.valueOf(cut.getMessage()).contains("navigated")) return null;
            throw cut;
        }
    }

    /**
     * The next press's events, from the first one, go on only if it lands on (or inside) what the selector finds then;
     * else none reaches the page (no focus moved, no click). {@code __pressed} says which. The guard leaves once the
     * press is over: at its pointerup (a swallowed pointerdown leaves no mouseup), click or menu, or {@code __unguard}.
     */
    private static final String GUARD = "(selector => { const kinds = ['pointerdown', 'mousedown', 'pointerup', 'mouseup', "
            + "'click', 'auxclick', 'contextmenu']; window.__pressed = null; "
            + "const unguard = () => kinds.forEach(k => removeEventListener(k, guard, true)); window.__unguard = unguard; "
            + "const guard = ev => { if (window.__pressed === null) { "
            + "const e = document.querySelector(selector); window.__pressed = e !== null && (ev.target === e || e.contains(ev.target)); } "
            + "if (!window.__pressed) { ev.preventDefault(); ev.stopImmediatePropagation(); } "
            + "if (ev.type === 'pointerup' || ev.type === 'click' || ev.type === 'contextmenu') setTimeout(unguard, 0); }; "
            + "kinds.forEach(k => addEventListener(k, guard, true)); return 0; })";

    /** Clicks the page at {@code x}, {@code y} (in its viewport), whatever is there: a click outside what's open. */
    public void clickAt(double x, double y) throws IOException, InterruptedException {
        press(x, y, "left");
    }

    private void press(double x, double y, String button) throws IOException, InterruptedException {
        for (String type : List.of("mousePressed", "mouseReleased")) {
            var _ = call(tab, "Input.dispatchMouseEvent", obj().put("type", type).put("x", x).put("y", y)
                    .put("button", button).put("clickCount", 1));
        }
    }

    /** Puts the keyboard in the first element {@code selector} finds and types {@code text} there. */
    public void type(String selector, String text) throws IOException, InterruptedException {
        var _ = eval(element(selector) + ".focus()");
        var _ = call(tab, "Input.insertText", obj().put("text", text));
    }

    /** Presses and lets go of {@code key} ("Enter", "Escape", "Tab", an arrow, the menu key "ContextMenu", or one character). */
    public void key(String key) throws IOException, InterruptedException {
        key(key, false);
    }

    /** Presses {@code key} with Shift held ({@code shift}), as {@link #key(String)} does without. */
    public void key(String key, boolean shift) throws IOException, InterruptedException {
        Integer code = KEY_CODES.get(key);
        for (String type : List.of("keyDown", "keyUp")) {
            ObjectNode e = obj().put("type", type).put("key", key).put("modifiers", shift ? 8 : 0);
            if (code != null) e.put("windowsVirtualKeyCode", code).put("code", key);
            if (type.equals("keyDown") && ("Enter".equals(key) || key.length() == 1)) e.put("text", "Enter".equals(key) ? "\r" : key);
            var _ = call(tab, "Input.dispatchKeyEvent", e);
        }
    }

    /** Lets the page use {@code permission} ("notifications", "clipboardReadWrite", …) without asking. */
    public void grant(String permission) throws IOException, InterruptedException {
        ObjectNode p = obj().put("origin", Answered.text(eval("location.origin")));
        p.putArray("permissions").add(permission);
        var _ = call(browser, "Browser.grantPermissions", p);
    }

    /** The page sees motion reduced ({@code prefers-reduced-motion: reduce}), as the system's setting would say, or not. */
    public void reducedMotion(boolean reduced) throws IOException, InterruptedException {
        media("prefers-reduced-motion", reduced ? "reduce" : "no-preference");
    }

    /** The page sees the system's dark colours ({@code prefers-color-scheme: dark}), or its light ones. */
    public void darkScheme(boolean dark) throws IOException, InterruptedException {
        media("prefers-color-scheme", dark ? "dark" : "light");
    }

    /** The page sees the system's media feature {@code name} as {@code value} ({@code prefers-contrast: more}, {@code forced-colors: active}). */
    public void media(String name, String value) throws IOException, InterruptedException {
        ObjectNode p = obj();
        p.putArray("features").addObject().put("name", name).put("value", value);
        var _ = call(tab, "Emulation.setEmulatedMedia", p);
    }

    /** Drops {@code files} on the first element {@code selector} finds, as from the desktop. */
    public void dropFiles(String selector, List<Path> files) throws IOException, InterruptedException {
        double[] at = middle(selector, NEVER_MS);
        for (String type : List.of("dragEnter", "dragOver", "drop")) {
            ObjectNode data = obj().put("dragOperationsMask", 1);
            data.putArray("items");
            ArrayNode names = data.putArray("files");
            files.forEach(f -> names.add(f.toAbsolutePath().toString()));
            ObjectNode e = obj().put("type", type).put("x", at[0]).put("y", at[1]);
            e.set("data", data);
            var _ = call(tab, "Input.dispatchDragEvent", e);
        }
    }

    /** Chooses {@code files} in the file input {@code selector} finds, as its dialog would. */
    public void setFiles(String selector, List<Path> files) throws IOException, InterruptedException {
        JsonNode r = call(tab, "Runtime.evaluate", obj().put("expression", element(selector)));
        ObjectNode p = obj().put("objectId", r.path("result").path("objectId").asText());
        ArrayNode names = p.putArray("files");
        files.forEach(f -> names.add(f.toAbsolutePath().toString()));
        var _ = call(tab, "DOM.setFileInputFiles", p); // the browser fires the input's change itself
    }

    /**
     * Where to press {@code selector}: its middle, once it's in view (the mouse acts only inside the viewport, so it's
     * scrolled there as a person would, again whenever it leaves), has stayed where it is for two looks, and is what's
     * under that point. Read at once, a click on CI's slow Linux landed where the element had been or on what came over
     * it (a bar drawn above pushing the list down): another row opened, a menu or a sheet never did. It's found again at
     * each look: one drawn again meanwhile left the old one detached, read as standing still at 0,0 for good.
     */
    private double[] middle(String selector, long neverMs) throws IOException, InterruptedException {
        String q = quote(selector);
        JsonNode box = HeadlessChrome.JSON.readTree(untilAnswered("let seen = null, was = null, hit = null;", "(() => { "
                + "const e = document.querySelector(" + q + "); const shown = () => e.scrollIntoView({block: 'center', inline: 'center'}); "
                + "if (e !== seen) { seen = e; was = null; hit = null; if (e) shown(); } if (!e) return null; "
                + "const r = e.getBoundingClientRect(); const x = r.x + r.width / 2, y = r.y + r.height / 2; "
                + "if (x < 0 || y < 0 || x >= innerWidth || y >= innerHeight) { shown(); was = null; return null; } "
                + "hit = document.elementFromPoint(x, y); "
                + "const still = was !== null && was.x === r.x && was.y === r.y && was.width === r.width && was.height === r.height; "
                + "was = r; return still && hit !== null && (hit === e || e.contains(hit)) ? JSON.stringify([x, y]) : null; })()",
                "(seen ? 'never there to press: ' : 'nothing matches ') + " + q
                + " + '; under its middle ' + (hit ? hit.outerHTML.slice(0, 300) : 'nothing')", neverMs));
        return new double[] {box.get(0).asDouble(), box.get(1).asDouble()};
    }

    /** The element, or a throw that names the selector (so a wait or a click says what was missing). */
    private static String element(String selector) {
        return "(document.querySelector(" + quote(selector) + ") ?? (() => { throw new Error('nothing matches ' + "
                + quote(selector) + "); })())";
    }

    static String quote(String text) {
        return HeadlessChrome.JSON.getNodeFactory().textNode(text).toString();
    }

    @Override
    public void close() {
        tab.close();
        browser.close();
    }

    /** What a page answered that must be there. */
    private static final class Answered {
        static String text(@Nullable String s) throws IOException {
            if (s == null) throw new IOException("The page answered nothing");
            return s;
        }
    }
}
