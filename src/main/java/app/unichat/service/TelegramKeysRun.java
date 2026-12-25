package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.service.pages.Context;
import app.unichat.service.pages.Drawn;
import app.unichat.service.pages.Form;
import app.unichat.service.pages.TelegramKeysGroup;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Telegram's own keys, asked before its bridge's sign-in with the group Ajustes → Redes draws ({@link TelegramKeysGroup}),
 * so both windows draw them with their settings' controls. Once a save keeps them and Telegram has started again with
 * them, the bridge's sign-in goes on ({@code next}); until then, and after leaving, nothing else runs.
 */
final class TelegramKeysRun implements SignInRun {
    private static final String SAVE = "telegram.save";
    private static final ViewText TEXT = new ViewText(Network.TELEGRAM);
    private final String window;
    private final TelegramKeysGroup group;
    /** The window's context for the group, its {@code changed} given. */
    private final Function<Runnable, Context> context;
    private final Consumer<SignIns.View> show;
    private final Runnable next;
    private boolean cancelled; // guarded by this
    private @Nullable Drawn drawn; // guarded by this

    TelegramKeysRun(String window, TelegramKeysGroup group, Function<Runnable, Context> context, Consumer<SignIns.View> show,
                    Runnable next) {
        this.window = window;
        this.group = group;
        this.context = context;
        this.show = show;
        this.next = next;
    }

    @Override public void begin() { draw(); }

    @Override
    public void set(String itemId, String value) {
        shown().set(itemId, value);
        draw();
    }

    @Override
    public CompletableFuture<String> press(String itemId, String option) {
        CompletableFuture<String> done = shown().press(itemId, option);
        return done.thenApply(copy -> {
            // Kept by this Save, or already by another window's: either way the bridge's sign-in goes on with them.
            if (SAVE.equals(itemId) && group.kept(window)) waitForTelegram();
            else draw();
            return copy;
        });
    }

    @Override
    public synchronized void cancel() {
        cancelled = true;
        group.forget(window); // what was typed stays no longer than the screen
    }

    private synchronized Drawn shown() {
        Drawn d = drawn;
        if (d == null || cancelled) throw Drawn.gone();
        return d;
    }

    /** The keys are kept: the bridge's sign-in waits for Telegram to start again with them, saying so. */
    private void waitForTelegram() {
        CompletableFuture<Void> applied = group.applied(window);
        synchronized (this) {
            if (cancelled) return;
            drawn = null;
            show.accept(TEXT.working(I18n.t("accounts.preparing", Network.TELEGRAM.displayName())));
        }
        var _ = applied.whenComplete((v, e) -> {
            synchronized (this) {
                if (cancelled) return;
            }
            next.run();
        });
    }

    private synchronized void draw() {
        if (cancelled) return;
        Form f = new Form(SignIns.PAGE, "");
        group.add(f, context.apply(this::draw), "accounts.saveContinue");
        Drawn d = f.done();
        drawn = d;
        show.accept(TEXT.keys(d.page().groups().getFirst()));
    }
}
