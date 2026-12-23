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

    /** The page opened and drawn, its chats listed. */
    static void ready(WebPage p, CoreAlone core) throws IOException, InterruptedException {
        p.open(page(core));
        p.waitFor("document.querySelectorAll('.chats .chat').length > 0");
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
