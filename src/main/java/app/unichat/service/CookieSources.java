package app.unichat.service;

import app.unichat.api.BridgeCookies;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSession;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.CookieSpec;
import app.unichat.api.CookieTxtResult;
import app.unichat.api.SessionCookies;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.UploadFolder;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Where a cookie step's session comes from: a session the person's browsers have (offered as a label, its cookies kept
 * here), a cookies.txt, the window's own site when it can open one ({@link SignIns.Embed}), or Chrome run by the core.
 * A cookies.txt a window uploaded is deleted once read; one on the person's own disk never.
 */
final class CookieSources {
    /** What Chrome gave: the values, or none and why ("" when the person closed it). */
    @FunctionalInterface
    interface ChromeDone {
        void got(@Nullable Map<String, String> values, String problem);
    }

    private final Network n;
    private final BrowserSignIn browser;
    private final boolean embeds;
    private final Executor work;
    private volatile List<BrowserSession> sessions = List.of();
    /** Chromes closed because another took their place. */
    private final java.util.Set<BrowserSignIn.ChromeRun> replaced = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** The Chrome open, one at a time. */
    private final java.util.concurrent.atomic.AtomicReference<BrowserSignIn.@Nullable ChromeRun> chrome = new java.util.concurrent.atomic.AtomicReference<>();
    private volatile boolean cancelled;
    private volatile boolean looked;

    CookieSources(Network n, BrowserSignIn browser, boolean embeds, Executor work) {
        this.n = n;
        this.browser = browser;
        this.embeds = embeds;
        this.work = work;
    }

    /** Looks for the sessions the person's browsers have for {@code params} (none for a capture); blocking. */
    void look(BridgeSignIn.CookieParams params) {
        if (BridgeCookies.needsWindowCapture(params)) return;
        try {
            sessions = browser.findSessions(BridgeCookies.spec(n, params)).join();
        } catch (RuntimeException none) {
            sessions = List.of(); // where it can't look, it found nothing
        }
    }

    /** The ways to give the cookies: each session found, Chrome, the window's own site, a file. */
    List<SignIns.Choice> choices(BridgeSignIn.CookieParams params) {
        boolean capture = BridgeCookies.needsWindowCapture(params);
        boolean withChrome = browser.chromeFor(n) != null;
        List<SignIns.Choice> out = new ArrayList<>();
        if (!capture) {
            List<BrowserSession> found = sessions;
            for (int i = 0; i < found.size(); i++) {
                BrowserSession s = found.get(i);
                String title = s.profile() == null || s.profile().isBlank() ? I18n.t("login.pane.useMySession", s.browser())
                        : I18n.t("login.pane.useMySessionProfile", s.browser(), s.profile());
                out.add(choice("session:" + i, title, SignIns.Look.PRIMARY, title));
            }
        }
        if (withChrome) {
            out.add(choice("chrome", I18n.t("login.pane.signInChrome"), SignIns.Look.PRIMARY, I18n.t("login.pane.chromeA11y", n.displayName())));
        }
        if (embeds) {
            String title = !capture ? I18n.t("login.pane.signInHere")
                    : withChrome ? I18n.t("login.pane.emailPasswordHere") : I18n.t("login.pane.signInTo", n.displayName());
            out.add(choice("here", title, SignIns.Look.SECONDARY, I18n.t("login.pane.openWindowA11y", n.displayName())));
        }
        if (!capture) out.add(choice("file", I18n.t("login.cookieFile.choose"), SignIns.Look.FILE, I18n.t("login.cookieFile.choose")));
        return out;
    }

    /** What to read above the choices: how a capture goes, or that no session was found. */
    String note(BridgeSignIn.CookieParams params) {
        if (BridgeCookies.needsWindowCapture(params)) {
            if (browser.chromeFor(n) != null) return I18n.t("login.pane.chromeWhy", n.displayName());
            return embeds ? I18n.t("login.pane.captureWhy", n.displayName()) : "";
        }
        return sessions.isEmpty() ? I18n.t("login.pane.noOpenSession") : "";
    }

    /** The values of the session {@code choiceId} names, by the bridge's field ids; null for none. */
    @Nullable Map<String, String> values(BridgeSignIn.CookieParams params, String choiceId) {
        if (!choiceId.startsWith("session:")) return null;
        Integer i = app.unichat.support.Numbers.intOf(choiceId.substring("session:".length()));
        List<BrowserSession> found = sessions;
        if (i == null || i < 0 || i >= found.size()) return null;
        return BridgeCookies.values(params, found.get(i).cookies());
    }

    /** The site the window opens to sign in: its cookies, or what its pages send when the bridge needs that. */
    SignIns.Embed embed(BridgeSignIn.CookieParams params) {
        return new SignIns.Embed(BridgeCookies.needsWindowCapture(params) ? SignIns.Embed.Mode.CAPTURE : SignIns.Embed.Mode.COOKIES, n, params);
    }

    /** Reads {@code file} as a cookies.txt for {@code params}; an uploaded one is deleted, read well or not. Blocking. */
    CookieTxtResult read(BridgeSignIn.CookieParams params, Path file) {
        try {
            return browser.fromCookieTxt(file, spec(params));
        } finally {
            UploadFolder.discard(file);
        }
    }

    /** Signs in with Chrome, run on the core's work; {@code then} hears what it gave. */
    void chrome(BridgeSignIn.CookieParams params, ChromeDone then) {
        chrome(browser.chromeFor(n), params, then);
    }

    // The bot's path: what a cookie network signs in with, from the person's browsers, a file, Chrome or a site.

    /** Looks for the sessions the person's browsers have for {@code n}; blocking. */
    void lookForBot() {
        try {
            sessions = browser.findSessions(n).join();
        } catch (RuntimeException none) {
            sessions = List.of(); // where it can't look, it found nothing
        }
        looked = true;
    }

    /** The ways to give the bot a session: each found, the window's own site or else Chrome, a file, or pasting it. */
    List<SignIns.Choice> botChoices() {
        List<SignIns.Choice> out = new ArrayList<>();
        List<BrowserSession> found = sessions;
        for (int i = 0; i < found.size(); i++) {
            String title = SignInTexts.sessionLabel(n.displayName(), found.get(i));
            out.add(choice("session:" + i, title, SignIns.Look.PRIMARY, title));
        }
        if (embeds) {
            out.add(choice("here", I18n.t("login.cookies.otherAccount"), SignIns.Look.SECONDARY, I18n.t("login.pane.openWindowA11y", n.displayName())));
        } else if (chromeInstalled()) {
            out.add(chromeChoice());
        }
        out.add(choice("file", I18n.t("login.cookieFile.choose"), SignIns.Look.FILE, I18n.t("login.cookieFile.choose")));
        out.add(choice("paste", I18n.t("login.cookies.paste"), SignIns.Look.LINK, I18n.t("login.cookies.paste")));
        return out;
    }

    /** What to read above them: that the Mac may ask, and that no session was found once looked. */
    String botNote() {
        List<String> notes = new ArrayList<>();
        if (app.unichat.support.Os.mac()) notes.add(I18n.t("login.cookies.macNotice"));
        if (looked && sessions.isEmpty()) notes.add(I18n.t("login.cookies.noneFound"));
        return String.join(" ", notes);
    }

    /** Whether the person's browsers were looked in yet. */
    boolean looked() { return looked; }

    /** The cookies of the session {@code choiceId} names; null for none. */
    @Nullable SessionCookies session(String choiceId) {
        if (!choiceId.startsWith("session:")) return null;
        Integer i = app.unichat.support.Numbers.intOf(choiceId.substring("session:".length()));
        List<BrowserSession> found = sessions;
        return i == null || i < 0 || i >= found.size() ? null : found.get(i).cookies();
    }

    /** The window's own site, for the network's cookies. */
    SignIns.Embed botEmbed() {
        return new SignIns.Embed(SignIns.Embed.Mode.COOKIES, n, null);
    }

    /** Reads {@code file} as {@code n}'s cookies.txt; an uploaded one is deleted, read well or not. Blocking. */
    CookieTxtResult readForBot(Path file) {
        try {
            return browser.fromCookieTxt(file, n);
        } finally {
            UploadFolder.discard(file);
        }
    }

    /** Signs in to {@code n} with the Chrome on this computer, for {@code params}; {@code then} hears the values, by name. */
    void chromeForBot(BridgeSignIn.CookieParams params, ChromeDone then) {
        chrome(browser.installedChrome(), params, then);
    }

    /** The network signed in to. */
    Network network() { return n; }

    /** Whether the window can open the network's site inside itself. */
    boolean embeds() { return embeds; }

    /** Whether this computer has a Chrome to sign in with. */
    boolean chromeInstalled() { return browser.installedChrome() != null; }

    /** Signing in with that Chrome, as a choice. */
    SignIns.Choice chromeChoice() {
        return choice("chrome", I18n.t("login.pane.signInChrome"), SignIns.Look.PRIMARY, I18n.t("login.pane.chromeA11y", n.displayName()));
    }

    private void chrome(@Nullable Path at, BridgeSignIn.CookieParams params, ChromeDone then) {
        if (at == null || cancelled) {
            then.got(null, "");
            return;
        }
        BrowserSignIn.ChromeRun run = browser.chrome(n, params, at);
        BrowserSignIn.ChromeRun was = chrome.getAndSet(run);
        if (was != null) { // never two: the one before would stay open with its debugging port
            replaced.add(was);
            was.cancel();
        }
        if (cancelled) { // left while it was made ready: it never starts
            chrome.compareAndSet(run, null);
            then.got(null, "");
            return;
        }
        work.execute(() -> {
            Map<String, String> values = null;
            String problem = "";
            try {
                values = run.run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                problem = Errors.shown(e);
            }
            chrome.compareAndSet(run, null);
            if (replaced.remove(run)) return; // another took its place: what it says is no one's news
            then.got(cancelled ? null : values, problem);
        });
    }

    /** Chrome, if it is open, closes now. */
    void stopChrome() {
        BrowserSignIn.ChromeRun run = chrome.getAndSet(null);
        if (run != null) run.cancel();
    }

    /** The person left: Chrome closes now, and nothing after this gives values. */
    void cancel() {
        cancelled = true;
        stopChrome();
    }

    private CookieSpec spec(BridgeSignIn.CookieParams params) {
        return BridgeCookies.spec(n, params);
    }

    private static SignIns.Choice choice(String id, String title, SignIns.Look look, String a11y) {
        return new SignIns.Choice(id, title, "", look, true, false, "", a11y, "");
    }
}
