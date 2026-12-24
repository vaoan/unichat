package app.unichat.web;

import app.unichat.CoreAlone;

import java.io.IOException;
import java.net.URI;

/** The steps every web window test takes: the page opened on a core, waits on what it shows, text quoted for the page. */
final class WebSteps {
    private WebSteps() {}

    /** The page's address with a fresh code, answers checked against the contract. */
    static URI page(CoreAlone core) {
        return URI.create(core.address() + "?check#" + core.oneTimeCode());
    }

    /** The rows of the list that are chats (not a server, a folder, one to add or join). */
    static final String CHAT_ROW = ".rows .row[data-kind=CHAT]";
    /** The page shows its list. */
    static final String LISTED = "document.querySelectorAll('" + CHAT_ROW + "').length > 0";

    /** The page opened and drawn, its chats listed. */
    static void ready(WebPage p, CoreAlone core) throws IOException, InterruptedException {
        p.open(page(core));
        p.waitFor(LISTED);
    }

    /** The chats of {@code svc} the inbox lists as rows of their own, in its order. */
    static java.util.List<app.unichat.model.Chat> inboxChats(app.unichat.service.ChatService svc) {
        return app.unichat.service.InboxRows.build(svc.chats(), app.unichat.service.ChatFilter.DEFAULT, java.util.Map.of()).rows()
                .stream().filter(c -> !c.space()).toList();
    }

    /** The id the page speaks to the core as. */
    static String windowId(WebPage p) throws IOException, InterruptedException {
        return app.unichat.Present.of(p.eval("import('./client.js').then(m => m.windowId)"));
    }

    /** Waits until the page has no call on its way to the core. */
    static void settled(WebPage p) throws IOException, InterruptedException {
        p.waitFor("document.documentElement.dataset.calls === '0'");
    }

    static String quoted(String text) { return WebPage.quote(text); }

    /** Waits for {@code condition}, or ends with the error the page shows (a sign-in refused, a call failed). */
    static void until(WebPage p, String condition) throws IOException, InterruptedException {
        p.waitFor("(() => { const e = document.getElementById('error'); if (e) throw new Error('the page says: ' + e.textContent); return "
                + condition + "; })()");
    }
}
