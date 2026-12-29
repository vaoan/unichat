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

    /**
     * The browser's own Tab and Shift+Tab, each round {@code dialog}'s controls twice over, never leave it (an
     * aria-modal dialog keeps the keyboard), the keyboard starting on {@code start} inside it.
     */
    static void tabStaysIn(WebPage p, String dialog, String start) throws IOException, InterruptedException {
        var _ = p.eval("document.querySelector(" + quoted(start) + ").focus(); 0");
        String inside = "String(document.activeElement?.closest(" + quoted(dialog) + ") !== null)";
        int controls = app.unichat.Present.of(app.unichat.support.Numbers.intOf(app.unichat.Present.of(p.eval("String(document.querySelectorAll(" + quoted(dialog + " button:not(:disabled)")
                + ").length + document.querySelectorAll(" + quoted(dialog + " input:not(:disabled)") + ").length)"))));
        for (boolean back : new boolean[] {false, true}) {
            for (int i = 0; i < controls + 2; i++) {
                p.key("Tab", back);
                org.junit.jupiter.api.Assertions.assertEquals("true", p.eval(inside), (back ? "Shift+Tab " : "Tab ") + (i + 1) + " stays in " + dialog);
            }
        }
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

    /**
     * Run before the page's own scripts ({@link WebPage#beforeEachLoad}): {@code watch(role, method)} gives what the page
     * asks of that method: how many asks, how many on their way now and at most; while {@code holding}, each answer, as the
     * core gave it, waits on its way back until {@code release()} (the last held first with {@code release(true)}); with
     * {@code failNext}, the next one to come back fails. {@code heard[role]} counts the news the page heard from the role's
     * {@code onChanged}, each once the page's own handler ran. What the page reports is kept in {@code reported}; with
     * {@code expectingFailure}, it ends no wait (a failure the test makes), else it is reported on as always.
     */
    static final String WATCH = """
            {
            window.watched = {};
            window.heard = {};
            const told = {};
            window.watch = (role, method) => window.watched[role + '.' + method] = {asked: 0, now: 0, most: 0, held: [], holding: false, holdingAsked: false,
              failNext: false, release(lastFirst) { this.holding = false; const held = this.held.splice(0); (lastFirst ? held.reverse() : held).forEach(r => r()); }};
            window.reported = [];
            const report = window.reportError;
            window.reportError = e => { window.reported.push(String(e?.message ?? e)); if (!window.expectingFailure) report(e); };
            const real = window.fetch;
            window.fetch = async (url, init) => {
              let body = null;
              try { body = JSON.parse(String(init?.body ?? '')); } catch { /* not a call: the session, an upload */ }
              if (body?.method === 'onChanged' && body.args[0]?.callback) told[body.args[0].callback] = body.role;
              const w = body && window.watched[body.role + '.' + body.method];
              if (!w) return real(url, init);
              w.asked++; w.now++; w.most = Math.max(w.most, w.now);
              try {
                if (w.holdingAsked) await new Promise(r => w.held.push(r)); // held before it goes: the core answers it later
                const answer = await real(url, init);
                if (w.holding) await new Promise(r => w.held.push(r));
                if (w.failNext) { w.failNext = false; throw new Error('the list failed on its way'); }
                return answer;
              } finally { w.now--; }
            };
            const Events = window.EventSource;
            window.EventSource = class extends Events {
              constructor(...given) {
                super(...given);
                this.addEventListener('message', e => {
                  const role = told[JSON.parse(e.data).callback];
                  if (role) setTimeout(() => { window.heard[role] = (window.heard[role] ?? 0) + 1; });
                });
              }
            };
            }
            """;
}
