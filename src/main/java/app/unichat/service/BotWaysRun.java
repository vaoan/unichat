package app.unichat.service;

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
 * A network signed in through its bot, the secret first ({@link BotWays}: a cookie network's session, Discord's token),
 * then the bot's chat once it's sent. The secret goes from here to the bot; a window only ever sees labels. While the
 * person chooses, what the bot says waits; with nothing to choose, the bot's own way shows at once.
 */
final class BotWaysRun implements SignInRun {
    private final Consumer<SignIns.View> show;
    private final BotWays ways;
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
    /** The person's last ask for the window's own site: it opens for each new one ({@code SignIns.Embed.asked}). */
    private int asked; // guarded by this
    /** Chrome is open for the person to sign in: its waiting screen stays until it gives or closes. */
    private boolean chromeOpen;
    private String status = "";
    private SignIns.View screen = SignIns.View.NONE;
    /** Held from making a screen until it's shown: one made before the person's last move never lands after it. */
    private final Object showing = new Object();

    BotWaysRun(ChatService svc, Network n, Supplier<Instant> now, Consumer<SignIns.View> show, BotChatRun.Moves moves,
               BotWays ways, Executor work, LeftSignIns lefts) {
        this.show = show;
        this.ways = ways;
        this.work = work;
        this.text = new ViewText(n);
        this.bot = new BotChatRun(svc, n, now, this::fromBot, moves, lefts);
    }

    @Override
    public void begin() {
        String looking = ways.looking();
        synchronized (this) {
            choosing = !ways.choices().isEmpty(); // nothing to choose: the bot's own way
            ready = false;
            busy = false;
            embedOpen = false;
            chromeOpen = false;
            status = looking;
        }
        bot.begin();
        if (looking.isEmpty()) return;
        work.execute(() -> {
            ways.look();
            synchronized (this) {
                if (status.equals(looking)) status = "";
            }
            showChoices();
        });
    }

    /** What the bot's run shows: its chat waits while the person chooses; its start, failure and end show at once. */
    private void fromBot(SignIns.View v) {
        // Leaving holds the window's lock, which showing waits for: once left, nothing waits to show.
        if (isCancelled()) return;
        boolean ended;
        synchronized (showing) {
            boolean wait;
            synchronized (this) {
                if (cancelled) return;
                if (v.screen() == SignIns.Screen.BOT_CHAT) ready = true;
                wait = choosing && (v.screen() == SignIns.Screen.BOT_CHAT || v.screen() == SignIns.Screen.WORKING);
                if (!wait) screen = v;
                ended = v.screen() == SignIns.Screen.FAILED || v.screen() == SignIns.Screen.DONE;
                if (ended) {
                    choosing = false; // the login ended
                    chromeOpen = false;
                }
            }
            if (wait) showChoices();
            else show.accept(v);
        }
        if (ended) ways.stopChrome(); // a Chrome still open waits for nobody, its debugging port open
    }

    @Override
    public void choose(String id) {
        boolean mine;
        synchronized (this) {
            mine = choosing;
            if (mine && !claim(id)) return;
        }
        if (!mine) {
            if ("retry".equals(id)) {
                if (offered(id)) begin(); // from the start, choices first
            } else {
                bot.choose(id);
            }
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
                    asked = SignIns.Embed.nextAsk();
                    busy = false;
                }
                showChoices();
            }
            case "chrome" -> chrome();
            case CANCEL -> ways.stopChrome();
            default -> {
                Map<String, String> found = ways.found(id);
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
            boolean offered = screen.choices().stream().anyMatch(c -> c.look() == SignIns.Look.FILE && c.enabled());
            if (!choosing || busy || cancelled || !ready || !offered) return false;
            busy = true;
        }
        showChoices();
        work.execute(() -> {
            synchronized (this) {
                if (cancelled) { // left before it's read: never read, gone
                    app.unichat.support.UploadFolder.discard(file);
                    return;
                }
            }
            Map<String, String> values;
            try {
                values = ways.read(file);
            } catch (IllegalArgumentException none) {
                release(Objects.requireNonNullElse(none.getMessage(), ""));
                return;
            }
            send(values);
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
        send(ways.fromSite(values));
    }

    @Override
    public void cancel() {
        synchronized (this) {
            cancelled = true;
        }
        ways.cancel();
        bot.cancel();
    }

    private void chrome() {
        synchronized (this) {
            chromeOpen = true;
        }
        showChoices();
        ways.chrome((values, problem) -> {
            synchronized (this) {
                chromeOpen = false;
            }
            if (values == null) release(problem); // closed: the same choices again
            else send(values);
        });
    }

    /** The secret goes to the bot as its command; the bot's chat then waits for its answer. */
    private void send(Map<String, String> values) {
        synchronized (this) {
            if (cancelled) return; // left: the bot's login is cancelled, and the secret would stay in its chat
        }
        String command;
        try {
            command = ways.command(values);
        } catch (IllegalArgumentException refused) {
            release(Objects.requireNonNullElse(refused.getMessage(), ""));
            return;
        }
        var _ = bot.sendToBot(command, values.values()).whenComplete((ok, err) -> {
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
        showChoices();
    }

    private void showChoices() {
        synchronized (showing) {
            SignIns.View v;
            synchronized (this) {
                if (cancelled || !choosing) return;
                // An open site or Chrome stays on screen whatever else changes, until it gives or is closed.
                v = chromeOpen ? text.chromeWait() : ways.view(ready ? ways.choices() : List.of(), status, busy || !ready, embedOpen ? ways.embed().asked(asked) : null);
                screen = v;
            }
            show.accept(v);
        }
    }

    /** Whether {@code id} may be done now: on the screen, and nothing else on its way (but closing Chrome). */
    private boolean claim(String id) {
        if (cancelled || (!ready && !CANCEL.equals(id)) || !SignInRun.mayPress(id, screen, busy)) return false;
        busy = true; // closing Chrome finds it so already
        return true;
    }

    private synchronized boolean isChoosing() { return choosing; }

    /** Whether the screen shown offers {@code id}. */
    private synchronized boolean offered(String id) {
        return SignInRun.offers(screen, id);
    }

    private synchronized boolean isCancelled() { return cancelled; }
}
