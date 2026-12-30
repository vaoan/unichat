package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.service.pages.Drawn;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * One window's sign-in, while its sheet is the settings' {@code addAccount} page: the picker, or one network's way in
 * ({@link SignInPlans}) run as a {@link SignInRun}. A run that was left never shows anything again.
 */
final class WindowSignIns {
    private final String window;
    private final SignInWindows all;
    private @Nullable Network network;
    private boolean picking;
    private @Nullable SignInRun run;
    /** Which run may show: each new one, or leaving, makes the last one's screens stale. */
    private int turn;
    private SignIns.View view = SignIns.View.NONE;
    /** What the window's own site has shown, for the site the view asks for. */
    private final SiteWatch site;

    WindowSignIns(String window, SignInWindows all) {
        this.window = window;
        this.all = all;
        this.site = new SiteWatch(all.later(), this::captured);
    }

    /** The screen now: the picker made as it's asked (the language, networks and accounts as they are), else the run's. */
    SignIns.View view() {
        synchronized (this) {
            if (!picking) return view;
        }
        return PickerView.of(all.service());
    }

    /** The window's sheet is the picker ({@code n} null) or {@code n}'s way in: it goes on if it already is. */
    void enter(@Nullable Network n) {
        SignInRun begun;
        @Nullable SignInRun was;
        String first = n == null ? null : all.takeFirstFlow(window, n); // asked for this move only, whatever it starts
        synchronized (this) {
            if (n == null ? picking : n == network && run != null) return;
            was = stop();
            picking = n == null;
            network = n;
            if (n == null) {
                view = SignIns.View.NONE; // the picker is made as it's asked (view)
                begun = null;
            } else {
                begun = runOf(all.plan(n), n, turn, first);
                run = begun;
            }
        }
        site.stop(); // a wait for the last site's headers never hands its values to the next run
        cancel(was);
        if (begun != null) begun.begin();
        else all.tell(window);
    }

    void choose(String id) {
        SignInRun now;
        Network chosen = null;
        boolean fromPicker;
        synchronized (this) {
            now = run;
            fromPicker = picking;
        }
        if (fromPicker && id.startsWith("network:")) {
            chosen = view().choices().stream().filter(c -> c.id().equals(id) && c.enabled()).findFirst()
                    .map(c -> Network.valueOf(id.substring("network:".length()))).orElse(null);
        }
        if (chosen != null) all.show(window, chosen);
        else if (now != null) now.choose(id);
    }

    void submit(Map<String, String> values) {
        SignInRun now = current();
        if (now != null) now.submit(values);
    }

    /** The file goes to the step that asked for one; an upload no step took is deleted at once. */
    void useCookieFile(Path file) {
        SignInRun now = current();
        if (now == null || !now.useCookieFile(file)) app.unichat.support.UploadFolder.discard(file);
    }

    /** A drawn item set ({@code SignIns.View.keys}); refused with nothing running. */
    void set(String itemId, String value) {
        running().set(itemId, value);
    }

    /** A drawn item pressed; refused with nothing running. */
    CompletableFuture<String> press(String itemId, String option) {
        return running().press(itemId, option);
    }

    private void captured(Map<String, String> values) {
        SignInRun now = current();
        if (now != null) now.captured(values);
    }

    /** What the window's own site shows: true once it gave what's needed, or no screen asks for a site any more. */
    boolean seen(SignIns.Seen seen) {
        SignIns.Embed embed = view().embed();
        return embed == null || site.seen(embed, seen);
    }

    /** From the picker to the accounts page; from a network's screens to the picker. */
    void back() {
        boolean fromPicker;
        synchronized (this) {
            fromPicker = picking;
        }
        if (fromPicker) accounts();
        else all.show(window, null);
    }

    /** The window left the sheet: the run stops and the window is told there's nothing to show. */
    void end() {
        @Nullable SignInRun was;
        synchronized (this) {
            was = stop();
            picking = false;
            network = null;
            view = SignIns.View.NONE;
        }
        site.stop();
        cancel(was);
        all.tell(window);
    }

    private synchronized @Nullable SignInRun current() { return run; }

    private SignInRun running() {
        SignInRun now = current();
        if (now == null) throw Drawn.gone();
        return now;
    }

    /**
     * Makes the run's screens stale and hands it back, to be cancelled once this lock is let go: a run shows under its
     * own lock, which then takes this one, so cancelling here would wait for it while it waits for this.
     */
    private @Nullable SignInRun stop() {
        turn++;
        SignInRun was = run;
        run = null;
        return was;
    }

    private static void cancel(@Nullable SignInRun was) {
        if (was != null) was.cancel();
    }

    /** Shows a view of the run started on {@code at}, unless another has started or the window left since. */
    private Consumer<SignIns.View> shower(int at) {
        return v -> {
            synchronized (this) {
                if (turn != at) return;
                view = v;
            }
            all.tell(window);
        };
    }

    /**
     * {@code n}'s way in by {@code plan}, started on turn {@code at}: it shows, and goes on another way, only on its turn. A
     * bridge's own sign-in goes straight to {@code first} when it offers that flow (null: the choice).
     */
    private SignInRun runOf(SignInPlans.Plan plan, Network n, int at, @Nullable String first) {
        Consumer<SignIns.View> show = shower(at);
        BridgeAccess access = all.service().bridgeAccess();
        return switch (plan) {
            case BRIDGE_API -> new BridgeFlowRun(n, java.util.Objects.requireNonNull(access, "planned with one"), all.work(), show,
                    () -> finished(n), () -> replace(n, SignInPlans.Plan.BOT_PLAIN, at), all.cookies(window, n)).first(first);
            case BOT_PLAIN -> new BotChatRun(all.service(), n, all.clock()::instant, show, moves(), all.lefts());
            case BOT_COOKIES -> new BotWaysRun(all.service(), n, all.clock()::instant, show, moves(), new CookieWays(all.cookies(window, n)), all.work(),
                    all.lefts());
            case BOT_DISCORD -> new BotWaysRun(all.service(), n, all.clock()::instant, show, moves(), new DiscordWays(all.cookies(window, n)), all.work(),
                    all.lefts());
            case TELEGRAM_KEYS_FIRST -> new TelegramKeysRun(window, all.telegramKeys(), changed -> all.context(window, changed), show,
                    () -> replace(n, all.plan(n), at));
        };
    }

    /** Signed in to {@code n}: the window is told, and goes back to its accounts. */
    private void finished(Network n) {
        all.toast(window, I18n.t("login.wizard.connected", n.displayName()));
        accounts();
    }

    private void accounts() {
        all.states().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, SignInWindows.ACCOUNTS));
    }

    /** Where a run takes this window. */
    private BotChatRun.Moves moves() {
        return new BotChatRun.Moves() {
            @Override public void picker() { all.show(window, null); }

            @Override public void accounts() { WindowSignIns.this.accounts(); }

            @Override
            public void openChat(String chatId) {
                WindowState place = all.states().of(window);
                place.open(chatId);
                place.closeSheet();
            }

            @Override public void toast(String text) { all.toast(window, text); }
        };
    }

    /**
     * {@code n}'s sign-in goes on another way ({@code plan}): the bot's chat when the bridge's own can't. Only the run
     * of turn {@code at} may ask: one already left, or replaced, changes nothing.
     */
    private void replace(Network n, SignInPlans.Plan plan, int at) {
        SignInRun begun;
        @Nullable SignInRun was;
        synchronized (this) {
            if (network != n || turn != at) return;
            was = stop();
            begun = runOf(plan, n, turn, null);
            run = begun;
        }
        cancel(was);
        begun.begin();
    }

}
