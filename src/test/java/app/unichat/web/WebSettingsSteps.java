package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.service.WindowViews;

import java.io.IOException;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;

/** The steps of a web settings test: the page opened on a settings page, an item's selector, the window's id. */
final class WebSettingsSteps {
    private WebSettingsSteps() {}

    /** The page opened and drawn, then settings shown on {@code page} by the core, as a gear or a link would. */
    static void open(WebPage p, CoreAlone core, WindowViews views, String page) throws IOException, InterruptedException {
        ready(p, core);
        views.settings(windowId(p)).show(page);
        p.waitFor("document.querySelector('#settings')?.dataset.page === " + quoted(page));
    }

    /** Marks the page as it is now: {@link #untilReloaded} waits for another. */
    static void markPage(WebPage p) throws IOException, InterruptedException {
        var _ = p.eval("window.marked = true; 0");
    }

    /** Waits for a page loaded since {@link #markPage}, where {@code condition} holds; a wait cut by the reload goes on. */
    static void untilReloaded(WebPage p, String condition) throws IOException, InterruptedException {
        while (true) {
            try {
                p.waitFor("!window.marked && " + condition);
                return;
            } catch (IOException cut) {
                if (!String.valueOf(cut.getMessage()).contains("navigated")) throw cut;
            }
        }
    }

    /** The selector of item {@code id}'s row. */
    static String item(String id) { return "[data-item=" + quoted(id) + "]"; }

    /** The same, as a script's element. */
    static String itemQuery(String id) { return "document.querySelector(" + quoted(item(id)) + ")"; }

    /** The id the page speaks to the core as. */
    static String windowId(WebPage p) throws IOException, InterruptedException {
        return Present.of(p.eval("import('./client.js').then(m => m.windowId)"));
    }
}
