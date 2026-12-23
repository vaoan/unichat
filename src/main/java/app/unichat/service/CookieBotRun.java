package app.unichat.service;

import app.unichat.api.CookieSpec;
import app.unichat.api.CookieTxtResult;
import app.unichat.api.SessionCookies;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A cookie network signed in through its bot: first where the session comes from (one the person's browsers have, the
 * window's own site, Chrome, a cookies.txt, or pasting it), then the bot's chat once it's sent. The cookies go from here
 * to the bot; a window only ever sees their labels. While the person chooses, what the bot says waits.
 */
final class CookieBotRun implements SignInRun {
    private final Network n;
    private final Consumer<SignIns.View> show;
    private final CookieSources sources;
    private final Executor work;
    private final ViewText text;
    private final BotChatRun bot;
    /** The person is choosing where the session comes from: the bot's own screens wait. */
    private boolean choosing = true;
    /** The bot's chat is ready for what's chosen. */
    private boolean ready;
    private boolean busy;
    private boolean cancelled;
    private boolean embedOpen;
    private String status = "";
    private SignIns.View screen = SignIns.View.NONE;
    /** Held from making a screen until it's shown: one made before the person's last move never lands after it. */
    private final Object showing = new Object();

    CookieBotRun(ChatService svc, Network n, Supplier<Instant> now, Consumer<SignIns.View> show, BotChatRun.Moves moves,
                 CookieSources sources, Executor work) {
        this.n = n;
        this.show = show;
        this.sources = sources;
        this.work = work;
        this.text = new ViewText(n);
        this.bot = new BotChatRun(svc, n, now, this::fromBot, moves);
    }

    @Override
    public void begin() {
        synchronized (this) {
            choosing = true;
            ready = false;
            busy = false;
            embedOpen = false;
            status = I18n.t("login.cookies.searching", n.displayName());
        }
        bot.begin();
        work.execute(() -> {
            sources.lookForBot();
            synchronized (this) {
                if (status.equals(I18n.t("login.cookies.searching", n.displayName()))) status = "";
            }
            showChoices(null);
        });
    }

    /** What the bot's run shows: its chat waits while the person chooses; its start, failure and end show at once. */
    private void fromBot(SignIns.View v) {
        // Leaving holds the window's lock, which showing waits for: once left, nothing waits to show.
        if (isCancelled()) return;
        synchronized (showing) {
            boolean wait;
            synchronized (this) {
                if (cancelled) return;
                if (v.screen() == SignIns.Screen.BOT_CHAT) ready = true;
                wait = choosing && (v.screen() == SignIns.Screen.BOT_CHAT || v.screen() == SignIns.Screen.WORKING);
                if (!wait) screen = v;
                if (v.screen() == SignIns.Screen.FAILED || v.screen() == SignIns.Screen.DONE) choosing = false; // the login ended
            }
            if (wait) showChoices(null);
            else show.accept(v);
        }
    }

    @Override
    public void choose(String id) {
        boolean mine;
        synchronized (this) {
            mine = choosing;
            if (mine && !claim(id)) return;
        }
        if (!mine) {
            if ("retry".equals(id)) begin(); // from the start, choices first
            else bot.choose(id);
            return;
        }
        switch (id) {
            case "paste" -> {
                synchronized (this) {
                    choosing = false;
                    busy = false;
                }
                bot.paste();
            }
            case "here" -> {
                synchronized (this) {
                    embedOpen = true;
                    busy = false;
                }
                showChoices(sources.botEmbed());
            }
            case "chrome" -> chrome();
            case "cancel" -> sources.stopChrome();
            default -> {
                SessionCookies found = sources.session(id);
                if (found == null) release(null);
                else send(found);
            }
        }
    }

    @Override
    public void submit(Map<String, String> values) {
        if (!isChoosing()) bot.submit(values);
    }

    @Override
    public boolean useCookieFile(Path file) {
        synchronized (this) {
            if (!choosing || busy || cancelled || !ready) return false;
            busy = true;
        }
        showChoices(null);
        work.execute(() -> {
            CookieTxtResult r = sources.readForBot(file);
            SessionCookies cookies = r.cookies();
            if (r.kind() == CookieTxtResult.Kind.OK && cookies != null) send(cookies);
            else release(r.kind() == CookieTxtResult.Kind.MISSING ? SignInTexts.missingMessage(n, r.missing())
                    : Objects.requireNonNullElse(r.message(), ""));
        });
        return true;
    }

    @Override
    public void captured(Map<String, String> values) {
        synchronized (this) {
            if (!choosing || !embedOpen || busy || cancelled) return; // nothing was opened to give these
            embedOpen = false;
            busy = true;
        }
        send(CookieSpec.forNetwork(n).select(values));
    }

    @Override
    public void cancel() {
        synchronized (this) {
            cancelled = true;
        }
        sources.cancel();
        bot.cancel();
    }

    private void chrome() {
        synchronized (showing) {
            show.accept(text.chromeWait());
        }
        sources.chromeForBot((values, problem) -> {
            if (values == null) release(problem); // closed: the same choices again
            else send(new SessionCookies(n, values));
        });
    }

    /** The session goes to the bot as its cookies command; the bot's chat then waits for its answer. */
    private void send(SessionCookies cookies) {
        String command;
        try {
            command = BotCommands.cookies(cookies);
        } catch (IllegalArgumentException refused) {
            release(Objects.requireNonNullElse(refused.getMessage(), ""));
            return;
        }
        var _ = bot.sendToBot(command).whenComplete((ok, err) -> {
            if (err != null) {
                release(I18n.t("login.sendFailed", Errors.shown(err)));
                return;
            }
            synchronized (this) {
                if (cancelled) return;
                choosing = false;
                busy = false;
            }
            bot.sent();
        });
    }

    /** Nothing is on its way any more: the choices again, saying {@code why} when there's something to say. */
    private void release(@Nullable String why) {
        synchronized (this) {
            busy = false;
            if (why != null) status = why;
        }
        showChoices(null);
    }

    private void showChoices(SignIns.@Nullable Embed embed) {
        synchronized (showing) {
            SignIns.View v;
            synchronized (this) {
                if (cancelled || !choosing) return;
                v = text.botCookies(sources.botNote(), ready ? sources.botChoices() : List.of(), status, busy || !ready, embed);
                screen = v;
            }
            show.accept(v);
        }
    }

    /** Whether {@code id} may be done now: on the screen, and nothing else on its way (but closing Chrome). */
    private boolean claim(String id) {
        if (cancelled) return false;
        if ("cancel".equals(id)) return busy;
        if (busy || !ready || screen.choices().stream().noneMatch(c -> c.id().equals(id) && c.enabled())) return false;
        busy = true;
        return true;
    }

    private synchronized boolean isChoosing() { return choosing; }

    private synchronized boolean isCancelled() { return cancelled; }
}
